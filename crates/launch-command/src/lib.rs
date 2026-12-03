use std::collections::HashMap;
use std::fmt;
use std::path::{Path, PathBuf};

use game_resolver::{Os, Platform, ResolveError};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use thiserror::Error;

#[derive(Debug, Error)]
pub enum LaunchError {
    #[error("version JSON is not valid: {0}")]
    Json(#[from] serde_json::Error),
    #[error(transparent)]
    Resolve(#[from] ResolveError),
    #[error("version JSON has no `{0}`")]
    MissingField(&'static str),
    #[error("{0}")]
    Unsupported(String),
    #[error("argument uses unknown placeholder `${{{0}}}`")]
    UnknownPlaceholder(String),
    #[error("argument list is malformed")]
    BadArguments,
    #[error("{0}")]
    BadContext(String),
}

#[derive(Clone, Deserialize)]
pub struct LaunchContext {
    pub player_name: String,
    pub player_uuid: String,
    pub access_token: String,
    pub user_type: String,
    pub game_dir: PathBuf,
    pub assets_dir: PathBuf,
    pub libraries_dir: PathBuf,
    pub natives_dir: PathBuf,
    pub client_jar: PathBuf,
    pub launcher_name: String,
    pub launcher_version: String,
    #[serde(default)]
    pub resolution: Option<(u32, u32)>,
    #[serde(default)]
    pub extra_jvm_args: Vec<String>,
    /// Jars placed before the game's own libraries on the classpath, in order.
    /// Used for the PojavLauncher GLFW classes that replace the desktop GLFW.
    #[serde(default)]
    pub prepend_classpath: Vec<PathBuf>,
    /// Folders added to java.library.path after the natives folder, such as the
    /// app's own native library folder that holds libpojavexec.so.
    #[serde(default)]
    pub extra_library_dirs: Vec<PathBuf>,
}

impl fmt::Debug for LaunchContext {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("LaunchContext")
            .field("player_name", &self.player_name)
            .field("access_token", &"<redacted>")
            .field("game_dir", &self.game_dir)
            .finish_non_exhaustive()
    }
}

impl LaunchContext {
    fn validate(&self) -> Result<(), LaunchError> {
        let name_ok = !self.player_name.is_empty()
            && self.player_name.len() <= 16
            && self
                .player_name
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || c == '_');
        if !name_ok {
            return Err(LaunchError::BadContext(
                "player name must be 1 to 16 letters, digits or underscores".to_string(),
            ));
        }
        if self.player_uuid.is_empty() || self.access_token.is_empty() || self.user_type.is_empty()
        {
            return Err(LaunchError::BadContext(
                "player id, token and user type are required".to_string(),
            ));
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct NativeToExtract {
    pub path: String,
    pub exclude: Vec<String>,
}

#[derive(Clone, Serialize)]
pub struct LaunchCommand {
    pub main_class: String,
    pub jvm_args: Vec<String>,
    pub game_args: Vec<String>,
    pub classpath: Vec<String>,
    pub natives: Vec<NativeToExtract>,
    pub asset_index_id: String,
    pub java_major: Option<u32>,
}

impl fmt::Debug for LaunchCommand {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("LaunchCommand")
            .field("main_class", &self.main_class)
            .field("jvm_args", &self.jvm_args.len())
            .field("game_args", &self.game_args.len())
            .field("classpath", &self.classpath.len())
            .finish_non_exhaustive()
    }
}

impl LaunchCommand {
    pub fn argv(&self, java: &str) -> Vec<String> {
        let mut out = vec![java.to_string()];
        out.extend(self.jvm_args.iter().cloned());
        out.push(self.main_class.clone());
        out.extend(self.game_args.iter().cloned());
        out
    }
}

#[derive(Debug, Deserialize)]
struct RawArguments {
    game: Option<Vec<Value>>,
    jvm: Option<Vec<Value>>,
}

#[derive(Debug, Deserialize)]
struct RawAssetId {
    id: String,
}

#[derive(Debug, Deserialize)]
struct RawJava {
    #[serde(rename = "majorVersion")]
    major_version: u32,
}

#[derive(Debug, Deserialize)]
struct RawLaunch {
    id: String,
    #[serde(rename = "type")]
    kind: Option<String>,
    #[serde(rename = "mainClass")]
    main_class: Option<String>,
    #[serde(rename = "minecraftArguments")]
    legacy_args: Option<String>,
    arguments: Option<RawArguments>,
    #[serde(rename = "assetIndex")]
    asset_index: Option<RawAssetId>,
    #[serde(rename = "javaVersion")]
    java_version: Option<RawJava>,
    #[serde(rename = "inheritsFrom")]
    inherits_from: Option<String>,
}

fn path_string(path: &Path) -> String {
    path.to_string_lossy().into_owned()
}

fn default_jvm() -> Vec<Value> {
    [
        "-Djava.library.path=${natives_directory}",
        "-Dminecraft.launcher.brand=${launcher_name}",
        "-Dminecraft.launcher.version=${launcher_version}",
        "-cp",
        "${classpath}",
    ]
    .iter()
    .map(|a| Value::String((*a).to_string()))
    .collect()
}

fn variables(
    ctx: &LaunchContext,
    version_name: &str,
    version_type: &str,
    asset_index: &str,
    classpath: &str,
    separator: &str,
) -> HashMap<&'static str, String> {
    let mut vars = HashMap::new();
    vars.insert("auth_player_name", ctx.player_name.clone());
    vars.insert("auth_uuid", ctx.player_uuid.clone());
    vars.insert("auth_access_token", ctx.access_token.clone());
    vars.insert(
        "auth_session",
        format!("token:{}:{}", ctx.access_token, ctx.player_uuid),
    );
    vars.insert("user_type", ctx.user_type.clone());
    vars.insert("user_properties", "{}".to_string());
    vars.insert("clientid", String::new());
    vars.insert("auth_xuid", String::new());
    vars.insert("version_name", version_name.to_string());
    vars.insert("version_type", version_type.to_string());
    vars.insert("game_directory", path_string(&ctx.game_dir));
    vars.insert("assets_root", path_string(&ctx.assets_dir));
    vars.insert("assets_index_name", asset_index.to_string());
    vars.insert(
        "game_assets",
        path_string(&ctx.assets_dir.join("virtual").join("legacy")),
    );
    let library_path = std::iter::once(&ctx.natives_dir)
        .chain(ctx.extra_library_dirs.iter())
        .map(|p| path_string(p))
        .collect::<Vec<_>>()
        .join(":");
    vars.insert("natives_directory", library_path);
    vars.insert("library_directory", path_string(&ctx.libraries_dir));
    vars.insert("launcher_name", ctx.launcher_name.clone());
    vars.insert("launcher_version", ctx.launcher_version.clone());
    vars.insert("classpath", classpath.to_string());
    vars.insert("classpath_separator", separator.to_string());
    if let Some((width, height)) = ctx.resolution {
        vars.insert("resolution_width", width.to_string());
        vars.insert("resolution_height", height.to_string());
    }
    vars
}

fn substitute(text: &str, vars: &HashMap<&'static str, String>) -> Result<String, LaunchError> {
    let mut out = String::new();
    let mut rest = text;
    while let Some(start) = rest.find("${") {
        out.push_str(&rest[..start]);
        let after = &rest[start + 2..];
        match after.find('}') {
            Some(end) => {
                let name = &after[..end];
                let value = vars
                    .get(name)
                    .ok_or_else(|| LaunchError::UnknownPlaceholder(name.to_string()))?;
                out.push_str(value);
                rest = &after[end + 1..];
            }
            None => {
                out.push_str(&rest[start..]);
                return Ok(out);
            }
        }
    }
    out.push_str(rest);
    Ok(out)
}

fn expand(
    entries: &[Value],
    platform: &Platform,
    vars: &HashMap<&'static str, String>,
) -> Result<Vec<String>, LaunchError> {
    let mut out = Vec::new();
    for entry in entries {
        match entry {
            Value::String(text) => out.push(substitute(text, vars)?),
            Value::Object(map) => {
                let allowed = match map.get("rules") {
                    Some(rules) => game_resolver::rules_match(rules, platform)?,
                    None => true,
                };
                if !allowed {
                    continue;
                }
                match map.get("value") {
                    Some(Value::String(text)) => out.push(substitute(text, vars)?),
                    Some(Value::Array(items)) => {
                        for item in items {
                            let text = item.as_str().ok_or(LaunchError::BadArguments)?;
                            out.push(substitute(text, vars)?);
                        }
                    }
                    _ => return Err(LaunchError::BadArguments),
                }
            }
            _ => return Err(LaunchError::BadArguments),
        }
    }
    Ok(out)
}

pub fn build(
    version_json: &str,
    ctx: &LaunchContext,
    platform: &Platform,
) -> Result<LaunchCommand, LaunchError> {
    ctx.validate()?;
    let raw: RawLaunch = serde_json::from_str(version_json)?;
    if raw.inherits_from.is_some() {
        return Err(LaunchError::Unsupported(
            "versions that inherit from another version are not supported yet".to_string(),
        ));
    }
    let main_class = raw
        .main_class
        .ok_or(LaunchError::MissingField("mainClass"))?;
    let asset_index_id = raw
        .asset_index
        .ok_or(LaunchError::MissingField("assetIndex"))?
        .id;

    let mut platform = platform.clone();
    if ctx.resolution.is_some() {
        platform = platform.with_feature("has_custom_resolution");
    }

    let resolved = game_resolver::resolve_version(version_json, &platform)?;
    let mut classpath: Vec<String> = ctx
        .prepend_classpath
        .iter()
        .map(|p| path_string(p))
        .collect();
    let mut natives = Vec::new();
    for lib in &resolved.libraries {
        let full = ctx.libraries_dir.join(&lib.path);
        if lib.native && lib.path.starts_with("org/lwjgl/") && !ctx.prepend_classpath.is_empty() {
            // Mojang's LWJGL natives are for desktop Linux (x86). The APK carries the Android
            // builds; the desktop ones would only get in the way on the library path.
            continue;
        } else if lib.native {
            natives.push(NativeToExtract {
                path: path_string(&full),
                exclude: lib.extract_exclude.clone(),
            });
        } else if lib.path.starts_with("org/lwjgl/") && !ctx.prepend_classpath.is_empty() {
            // The prepended GLFW jar carries the complete LWJGL build that matches the
            // natives in the APK. Mojang's LWJGL jars would load a second, different version.
            continue;
        } else {
            classpath.push(path_string(&full));
        }
    }
    classpath.push(path_string(&ctx.client_jar));

    let separator = match platform.os {
        Os::Windows => ";",
        _ => ":",
    };
    let version_type = raw.kind.unwrap_or_else(|| "release".to_string());
    let vars = variables(
        ctx,
        &raw.id,
        &version_type,
        &asset_index_id,
        &classpath.join(separator),
        separator,
    );

    let (jvm_entries, game_entries): (Vec<Value>, Vec<Value>) =
        match (raw.arguments, raw.legacy_args) {
            (Some(args), _) => (
                args.jvm.unwrap_or_else(default_jvm),
                args.game.unwrap_or_default(),
            ),
            (None, Some(legacy)) => (
                default_jvm(),
                legacy
                    .split_whitespace()
                    .map(|a| Value::String(a.to_string()))
                    .collect(),
            ),
            (None, None) => return Err(LaunchError::MissingField("arguments")),
        };

    let mut jvm_args = ctx.extra_jvm_args.clone();
    jvm_args.extend(expand(&jvm_entries, &platform, &vars)?);
    let game_args = expand(&game_entries, &platform, &vars)?;

    Ok(LaunchCommand {
        main_class,
        jvm_args,
        game_args,
        classpath,
        natives,
        asset_index_id,
        java_major: raw.java_version.map(|j| j.major_version),
    })
}

fn error_json(message: &str) -> String {
    serde_json::json!({ "error": message }).to_string()
}

pub fn build_json(version_json: &str, context_json: &str) -> String {
    let result = serde_json::from_str::<LaunchContext>(context_json)
        .map_err(|e| LaunchError::BadContext(format!("launch context is not valid: {e}")))
        .and_then(|ctx| build(version_json, &ctx, &Platform::android_arm64()));
    match result {
        Ok(command) => {
            serde_json::to_string(&command).unwrap_or_else(|e| error_json(&e.to_string()))
        }
        Err(e) => error_json(&e.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    const A: &str = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    const B: &str = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    const TOKEN: &str = "SECRET-TOKEN";

    fn lib(name: &str, path: &str) -> Value {
        json!({
            "name": name,
            "downloads": { "artifact": {
                "path": path,
                "sha1": A,
                "size": 1,
                "url": format!("https://libraries.minecraft.net/{path}")
            } }
        })
    }

    fn asset_index() -> Value {
        json!({
            "id": "17",
            "sha1": B,
            "size": 1,
            "url": "https://piston-meta.mojang.com/a.json"
        })
    }

    fn modern() -> Value {
        json!({
            "id": "1.21",
            "type": "release",
            "mainClass": "net.minecraft.client.main.Main",
            "assetIndex": asset_index(),
            "javaVersion": { "component": "java-runtime-delta", "majorVersion": 21 },
            "libraries": [lib("a:b:1", "a/b/1/b-1.jar")],
            "arguments": {
                "game": [
                    "--username", "${auth_player_name}",
                    "--version", "${version_name}",
                    "--assetIndex", "${assets_index_name}",
                    {
                        "rules": [{ "action": "allow", "features": { "is_demo_user": true } }],
                        "value": "--demo"
                    },
                    {
                        "rules": [{
                            "action": "allow",
                            "features": { "has_custom_resolution": true }
                        }],
                        "value": ["--width", "${resolution_width}", "--height", "${resolution_height}"]
                    }
                ],
                "jvm": [
                    {
                        "rules": [{ "action": "allow", "os": { "name": "osx" } }],
                        "value": ["-XstartOnFirstThread"]
                    },
                    "-Djava.library.path=${natives_directory}",
                    "-cp",
                    "${classpath}"
                ]
            }
        })
    }

    fn legacy() -> Value {
        json!({
            "id": "1.8.9",
            "type": "release",
            "mainClass": "net.minecraft.client.main.Main",
            "assetIndex": asset_index(),
            "libraries": [
                lib("a:b:1", "a/b/1/b-1.jar"),
                {
                    "name": "org.lwjgl:nat:2.9",
                    "natives": { "linux": "natives-linux" },
                    "extract": { "exclude": ["META-INF/"] },
                    "downloads": { "classifiers": { "natives-linux": {
                        "path": "org/lwjgl/nat/2.9/nat-2.9-natives-linux.jar",
                        "sha1": A,
                        "size": 1,
                        "url": "https://libraries.minecraft.net/nat.jar"
                    } } }
                }
            ],
            "minecraftArguments": "--username ${auth_player_name} --version ${version_name} --gameDir ${game_directory} --assetsDir ${assets_root} --assetIndex ${assets_index_name} --uuid ${auth_uuid} --accessToken ${auth_access_token} --userType ${user_type}"
        })
    }

    fn ctx() -> LaunchContext {
        LaunchContext {
            player_name: "Steve".into(),
            player_uuid: "5627dd98e6be3c21b8a8e92344183641".into(),
            access_token: TOKEN.into(),
            user_type: "legacy".into(),
            game_dir: "/data/game".into(),
            assets_dir: "/data/assets".into(),
            libraries_dir: "/data/libs".into(),
            natives_dir: "/data/natives".into(),
            client_jar: "/data/ver/client.jar".into(),
            launcher_name: "Lunex".into(),
            launcher_version: "0.1.0".into(),
            resolution: None,
            extra_jvm_args: vec!["-Xmx1G".into()],
            prepend_classpath: Vec::new(),
            extra_library_dirs: Vec::new(),
        }
    }

    fn run(version: &Value, ctx: &LaunchContext) -> Result<LaunchCommand, LaunchError> {
        build(&version.to_string(), ctx, &Platform::android_arm64())
    }

    #[test]
    fn game_lwjgl_jars_are_left_off_when_a_prepended_build_is_used() {
        let mut version = modern();
        version["libraries"].as_array_mut().unwrap().push(lib(
            "org.lwjgl:lwjgl:3.3.3-snapshot",
            "org/lwjgl/lwjgl/3.3.3-snapshot/lwjgl-3.3.3-snapshot.jar",
        ));
        let mut c = ctx();
        c.prepend_classpath = vec!["/data/glfw/lwjgl-glfw-classes.jar".into()];
        let cmd = run(&version, &c).unwrap();
        assert!(cmd.classpath.iter().all(|p| !p.contains("/org/lwjgl/")));
        assert_eq!(
            cmd.classpath.first().unwrap(),
            "/data/glfw/lwjgl-glfw-classes.jar"
        );
    }

    #[test]
    fn prepended_jars_come_first_and_client_jar_stays_last() {
        let mut c = ctx();
        c.prepend_classpath = vec!["/data/glfw/lwjgl-glfw-classes.jar".into()];
        let cmd = run(&modern(), &c).unwrap();
        assert_eq!(
            cmd.classpath.first().unwrap(),
            "/data/glfw/lwjgl-glfw-classes.jar"
        );
        assert_eq!(cmd.classpath.last().unwrap(), "/data/ver/client.jar");
    }

    #[test]
    fn desktop_lwjgl_natives_are_not_extracted_when_a_prepended_build_is_used() {
        let mut c = ctx();
        c.prepend_classpath = vec!["/data/glfw/lwjgl-glfw-classes.jar".into()];
        let cmd = run(&legacy(), &c).unwrap();
        assert!(cmd.natives.is_empty(), "{:?}", cmd.natives);
    }

    #[test]
    fn extra_library_dirs_follow_the_natives_folder() {
        let mut c = ctx();
        c.extra_library_dirs = vec!["/data/apk/lib".into()];
        let cmd = run(&modern(), &c).unwrap();
        assert!(cmd
            .jvm_args
            .contains(&"-Djava.library.path=/data/natives:/data/apk/lib".to_string()));
    }

    #[test]
    fn modern_arguments_are_expanded_and_rules_applied() {
        let cmd = run(&modern(), &ctx()).unwrap();
        assert_eq!(cmd.main_class, "net.minecraft.client.main.Main");
        assert_eq!(
            cmd.game_args,
            vec![
                "--username",
                "Steve",
                "--version",
                "1.21",
                "--assetIndex",
                "17"
            ]
        );
        assert_eq!(
            cmd.jvm_args,
            vec![
                "-Xmx1G",
                "-Djava.library.path=/data/natives",
                "-cp",
                "/data/libs/a/b/1/b-1.jar:/data/ver/client.jar"
            ]
        );
        assert_eq!(cmd.asset_index_id, "17");
        assert_eq!(cmd.java_major, Some(21));
    }

    #[test]
    fn custom_resolution_enables_its_arguments() {
        let mut c = ctx();
        c.resolution = Some((854, 480));
        let cmd = run(&modern(), &c).unwrap();
        assert_eq!(
            cmd.game_args[cmd.game_args.len() - 4..],
            ["--width", "854", "--height", "480"]
        );
    }

    #[test]
    fn legacy_arguments_use_default_jvm_arguments() {
        let cmd = run(&legacy(), &ctx()).unwrap();
        assert!(cmd
            .game_args
            .windows(2)
            .any(|w| w == ["--accessToken", TOKEN]));
        assert!(cmd
            .game_args
            .windows(2)
            .any(|w| w == ["--gameDir", "/data/game"]));
        assert!(cmd
            .jvm_args
            .contains(&"-Dminecraft.launcher.brand=Lunex".to_string()));
        assert!(cmd
            .jvm_args
            .contains(&"-Djava.library.path=/data/natives".to_string()));
        assert_eq!(cmd.java_major, None);
    }

    #[test]
    fn natives_are_extracted_and_kept_off_the_classpath() {
        let cmd = run(&legacy(), &ctx()).unwrap();
        assert_eq!(
            cmd.classpath,
            vec!["/data/libs/a/b/1/b-1.jar", "/data/ver/client.jar"]
        );
        assert_eq!(
            cmd.natives,
            vec![NativeToExtract {
                path: "/data/libs/org/lwjgl/nat/2.9/nat-2.9-natives-linux.jar".to_string(),
                exclude: vec!["META-INF/".to_string()],
            }]
        );
    }

    #[test]
    fn argv_orders_java_jvm_class_then_game_arguments() {
        let cmd = run(&modern(), &ctx()).unwrap();
        let argv = cmd.argv("/rt/bin/java");
        assert_eq!(argv[0], "/rt/bin/java");
        assert_eq!(argv[1], "-Xmx1G");
        let class_at = argv
            .iter()
            .position(|a| a == "net.minecraft.client.main.Main")
            .unwrap();
        assert_eq!(argv[class_at + 1], "--username");
        assert_eq!(argv.len(), 1 + cmd.jvm_args.len() + 1 + cmd.game_args.len());
    }

    #[test]
    fn substituted_values_are_not_expanded_again() {
        let mut v = modern();
        v["arguments"]["jvm"] = json!(["-Dbrand=${launcher_name}"]);
        let mut c = ctx();
        c.launcher_name = "${auth_access_token}".into();
        let cmd = run(&v, &c).unwrap();
        assert!(cmd
            .jvm_args
            .contains(&"-Dbrand=${auth_access_token}".to_string()));
        assert!(!cmd.jvm_args.iter().any(|a| a.contains(TOKEN)));
    }

    #[test]
    fn unknown_placeholders_are_an_error() {
        let mut v = modern();
        v["arguments"]["jvm"] = json!(["-Dx=${nope}"]);
        assert!(matches!(
            run(&v, &ctx()),
            Err(LaunchError::UnknownPlaceholder(name)) if name == "nope"
        ));
    }

    #[test]
    fn unterminated_placeholder_is_kept_literally() {
        let mut v = modern();
        v["arguments"]["jvm"] = json!(["-Dx=${oops"]);
        let cmd = run(&v, &ctx()).unwrap();
        assert!(cmd.jvm_args.contains(&"-Dx=${oops".to_string()));
    }

    #[test]
    fn malformed_argument_lists_are_rejected() {
        let mut v = modern();
        v["arguments"]["game"] = json!([5]);
        assert!(matches!(run(&v, &ctx()), Err(LaunchError::BadArguments)));
        v["arguments"]["game"] = json!([{ "value": 5 }]);
        assert!(matches!(run(&v, &ctx()), Err(LaunchError::BadArguments)));
    }

    #[test]
    fn inherited_and_incomplete_versions_are_rejected() {
        let mut v = modern();
        v["inheritsFrom"] = json!("1.20");
        assert!(matches!(run(&v, &ctx()), Err(LaunchError::Unsupported(_))));

        let mut v = modern();
        v.as_object_mut().unwrap().remove("mainClass");
        assert!(matches!(
            run(&v, &ctx()),
            Err(LaunchError::MissingField("mainClass"))
        ));

        let mut v = modern();
        v.as_object_mut().unwrap().remove("arguments");
        assert!(matches!(
            run(&v, &ctx()),
            Err(LaunchError::MissingField("arguments"))
        ));
    }

    #[test]
    fn windows_uses_a_semicolon_classpath() {
        let cmd = build(
            &modern().to_string(),
            &ctx(),
            &Platform::new(Os::Windows, game_resolver::Arch::X86_64),
        )
        .unwrap();
        let at = cmd.jvm_args.iter().position(|a| a == "-cp").unwrap();
        assert!(cmd.jvm_args[at + 1].contains(';'));
    }

    #[test]
    fn invalid_player_details_are_rejected() {
        for name in ["", "Bad Name", "abcdefghijklmnopq"] {
            let mut c = ctx();
            c.player_name = name.into();
            assert!(matches!(
                run(&modern(), &c),
                Err(LaunchError::BadContext(_))
            ));
        }
        let mut c = ctx();
        c.access_token = String::new();
        assert!(matches!(
            run(&modern(), &c),
            Err(LaunchError::BadContext(_))
        ));
    }

    #[test]
    fn debug_output_never_shows_the_token() {
        let cmd = run(&modern(), &ctx()).unwrap();
        assert!(!format!("{:?}", ctx()).contains(TOKEN));
        assert!(!format!("{cmd:?}").contains(TOKEN));
    }

    #[test]
    fn json_entry_point_reports_success_and_errors() {
        let context = json!({
            "player_name": "Steve",
            "player_uuid": "5627dd98e6be3c21b8a8e92344183641",
            "access_token": TOKEN,
            "user_type": "legacy",
            "game_dir": "/data/game",
            "assets_dir": "/data/assets",
            "libraries_dir": "/data/libs",
            "natives_dir": "/data/natives",
            "client_jar": "/data/ver/client.jar",
            "launcher_name": "Lunex",
            "launcher_version": "0.1.0",
            "resolution": [854, 480],
            "extra_jvm_args": ["-Xmx1G"]
        })
        .to_string();
        let ok = build_json(&modern().to_string(), &context);
        assert!(ok.contains("\"main_class\""), "{ok}");
        assert!(ok.contains("\"854\""), "{ok}");

        let bad_context = build_json(&modern().to_string(), "{}");
        assert!(bad_context.starts_with("{\"error\":"), "{bad_context}");
        let bad_version = build_json("not json", &context);
        assert!(bad_version.starts_with("{\"error\":"), "{bad_version}");
    }
}
