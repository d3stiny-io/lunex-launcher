//! Installs a Java runtime from an archive the user picked. The archive is
//! untrusted: it is unpacked into a staging folder, checked, and only then
//! moved into the runtime folder.

use std::fs::{self, File, OpenOptions};
use std::io::{self, BufReader, Read, Seek, SeekFrom};
use std::path::{Component, Path, PathBuf};
use std::sync::Mutex;

use runtime_check::{RuntimeError, RuntimeInfo};
use thiserror::Error;

const STAGING_NAME: &str = ".runtime-staging";
const PREVIOUS_NAME: &str = ".runtime-previous";

static BUSY: Mutex<()> = Mutex::new(());

#[derive(Debug, Clone, Copy)]
pub struct Limits {
    /// Cap on the decompressed archive, which also bounds what lands on disk.
    pub max_bytes: u64,
    pub max_entries: usize,
    /// Memory the xz decoder may use.
    pub xz_memory: u64,
}

impl Default for Limits {
    fn default() -> Self {
        Limits {
            max_bytes: 1024 * 1024 * 1024,
            max_entries: 20_000,
            xz_memory: 192 * 1024 * 1024,
        }
    }
}

#[derive(Debug, Error)]
pub enum ImportError {
    #[error("another import is already running")]
    Busy,
    #[error("unsupported file: use a .tar.xz, .tar.gz or .tar archive")]
    UnknownFormat,
    #[error("this is a .zip file: extract it and import the .tar.xz inside")]
    Zip,
    #[error("the archive unpacks to more than the allowed size")]
    TooLarge,
    #[error("the archive has too many entries")]
    TooManyEntries,
    #[error("unsafe path in the archive: `{0}`")]
    UnsafePath(String),
    #[error("unsafe or broken link in the archive: `{0}`")]
    UnsafeLink(String),
    #[error("unsupported entry in the archive: `{0}`")]
    UnsupportedEntry(String),
    #[error("no `release` file at the top of the archive or in its only folder")]
    NoRuntimeRoot,
    #[error("the Java class library ({0}) is missing, so this archive is incomplete")]
    NoClassLibrary(&'static str),
    #[error("this runtime uses Pack200 files (rt.jar.pack), which are not supported")]
    Packed,
    #[error(transparent)]
    Runtime(#[from] RuntimeError),
    #[error("could not read or write files: {0}")]
    Io(#[from] io::Error),
}

/// Fails the read, instead of ending the stream early, once the cap is passed.
struct Capped<R> {
    inner: R,
    left: u64,
    exceeded: std::rc::Rc<std::cell::Cell<bool>>,
}

impl<R: Read> Read for Capped<R> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        let n = self.inner.read(buf)?;
        match self.left.checked_sub(n as u64) {
            Some(left) => {
                self.left = left;
                Ok(n)
            }
            None => {
                self.exceeded.set(true);
                Err(io::Error::other("size limit exceeded"))
            }
        }
    }
}

/// Removes a work folder when the import ends, however it ends.
struct Cleanup(PathBuf);

impl Drop for Cleanup {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.0);
    }
}

fn decoder(archive: &Path, limits: &Limits) -> Result<Box<dyn Read>, ImportError> {
    let mut file = File::open(archive)?;
    let mut head = Vec::with_capacity(512);
    (&mut file).take(512).read_to_end(&mut head)?;
    file.seek(SeekFrom::Start(0))?;
    let file = BufReader::new(file);
    if head.starts_with(&[0xfd, b'7', b'z', b'X', b'Z', 0x00]) {
        let stream =
            xz2::stream::Stream::new_stream_decoder(limits.xz_memory, xz2::stream::CONCATENATED)
                .map_err(io::Error::other)?;
        Ok(Box::new(xz2::bufread::XzDecoder::new_stream(file, stream)))
    } else if head.starts_with(&[0x1f, 0x8b]) {
        Ok(Box::new(flate2::bufread::MultiGzDecoder::new(file)))
    } else if head.starts_with(b"PK\x03\x04") {
        Err(ImportError::Zip)
    } else if head.get(257..262) == Some(b"ustar".as_slice()) {
        Ok(Box::new(file))
    } else {
        Err(ImportError::UnknownFormat)
    }
}

/// A relative path made only of normal names. `None` means it is not safe.
fn clean(path: &Path) -> Option<PathBuf> {
    let mut out = PathBuf::new();
    for part in path.components() {
        match part {
            Component::Normal(name) => out.push(name),
            Component::CurDir => {}
            _ => return None,
        }
    }
    Some(out)
}

/// Creates the folders above `rel`, refusing to pass through a link or a file.
fn make_parents(base: &Path, rel: &Path) -> Result<(), ImportError> {
    let mut current = base.to_path_buf();
    let Some(parent) = rel.parent() else {
        return Ok(());
    };
    for part in parent.components() {
        current.push(part);
        match fs::symlink_metadata(&current) {
            Ok(meta) if meta.is_dir() => {}
            Ok(_) => return Err(ImportError::UnsafePath(rel.display().to_string())),
            Err(e) if e.kind() == io::ErrorKind::NotFound => fs::create_dir(&current)?,
            Err(e) => return Err(e.into()),
        }
    }
    Ok(())
}

fn write_file(dest: &Path, data: &mut impl Read, executable: bool) -> Result<u64, ImportError> {
    // `create_new` rejects duplicate entries and never writes through a link.
    let mut out = OpenOptions::new().write(true).create_new(true).open(dest)?;
    let written = io::copy(data, &mut out)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let mode = if executable { 0o755 } else { 0o644 };
        out.set_permissions(fs::Permissions::from_mode(mode))?;
    }
    #[cfg(not(unix))]
    let _ = executable;
    Ok(written)
}

struct Link {
    path: PathBuf,
    target: PathBuf,
}

struct Unpacked {
    symlinks: Vec<Link>,
}

fn unpack(archive: &Path, into: &Path, limits: &Limits) -> Result<Unpacked, ImportError> {
    let exceeded = std::rc::Rc::new(std::cell::Cell::new(false));
    let capped = Capped {
        inner: decoder(archive, limits)?,
        left: limits.max_bytes,
        exceeded: exceeded.clone(),
    };
    unpack_stream(capped, into, limits).map_err(|e| {
        if exceeded.get() {
            ImportError::TooLarge
        } else {
            e
        }
    })
}

fn unpack_stream(stream: impl Read, into: &Path, limits: &Limits) -> Result<Unpacked, ImportError> {
    let mut tar = tar::Archive::new(stream);
    let mut symlinks = Vec::new();
    let mut hardlinks = Vec::new();
    let mut written = 0u64;
    let mut count = 0usize;
    for entry in tar.entries()? {
        let mut entry = entry?;
        count += 1;
        if count > limits.max_entries {
            return Err(ImportError::TooManyEntries);
        }
        let kind = entry.header().entry_type();
        if kind.is_pax_global_extensions() {
            continue;
        }
        let raw = entry.path()?.into_owned();
        let shown = raw.display().to_string();
        let rel = clean(&raw).ok_or_else(|| ImportError::UnsafePath(shown.clone()))?;
        if rel.as_os_str().is_empty() {
            if kind.is_dir() {
                continue;
            }
            return Err(ImportError::UnsafePath(shown));
        }
        make_parents(into, &rel)?;
        let dest = into.join(&rel);
        if kind.is_dir() {
            match fs::create_dir(&dest) {
                Ok(()) => {}
                Err(e) if e.kind() == io::ErrorKind::AlreadyExists && dest.is_dir() => {}
                Err(e) => return Err(e.into()),
            }
        } else if kind.is_file() || kind.is_contiguous() {
            let executable = entry.header().mode()? & 0o111 != 0;
            written += write_file(&dest, &mut entry, executable)?;
        } else if kind.is_symlink() || kind.is_hard_link() {
            let target = entry
                .link_name()?
                .ok_or_else(|| ImportError::UnsafeLink(shown.clone()))?
                .into_owned();
            let link = Link { path: rel, target };
            if kind.is_symlink() {
                symlinks.push(link);
            } else {
                hardlinks.push(link);
            }
        } else {
            return Err(ImportError::UnsupportedEntry(shown));
        }
    }
    // Read to the end so that a damaged or cut-off archive is noticed.
    io::copy(&mut tar.into_inner(), &mut io::sink())?;

    // Links come last, so no file above was ever written through one.
    // Hard links become copies and still count towards the size cap.
    for link in hardlinks {
        let bad = || ImportError::UnsafeLink(link.path.display().to_string());
        let target = clean(&link.target).ok_or_else(bad)?;
        make_parents(into, &target).map_err(|_| bad())?;
        let source = into.join(&target);
        let meta = fs::symlink_metadata(&source).map_err(|_| bad())?;
        if !meta.is_file() {
            return Err(bad());
        }
        written += meta.len();
        if written > limits.max_bytes {
            return Err(ImportError::TooLarge);
        }
        make_parents(into, &link.path)?;
        let mut data = File::open(&source)?;
        #[cfg(unix)]
        let executable = {
            use std::os::unix::fs::PermissionsExt;
            meta.permissions().mode() & 0o111 != 0
        };
        #[cfg(not(unix))]
        let executable = false;
        write_file(&into.join(&link.path), &mut data, executable)?;
    }
    for link in &symlinks {
        if link.target.is_absolute() {
            return Err(ImportError::UnsafeLink(link.path.display().to_string()));
        }
        make_parents(into, &link.path)?;
        #[cfg(unix)]
        std::os::unix::fs::symlink(&link.target, into.join(&link.path))?;
        #[cfg(not(unix))]
        return Err(ImportError::UnsupportedEntry(
            link.path.display().to_string(),
        ));
    }
    Ok(Unpacked { symlinks })
}

/// The folder holding `release`: the top level, or the only folder in it.
fn find_root(staging: &Path) -> Result<PathBuf, ImportError> {
    if staging.join("release").exists() {
        return Ok(staging.to_path_buf());
    }
    let mut entries = fs::read_dir(staging)?;
    let (Some(first), None) = (entries.next(), entries.next()) else {
        return Err(ImportError::NoRuntimeRoot);
    };
    let first = first?;
    if first.file_type()?.is_dir() && first.path().join("release").exists() {
        Ok(first.path())
    } else {
        Err(ImportError::NoRuntimeRoot)
    }
}

/// Every link must resolve to something inside the runtime itself. This
/// follows chains of links, which checking the target text alone would miss.
fn check_links(staging: &Path, root: &Path, links: &[Link]) -> Result<(), ImportError> {
    let real_root = fs::canonicalize(root)?;
    for link in links {
        let path = staging.join(&link.path);
        let inside = path.starts_with(root)
            && fs::canonicalize(&path).is_ok_and(|p| p.starts_with(&real_root));
        if !inside {
            return Err(ImportError::UnsafeLink(link.path.display().to_string()));
        }
    }
    Ok(())
}

fn check_class_library(root: &Path, major: u32) -> Result<(), ImportError> {
    if major >= 9 {
        if root.join("lib/modules").is_file() {
            return Ok(());
        }
        return Err(ImportError::NoClassLibrary("lib/modules"));
    }
    if root.join("lib/rt.jar").is_file() {
        Ok(())
    } else if root.join("lib/rt.jar.pack").is_file() {
        Err(ImportError::Packed)
    } else {
        Err(ImportError::NoClassLibrary("lib/rt.jar"))
    }
}

/// Moves `new` to `dest`. An existing runtime survives if the move fails.
fn replace(new: &Path, dest: &Path, previous: &Path) -> io::Result<()> {
    let had_old = fs::symlink_metadata(dest).is_ok();
    if had_old {
        fs::rename(dest, previous)?;
    }
    if let Err(e) = fs::rename(new, dest) {
        if had_old {
            fs::rename(previous, dest)?;
        }
        return Err(e);
    }
    Ok(())
}

/// Installs `archive` as `runtime_root/java-<major>`, replacing any runtime
/// of that major version. Work folders are created next to `runtime_root`.
pub fn import(
    archive: &Path,
    runtime_root: &Path,
    limits: &Limits,
) -> Result<RuntimeInfo, ImportError> {
    let _busy = match BUSY.try_lock() {
        Ok(guard) => guard,
        Err(std::sync::TryLockError::Poisoned(p)) => p.into_inner(),
        Err(std::sync::TryLockError::WouldBlock) => return Err(ImportError::Busy),
    };
    let parent = runtime_root
        .parent()
        .ok_or_else(|| io::Error::other("the runtime folder has no parent"))?;
    let staging = parent.join(STAGING_NAME);
    let previous = parent.join(PREVIOUS_NAME);
    fs::create_dir_all(runtime_root)?;
    // Leftovers from an import the system killed part way.
    for leftover in [&staging, &previous] {
        if leftover.exists() {
            fs::remove_dir_all(leftover)?;
        }
    }
    fs::create_dir(&staging)?;
    let _staging = Cleanup(staging.clone());
    let _previous = Cleanup(previous.clone());

    let unpacked = unpack(archive, &staging, limits)?;
    let root = find_root(&staging)?;
    check_links(&staging, &root, &unpacked.symlinks)?;
    let info = runtime_check::inspect(&root)?;
    check_class_library(&root, info.major)?;

    let dest = runtime_root.join(format!("java-{}", info.major));
    replace(&root, &dest, &previous)?;
    Ok(runtime_check::inspect(&dest)?)
}

/// `{"runtime": {...}}` or `{"error": "..."}`.
pub fn import_json(archive: &str, runtime_root: &str) -> String {
    match import(
        Path::new(archive),
        Path::new(runtime_root),
        &Limits::default(),
    ) {
        Ok(info) => serde_json::json!({ "runtime": info }).to_string(),
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

#[cfg(all(test, unix))]
mod tests;
