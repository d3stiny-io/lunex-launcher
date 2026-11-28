//! Parsing and filtering of Mojang's version manifest.
//!
//! The manifest is untrusted input: every entry URL must be https on a
//! `mojang.com` host before the manifest is accepted.

use serde::{Deserialize, Serialize};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum VersionError {
    #[error("version manifest is not valid JSON: {0}")]
    Json(#[from] serde_json::Error),
    #[error("version `{id}` has an untrusted URL")]
    UntrustedUrl { id: String },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum VersionKind {
    Release,
    Snapshot,
    OldBeta,
    OldAlpha,
    #[serde(other)]
    Unknown,
}

impl VersionKind {
    /// Parse a UI filter name. `Unknown` is deliberately not selectable.
    pub fn from_name(name: &str) -> Option<Self> {
        match name {
            "release" => Some(Self::Release),
            "snapshot" => Some(Self::Snapshot),
            "old_beta" => Some(Self::OldBeta),
            "old_alpha" => Some(Self::OldAlpha),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
pub struct Latest {
    pub release: String,
    pub snapshot: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
pub struct VersionEntry {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: VersionKind,
    pub url: String,
    #[serde(rename = "releaseTime")]
    pub release_time: String,
    pub sha1: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
pub struct VersionManifest {
    pub latest: Latest,
    pub versions: Vec<VersionEntry>,
}

impl VersionManifest {
    /// Entries of one kind, or all known kinds when `kind` is `None`.
    pub fn filter(&self, kind: Option<VersionKind>) -> Vec<&VersionEntry> {
        self.versions
            .iter()
            .filter(|v| match kind {
                Some(k) => v.kind == k,
                None => v.kind != VersionKind::Unknown,
            })
            .collect()
    }
}

fn is_trusted_url(url: &str) -> bool {
    let Some(rest) = url.strip_prefix("https://") else {
        return false;
    };
    let host = rest.split('/').next().unwrap_or("");
    if host.contains('@') || host.contains(':') {
        return false;
    }
    host == "mojang.com" || host.ends_with(".mojang.com")
}

/// Parse the manifest JSON and verify every entry URL.
pub fn parse_manifest(json: &str) -> Result<VersionManifest, VersionError> {
    let manifest: VersionManifest = serde_json::from_str(json)?;
    if let Some(bad) = manifest.versions.iter().find(|v| !is_trusted_url(&v.url)) {
        return Err(VersionError::UntrustedUrl { id: bad.id.clone() });
    }
    Ok(manifest)
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = r#"{
  "latest": {"release": "1.21", "snapshot": "24w21a"},
  "versions": [
    {"id": "24w21a", "type": "snapshot",
     "url": "https://piston-meta.mojang.com/v1/packages/a/24w21a.json",
     "time": "2024-05-22T00:00:00+00:00",
     "releaseTime": "2024-05-22T00:00:00+00:00"},
    {"id": "1.21", "type": "release",
     "url": "https://piston-meta.mojang.com/v1/packages/b/1.21.json",
     "time": "2024-06-13T00:00:00+00:00",
     "releaseTime": "2024-06-13T00:00:00+00:00"},
    {"id": "b1.7.3", "type": "old_beta",
     "url": "https://launcher.mojang.com/v1/objects/c/b1.7.3.json",
     "time": "2011-07-08T00:00:00+00:00",
     "releaseTime": "2011-07-08T00:00:00+00:00"}
  ]
}"#;

    #[test]
    fn parses_and_filters() {
        let m = parse_manifest(SAMPLE).unwrap();
        assert_eq!(m.latest.release, "1.21");
        assert_eq!(m.filter(None).len(), 3);
        let releases = m.filter(Some(VersionKind::Release));
        assert_eq!(releases.len(), 1);
        assert_eq!(releases[0].id, "1.21");
    }

    #[test]
    fn rejects_untrusted_host() {
        let bad = SAMPLE.replace("piston-meta.mojang.com", "evil.example.com");
        assert!(matches!(
            parse_manifest(&bad),
            Err(VersionError::UntrustedUrl { .. })
        ));
    }

    #[test]
    fn rejects_http_and_lookalike_hosts() {
        assert!(!is_trusted_url("http://piston-meta.mojang.com/x"));
        assert!(!is_trusted_url("https://mojang.com.evil.io/x"));
        assert!(!is_trusted_url("https://evil.io@x.mojang.com/x"));
        assert!(is_trusted_url("https://piston-meta.mojang.com/x"));
    }

    #[test]
    fn unknown_kind_is_tolerated_but_hidden() {
        let json = SAMPLE.replace("old_beta", "something_new");
        let m = parse_manifest(&json).unwrap();
        assert_eq!(m.filter(None).len(), 2);
    }

    #[test]
    fn from_name_rejects_unknown_names() {
        assert_eq!(
            VersionKind::from_name("snapshot"),
            Some(VersionKind::Snapshot)
        );
        assert_eq!(VersionKind::from_name("nope"), None);
    }
}
