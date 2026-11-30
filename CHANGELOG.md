# Changelog

## Unreleased

- Cargo workspace with `engine-provider-api`, `manifest-parser` and
  `compatibility-checker`.
- Rust CI workflow.
- Android skeleton: Gradle, Compose welcome screen, adaptive icon, Android debug-build workflow.
- JNI bridge crate (`lunex-jni`), Kotlin `NativeBridge`, arm64 native build in CI.
- Landscape-only UI with navigation rail, virtual mouse test pad, and Mojang version list parsed in Rust (`version-manager`).
- Download manager with SHA-1 verification (`integrity-verifier`), client download parsing, Downloads tab.
- Project license set to LGPL-3.0-or-later (`LICENSE`).
- Home launch bar with version selector, account manager UI, RUST origin tag, Rust `launch-engine` readiness checks. License set to LGPL-3.0-or-later.
- Rust `download-engine` (HTTPS, streaming, SHA-1, progress, cancel); Kotlin now only polls it.
- Libraries and assets resolver (`game-resolver`): platform rules, native classifiers, trusted URLs, safe paths, asset index.
- Version downloads now fetch libraries and assets (shared across versions) using `game-resolver`.
- Local (offline) accounts (`local-account`, vanilla offline UUIDs) with an account manager; Microsoft sign-in stays COMING SOON.
- Launch command builder (`launch-command`): version arguments, rules, classpath, natives; exposed through JNI.
- Runtime check (`runtime-check`): validates ARM64 Java runtimes and picks one for a version. Runtime research notes added.
- Java runtime import (`runtime-importer`): safely unpacks a user-supplied `.tar.xz`, `.tar.gz` or `.tar`, with a Java runtime card on Home. The launch check now uses `runtime-check` and the version's required Java.
- `runtime-check` rejects desktop Linux (glibc) runtimes.
- Instances (`instances`): create, rename and delete named game setups, each with a version, memory and JVM arguments, and a separate game folder. Launching does not use them yet.
- "Test Java" button on each imported runtime (`jvm-host`, `lunex-jni`): starts the runtime's JVM in a separate `:jvm` Android process and shows `java.version`, or the crash report if the process dies. The game still does not launch.
- "Download Java" button and first-launch auto-download of Java 17 and 21 (`RuntimeSource`, `RuntimeDownloader`): HTTPS only, SHA-256 checked against `SHA256SUMS.txt`, then imported through the same checked importer. Auto-download runs once, only on an unmetered network. The bucket address in `RuntimeSource.BASE_URL` is still empty until the runtime bucket exists.
