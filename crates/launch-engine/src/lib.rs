//! Launch readiness: decides whether a selected engine can genuinely be
//! launched. It never reports "ready" unless every requirement is met.

use engine_provider_api::CompatibilityStatus;
use serde::Deserialize;

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
pub struct Requirements {
    pub engine_status: CompatibilityStatus,
    pub client_jar_verified: bool,
    pub libraries_ready: bool,
    pub assets_ready: bool,
    pub java_runtime_present: bool,
    pub graphics_backend_present: bool,
    pub account_signed_in: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Blocker {
    pub id: &'static str,
    pub message: &'static str,
}

fn require(ok: bool, id: &'static str, message: &'static str, out: &mut Vec<Blocker>) {
    if !ok {
        out.push(Blocker { id, message });
    }
}

/// Every reason the game cannot be launched. Empty means launchable.
pub fn check(req: &Requirements) -> Vec<Blocker> {
    let mut out = Vec::new();
    match req.engine_status {
        CompatibilityStatus::AndroidSupported | CompatibilityStatus::Arm64Supported => {}
        CompatibilityStatus::DesktopOnly => {
            return vec![Blocker {
                id: "engine",
                message: "This engine only runs on desktop. There is no Android build.",
            }];
        }
        CompatibilityStatus::Unsupported => {
            return vec![Blocker {
                id: "engine",
                message: "This engine is not supported on this device.",
            }];
        }
        CompatibilityStatus::Experimental => out.push(Blocker {
            id: "engine",
            message: "This engine is experimental and not verified as playable on Android.",
        }),
        CompatibilityStatus::NotVerified => out.push(Blocker {
            id: "engine",
            message: "Launching this engine on Android has not been verified yet.",
        }),
    }
    require(
        req.client_jar_verified,
        "client",
        "Download a Minecraft version first (the verified client JAR is missing).",
        &mut out,
    );
    require(
        req.libraries_ready,
        "libraries",
        "Game libraries have not been downloaded.",
        &mut out,
    );
    require(
        req.assets_ready,
        "assets",
        "Game assets have not been downloaded.",
        &mut out,
    );
    require(
        req.java_runtime_present,
        "runtime",
        "No Android Java runtime is installed.",
        &mut out,
    );
    require(
        req.graphics_backend_present,
        "graphics",
        "No graphics backend (OpenGL translation layer) is installed.",
        &mut out,
    );
    require(
        req.account_signed_in,
        "account",
        "No account selected. Add a local account (Microsoft sign-in is coming soon).",
        &mut out,
    );
    out
}

/// JSON in, JSON out: `{"ready": bool, "blockers": [{"id", "message"}]}` or
/// `{"error": "..."}` when the input is malformed.
pub fn check_json(json: &str) -> String {
    match serde_json::from_str::<Requirements>(json) {
        Ok(req) => {
            let blockers = check(&req);
            let items: Vec<serde_json::Value> = blockers
                .iter()
                .map(|b| serde_json::json!({ "id": b.id, "message": b.message }))
                .collect();
            serde_json::json!({ "ready": blockers.is_empty(), "blockers": items }).to_string()
        }
        Err(e) => serde_json::json!({ "error": e.to_string() }).to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn all_ok() -> Requirements {
        Requirements {
            engine_status: CompatibilityStatus::Arm64Supported,
            client_jar_verified: true,
            libraries_ready: true,
            assets_ready: true,
            java_runtime_present: true,
            graphics_backend_present: true,
            account_signed_in: true,
        }
    }

    #[test]
    fn ready_only_when_everything_is_present() {
        assert!(check(&all_ok()).is_empty());
    }

    #[test]
    fn not_verified_engine_still_blocks() {
        let mut r = all_ok();
        r.engine_status = CompatibilityStatus::NotVerified;
        let b = check(&r);
        assert_eq!(b.len(), 1);
        assert_eq!(b[0].id, "engine");
    }

    #[test]
    fn desktop_only_reports_only_the_engine() {
        let mut r = all_ok();
        r.engine_status = CompatibilityStatus::DesktopOnly;
        r.client_jar_verified = false;
        let b = check(&r);
        assert_eq!(b.len(), 1);
        assert!(b[0].message.contains("desktop"));
    }

    #[test]
    fn lists_every_missing_piece() {
        let r = Requirements {
            engine_status: CompatibilityStatus::Arm64Supported,
            client_jar_verified: false,
            libraries_ready: false,
            assets_ready: false,
            java_runtime_present: false,
            graphics_backend_present: false,
            account_signed_in: false,
        };
        let ids: Vec<&str> = check(&r).iter().map(|b| b.id).collect();
        assert_eq!(
            ids,
            [
                "client",
                "libraries",
                "assets",
                "runtime",
                "graphics",
                "account"
            ]
        );
    }

    #[test]
    fn json_round_trip() {
        let json = r#"{"engine_status":"not_verified","client_jar_verified":true,
"libraries_ready":false,"assets_ready":false,"java_runtime_present":false,
"graphics_backend_present":false,"account_signed_in":false}"#;
        let out = check_json(json);
        assert!(out.contains("\"ready\":false"));
        assert!(out.contains("\"blockers\""));
    }

    #[test]
    fn malformed_json_is_an_error() {
        assert!(check_json("{}").contains("error"));
    }
}
