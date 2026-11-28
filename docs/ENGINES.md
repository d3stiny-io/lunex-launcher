# Engine research

Findings are from the upstream repositories on 2026-11-28. Re-check before
relying on them.

## Horizon (horizon-rust/horizon)

- Exists and is public. Minecraft: Java Edition 26.3 rewritten in Rust.
- License: LGPL-3.0-or-later for original work; older merged code stays MIT.
- Platforms: Windows (x64, ARM64), macOS 12+, Linux x86-64.
- No Android build and no Android ARM64 release was found.
- Needs the user's own Minecraft install; it ships no game files.
- Graphics stack (Vulkan / wgpu) is not verified on Android.
- Lunex status: **Desktop Only**. No adapter is built, and Play is disabled.

## PojavLauncher lineage

- The original PojavLauncherTeam repository was archived on 2025-09-23 and
  names Amethyst-Android as its successor. Forks exist.
- Reuse is only acceptable file by file, with each license honoured.
- No Pojav code is included in Lunex today.
