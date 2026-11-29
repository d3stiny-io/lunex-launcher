//! Instances: a named game setup (Minecraft version, Java, memory and extra
//! JVM arguments) with its own game folder. The app keeps the list as JSON.
//! Every change goes through `apply`, which checks it before anything changes.

use serde::{Deserialize, Serialize};
use thiserror::Error;

pub const DEFAULT_MEMORY_MB: u32 = 2048;
pub const MIN_MEMORY_MB: u32 = 512;
pub const MAX_MEMORY_MB: u32 = 16_384;
const MAX_NAME_CHARS: usize = 40;
const MAX_VERSION_CHARS: usize = 64;
const MAX_JVM_ARGS: usize = 32;
const MAX_ARG_CHARS: usize = 256;
const MAX_ID_CHARS: usize = 48;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Instance {
    pub id: String,
    pub name: String,
    pub version_id: String,
    pub java_major: Option<u32>,
    pub memory_mb: u32,
    pub jvm_args: Vec<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Store {
    pub instances: Vec<Instance>,
}

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
#[serde(tag = "op", rename_all = "snake_case")]
pub enum Op {
    Create {
        name: String,
        version_id: String,
        java_major: Option<u32>,
    },
    Rename {
        id: String,
        name: String,
    },
    SetVersion {
        id: String,
        version_id: String,
    },
    SetJava {
        id: String,
        java_major: Option<u32>,
    },
    SetMemory {
        id: String,
        memory_mb: u32,
    },
    SetJvmArgs {
        id: String,
        jvm_args: Vec<String>,
    },
    Delete {
        id: String,
    },
}

#[derive(Debug, Error, PartialEq, Eq)]
pub enum Error {
    #[error("the name must be 1 to 40 characters, not blank, with no control characters")]
    BadName,
    #[error("an instance named `{0}` already exists")]
    DuplicateName(String),
    #[error("no instance with id `{0}`")]
    Unknown(String),
    #[error(
        "the version id must use letters, digits, `.`, `-` or `_`, and must not start with `.`"
    )]
    BadVersion,
    #[error("Java must be 8, or a major version from 9 to 30")]
    BadJava,
    #[error("memory must be between 512 and 16384 MB")]
    BadMemory,
    #[error("an instance can have at most 32 JVM arguments")]
    TooManyArgs,
    #[error("the JVM argument `{0}` must start with `-` and contain no spaces")]
    BadArg(String),
}

pub fn clean_name(raw: &str) -> Result<String, Error> {
    let name = raw.trim();
    let valid = !name.is_empty()
        && name.chars().count() <= MAX_NAME_CHARS
        && !name.chars().any(char::is_control);
    if valid {
        Ok(name.to_string())
    } else {
        Err(Error::BadName)
    }
}

fn check_version(version: &str) -> Result<(), Error> {
    let valid = !version.is_empty()
        && version.chars().count() <= MAX_VERSION_CHARS
        && !version.starts_with('.')
        && version
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_'));
    if valid {
        Ok(())
    } else {
        Err(Error::BadVersion)
    }
}

fn check_java(major: Option<u32>) -> Result<(), Error> {
    match major {
        None => Ok(()),
        Some(8) => Ok(()),
        Some(m) if (9..=30).contains(&m) => Ok(()),
        Some(_) => Err(Error::BadJava),
    }
}

fn check_memory(memory_mb: u32) -> Result<(), Error> {
    if (MIN_MEMORY_MB..=MAX_MEMORY_MB).contains(&memory_mb) {
        Ok(())
    } else {
        Err(Error::BadMemory)
    }
}

fn check_args(args: &[String]) -> Result<(), Error> {
    if args.len() > MAX_JVM_ARGS {
        return Err(Error::TooManyArgs);
    }
    for arg in args {
        let valid = arg.starts_with('-')
            && arg.len() > 1
            && arg.chars().count() <= MAX_ARG_CHARS
            && !arg.chars().any(|c| c.is_whitespace() || c.is_control());
        if !valid {
            return Err(Error::BadArg(arg.clone()));
        }
    }
    Ok(())
}

/// A folder-safe id: lowercase letters, digits and single dashes.
fn slug(name: &str) -> String {
    let mut out = String::new();
    for c in name.chars() {
        if c.is_ascii_alphanumeric() {
            out.push(c.to_ascii_lowercase());
        } else if !out.is_empty() && !out.ends_with('-') {
            out.push('-');
        }
    }
    let cut: String = out
        .trim_end_matches('-')
        .chars()
        .take(MAX_ID_CHARS)
        .collect();
    let cut = cut.trim_end_matches('-');
    if cut.is_empty() {
        "instance".to_string()
    } else {
        cut.to_string()
    }
}

fn unique_id(store: &Store, base: &str) -> String {
    let taken = |id: &str| store.instances.iter().any(|i| i.id == id);
    if !taken(base) {
        return base.to_string();
    }
    (2..)
        .map(|n| format!("{base}-{n}"))
        .find(|candidate| !taken(candidate))
        .unwrap_or_else(|| base.to_string())
}

fn check_unique_name(store: &Store, name: &str, except: Option<&str>) -> Result<(), Error> {
    let lower = name.to_lowercase();
    let clash = store
        .instances
        .iter()
        .any(|i| i.name.to_lowercase() == lower && Some(i.id.as_str()) != except);
    if clash {
        Err(Error::DuplicateName(name.to_string()))
    } else {
        Ok(())
    }
}

fn find_mut<'a>(store: &'a mut Store, id: &str) -> Result<&'a mut Instance, Error> {
    store
        .instances
        .iter_mut()
        .find(|i| i.id == id)
        .ok_or_else(|| Error::Unknown(id.to_string()))
}

/// Applies one change, or returns why it was refused. The input store is
/// consumed, so a refused change never leaves a half-made list behind.
pub fn apply(mut store: Store, op: Op) -> Result<Store, Error> {
    match op {
        Op::Create {
            name,
            version_id,
            java_major,
        } => {
            let name = clean_name(&name)?;
            check_unique_name(&store, &name, None)?;
            check_version(&version_id)?;
            check_java(java_major)?;
            let id = unique_id(&store, &slug(&name));
            store.instances.push(Instance {
                id,
                name,
                version_id,
                java_major,
                memory_mb: DEFAULT_MEMORY_MB,
                jvm_args: Vec::new(),
            });
        }
        Op::Rename { id, name } => {
            let name = clean_name(&name)?;
            check_unique_name(&store, &name, Some(&id))?;
            find_mut(&mut store, &id)?.name = name;
        }
        Op::SetVersion { id, version_id } => {
            check_version(&version_id)?;
            find_mut(&mut store, &id)?.version_id = version_id;
        }
        Op::SetJava { id, java_major } => {
            check_java(java_major)?;
            find_mut(&mut store, &id)?.java_major = java_major;
        }
        Op::SetMemory { id, memory_mb } => {
            check_memory(memory_mb)?;
            find_mut(&mut store, &id)?.memory_mb = memory_mb;
        }
        Op::SetJvmArgs { id, jvm_args } => {
            check_args(&jvm_args)?;
            find_mut(&mut store, &id)?.jvm_args = jvm_args;
        }
        Op::Delete { id } => {
            let before = store.instances.len();
            store.instances.retain(|i| i.id != id);
            if store.instances.len() == before {
                return Err(Error::Unknown(id));
            }
        }
    }
    Ok(store)
}

fn run(store_json: &str, op_json: &str) -> Result<Store, String> {
    let store: Store = serde_json::from_str(store_json)
        .map_err(|e| format!("the saved instance list is unreadable: {e}"))?;
    let op: Op =
        serde_json::from_str(op_json).map_err(|e| format!("invalid instance request: {e}"))?;
    apply(store, op).map_err(|e| e.to_string())
}

/// JSON in, JSON out: `{"store": {...}}`, or `{"error": "..."}` when refused.
pub fn apply_json(store_json: &str, op_json: &str) -> String {
    match run(store_json, op_json) {
        Ok(store) => serde_json::json!({ "store": store }).to_string(),
        Err(message) => serde_json::json!({ "error": message }).to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn create(store: Store, name: &str) -> Result<Store, Error> {
        apply(
            store,
            Op::Create {
                name: name.to_string(),
                version_id: "1.21.1".to_string(),
                java_major: None,
            },
        )
    }

    fn ids(store: &Store) -> Vec<&str> {
        store.instances.iter().map(|i| i.id.as_str()).collect()
    }

    #[test]
    fn create_uses_folder_safe_unique_ids() {
        let s = create(Store::default(), "My World!").unwrap();
        assert_eq!(ids(&s), ["my-world"]);
        let s = create(s, "Survival").unwrap();
        let s = create(s, "A-B").unwrap();
        let s = create(s, "a b").unwrap();
        assert_eq!(ids(&s), ["my-world", "survival", "a-b", "a-b-2"]);
        let s = create(s, "漢字").unwrap();
        assert_eq!(s.instances.last().unwrap().id, "instance");
        for id in ids(&s) {
            assert!(id
                .chars()
                .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '-'));
        }
        let fresh = &s.instances[0];
        assert_eq!(fresh.memory_mb, DEFAULT_MEMORY_MB);
        assert!(fresh.jvm_args.is_empty());
    }

    #[test]
    fn names_are_unique_ignoring_case_and_edges() {
        let s = create(Store::default(), "Survival").unwrap();
        assert_eq!(
            create(s.clone(), "  survival ").unwrap_err(),
            Error::DuplicateName("survival".to_string())
        );
        // A rename to its own name (any case) is allowed.
        let s = apply(
            s,
            Op::Rename {
                id: "survival".into(),
                name: "SURVIVAL".into(),
            },
        )
        .unwrap();
        assert_eq!(s.instances[0].name, "SURVIVAL");
        assert_eq!(s.instances[0].id, "survival");
    }

    #[test]
    fn rename_and_delete_work_on_known_ids_only() {
        let s = create(Store::default(), "Old").unwrap();
        let s = apply(
            s,
            Op::Rename {
                id: "old".into(),
                name: "New".into(),
            },
        )
        .unwrap();
        assert_eq!(s.instances[0].name, "New");

        let missing = apply(
            s.clone(),
            Op::Rename {
                id: "ghost".into(),
                name: "X".into(),
            },
        );
        assert_eq!(missing.unwrap_err(), Error::Unknown("ghost".into()));

        let s = apply(s, Op::Delete { id: "old".into() }).unwrap();
        assert!(s.instances.is_empty());
        assert_eq!(
            apply(s, Op::Delete { id: "old".into() }).unwrap_err(),
            Error::Unknown("old".into())
        );
    }

    #[test]
    fn names_are_checked() {
        assert_eq!(clean_name("   "), Err(Error::BadName));
        assert_eq!(clean_name("bad\nname"), Err(Error::BadName));
        assert_eq!(clean_name(&"x".repeat(41)), Err(Error::BadName));
        assert_eq!(clean_name(&"x".repeat(40)).unwrap().len(), 40);
        assert_eq!(clean_name("  Fine  ").unwrap(), "Fine");
    }

    #[test]
    fn versions_are_checked() {
        for ok in ["1.21.1", "24w14a", "1.20.4-rc1", "b1.7.3", "1.20.1_test"] {
            assert!(check_version(ok).is_ok(), "{ok}");
        }
        for bad in ["", ".hidden", "../x", "a/b", "a b", "a\\b", "v\u{e9}"] {
            assert_eq!(check_version(bad), Err(Error::BadVersion), "{bad}");
        }
    }

    #[test]
    fn java_choices_are_checked() {
        for ok in [None, Some(8), Some(9), Some(17), Some(21), Some(30)] {
            assert!(check_java(ok).is_ok(), "{ok:?}");
        }
        for bad in [Some(0), Some(7), Some(31)] {
            assert_eq!(check_java(bad), Err(Error::BadJava), "{bad:?}");
        }
    }

    #[test]
    fn memory_is_checked() {
        let s = create(Store::default(), "Mem").unwrap();
        for ok in [MIN_MEMORY_MB, 4096, MAX_MEMORY_MB] {
            let t = apply(
                s.clone(),
                Op::SetMemory {
                    id: "mem".into(),
                    memory_mb: ok,
                },
            )
            .unwrap();
            assert_eq!(t.instances[0].memory_mb, ok);
        }
        for bad in [0, 511, MAX_MEMORY_MB + 1] {
            let r = apply(
                s.clone(),
                Op::SetMemory {
                    id: "mem".into(),
                    memory_mb: bad,
                },
            );
            assert_eq!(r.unwrap_err(), Error::BadMemory);
        }
    }

    #[test]
    fn jvm_arguments_are_checked() {
        let s = create(Store::default(), "Args").unwrap();
        let set = |args: Vec<&str>| {
            apply(
                s.clone(),
                Op::SetJvmArgs {
                    id: "args".into(),
                    jvm_args: args.into_iter().map(String::from).collect(),
                },
            )
        };
        let ok = set(vec!["-Xmx4G", "-Dfile.encoding=UTF-8", "-XX:+UseG1GC"]).unwrap();
        assert_eq!(ok.instances[0].jvm_args.len(), 3);
        assert!(set(vec![]).is_ok());
        assert_eq!(
            set(vec!["Xmx4G"]).unwrap_err(),
            Error::BadArg("Xmx4G".into())
        );
        assert_eq!(
            set(vec!["-Xmx 4G"]).unwrap_err(),
            Error::BadArg("-Xmx 4G".into())
        );
        assert_eq!(set(vec!["-"]).unwrap_err(), Error::BadArg("-".into()));
        let many: Vec<String> = (0..=MAX_JVM_ARGS).map(|i| format!("-D{i}")).collect();
        let r = apply(
            s.clone(),
            Op::SetJvmArgs {
                id: "args".into(),
                jvm_args: many,
            },
        );
        assert_eq!(r.unwrap_err(), Error::TooManyArgs);
    }

    #[test]
    fn refused_changes_do_not_partly_apply() {
        let s = create(Store::default(), "Keep").unwrap();
        let before = s.clone();
        let r = apply(
            s.clone(),
            Op::SetVersion {
                id: "keep".into(),
                version_id: "../bad".into(),
            },
        );
        assert!(r.is_err());
        assert_eq!(s, before);
    }

    #[test]
    fn json_round_trip_and_errors() {
        let out = apply_json(
            r#"{"instances":[]}"#,
            r#"{"op":"create","name":"Hello","version_id":"1.21.1","java_major":17}"#,
        );
        assert!(out.contains(r#""id":"hello""#), "{out}");
        assert!(out.contains(r#""java_major":17"#), "{out}");

        // The app stores the output and sends it back in on the next change.
        let saved: serde_json::Value = serde_json::from_str(&out).unwrap();
        let next = apply_json(
            &saved["store"].to_string(),
            r#"{"op":"delete","id":"hello"}"#,
        );
        assert_eq!(next, r#"{"store":{"instances":[]}}"#);

        assert!(apply_json("not json", r#"{"op":"delete","id":"x"}"#).contains("\"error\""));
        assert!(apply_json(r#"{"instances":[]}"#, "{}").contains("\"error\""));
        assert!(
            apply_json(r#"{"instances":[]}"#, r#"{"op":"delete","id":"x"}"#)
                .contains("no instance with id")
        );
    }
}
