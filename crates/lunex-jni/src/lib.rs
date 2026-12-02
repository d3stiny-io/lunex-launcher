//! JNI bridge between the Kotlin app and the Rust launcher core.
#![allow(non_snake_case)]

use engine_provider_api::CompatibilityStatus;
use jni::objects::{JClass, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use version_manager::VersionKind;

const NATIVE_VERSION: &str = concat!("lunex-native ", env!("CARGO_PKG_VERSION"));

/// Map a snake_case status name to its UI label. Unknown names are reported
/// as "Not Verified" instead of being guessed.
pub fn status_label(name: &str) -> &'static str {
    let json = format!("\"{name}\"");
    match serde_json::from_str::<CompatibilityStatus>(&json) {
        Ok(status) => status.label(),
        Err(_) => CompatibilityStatus::NotVerified.label(),
    }
}

fn build_versions(manifest_json: &str, kind: &str) -> Result<serde_json::Value, String> {
    let manifest = version_manager::parse_manifest(manifest_json).map_err(|e| e.to_string())?;
    let wanted = if kind == "all" {
        None
    } else {
        Some(VersionKind::from_name(kind).ok_or_else(|| format!("unknown version type `{kind}`"))?)
    };
    let versions: Vec<serde_json::Value> = manifest
        .filter(wanted)
        .into_iter()
        .map(|v| {
            serde_json::json!({
                "id": v.id,
                "type": v.kind,
                "release_time": v.release_time,
                "url": v.url,
                "sha1": v.sha1,
            })
        })
        .collect();
    Ok(serde_json::json!({
        "latest_release": manifest.latest.release,
        "latest_snapshot": manifest.latest.snapshot,
        "versions": versions,
    }))
}

/// Parse a Mojang manifest and return a compact JSON document for the UI,
/// or `{"error": "..."}` when the manifest is rejected.
pub fn versions_json(manifest_json: &str, kind: &str) -> String {
    match build_versions(manifest_json, kind) {
        Ok(value) => value.to_string(),
        Err(message) => serde_json::json!({ "error": message }).to_string(),
    }
}

const INVALID_ARGS: &str = r#"{"error":"invalid arguments"}"#;

fn read_two(env: &mut JNIEnv, a: &JString, b: &JString) -> Option<(String, String)> {
    let first: String = env.get_string(a).ok()?.into();
    let second: String = env.get_string(b).ok()?.into();
    Some((first, second))
}

/// Verify a file's SHA-1; returns {"ok":true} or {"error":"..."}.
pub fn verify_json(path: &str, expected: &str) -> String {
    match integrity_verifier::verify_sha1_file(std::path::Path::new(path), expected) {
        Ok(()) => serde_json::json!({ "ok": true }).to_string(),
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

/// Extract the client JAR download from version details JSON.
pub fn client_download_json(details_json: &str, id: &str) -> String {
    match version_manager::parse_client_download(details_json, id) {
        Ok(c) => serde_json::json!({ "url": c.url, "sha1": c.sha1, "size": c.size }).to_string(),
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

fn to_jstring(env: &JNIEnv, text: &str) -> jstring {
    match env.new_string(text) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeVersion(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&env, NATIVE_VERSION)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeStatusLabel(
    mut env: JNIEnv,
    _class: JClass,
    status: JString,
) -> jstring {
    let label = match env.get_string(&status) {
        Ok(name) => status_label(&String::from(name)),
        Err(_) => status_label(""),
    };
    to_jstring(&env, label)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeParseVersions(
    mut env: JNIEnv,
    _class: JClass,
    manifest: JString,
    kind: JString,
) -> jstring {
    let manifest_json = env.get_string(&manifest).map(String::from);
    let kind_name = env.get_string(&kind).map(String::from);
    let out = match (manifest_json, kind_name) {
        (Ok(m), Ok(k)) => versions_json(&m, &k),
        _ => r#"{"error":"invalid arguments"}"#.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeVerifySha1(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    expected: JString,
) -> jstring {
    let out = match read_two(&mut env, &path, &expected) {
        Some((p, e)) => verify_json(&p, &e),
        None => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeParseClientDownload(
    mut env: JNIEnv,
    _class: JClass,
    details: JString,
    id: JString,
) -> jstring {
    let out = match read_two(&mut env, &details, &id) {
        Some((d, i)) => client_download_json(&d, &i),
        None => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeCheckLaunch(
    mut env: JNIEnv,
    _class: JClass,
    requirements: JString,
) -> jstring {
    let out = match env.get_string(&requirements) {
        Ok(json) => launch_engine::check_json(&String::from(json)),
        Err(_) => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeDownloadStart(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
    dest: JString,
    sha1: JString,
    max_bytes: jlong,
    expected_total: jlong,
) -> jlong {
    let Some((u, d)) = read_two(&mut env, &url, &dest) else {
        return 0;
    };
    let Ok(hash) = env.get_string(&sha1).map(String::from) else {
        return 0;
    };
    let expected = if hash.is_empty() { None } else { Some(hash) };
    let id = download_engine::jobs::start(
        u,
        std::path::PathBuf::from(d),
        expected,
        max_bytes.max(0) as u64,
        expected_total.max(0) as u64,
    );
    id as jlong
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeDownloadStatus(
    env: JNIEnv,
    _class: JClass,
    id: jlong,
) -> jstring {
    to_jstring(&env, &download_engine::jobs::status_json(id as u64))
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeDownloadCancel(
    _env: JNIEnv,
    _class: JClass,
    id: jlong,
) {
    download_engine::jobs::cancel(id as u64);
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeDownloadForget(
    _env: JNIEnv,
    _class: JClass,
    id: jlong,
) {
    download_engine::jobs::forget(id as u64);
}

pub fn resolve_version_json(version_json: &str) -> String {
    let platform = game_resolver::Platform::android_arm64();
    match game_resolver::resolve_version(version_json, &platform) {
        Ok(resolved) => serde_json::to_string(&resolved)
            .unwrap_or_else(|e| serde_json::json!({ "error": e.to_string() }).to_string()),
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

pub fn asset_index_json(index_json: &str) -> String {
    match game_resolver::parse_asset_index(index_json) {
        Ok(assets) => serde_json::to_string(&assets)
            .unwrap_or_else(|e| serde_json::json!({ "error": e.to_string() }).to_string()),
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeResolveVersion(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
) -> jstring {
    let out = match env.get_string(&version) {
        Ok(json) => resolve_version_json(&String::from(json)),
        Err(_) => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeParseAssetIndex(
    mut env: JNIEnv,
    _class: JClass,
    index: JString,
) -> jstring {
    let out = match env.get_string(&index) {
        Ok(json) => asset_index_json(&String::from(json)),
        Err(_) => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeLocalAccount(
    mut env: JNIEnv,
    _class: JClass,
    name: JString,
) -> jstring {
    let out = match env.get_string(&name) {
        Ok(text) => local_account::create_json(&String::from(text)),
        Err(_) => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeBuildLaunch(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
    context: JString,
) -> jstring {
    let version_json = match env.get_string(&version) {
        Ok(text) => String::from(text),
        Err(_) => return to_jstring(&env, INVALID_ARGS),
    };
    let context_json = match env.get_string(&context) {
        Ok(text) => String::from(text),
        Err(_) => return to_jstring(&env, INVALID_ARGS),
    };
    let out = launch_command::build_json(&version_json, &context_json);
    to_jstring(&env, &out)
}

/// A Java major of zero or less means the version does not name one.
fn required_major(value: jint) -> Option<u32> {
    u32::try_from(value).ok().filter(|v| *v > 0)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeCheckRuntime(
    mut env: JNIEnv,
    _class: JClass,
    root: JString,
    required: jint,
) -> jstring {
    let out = match env.get_string(&root) {
        Ok(path) => runtime_check::check_json(&String::from(path), required_major(required)),
        Err(_) => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

/// Blocks while unpacking, so Kotlin must call this off the main thread.
#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeImportRuntime(
    mut env: JNIEnv,
    _class: JClass,
    archive: JString,
    root: JString,
) -> jstring {
    let out = match read_two(&mut env, &archive, &root) {
        Some((a, r)) => runtime_importer::import_json(&a, &r),
        None => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeApplyInstanceOp(
    mut env: JNIEnv,
    _class: JClass,
    store: JString,
    op: JString,
) -> jstring {
    let out = match read_two(&mut env, &store, &op) {
        Some((s, o)) => instances::apply_json(&s, &o),
        None => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

/// Starts a JVM and reads its version. A JVM crash kills the calling process,
/// so Kotlin must only call this from the separate `:jvm` process.
pub fn java_version_json(libjvm: &str, java_home: &str, log_dir: &str) -> String {
    use std::path::Path;
    match jvm_host::java_version(Path::new(libjvm), Path::new(java_home), Path::new(log_dir)) {
        Ok(version) => serde_json::json!({ "version": version }).to_string(),
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeJavaVersion(
    mut env: JNIEnv,
    _class: JClass,
    libjvm: JString,
    java_home: JString,
    log_dir: JString,
) -> jstring {
    let read = |env: &mut JNIEnv, s: &JString| -> Option<String> {
        env.get_string(s).ok().map(Into::into)
    };
    let out = match (
        read(&mut env, &libjvm),
        read(&mut env, &java_home),
        read(&mut env, &log_dir),
    ) {
        (Some(a), Some(b), Some(c)) => java_version_json(&a, &b, &c),
        _ => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

/// Runs the game described by a launch command (as `launch-command` writes
/// it) and returns when the game exits. Output goes to `log_file`.
/// Blocks, so Kotlin must only call this from the separate `:game` process.
pub fn run_game_json(libjvm: &str, java_home: &str, log_file: &str, command_json: &str) -> String {
    use std::path::Path;
    let command: serde_json::Value = match serde_json::from_str(command_json) {
        Ok(value) => value,
        Err(e) => {
            return serde_json::json!({ "error": format!("bad launch command: {e}") }).to_string()
        }
    };
    let Some(main_class) = command.get("main_class").and_then(|v| v.as_str()) else {
        return serde_json::json!({ "error": "launch command has no main class" }).to_string();
    };
    let strings = |key: &str| -> Vec<String> {
        command
            .get(key)
            .and_then(|v| v.as_array())
            .map(|items| {
                items
                    .iter()
                    .filter_map(|x| x.as_str().map(String::from))
                    .collect()
            })
            .unwrap_or_default()
    };
    // Minecraft writes logs/ and other files relative to the working directory. Android starts
    // the process in "/", which is read-only, so move into the game folder first.
    if let Some(dir) = command.get("working_dir").and_then(|v| v.as_str()) {
        if let Err(e) = std::env::set_current_dir(dir) {
            return serde_json::json!({ "error": format!("could not open the game folder: {e}") })
                .to_string();
        }
    }
    let spec = jvm_host::MainSpec {
        jvm_options: strings("jvm_args"),
        main_class: main_class.to_string(),
        program_args: strings("game_args"),
    };
    match jvm_host::run_main(
        Path::new(libjvm),
        Path::new(java_home),
        Path::new(log_file),
        &spec,
    ) {
        Ok(()) => serde_json::json!({ "ok": true }).to_string(),
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

#[no_mangle]
pub extern "system" fn Java_pro_d3stiny_lunex_NativeBridge_nativeRunGame(
    mut env: JNIEnv,
    _class: JClass,
    libjvm: JString,
    java_home: JString,
    log_file: JString,
    command: JString,
) -> jstring {
    let read = |env: &mut JNIEnv, s: &JString| -> Option<String> {
        env.get_string(s).ok().map(Into::into)
    };
    let out = match (
        read(&mut env, &libjvm),
        read(&mut env, &java_home),
        read(&mut env, &log_file),
        read(&mut env, &command),
    ) {
        (Some(a), Some(b), Some(c), Some(d)) => run_game_json(&a, &b, &c, &d),
        _ => INVALID_ARGS.to_string(),
    };
    to_jstring(&env, &out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn run_game_reports_bad_command_as_json() {
        let out = run_game_json("/no/libjvm.so", "/no", "/tmp/x.log", "not json");
        let v: serde_json::Value = serde_json::from_str(&out).unwrap();
        assert!(v["error"].as_str().unwrap().contains("bad launch command"));
    }

    #[test]
    fn run_game_reports_a_missing_game_folder() {
        let out = run_game_json(
            "/no/libjvm.so",
            "/no",
            "/tmp/x.log",
            r#"{"main_class":"A","working_dir":"/no/such/game/folder"}"#,
        );
        let v: serde_json::Value = serde_json::from_str(&out).unwrap();
        assert!(v["error"].as_str().unwrap().contains("game folder"));
    }

    #[test]
    fn run_game_needs_a_main_class() {
        let out = run_game_json("/no/libjvm.so", "/no", "/tmp/x.log", "{}");
        let v: serde_json::Value = serde_json::from_str(&out).unwrap();
        assert!(v["error"].as_str().unwrap().contains("no main class"));
    }

    #[test]
    fn a_missing_jvm_library_comes_back_as_json_error() {
        let out = java_version_json("/no/such/libjvm.so", "/no/such", "/tmp");
        let v: serde_json::Value = serde_json::from_str(&out).unwrap();
        assert!(v["error"].as_str().unwrap().contains("could not load"));
    }

    #[test]
    fn only_positive_java_majors_are_required() {
        assert_eq!(required_major(17), Some(17));
        assert_eq!(required_major(0), None);
        assert_eq!(required_major(-1), None);
    }

    #[test]
    fn known_status_maps_to_label() {
        assert_eq!(status_label("arm64_supported"), "ARM64 Supported");
    }

    #[test]
    fn unknown_status_is_not_verified() {
        assert_eq!(status_label("definitely_playable"), "Not Verified");
    }
    #[test]
    fn versions_json_reports_errors_as_json() {
        let out = versions_json("not json", "all");
        assert!(out.contains("\"error\""));
    }

    #[test]
    fn versions_json_rejects_unknown_filter() {
        let manifest = r#"{"latest":{"release":"1","snapshot":"1"},"versions":[]}"#;
        assert!(versions_json(manifest, "bogus").contains("unknown version type"));
        assert!(versions_json(manifest, "all").contains("\"versions\":[]"));
    }
    #[test]
    fn verify_json_reports_missing_file() {
        assert!(verify_json("/definitely/not/here", "00").contains("error"));
    }

    #[test]
    fn client_download_json_reports_missing_client() {
        assert!(client_download_json("{}", "x").contains("no client download"));
    }
    #[test]
    fn launch_check_is_wired_to_the_launch_engine() {
        assert!(launch_engine::check_json("{}").contains("error"));
    }
}

#[cfg(test)]
mod resolver_tests {
    use super::*;

    const HASH: &str = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    #[test]
    fn resolve_reports_bad_json_as_json() {
        assert!(resolve_version_json("not json").contains("error"));
    }

    #[test]
    fn resolve_lists_libraries_and_the_asset_index() {
        let json = serde_json::json!({
            "assetIndex": {
                "id": "12",
                "sha1": HASH,
                "size": 1,
                "url": "https://piston-meta.mojang.com/a.json"
            },
            "libraries": []
        })
        .to_string();
        let out = resolve_version_json(&json);
        assert!(out.contains("\"libraries\":[]"), "{out}");
        assert!(out.contains("\"asset_index\""), "{out}");
    }

    #[test]
    fn asset_index_reports_bad_json_as_json() {
        assert!(asset_index_json("not json").contains("error"));
    }

    #[test]
    fn asset_index_lists_hash_downloads() {
        let json = serde_json::json!({
            "objects": { "a.png": { "hash": HASH, "size": 3 } }
        })
        .to_string();
        let out = asset_index_json(&json);
        assert!(
            out.contains("https://resources.download.minecraft.net/bb/"),
            "{out}"
        );
    }
}

#[cfg(test)]
mod account_launch_tests {
    #[test]
    fn local_account_json_has_the_offline_uuid() {
        let out = local_account::create_json("Steve");
        assert!(out.contains("5627dd98e6be3c21b8a8e92344183641"), "{out}");
    }

    #[test]
    fn launch_json_reports_bad_input_as_json() {
        assert!(launch_command::build_json("not json", "{}").contains("error"));
    }
}
