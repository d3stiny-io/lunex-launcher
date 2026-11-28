//! Core types shared by every Lunex engine provider.

use serde::{Deserialize, Serialize};

/// Truthful compatibility label for an engine.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum CompatibilityStatus {
    AndroidSupported,
    Arm64Supported,
    Experimental,
    DesktopOnly,
    Unsupported,
    NotVerified,
}

impl CompatibilityStatus {
    /// Human-readable label shown in the UI.
    pub fn label(self) -> &'static str {
        match self {
            Self::AndroidSupported => "Android Supported",
            Self::Arm64Supported => "ARM64 Supported",
            Self::Experimental => "Experimental",
            Self::DesktopOnly => "Desktop Only",
            Self::Unsupported => "Unsupported",
            Self::NotVerified => "Not Verified",
        }
    }

    /// Only verified-supported engines may enable the Play button.
    pub fn allows_play(self) -> bool {
        matches!(self, Self::AndroidSupported | Self::Arm64Supported)
    }
}

/// The three engine categories exposed by the edition selector.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum EngineCategory {
    OriginalJava,
    RustJavaCompatible,
    CommunityRust,
}

/// Facts about the device the launcher is running on.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DeviceInfo {
    pub abi: String,
    pub android_sdk: u32,
}

/// Result of a compatibility check, with a user-facing explanation.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CompatibilityReport {
    pub status: CompatibilityStatus,
    pub reason: String,
}

/// Implemented by every engine provider adapter.
pub trait EngineProvider: Send + Sync {
    fn id(&self) -> &str;
    fn display_name(&self) -> &str;
    fn category(&self) -> EngineCategory;
    fn compatibility(&self, device: &DeviceInfo) -> CompatibilityReport;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_supported_statuses_allow_play() {
        assert!(CompatibilityStatus::AndroidSupported.allows_play());
        assert!(CompatibilityStatus::Arm64Supported.allows_play());
        assert!(!CompatibilityStatus::Experimental.allows_play());
        assert!(!CompatibilityStatus::DesktopOnly.allows_play());
        assert!(!CompatibilityStatus::Unsupported.allows_play());
        assert!(!CompatibilityStatus::NotVerified.allows_play());
    }

    #[test]
    fn status_serializes_as_snake_case() {
        let json = serde_json::to_string(&CompatibilityStatus::Arm64Supported).unwrap();
        assert_eq!(json, "\"arm64_supported\"");
    }

    #[test]
    fn labels_are_stable() {
        assert_eq!(CompatibilityStatus::NotVerified.label(), "Not Verified");
    }
}
