use std::collections::{BTreeMap, HashMap, HashSet};

use serde::{Deserialize, Serialize};
use thiserror::Error;

const TRUSTED_HOSTS: [&str; 2] = [
    "libraries.minecraft.net",
    "resources.download.minecraft.net",
];
const ASSET_BASE_URL: &str = "https://resources.download.minecraft.net";

#[derive(Debug, Error)]
pub enum ResolveError {
    #[error("metadata is not valid JSON: {0}")]
    Json(#[from] serde_json::Error),
    #[error("`{name}` has an unsafe path")]
    UnsafePath { name: String },
    #[error("`{name}` has an untrusted download URL")]
    UntrustedUrl { name: String },
    #[error("`{name}` has an invalid SHA-1")]
    BadHash { name: String },
    #[error("`{name}` has no download for this platform")]
    MissingDownload { name: String },
    #[error("the asset index reference is missing or invalid")]
    BadAssetIndex,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Os {
    Linux,
    Windows,
    MacOs,
}

impl Os {
    fn rule_name(self) -> &'static str {
        match self {
            Os::Linux => "linux",
            Os::Windows => "windows",
            Os::MacOs => "osx",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Arch {
    X86,
    X86_64,
    Arm64,
}

impl Arch {
    fn rule_name(self) -> &'static str {
        match self {
            Arch::X86 => "x86",
            Arch::X86_64 => "x86_64",
            Arch::Arm64 => "arm64",
        }
    }

    fn native_bits(self) -> &'static str {
        match self {
            Arch::X86 => "32",
            Arch::X86_64 | Arch::Arm64 => "64",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Platform {
    pub os: Os,
    pub arch: Arch,
    pub features: Vec<String>,
}

impl Platform {
    pub fn new(os: Os, arch: Arch) -> Self {
        Self {
            os,
            arch,
            features: Vec::new(),
        }
    }

    pub fn android_arm64() -> Self {
        Self::new(Os::Linux, Arch::Arm64)
    }

    pub fn with_feature(mut self, name: &str) -> Self {
        self.features.push(name.to_string());
        self
    }

    fn has_feature(&self, name: &str) -> bool {
        self.features.iter().any(|f| f == name)
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct ResolvedLibrary {
    pub name: String,
    pub path: String,
    pub url: String,
    pub sha1: String,
    pub size: u64,
    pub native: bool,
    pub extract_exclude: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct AssetIndexRef {
    pub id: String,
    pub url: String,
    pub sha1: String,
    pub size: u64,
    pub total_size: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct ResolvedVersion {
    pub libraries: Vec<ResolvedLibrary>,
    pub asset_index: AssetIndexRef,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct AssetObject {
    pub name: String,
    pub hash: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct AssetDownload {
    pub hash: String,
    pub url: String,
    pub size: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct ResolvedAssets {
    pub objects: Vec<AssetObject>,
    pub downloads: Vec<AssetDownload>,
    pub total_size: u64,
    pub is_virtual: bool,
    pub map_to_resources: bool,
}

#[derive(Debug, Deserialize)]
struct RawOsRule {
    name: Option<String>,
    arch: Option<String>,
    version: Option<String>,
}

#[derive(Debug, Deserialize)]
struct RawRule {
    action: String,
    os: Option<RawOsRule>,
    features: Option<HashMap<String, bool>>,
}

#[derive(Debug, Deserialize)]
struct RawFile {
    path: Option<String>,
    url: String,
    sha1: String,
    size: u64,
}

#[derive(Debug, Default, Deserialize)]
struct RawDownloads {
    artifact: Option<RawFile>,
    classifiers: Option<HashMap<String, RawFile>>,
}

#[derive(Debug, Deserialize)]
struct RawExtract {
    exclude: Option<Vec<String>>,
}

#[derive(Debug, Deserialize)]
struct RawLibrary {
    name: String,
    downloads: Option<RawDownloads>,
    rules: Option<Vec<RawRule>>,
    natives: Option<HashMap<String, String>>,
    extract: Option<RawExtract>,
}

#[derive(Debug, Deserialize)]
struct RawAssetIndexRef {
    id: String,
    sha1: String,
    size: u64,
    url: String,
    #[serde(rename = "totalSize")]
    total_size: Option<u64>,
}

#[derive(Debug, Deserialize)]
struct RawVersion {
    libraries: Option<Vec<RawLibrary>>,
    #[serde(rename = "assetIndex")]
    asset_index: Option<RawAssetIndexRef>,
}

#[derive(Debug, Deserialize)]
struct RawAssetObject {
    hash: String,
    size: u64,
}

#[derive(Debug, Deserialize)]
struct RawAssetIndex {
    objects: HashMap<String, RawAssetObject>,
    #[serde(rename = "virtual")]
    is_virtual: Option<bool>,
    map_to_resources: Option<bool>,
}

fn is_trusted_url(url: &str) -> bool {
    let Some(rest) = url.strip_prefix("https://") else {
        return false;
    };
    let host = rest.split('/').next().unwrap_or("");
    if host.is_empty() || host.contains('@') || host.contains(':') {
        return false;
    }
    TRUSTED_HOSTS.contains(&host) || host == "mojang.com" || host.ends_with(".mojang.com")
}

fn is_valid_sha1(value: &str) -> bool {
    value.len() == 40 && value.chars().all(|c| c.is_ascii_hexdigit())
}

fn is_safe_path(path: &str) -> bool {
    if path.is_empty()
        || path.len() > 512
        || path.starts_with('/')
        || path.contains('\\')
        || path.contains(':')
    {
        return false;
    }
    path.split('/').all(|segment| {
        !segment.is_empty()
            && segment != "."
            && segment != ".."
            && !segment.chars().any(|c| c.is_control())
    })
}

fn maven_path(name: &str, classifier: Option<&str>) -> Option<String> {
    let (coordinates, extension) = name.split_once('@').unwrap_or((name, "jar"));
    let parts: Vec<&str> = coordinates.split(':').collect();
    if parts.len() < 3 || parts.len() > 4 || parts.iter().any(|p| p.is_empty()) {
        return None;
    }
    let classifier = classifier.or(parts.get(3).copied());
    let file = match classifier {
        Some(c) => format!("{}-{}-{}.{}", parts[1], parts[2], c, extension),
        None => format!("{}-{}.{}", parts[1], parts[2], extension),
    };
    Some(format!(
        "{}/{}/{}/{}",
        parts[0].replace('.', "/"),
        parts[1],
        parts[2],
        file
    ))
}

fn rule_matches(rule: &RawRule, platform: &Platform) -> bool {
    if let Some(os) = &rule.os {
        if os.version.is_some() {
            return false;
        }
        if let Some(name) = &os.name {
            if name != platform.os.rule_name() {
                return false;
            }
        }
        if let Some(arch) = &os.arch {
            if arch != platform.arch.rule_name() {
                return false;
            }
        }
    }
    if let Some(features) = &rule.features {
        for (name, wanted) in features {
            if platform.has_feature(name) != *wanted {
                return false;
            }
        }
    }
    true
}

fn rules_allow(rules: Option<&Vec<RawRule>>, platform: &Platform) -> bool {
    let Some(rules) = rules else {
        return true;
    };
    if rules.is_empty() {
        return true;
    }
    let mut allowed = false;
    for rule in rules {
        if rule_matches(rule, platform) {
            allowed = rule.action == "allow";
        }
    }
    allowed
}

fn make_library(
    name: &str,
    file: &RawFile,
    classifier: Option<&str>,
    exclude: Option<&[String]>,
) -> Result<ResolvedLibrary, ResolveError> {
    let path = match &file.path {
        Some(p) => p.clone(),
        None => maven_path(name, classifier).ok_or_else(|| ResolveError::UnsafePath {
            name: name.to_string(),
        })?,
    };
    if !is_safe_path(&path) {
        return Err(ResolveError::UnsafePath {
            name: name.to_string(),
        });
    }
    if !is_trusted_url(&file.url) {
        return Err(ResolveError::UntrustedUrl {
            name: name.to_string(),
        });
    }
    if !is_valid_sha1(&file.sha1) {
        return Err(ResolveError::BadHash {
            name: name.to_string(),
        });
    }
    Ok(ResolvedLibrary {
        name: name.to_string(),
        path,
        url: file.url.clone(),
        sha1: file.sha1.to_lowercase(),
        size: file.size,
        native: exclude.is_some(),
        extract_exclude: exclude.map(<[String]>::to_vec).unwrap_or_default(),
    })
}

fn resolve_library(
    lib: &RawLibrary,
    platform: &Platform,
) -> Result<Vec<ResolvedLibrary>, ResolveError> {
    if !rules_allow(lib.rules.as_ref(), platform) {
        return Ok(Vec::new());
    }
    let downloads = lib.downloads.as_ref();
    let mut out = Vec::new();

    if let Some(artifact) = downloads.and_then(|d| d.artifact.as_ref()) {
        out.push(make_library(&lib.name, artifact, None, None)?);
    }

    match &lib.natives {
        Some(natives) => {
            if let Some(template) = natives.get(platform.os.rule_name()) {
                let classifier = template.replace("${arch}", platform.arch.native_bits());
                let file = downloads
                    .and_then(|d| d.classifiers.as_ref())
                    .and_then(|c| c.get(&classifier))
                    .ok_or_else(|| ResolveError::MissingDownload {
                        name: lib.name.clone(),
                    })?;
                let exclude: Vec<String> = lib
                    .extract
                    .as_ref()
                    .and_then(|e| e.exclude.clone())
                    .unwrap_or_default();
                out.push(make_library(
                    &lib.name,
                    file,
                    Some(&classifier),
                    Some(&exclude),
                )?);
            }
        }
        None => {
            if out.is_empty() {
                return Err(ResolveError::MissingDownload {
                    name: lib.name.clone(),
                });
            }
        }
    }
    Ok(out)
}

fn validate_asset_index(raw: RawAssetIndexRef) -> Result<AssetIndexRef, ResolveError> {
    let id_ok = raw
        .id
        .chars()
        .next()
        .is_some_and(|c| c.is_ascii_alphanumeric())
        && raw.id.len() <= 64
        && raw
            .id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == '_');
    if !id_ok || !is_trusted_url(&raw.url) || !is_valid_sha1(&raw.sha1) {
        return Err(ResolveError::BadAssetIndex);
    }
    Ok(AssetIndexRef {
        id: raw.id,
        url: raw.url,
        sha1: raw.sha1.to_lowercase(),
        size: raw.size,
        total_size: raw.total_size,
    })
}

pub fn resolve_version(json: &str, platform: &Platform) -> Result<ResolvedVersion, ResolveError> {
    let raw: RawVersion = serde_json::from_str(json)?;
    let reference = raw.asset_index.ok_or(ResolveError::BadAssetIndex)?;
    let asset_index = validate_asset_index(reference)?;

    let mut seen = HashSet::new();
    let mut libraries = Vec::new();
    for lib in raw.libraries.unwrap_or_default() {
        for item in resolve_library(&lib, platform)? {
            if seen.insert(item.path.clone()) {
                libraries.push(item);
            }
        }
    }
    Ok(ResolvedVersion {
        libraries,
        asset_index,
    })
}

pub fn parse_asset_index(json: &str) -> Result<ResolvedAssets, ResolveError> {
    let raw: RawAssetIndex = serde_json::from_str(json)?;
    let mut entries: Vec<(&String, &RawAssetObject)> = raw.objects.iter().collect();
    entries.sort_by(|a, b| a.0.cmp(b.0));

    let mut objects = Vec::new();
    let mut unique: BTreeMap<String, u64> = BTreeMap::new();
    for (name, object) in entries {
        if !is_safe_path(name) {
            return Err(ResolveError::UnsafePath { name: name.clone() });
        }
        if !is_valid_sha1(&object.hash) {
            return Err(ResolveError::BadHash { name: name.clone() });
        }
        let hash = object.hash.to_lowercase();
        unique.entry(hash.clone()).or_insert(object.size);
        objects.push(AssetObject {
            name: name.clone(),
            hash,
        });
    }

    let downloads: Vec<AssetDownload> = unique
        .into_iter()
        .map(|(hash, size)| AssetDownload {
            url: format!("{}/{}/{}", ASSET_BASE_URL, &hash[..2], hash),
            hash,
            size,
        })
        .collect();
    let total_size = downloads
        .iter()
        .fold(0u64, |acc, d| acc.saturating_add(d.size));

    Ok(ResolvedAssets {
        objects,
        downloads,
        total_size,
        is_virtual: raw.is_virtual.unwrap_or(false),
        map_to_resources: raw.map_to_resources.unwrap_or(false),
    })
}

pub fn rules_match(rules: &serde_json::Value, platform: &Platform) -> Result<bool, ResolveError> {
    let parsed = Vec::<RawRule>::deserialize(rules)?;
    Ok(rules_allow(Some(&parsed), platform))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::{json, Value};

    const A: &str = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    const B: &str = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    const C: &str = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC";

    fn file(path: &str, sha1: &str) -> Value {
        json!({
            "path": path,
            "sha1": sha1,
            "size": 100,
            "url": format!("https://libraries.minecraft.net/{path}")
        })
    }

    fn lib(name: &str, path: &str) -> Value {
        json!({ "name": name, "downloads": { "artifact": file(path, A) } })
    }

    fn version(libraries: Vec<Value>) -> String {
        json!({
            "assetIndex": {
                "id": "12",
                "sha1": B,
                "size": 500,
                "totalSize": 9000,
                "url": "https://piston-meta.mojang.com/v1/packages/x/12.json"
            },
            "libraries": libraries
        })
        .to_string()
    }

    fn names(v: &ResolvedVersion) -> Vec<&str> {
        v.libraries.iter().map(|l| l.name.as_str()).collect()
    }

    fn linux() -> Platform {
        Platform::new(Os::Linux, Arch::X86_64)
    }

    #[test]
    fn plain_library_is_included() {
        let json = version(vec![lib("a:b:1", "a/b/1/b-1.jar")]);
        let v = resolve_version(&json, &Platform::android_arm64()).unwrap();
        assert_eq!(v.libraries.len(), 1);
        assert_eq!(v.libraries[0].path, "a/b/1/b-1.jar");
        assert!(!v.libraries[0].native);
        assert_eq!(v.asset_index.id, "12");
        assert_eq!(v.asset_index.total_size, Some(9000));
    }

    #[test]
    fn os_rules_pick_the_right_platform() {
        let mut only_linux = lib("a:linux:1", "a/linux/1/linux-1.jar");
        only_linux["rules"] = json!([{ "action": "allow", "os": { "name": "linux" } }]);
        let mut not_osx = lib("a:notosx:1", "a/notosx/1/notosx-1.jar");
        not_osx["rules"] = json!([
            { "action": "allow" },
            { "action": "disallow", "os": { "name": "osx" } }
        ]);
        let json = version(vec![only_linux, not_osx]);

        let on_linux = resolve_version(&json, &linux()).unwrap();
        assert_eq!(names(&on_linux), vec!["a:linux:1", "a:notosx:1"]);

        let on_windows = resolve_version(&json, &Platform::new(Os::Windows, Arch::X86_64)).unwrap();
        assert_eq!(names(&on_windows), vec!["a:notosx:1"]);

        let on_mac = resolve_version(&json, &Platform::new(Os::MacOs, Arch::Arm64)).unwrap();
        assert!(on_mac.libraries.is_empty());
    }

    #[test]
    fn arch_rules_separate_arm64_from_x86_64() {
        let mut arm = lib("a:arm:1", "a/arm/1/arm-1.jar");
        arm["rules"] = json!([{ "action": "allow", "os": { "name": "linux", "arch": "arm64" } }]);
        let json = version(vec![arm]);
        assert_eq!(
            resolve_version(&json, &Platform::android_arm64())
                .unwrap()
                .libraries
                .len(),
            1
        );
        assert!(resolve_version(&json, &linux())
            .unwrap()
            .libraries
            .is_empty());
    }

    #[test]
    fn os_version_rules_never_match() {
        let mut l = lib("a:v:1", "a/v/1/v-1.jar");
        l["rules"] = json!([{ "action": "allow", "os": { "name": "linux", "version": "^5" } }]);
        let json = version(vec![l]);
        assert!(resolve_version(&json, &linux())
            .unwrap()
            .libraries
            .is_empty());
    }

    #[test]
    fn feature_rules_need_the_feature() {
        let mut l = lib("a:demo:1", "a/demo/1/demo-1.jar");
        l["rules"] = json!([{ "action": "allow", "features": { "is_demo_user": true } }]);
        let json = version(vec![l]);
        assert!(resolve_version(&json, &linux())
            .unwrap()
            .libraries
            .is_empty());
        let with = linux().with_feature("is_demo_user");
        assert_eq!(resolve_version(&json, &with).unwrap().libraries.len(), 1);
    }

    #[test]
    fn natives_use_the_classifier_for_the_platform() {
        let l = json!({
            "name": "org.lwjgl:nat:2.9",
            "natives": { "linux": "natives-linux", "windows": "natives-windows-${arch}" },
            "extract": { "exclude": ["META-INF/"] },
            "downloads": {
                "artifact": file("org/lwjgl/nat/2.9/nat-2.9.jar", A),
                "classifiers": {
                    "natives-linux": file("org/lwjgl/nat/2.9/nat-2.9-natives-linux.jar", B),
                    "natives-windows-64": file("org/lwjgl/nat/2.9/nat-2.9-natives-windows-64.jar", B)
                }
            }
        });
        let json = version(vec![l]);

        let on_linux = resolve_version(&json, &linux()).unwrap();
        assert_eq!(on_linux.libraries.len(), 2);
        assert!(!on_linux.libraries[0].native);
        assert!(on_linux.libraries[1].native);
        assert_eq!(on_linux.libraries[1].extract_exclude, vec!["META-INF/"]);
        assert!(on_linux.libraries[1].path.ends_with("natives-linux.jar"));

        let on_windows = resolve_version(&json, &Platform::new(Os::Windows, Arch::X86_64)).unwrap();
        assert!(on_windows.libraries[1]
            .path
            .ends_with("natives-windows-64.jar"));

        let on_mac = resolve_version(&json, &Platform::new(Os::MacOs, Arch::X86_64)).unwrap();
        assert_eq!(on_mac.libraries.len(), 1);
    }

    #[test]
    fn missing_native_classifier_is_an_error() {
        let l = json!({
            "name": "org.lwjgl:nat:2.9",
            "natives": { "linux": "natives-linux" },
            "downloads": { "classifiers": {} }
        });
        let json = version(vec![l]);
        assert!(matches!(
            resolve_version(&json, &linux()),
            Err(ResolveError::MissingDownload { .. })
        ));
    }

    #[test]
    fn natives_only_library_is_skipped_on_other_platforms() {
        let l = json!({
            "name": "org.lwjgl:nat:2.9",
            "natives": { "windows": "natives-windows" },
            "downloads": { "classifiers": {
                "natives-windows": file("org/lwjgl/nat/2.9/nat-2.9-natives-windows.jar", A)
            } }
        });
        let json = version(vec![l]);
        assert!(resolve_version(&json, &linux())
            .unwrap()
            .libraries
            .is_empty());
    }

    #[test]
    fn library_without_any_download_is_an_error() {
        let json = version(vec![json!({ "name": "a:b:1" })]);
        assert!(matches!(
            resolve_version(&json, &linux()),
            Err(ResolveError::MissingDownload { .. })
        ));
    }

    #[test]
    fn missing_path_is_derived_from_the_maven_name() {
        let l = json!({
            "name": "com.example.lib:thing:1.2:extra",
            "downloads": { "artifact": {
                "sha1": A, "size": 1,
                "url": "https://libraries.minecraft.net/x.jar"
            } }
        });
        let v = resolve_version(&version(vec![l]), &linux()).unwrap();
        assert_eq!(
            v.libraries[0].path,
            "com/example/lib/thing/1.2/thing-1.2-extra.jar"
        );
    }

    #[test]
    fn untrusted_urls_are_rejected() {
        for url in [
            "http://libraries.minecraft.net/a.jar",
            "https://evil.example.com/a.jar",
            "https://mojang.com.evil.io/a.jar",
            "https://libraries.minecraft.net@evil.io/a.jar",
            "https://libraries.minecraft.net:8443/a.jar",
        ] {
            let mut l = lib("a:b:1", "a/b/1/b-1.jar");
            l["downloads"]["artifact"]["url"] = json!(url);
            assert!(
                matches!(
                    resolve_version(&version(vec![l]), &linux()),
                    Err(ResolveError::UntrustedUrl { .. })
                ),
                "{url}"
            );
        }
    }

    #[test]
    fn unsafe_paths_are_rejected() {
        for path in [
            "../evil.jar",
            "/abs/evil.jar",
            "a/../../evil.jar",
            "a\\b.jar",
            "C:/evil.jar",
            "a//b.jar",
            "a/b/",
            "",
        ] {
            let l = lib("a:b:1", path);
            assert!(
                matches!(
                    resolve_version(&version(vec![l]), &linux()),
                    Err(ResolveError::UnsafePath { .. })
                ),
                "{path}"
            );
        }
    }

    #[test]
    fn bad_hashes_are_rejected_and_hashes_are_lowercased() {
        let mut bad = lib("a:b:1", "a/b/1/b-1.jar");
        bad["downloads"]["artifact"]["sha1"] = json!("xyz");
        assert!(matches!(
            resolve_version(&version(vec![bad]), &linux()),
            Err(ResolveError::BadHash { .. })
        ));

        let mut upper = lib("a:b:1", "a/b/1/b-1.jar");
        upper["downloads"]["artifact"]["sha1"] = json!(C);
        let v = resolve_version(&version(vec![upper]), &linux()).unwrap();
        assert_eq!(v.libraries[0].sha1, C.to_lowercase());
    }

    #[test]
    fn duplicate_paths_are_listed_once() {
        let json = version(vec![
            lib("a:b:1", "a/b/1/b-1.jar"),
            lib("a:b:1", "a/b/1/b-1.jar"),
        ]);
        assert_eq!(resolve_version(&json, &linux()).unwrap().libraries.len(), 1);
    }

    #[test]
    fn asset_index_reference_is_required_and_checked() {
        let none = json!({ "libraries": [] }).to_string();
        assert!(matches!(
            resolve_version(&none, &linux()),
            Err(ResolveError::BadAssetIndex)
        ));

        for (id, url, sha1) in [
            ("../x", "https://piston-meta.mojang.com/a.json", B),
            ("12", "https://evil.example.com/a.json", B),
            ("12", "https://piston-meta.mojang.com/a.json", "nothex"),
            ("", "https://piston-meta.mojang.com/a.json", B),
        ] {
            let json = json!({
                "assetIndex": { "id": id, "sha1": sha1, "size": 1, "url": url },
                "libraries": []
            })
            .to_string();
            assert!(
                matches!(
                    resolve_version(&json, &linux()),
                    Err(ResolveError::BadAssetIndex)
                ),
                "{id} {url} {sha1}"
            );
        }
    }

    #[test]
    fn invalid_json_is_an_error() {
        assert!(matches!(
            resolve_version("not json", &linux()),
            Err(ResolveError::Json(_))
        ));
        assert!(matches!(
            parse_asset_index("not json"),
            Err(ResolveError::Json(_))
        ));
    }

    #[test]
    fn asset_index_is_sorted_and_deduplicated() {
        let json = json!({
            "map_to_resources": true,
            "objects": {
                "minecraft/sounds/b.ogg": { "hash": A, "size": 10 },
                "icons/icon_16x16.png": { "hash": B, "size": 20 },
                "minecraft/sounds/a.ogg": { "hash": A, "size": 10 }
            }
        })
        .to_string();
        let assets = parse_asset_index(&json).unwrap();

        let order: Vec<&str> = assets.objects.iter().map(|o| o.name.as_str()).collect();
        assert_eq!(
            order,
            vec![
                "icons/icon_16x16.png",
                "minecraft/sounds/a.ogg",
                "minecraft/sounds/b.ogg"
            ]
        );
        assert_eq!(assets.downloads.len(), 2);
        assert_eq!(assets.total_size, 30);
        assert_eq!(
            assets.downloads[0].url,
            format!("https://resources.download.minecraft.net/aa/{A}")
        );
        assert!(assets.map_to_resources);
        assert!(!assets.is_virtual);
    }

    #[test]
    fn asset_index_rejects_bad_entries() {
        let bad_hash = json!({ "objects": { "a.png": { "hash": "zz", "size": 1 } } }).to_string();
        assert!(matches!(
            parse_asset_index(&bad_hash),
            Err(ResolveError::BadHash { .. })
        ));

        let bad_name = json!({ "objects": { "../a.png": { "hash": A, "size": 1 } } }).to_string();
        assert!(matches!(
            parse_asset_index(&bad_name),
            Err(ResolveError::UnsafePath { .. })
        ));
    }

    #[test]
    fn huge_sizes_do_not_overflow() {
        let json = json!({ "objects": {
            "a.png": { "hash": A, "size": u64::MAX },
            "b.png": { "hash": B, "size": 5 }
        } })
        .to_string();
        assert_eq!(parse_asset_index(&json).unwrap().total_size, u64::MAX);
    }

    #[test]
    fn virtual_flag_is_read() {
        let json = json!({ "virtual": true, "objects": {} }).to_string();
        let assets = parse_asset_index(&json).unwrap();
        assert!(assets.is_virtual);
        assert!(assets.objects.is_empty());
    }
}
