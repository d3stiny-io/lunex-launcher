# Architecture

Kotlin and Jetpack Compose own the Android app: lifecycle, UI, permissions
and native library loading. Rust owns the launcher core and talks to Kotlin
through JNI.

## Current crates

- `engine-provider-api`: `CompatibilityStatus`, `EngineCategory`,
  `DeviceInfo` and the `EngineProvider` trait.
- `manifest-parser`: provider manifest schema and strict validation
  (https only, SHA-256 checksum, known ABIs, license required).
- `compatibility-checker`: device versus manifest checks. Hard mismatches
  (ABI, Android API) override any status a manifest claims.
- `runtime-check`: validates installed Java runtimes and picks one.
- `runtime-importer`: unpacks a user-supplied runtime archive safely.

Play is only allowed for engines whose status is `AndroidSupported` or
`Arm64Supported`.

Further crates are added only when they have real code.
