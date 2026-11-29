use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};

use serde::Serialize;
use thiserror::Error;

const JVM_PATHS: [&str; 4] = [
    "lib/server/libjvm.so",
    "lib/client/libjvm.so",
    "lib/aarch64/server/libjvm.so",
    "lib/aarch64/client/libjvm.so",
];

const JLI_PATHS: [&str; 3] = [
    "lib/libjli.so",
    "lib/aarch64/jli/libjli.so",
    "lib/aarch64/libjli.so",
];

const ELF_MACHINE_AARCH64: u16 = 183;

#[derive(Debug, Error, PartialEq, Eq)]
pub enum RuntimeError {
    #[error("`{0}` is not a folder")]
    NotAFolder(String),
    #[error("the `release` file is missing or has no usable JAVA_VERSION")]
    NoVersion,
    #[error("the runtime is built for `{0}`, not ARM64")]
    WrongArch(String),
    #[error("the JVM library (libjvm.so) is missing")]
    NoJvm,
    #[error("the Java launcher library (libjli.so) is missing")]
    NoJli,
    #[error("`{0}` is not a 64-bit ARM library")]
    NotArm64Library(String),
    #[error("this is a desktop Linux (glibc) runtime, which cannot run on Android")]
    DesktopLinux,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct RuntimeInfo {
    pub dir: String,
    pub version: String,
    pub major: u32,
    pub jvm_lib: String,
    pub jli_lib: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct RuntimeProblem {
    pub dir: String,
    pub error: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Scan {
    pub runtimes: Vec<RuntimeInfo>,
    pub problems: Vec<RuntimeProblem>,
}

pub fn parse_major(version: &str) -> Option<u32> {
    let mut parts = version.split(|c: char| !c.is_ascii_digit());
    let first: u32 = parts.next()?.parse().ok()?;
    if first == 1 {
        parts.next()?.parse().ok()
    } else {
        Some(first)
    }
}

fn release_value(text: &str, key: &str) -> Option<String> {
    text.lines().find_map(|line| {
        let (name, value) = line.split_once('=')?;
        if name.trim() == key {
            Some(value.trim().trim_matches('"').to_string())
        } else {
            None
        }
    })
}

fn find_first(dir: &Path, candidates: &[&str]) -> Option<PathBuf> {
    candidates.iter().map(|c| dir.join(c)).find(|p| p.is_file())
}

fn check_arm64_elf(path: &Path) -> Result<(), RuntimeError> {
    let mut head = [0u8; 20];
    let read = fs::File::open(path).and_then(|mut f| f.read_exact(&mut head));
    let valid = read.is_ok()
        && head[..4] == [0x7f, b'E', b'L', b'F']
        && head[4] == 2
        && head[5] == 1
        && u16::from_le_bytes([head[18], head[19]]) == ELF_MACHINE_AARCH64;
    if valid {
        Ok(())
    } else {
        let name = path
            .file_name()
            .map(|n| n.to_string_lossy().into_owned())
            .unwrap_or_default();
        Err(RuntimeError::NotArm64Library(name))
    }
}

/// Desktop Linux builds link against glibc's `libc.so.6`. Android's C library
/// is `libc.so`, so such a runtime can never load on a phone.
fn needs_glibc(path: &Path) -> bool {
    const MARKER: &[u8] = b"libc.so.6\0";
    // libjli is a small library, so a size cap keeps this cheap.
    let mut data = Vec::new();
    let read = fs::File::open(path).and_then(|f| f.take(8 << 20).read_to_end(&mut data));
    read.is_ok() && data.windows(MARKER.len()).any(|w| w == MARKER)
}

fn path_string(path: &Path) -> String {
    path.to_string_lossy().into_owned()
}

pub fn inspect(dir: &Path) -> Result<RuntimeInfo, RuntimeError> {
    if !dir.is_dir() {
        return Err(RuntimeError::NotAFolder(path_string(dir)));
    }
    let release = fs::read_to_string(dir.join("release")).map_err(|_| RuntimeError::NoVersion)?;
    let version = release_value(&release, "JAVA_VERSION").ok_or(RuntimeError::NoVersion)?;
    let major = parse_major(&version).ok_or(RuntimeError::NoVersion)?;
    if let Some(arch) = release_value(&release, "OS_ARCH") {
        if arch != "aarch64" && arch != "arm64" {
            return Err(RuntimeError::WrongArch(arch));
        }
    }
    let jvm = find_first(dir, &JVM_PATHS).ok_or(RuntimeError::NoJvm)?;
    let jli = find_first(dir, &JLI_PATHS).ok_or(RuntimeError::NoJli)?;
    check_arm64_elf(&jvm)?;
    check_arm64_elf(&jli)?;
    if needs_glibc(&jli) {
        return Err(RuntimeError::DesktopLinux);
    }
    Ok(RuntimeInfo {
        dir: path_string(dir),
        version,
        major,
        jvm_lib: path_string(&jvm),
        jli_lib: path_string(&jli),
    })
}

pub fn scan(root: &Path) -> Scan {
    let mut runtimes = Vec::new();
    let mut problems = Vec::new();
    let mut dirs: Vec<PathBuf> = match fs::read_dir(root) {
        Ok(entries) => entries
            .filter_map(Result::ok)
            .map(|e| e.path())
            .filter(|p| p.is_dir())
            .collect(),
        Err(_) => Vec::new(),
    };
    dirs.sort();
    for dir in dirs {
        match inspect(&dir) {
            Ok(info) => runtimes.push(info),
            Err(e) => problems.push(RuntimeProblem {
                dir: path_string(&dir),
                error: e.to_string(),
            }),
        }
    }
    Scan { runtimes, problems }
}

pub fn pick(runtimes: &[RuntimeInfo], required: Option<u32>) -> Option<&RuntimeInfo> {
    let need = required.unwrap_or(8);
    if need <= 8 {
        runtimes.iter().find(|r| r.major == 8)
    } else {
        runtimes
            .iter()
            .filter(|r| r.major >= need)
            .min_by_key(|r| r.major)
    }
}

pub fn check_json(root: &str, required: Option<u32>) -> String {
    let scanned = scan(Path::new(root));
    let selected = pick(&scanned.runtimes, required).cloned();
    serde_json::json!({
        "runtimes": scanned.runtimes,
        "problems": scanned.problems,
        "required": required.unwrap_or(8),
        "selected": selected,
    })
    .to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering};

    static COUNTER: AtomicUsize = AtomicUsize::new(0);

    struct Tmp(PathBuf);

    impl Tmp {
        fn new() -> Self {
            let mut p = std::env::temp_dir();
            p.push(format!(
                "runtime-check-{}-{}",
                std::process::id(),
                COUNTER.fetch_add(1, Ordering::SeqCst)
            ));
            fs::create_dir_all(&p).unwrap();
            Tmp(p)
        }
    }

    impl Drop for Tmp {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    fn elf(machine: u16) -> Vec<u8> {
        let mut bytes = vec![0u8; 64];
        bytes[..4].copy_from_slice(&[0x7f, b'E', b'L', b'F']);
        bytes[4] = 2;
        bytes[5] = 1;
        bytes[6] = 1;
        bytes[18..20].copy_from_slice(&machine.to_le_bytes());
        bytes
    }

    fn write(root: &Path, rel: &str, data: &[u8]) {
        let path = root.join(rel);
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        fs::write(path, data).unwrap();
    }

    fn modern(root: &Path, name: &str, version: &str) -> PathBuf {
        let dir = root.join(name);
        write(
            &dir,
            "release",
            format!("JAVA_VERSION=\"{version}\"\nOS_ARCH=\"aarch64\"\n").as_bytes(),
        );
        write(&dir, "lib/server/libjvm.so", &elf(183));
        write(&dir, "lib/libjli.so", &elf(183));
        dir
    }

    fn jre8(root: &Path, name: &str) -> PathBuf {
        let dir = root.join(name);
        write(&dir, "release", b"JAVA_VERSION=\"1.8.0_392\"\n");
        write(&dir, "lib/aarch64/server/libjvm.so", &elf(183));
        write(&dir, "lib/aarch64/jli/libjli.so", &elf(183));
        dir
    }

    #[test]
    fn versions_are_parsed() {
        assert_eq!(parse_major("1.8.0_392"), Some(8));
        assert_eq!(parse_major("17.0.9"), Some(17));
        assert_eq!(parse_major("21"), Some(21));
        assert_eq!(parse_major("21-ea"), Some(21));
        assert_eq!(parse_major("25.0.1+9"), Some(25));
        assert_eq!(parse_major("1"), None);
        assert_eq!(parse_major("ea"), None);
        assert_eq!(parse_major(""), None);
    }

    #[test]
    fn modern_and_java8_layouts_are_accepted() {
        let tmp = Tmp::new();
        let a = inspect(&modern(&tmp.0, "jre21", "21.0.2")).unwrap();
        assert_eq!(a.major, 21);
        assert_eq!(a.version, "21.0.2");
        assert!(a.jvm_lib.ends_with("lib/server/libjvm.so"));
        let b = inspect(&jre8(&tmp.0, "jre8")).unwrap();
        assert_eq!(b.major, 8);
        assert!(b.jli_lib.ends_with("lib/aarch64/jli/libjli.so"));
    }

    #[test]
    fn broken_runtimes_are_rejected() {
        let tmp = Tmp::new();

        let missing = tmp.0.join("nothing");
        assert!(matches!(
            inspect(&missing),
            Err(RuntimeError::NotAFolder(_))
        ));

        let no_release = tmp.0.join("norelease");
        write(&no_release, "lib/server/libjvm.so", &elf(183));
        assert_eq!(inspect(&no_release), Err(RuntimeError::NoVersion));

        let x86 = modern(&tmp.0, "x86rel", "17.0.1");
        write(
            &x86,
            "release",
            b"JAVA_VERSION=\"17.0.1\"\nOS_ARCH=\"x86_64\"\n",
        );
        assert_eq!(
            inspect(&x86),
            Err(RuntimeError::WrongArch("x86_64".to_string()))
        );

        let no_jvm = modern(&tmp.0, "nojvm", "17.0.1");
        fs::remove_file(no_jvm.join("lib/server/libjvm.so")).unwrap();
        assert_eq!(inspect(&no_jvm), Err(RuntimeError::NoJvm));

        let no_jli = modern(&tmp.0, "nojli", "17.0.1");
        fs::remove_file(no_jli.join("lib/libjli.so")).unwrap();
        assert_eq!(inspect(&no_jli), Err(RuntimeError::NoJli));
    }

    #[test]
    fn libraries_must_be_arm64_elf_files() {
        let tmp = Tmp::new();
        let wrong = modern(&tmp.0, "wrong", "17.0.1");
        write(&wrong, "lib/server/libjvm.so", &elf(62));
        assert_eq!(
            inspect(&wrong),
            Err(RuntimeError::NotArm64Library("libjvm.so".to_string()))
        );

        let text = modern(&tmp.0, "text", "17.0.1");
        write(
            &text,
            "lib/libjli.so",
            b"not a library at all, just text bytes",
        );
        assert_eq!(
            inspect(&text),
            Err(RuntimeError::NotArm64Library("libjli.so".to_string()))
        );

        let short = modern(&tmp.0, "short", "17.0.1");
        write(&short, "lib/libjli.so", b"\x7fELF");
        assert!(matches!(
            inspect(&short),
            Err(RuntimeError::NotArm64Library(_))
        ));
    }

    #[test]
    fn desktop_linux_runtimes_are_rejected() {
        let tmp = Tmp::new();
        let dir = modern(&tmp.0, "glibc", "17.0.1");
        let mut lib = elf(183);
        lib.extend_from_slice(b"\0libc.so.6\0");
        write(&dir, "lib/libjli.so", &lib);
        assert_eq!(inspect(&dir), Err(RuntimeError::DesktopLinux));

        let mut bionic = elf(183);
        bionic.extend_from_slice(b"\0libc.so\0");
        write(&dir, "lib/libjli.so", &bionic);
        assert!(inspect(&dir).is_ok());
    }

    #[test]
    fn scan_lists_runtimes_and_problems_in_order() {
        let tmp = Tmp::new();
        modern(&tmp.0, "b-jre21", "21.0.2");
        jre8(&tmp.0, "a-jre8");
        fs::create_dir_all(tmp.0.join("c-empty")).unwrap();
        fs::write(tmp.0.join("stray.txt"), "x").unwrap();

        let scanned = scan(&tmp.0);
        let majors: Vec<u32> = scanned.runtimes.iter().map(|r| r.major).collect();
        assert_eq!(majors, vec![8, 21]);
        assert_eq!(scanned.problems.len(), 1);
        assert!(scanned.problems[0].dir.ends_with("c-empty"));

        let none = scan(&tmp.0.join("does-not-exist"));
        assert!(none.runtimes.is_empty() && none.problems.is_empty());
    }

    #[test]
    fn picking_follows_the_version_policy() {
        let tmp = Tmp::new();
        modern(&tmp.0, "j17", "17.0.9");
        modern(&tmp.0, "j21", "21.0.2");
        jre8(&tmp.0, "j8");
        let all = scan(&tmp.0).runtimes;

        assert_eq!(pick(&all, None).unwrap().major, 8);
        assert_eq!(pick(&all, Some(8)).unwrap().major, 8);
        assert_eq!(pick(&all, Some(16)).unwrap().major, 17);
        assert_eq!(pick(&all, Some(17)).unwrap().major, 17);
        assert_eq!(pick(&all, Some(21)).unwrap().major, 21);
        assert!(pick(&all, Some(25)).is_none());

        let modern_only: Vec<RuntimeInfo> = all.iter().filter(|r| r.major > 8).cloned().collect();
        assert!(pick(&modern_only, Some(8)).is_none());
        assert!(pick(&modern_only, None).is_none());
        assert!(pick(&[], Some(17)).is_none());
    }

    #[test]
    fn json_reports_the_selection() {
        let tmp = Tmp::new();
        modern(&tmp.0, "j21", "21.0.2");
        let root = tmp.0.to_string_lossy().into_owned();

        let ok = check_json(&root, Some(17));
        assert!(ok.contains("\"selected\":{"), "{ok}");
        assert!(ok.contains("\"major\":21"), "{ok}");
        assert!(ok.contains("\"required\":17"), "{ok}");

        let none = check_json(&root, Some(25));
        assert!(none.contains("\"selected\":null"), "{none}");

        let empty = check_json("/definitely/not/here", None);
        assert!(empty.contains("\"runtimes\":[]"), "{empty}");
        assert!(empty.contains("\"required\":8"), "{empty}");
    }
}
