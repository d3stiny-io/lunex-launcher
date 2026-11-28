//! JNI bridge between the Kotlin app and the Rust launcher core.
#![allow(non_snake_case)]

use engine_provider_api::CompatibilityStatus;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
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

#[cfg(test)]
mod tests {
    use super::*;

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
}
