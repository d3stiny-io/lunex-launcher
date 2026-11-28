//! Provider manifest format and validation.
//!
//! Manifests are untrusted input. Nothing is downloaded or executed from a
//! manifest until it passes validation and the user confirms.

use engine_provider_api::CompatibilityStatus;
use serde::{Deserialize, Serialize};
use thiserror::Error;

const KNOWN_ABIS: [&str; 4] = ["arm64-v8a", "armeabi-v7a", "x86_64", "x86"];
const KNOWN_CHANNELS: [&str; 3] = ["stable", "beta", "nightly"];
const MIN_ANDROID_SDK: u32 = 21;

#[derive(Debug, Error)]
pub enum ManifestError {
    #[error("manifest is not valid JSON: {0}")]
    Json(#[from] serde_json::Error),
    #[error("invalid manifest field `{field}`: {reason}")]
    Invalid { field: &'static str, reason: String },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProviderManifest {
    pub provider_id: String,
    pub display_name: String,
    pub description: String,
    pub upstream_repository: String,
    pub version: String,
    pub license: String,
    pub architecture: Vec<String>,
    pub android_minimum_version: u32,
    pub download_url: String,
    /// Lowercase or uppercase hex SHA-256 digest of the download.
    pub checksum: String,
    pub release_channel: String,
    pub compatibility_status: CompatibilityStatus,
}

fn require(ok: bool, field: &'static str, reason: &str) -> Result<(), ManifestError> {
    if ok {
        Ok(())
    } else {
        Err(ManifestError::Invalid {
            field,
            reason: reason.to_string(),
        })
    }
}

fn is_valid_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 64
        && id
            .chars()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || "-_.".contains(c))
}

fn is_sha256_hex(s: &str) -> bool {
    s.len() == 64 && s.chars().all(|c| c.is_ascii_hexdigit())
}

impl ProviderManifest {
    /// Validate every field. Returns the first problem found.
    pub fn validate(&self) -> Result<(), ManifestError> {
        require(
            is_valid_id(&self.provider_id),
            "provider_id",
            "must be 1-64 chars of a-z, 0-9, '-', '_' or '.'",
        )?;
        require(
            !self.display_name.trim().is_empty(),
            "display_name",
            "must not be empty",
        )?;
        require(
            self.upstream_repository.starts_with("https://"),
            "upstream_repository",
            "must be an https URL",
        )?;
        require(
            !self.version.trim().is_empty(),
            "version",
            "must not be empty",
        )?;
        require(
            !self.license.trim().is_empty(),
            "license",
            "license information is required",
        )?;
        require(
            !self.architecture.is_empty()
                && self
                    .architecture
                    .iter()
                    .all(|a| KNOWN_ABIS.contains(&a.as_str())),
            "architecture",
            "must list at least one known Android ABI",
        )?;
        require(
            self.android_minimum_version >= MIN_ANDROID_SDK,
            "android_minimum_version",
            "must be at least API 21",
        )?;
        require(
            self.download_url.starts_with("https://"),
            "download_url",
            "must be an https URL",
        )?;
        require(
            is_sha256_hex(&self.checksum),
            "checksum",
            "must be a 64-character hex SHA-256 digest",
        )?;
        require(
            KNOWN_CHANNELS.contains(&self.release_channel.as_str()),
            "release_channel",
            "must be stable, beta or nightly",
        )?;
        Ok(())
    }
}

/// Parse JSON and validate it in one step.
pub fn parse_and_validate(json: &str) -> Result<ProviderManifest, ManifestError> {
    let manifest: ProviderManifest = serde_json::from_str(json)?;
    manifest.validate()?;
    Ok(manifest)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_json() -> String {
        let checksum = "a".repeat(64);
        format!(
            r#"{{
  "provider_id": "example-engine",
  "display_name": "Example Engine",
  "description": "Test provider",
  "upstream_repository": "https://example.com/repo",
  "version": "0.1.0",
  "license": "MIT",
  "architecture": ["arm64-v8a"],
  "android_minimum_version": 26,
  "download_url": "https://example.com/engine.zip",
  "checksum": "{checksum}",
  "release_channel": "beta",
  "compatibility_status": "experimental"
}}"#
        )
    }

    #[test]
    fn accepts_valid_manifest() {
        let m = parse_and_validate(&sample_json()).unwrap();
        assert_eq!(m.provider_id, "example-engine");
        assert_eq!(m.compatibility_status, CompatibilityStatus::Experimental);
    }

    #[test]
    fn rejects_http_download() {
        let json = sample_json().replace("https://example.com/engine.zip", "http://x.io/e.zip");
        assert!(parse_and_validate(&json).is_err());
    }

    #[test]
    fn rejects_bad_checksum() {
        let json = sample_json().replace(&"a".repeat(64), "deadbeef");
        assert!(parse_and_validate(&json).is_err());
    }

    #[test]
    fn rejects_missing_license() {
        let json = sample_json().replace("\"MIT\"", "\"\"");
        assert!(parse_and_validate(&json).is_err());
    }

    #[test]
    fn rejects_unknown_architecture() {
        let json = sample_json().replace("arm64-v8a", "mips");
        assert!(parse_and_validate(&json).is_err());
    }

    #[test]
    fn rejects_malformed_json() {
        assert!(parse_and_validate("{ not json").is_err());
    }
}
