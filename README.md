# Lunex Launcher

An open-source, Rust-powered Android launcher for Minecraft Java Edition and
compatible independent implementations.

> **Status: pre-alpha foundation.** There is no installable APK yet and no
> playable game. Nothing here should be read as a working launcher.

## What exists today

| Component | State |
| --- | --- |
| Cargo workspace | Done |
| Engine provider API (compatibility labels, provider trait) | Done, unit tested |
| Provider manifest parser and validator | Done, unit tested |
| Compatibility checker | Done, unit tested |
| Android app skeleton (welcome screen, Microsoft sign-in Coming Soon) | Debug build via CI, not released |
| Landscape UI and virtual mouse test pad | Done in the launcher, not connected to a game |
| Version list (real Mojang metadata, parsed in Rust) | Browse only, install not started |
| Client JAR download, SHA-1 verification (Rust), queue, cancel, retry | Implemented, not yet tested on a device |
| Home launch bar, account manager UI, launch-readiness checks (Rust) | Implemented; launching stays blocked until runtime, graphics and sign-in exist |
| Installation manager | Not started |
| Minecraft Java launching on Android | Not started, unverified |
| JNI bridge (Rust library loaded by the app, arm64 only) | Built in CI, not yet verified on a device |
| Horizon (Rust engine) | Researched: desktop only, no Android build |
| Microsoft sign-in | **Coming Soon** (no fake login) |

## Engine categories

1. Original Minecraft Java Edition (primary target)
2. Rust-based Java-compatible implementations (experimental)
3. Community Rust implementations (extensible, manifest based)

Bedrock is out of scope for v1.0.0.

## Build and test

    cargo test --workspace

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Licensing](docs/LICENSING.md)
- [Contributing](CONTRIBUTING.md) / [Security](SECURITY.md) / [Changelog](CHANGELOG.md)

## License

LGPL-3.0-or-later. See [LICENSE](LICENSE) and [docs/LICENSING.md](docs/LICENSING.md).

Copyright (C) 2026 d3stiny-io

## License

LGPL-3.0-or-later. See `LICENSE` and `COPYING`.

## Download

- Stable and pre-releases: https://github.com/d3stiny-io/lunex-launcher/releases
- Latest development build (debug-signed): https://github.com/d3stiny-io/lunex-launcher/releases/tag/dev-latest

Android 8.0+ on an ARM64 device. Releases ship a plain .apk with a .sha256 file.
