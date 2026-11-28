//! JNI bridge between the Kotlin app and the Rust launcher core.
#![allow(non_snake_case)]

use engine_provider_api::CompatibilityStatus;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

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
}
