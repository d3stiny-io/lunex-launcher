use super::*;
use std::io::Write;
use std::sync::atomic::{AtomicUsize, Ordering};
use tar::{Builder, EntryType, Header};

static COUNTER: AtomicUsize = AtomicUsize::new(0);
/// Imports share one lock, so the tests take turns.
static SERIAL: Mutex<()> = Mutex::new(());

struct Tmp {
    dir: PathBuf,
    _turn: std::sync::MutexGuard<'static, ()>,
}

impl Tmp {
    fn new() -> Self {
        let turn = SERIAL.lock().unwrap_or_else(|p| p.into_inner());
        let dir = std::env::temp_dir().join(format!(
            "runtime-importer-{}-{}",
            std::process::id(),
            COUNTER.fetch_add(1, Ordering::SeqCst)
        ));
        fs::create_dir_all(&dir).unwrap();
        Tmp { dir, _turn: turn }
    }

    fn root(&self) -> PathBuf {
        self.dir.join("files/runtime")
    }

    fn run_with(&self, bytes: &[u8], limits: &Limits) -> Result<RuntimeInfo, ImportError> {
        let path = self.dir.join("input");
        fs::write(&path, bytes).unwrap();
        import(&path, &self.root(), limits)
    }

    fn run(&self, bytes: &[u8]) -> Result<RuntimeInfo, ImportError> {
        self.run_with(bytes, &Limits::default())
    }

    /// Nothing may be left behind after a failed import.
    fn assert_clean(&self) {
        let files = self.dir.join("files");
        assert!(!files.join(STAGING_NAME).exists());
        assert!(!files.join(PREVIOUS_NAME).exists());
        let installed = fs::read_dir(self.root()).map(|d| d.count()).unwrap_or(0);
        assert_eq!(installed, 0);
    }
}

impl Drop for Tmp {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.dir);
    }
}

enum E<'a> {
    File(&'a str, Vec<u8>),
    Sym(&'a str, &'a str),
    Hard(&'a str, &'a str),
    Special(&'a str, EntryType),
}

/// Writes names straight into the header, so tests can build hostile paths
/// that the `tar` crate would refuse to create.
fn tar_of(entries: &[E]) -> Vec<u8> {
    let mut builder = Builder::new(Vec::new());
    for entry in entries {
        let (name, kind, data, target): (&str, EntryType, &[u8], &str) = match entry {
            E::File(n, d) => (n, EntryType::Regular, d, ""),
            E::Sym(n, t) => (n, EntryType::Symlink, &[], t),
            E::Hard(n, t) => (n, EntryType::Link, &[], t),
            E::Special(n, k) => (n, *k, &[], ""),
        };
        let mut header = Header::new_ustar();
        header.as_old_mut().name[..name.len()].copy_from_slice(name.as_bytes());
        header.as_old_mut().linkname[..target.len()].copy_from_slice(target.as_bytes());
        header.set_entry_type(kind);
        header.set_mode(0o644);
        header.set_size(data.len() as u64);
        header.set_cksum();
        builder.append(&header, data).unwrap();
    }
    builder.into_inner().unwrap()
}

fn elf(machine: u16) -> Vec<u8> {
    let mut bytes = vec![0u8; 64];
    bytes[..4].copy_from_slice(&[0x7f, b'E', b'L', b'F']);
    bytes[4] = 2;
    bytes[5] = 1;
    bytes[18..20].copy_from_slice(&machine.to_le_bytes());
    bytes
}

fn release(version: &str) -> Vec<u8> {
    format!("JAVA_VERSION=\"{version}\"\nOS_ARCH=\"aarch64\"\n").into_bytes()
}

fn java17<'a>() -> Vec<E<'a>> {
    vec![
        E::File("release", release("17.0.9")),
        E::File("lib/server/libjvm.so", elf(183)),
        E::File("lib/libjli.so", elf(183)),
        E::File("lib/modules", b"classes".to_vec()),
    ]
}

fn gzip(data: &[u8]) -> Vec<u8> {
    let mut out = flate2::write::GzEncoder::new(Vec::new(), Default::default());
    out.write_all(data).unwrap();
    out.finish().unwrap()
}

fn xz(data: &[u8]) -> Vec<u8> {
    let mut out = xz2::write::XzEncoder::new(Vec::new(), 6);
    out.write_all(data).unwrap();
    out.finish().unwrap()
}

#[test]
fn imports_all_three_formats() {
    let tmp = Tmp::new();
    let plain = tar_of(&java17());
    for bytes in [plain.clone(), gzip(&plain), xz(&plain)] {
        let info = tmp.run(&bytes).unwrap();
        assert_eq!(info.major, 17);
        assert!(info.dir.ends_with("runtime/java-17"), "{}", info.dir);
    }
    assert_eq!(fs::read_dir(tmp.root()).unwrap().count(), 1);
    assert!(!tmp.dir.join("files").join(STAGING_NAME).exists());
    assert!(!tmp.dir.join("files").join(PREVIOUS_NAME).exists());
}

#[test]
fn accepts_one_top_folder_with_inside_links_and_hard_links() {
    let tmp = Tmp::new();
    let bytes = tar_of(&[
        E::File("./jre/release", release("21.0.2")),
        E::File("./jre/lib/server/libjvm.so", elf(183)),
        E::Hard("./jre/lib/libjli.so", "./jre/lib/server/libjvm.so"),
        E::File("./jre/lib/modules", b"classes".to_vec()),
        E::Sym("./jre/legal/a/LICENSE", "../../lib/modules"),
    ]);
    let info = tmp.run(&bytes).unwrap();
    let link = Path::new(&info.dir).join("legal/a/LICENSE");
    assert_eq!(fs::read(link).unwrap(), b"classes");
}

#[test]
fn rejects_unsafe_paths() {
    for name in ["../escape", "/etc/escape", "a/../../escape"] {
        let tmp = Tmp::new();
        let mut entries = java17();
        entries.push(E::File(name, b"x".to_vec()));
        let result = tmp.run(&tar_of(&entries));
        assert!(matches!(result, Err(ImportError::UnsafePath(_))), "{name}");
        assert!(!tmp.dir.join("files/escape").exists());
        tmp.assert_clean();
    }
}

#[test]
fn rejects_links_that_leave_the_runtime() {
    let cases: Vec<Vec<E>> = vec![
        vec![E::Sym("out", "/etc")],
        vec![E::Sym("out", "..")],
        vec![E::Sym("dangling", "nowhere")],
        // Each target looks harmless, but the chain climbs above the root.
        vec![E::Sym("here", "."), E::Sym("up", "here/..")],
        vec![E::Hard("copy", "../../input")],
        vec![E::Hard("copy", "missing")],
    ];
    for extra in cases {
        let tmp = Tmp::new();
        let mut entries = java17();
        entries.extend(extra);
        let result = tmp.run(&tar_of(&entries));
        assert!(
            matches!(result, Err(ImportError::UnsafeLink(_))),
            "{result:?}"
        );
        tmp.assert_clean();
    }
}

#[test]
fn nothing_is_written_through_a_link() {
    let tmp = Tmp::new();
    let outside = tmp.dir.join("outside");
    fs::create_dir_all(&outside).unwrap();
    let target = outside.to_string_lossy().into_owned();
    let mut entries = java17();
    entries.push(E::Sym("door", &target));
    entries.push(E::File("door/planted", b"x".to_vec()));
    assert!(tmp.run(&tar_of(&entries)).is_err());
    assert_eq!(fs::read_dir(&outside).unwrap().count(), 0);
    tmp.assert_clean();

    // A second link cannot be created underneath the first either.
    let mut entries = java17();
    entries.push(E::Sym("door", "."));
    entries.push(E::Sym("door/inner", "release"));
    assert!(tmp.run(&tar_of(&entries)).is_err());
    tmp.assert_clean();
}

#[test]
fn rejects_special_files_and_duplicates() {
    let tmp = Tmp::new();
    for kind in [EntryType::Fifo, EntryType::Char, EntryType::Block] {
        let mut entries = java17();
        entries.push(E::Special("odd", kind));
        let result = tmp.run(&tar_of(&entries));
        assert!(matches!(result, Err(ImportError::UnsupportedEntry(_))));
        tmp.assert_clean();
    }
    let mut entries = java17();
    entries.push(E::File("release", release("8")));
    assert!(matches!(
        tmp.run(&tar_of(&entries)),
        Err(ImportError::Io(_))
    ));
    tmp.assert_clean();
}

#[test]
fn enforces_the_limits() {
    let tmp = Tmp::new();
    let mut entries = java17();
    entries.push(E::File("big", vec![0u8; 200_000]));
    let bytes = tar_of(&entries);
    let small = Limits {
        max_bytes: 100_000,
        ..Limits::default()
    };
    for packed in [bytes.clone(), gzip(&bytes), xz(&bytes)] {
        let result = tmp.run_with(&packed, &small);
        assert!(matches!(result, Err(ImportError::TooLarge)), "{result:?}");
        tmp.assert_clean();
    }

    // Many hard links to one file must not multiply past the cap.
    let mut entries = java17();
    entries.push(E::File("big", vec![0u8; 40_000]));
    for name in ["a", "b", "c"] {
        entries.push(E::Hard(name, "big"));
    }
    let result = tmp.run_with(&tar_of(&entries), &small);
    assert!(matches!(result, Err(ImportError::TooLarge)), "{result:?}");
    tmp.assert_clean();

    let few = Limits {
        max_entries: 3,
        ..Limits::default()
    };
    let result = tmp.run_with(&tar_of(&java17()), &few);
    assert!(matches!(result, Err(ImportError::TooManyEntries)));
    tmp.assert_clean();

    let tight = Limits {
        xz_memory: 1024,
        ..Limits::default()
    };
    assert!(tmp.run_with(&xz(&tar_of(&java17())), &tight).is_err());
    tmp.assert_clean();
}

#[test]
fn rejects_wrong_or_damaged_files() {
    let tmp = Tmp::new();
    assert!(matches!(tmp.run(b"PK\x03\x04rest"), Err(ImportError::Zip)));
    assert!(matches!(tmp.run(b"hello"), Err(ImportError::UnknownFormat)));
    assert!(matches!(tmp.run(b""), Err(ImportError::UnknownFormat)));
    for packed in [gzip(&tar_of(&java17())), xz(&tar_of(&java17()))] {
        // Cutting only the trailer leaves every file readable.
        let result = tmp.run(&packed[..packed.len() - 6]);
        assert!(matches!(result, Err(ImportError::Io(_))), "{result:?}");
        tmp.assert_clean();
    }
}

#[test]
fn rejects_runtimes_that_cannot_work() {
    let tmp = Tmp::new();

    let result = tmp.run(&tar_of(&[E::File("a/b/release", release("17"))]));
    assert!(matches!(result, Err(ImportError::NoRuntimeRoot)));

    let result = tmp.run(&tar_of(&[
        E::File("release", release("17")),
        E::File("lib/server/libjvm.so", elf(62)),
        E::File("lib/libjli.so", elf(183)),
    ]));
    assert!(matches!(
        result,
        Err(ImportError::Runtime(RuntimeError::NotArm64Library(_)))
    ));

    let mut no_classes = java17();
    no_classes.pop();
    let result = tmp.run(&tar_of(&no_classes));
    assert!(matches!(
        result,
        Err(ImportError::NoClassLibrary("lib/modules"))
    ));

    let java8 = |library: &'static str| {
        tar_of(&[
            E::File("release", release("1.8.0_392")),
            E::File("lib/aarch64/server/libjvm.so", elf(183)),
            E::File("lib/aarch64/jli/libjli.so", elf(183)),
            E::File(library, b"x".to_vec()),
        ])
    };
    let result = tmp.run(&java8("lib/rt.jar.pack"));
    assert!(matches!(result, Err(ImportError::Packed)));
    let result = tmp.run(&java8("lib/other.jar"));
    assert!(matches!(
        result,
        Err(ImportError::NoClassLibrary("lib/rt.jar"))
    ));
    tmp.assert_clean();
    assert_eq!(tmp.run(&java8("lib/rt.jar")).unwrap().major, 8);
}

#[test]
fn a_failed_import_keeps_the_installed_runtime() {
    let tmp = Tmp::new();
    let first = tmp.run(&tar_of(&java17())).unwrap();
    let mut broken = java17();
    broken.pop();
    assert!(tmp.run(&tar_of(&broken)).is_err());
    assert_eq!(
        runtime_check::inspect(Path::new(&first.dir)).unwrap(),
        first
    );
}

#[test]
fn stale_work_folders_are_cleared() {
    let tmp = Tmp::new();
    let stale = tmp.dir.join("files").join(STAGING_NAME);
    fs::create_dir_all(stale.join("half")).unwrap();
    assert!(tmp.run(&tar_of(&java17())).is_ok());
    assert!(!stale.exists());
}

#[test]
fn json_reports_both_outcomes() {
    let tmp = Tmp::new();
    let path = tmp.dir.join("ok.tar");
    fs::write(&path, tar_of(&java17())).unwrap();
    let root = tmp.root().to_string_lossy().into_owned();
    let ok = import_json(&path.to_string_lossy(), &root);
    assert!(ok.contains("\"runtime\":{"), "{ok}");
    assert!(import_json("/definitely/not/here", &root).contains("\"error\""));
}
