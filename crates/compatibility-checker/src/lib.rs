//! Combines a provider manifest with device facts into a truthful report.

use engine_provider_api::{CompatibilityReport, CompatibilityStatus, DeviceInfo};
use manifest_parser::ProviderManifest;

/// Check a manifest against the device. Hard device mismatches always win
/// over whatever status the manifest claims.
pub fn check_manifest(manifest: &ProviderManifest, device: &DeviceInfo) -> CompatibilityReport {
    if !manifest.architecture.iter().any(|a| a == &device.abi) {
        return CompatibilityReport {
            status: CompatibilityStatus::Unsupported,
            reason: format!(
                "{} has no build for this device's architecture ({}).",
                manifest.display_name, device.abi
            ),
        };
    }
    if device.android_sdk < manifest.android_minimum_version {
        return CompatibilityReport {
            status: CompatibilityStatus::Unsupported,
            reason: format!(
                "{} needs Android API {} or newer (device has {}).",
                manifest.display_name, manifest.android_minimum_version, device.android_sdk
            ),
        };
    }
    CompatibilityReport {
        status: manifest.compatibility_status,
        reason: format!(
            "Reported as {} by the provider manifest.",
            manifest.compatibility_status.label()
        ),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use manifest_parser::parse_and_validate;

    fn manifest() -> ProviderManifest {
        let json = format!(
            r#"{{"provider_id":"x","display_name":"X","description":"d",
"upstream_repository":"https://e.com/r","version":"1","license":"MIT",
"architecture":["arm64-v8a"],"android_minimum_version":26,
"download_url":"https://e.com/x.zip","checksum":"{}",
"release_channel":"stable","compatibility_status":"experimental"}}"#,
            "b".repeat(64)
        );
        parse_and_validate(&json).unwrap()
    }

    fn device(abi: &str, sdk: u32) -> DeviceInfo {
        DeviceInfo {
            abi: abi.to_string(),
            android_sdk: sdk,
        }
    }

    #[test]
    fn wrong_abi_is_unsupported() {
        let r = check_manifest(&manifest(), &device("x86_64", 34));
        assert_eq!(r.status, CompatibilityStatus::Unsupported);
    }

    #[test]
    fn old_android_is_unsupported() {
        let r = check_manifest(&manifest(), &device("arm64-v8a", 24));
        assert_eq!(r.status, CompatibilityStatus::Unsupported);
    }

    #[test]
    fn matching_device_keeps_manifest_status() {
        let r = check_manifest(&manifest(), &device("arm64-v8a", 34));
        assert_eq!(r.status, CompatibilityStatus::Experimental);
    }
}
