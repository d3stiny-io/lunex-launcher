# Licensing

Lunex is licensed under **LGPL-3.0-or-later** (decision recorded 2026-11-29).
`LICENSE` holds the LGPL text and `COPYING` the GPL text it builds on.

## Third-party audit

| Upstream | License | Used in Lunex today? |
| --- | --- | --- |
| PojavLauncher (archived) | LGPL-3.0 (checked: its `LICENSE`) | Yes: prebuilt Android libraries, see below |
| GL4ES | MIT (checked: `LICENSE` of PojavLauncherTeam/gl4es and ptitSeb/gl4es) | Yes: `libgl4es_114.so`, fetched at build time, see below |
| OpenAL Soft (PojavLauncher's prebuilt `libopenal.so`) | LGPL-2.0-or-later upstream; not yet checked against PojavLauncher's build, verify before a release | Yes: `libopenal.so`, fetched at build time, see below |
| OpenJDK (Android ports) | GPLv2 with Classpath Exception (per listing) | No |
| LWJGL3 | BSD-3-Clause (checked: `LICENSE.md` of PojavLauncherTeam/lwjgl3) | Yes: Android native libraries, see below |
| LWJGLX | unknown (per listing) | No |
| bhook | MIT (per listing) | No |
| Horizon | LGPL-3.0-or-later (some MIT legacy) | No |

Rows marked "per listing" come from an aggregator page and must be checked
against each upstream repository before anything is bundled. Anything added
later keeps its own license and notices.

Rust crates used by the JVM host (license from each crate's metadata):
`libloading` 0.8 is ISC, `jni-sys` 0.3 is MIT OR Apache-2.0.

Minecraft game files are never redistributed. Bedrock and Cinnabar are not
bundled.

## Bundled Android libraries (arm64-v8a)

Stored in `android/app/third_party/jniLibs/arm64-v8a/` and packed into the APK.
All five are aarch64 and need only Android's own `libc.so`, `libdl.so` and `libm.so`.
Source: PojavLauncherTeam/PojavLauncher, branch `v3_openjdk`, commit
`b12ad048157b3aa255d078c235dd4571e1900309`, path `app_pojavlauncher/src/main/jniLibs/arm64-v8a/`.
Their LWJGL libraries are built from PojavLauncherTeam/lwjgl3 (BSD-3-Clause).
The source for the Pojav build is public in those two repositories.

| File | SHA-256 | License |
| --- | --- | --- |
| liblwjgl.so | 7cd38e1550505f47a941476a8ba8be0e2341822d1d66309fc7c8afb8b6ab5c37 | BSD-3-Clause (LWJGL) |
| liblwjgl_opengl.so | 2e5b83ed440507a928306f955db73d48261a33d55f131d665df329ecb7b664e7 | BSD-3-Clause (LWJGL) |
| liblwjgl_stb.so | fbc9fb88310268f14150734a360c4e1839bd2bf81245d67b2bd4b38e63f43c46 | BSD-3-Clause (LWJGL; stb is public domain or MIT) |
| liblwjgl_tinyfd.so | 0da99be886e3b7f22f36616ea3425a512cf5ebdeceb40ff250ef1efb427d7f43 | BSD-3-Clause (LWJGL; tinyfiledialogs is zlib) |
| libjnidispatch.so | 95fd6129757ceae73472b014c0c7e23a27a193adc4c355693706998aa4757be8 | JNA project license (LGPL-2.1-or-later or Apache-2.0; not yet checked upstream) |

## Fetched at build time

`scripts/fetch-pojavlauncher.sh` downloads these from PojavLauncher commit
`b12ad048157b3aa255d078c235dd4571e1900309` when CI or a developer builds. They are not committed.

| What | Where it goes | License |
| --- | --- | --- |
| `libgl4es_114.so` (GL4ES 1.1.4) | `android/app/third_party/jniLibs/arm64-v8a/` | MIT |
| `libopenal.so` (OpenAL Soft, game sound) | `android/app/third_party/jniLibs/arm64-v8a/` | LGPL-2.0-or-later upstream, see the audit above |
| `lwjgl-glfw-classes.jar` (its `CallbackBridge` class is replaced by `scripts/lwjgl-patch`) | `android/app/src/main/assets/glfw/` | LGPL-3.0 (PojavLauncher) |
| `jni/` C sources, built into `libpojavexec.so` by CMake | `android/app/src/main/cpp/pojavlauncher/` | LGPL-3.0 (PojavLauncher) |

## Runtime and renderer candidates (researched 2026-11-29)

Taken from the Amethyst README. Verify each entry against its upstream before bundling.

| Component | License as listed | Used in Lunex today? |
| --- | --- | --- |
| Amethyst Android | LGPL-3.0 | No |
| OpenJDK mobile ports | GPLv2 with Classpath Exception | No |
| LWJGL3 | BSD-3-Clause | No |
| GL4ES | MIT | No |
| MobileGlues | LGPL-2.1 | No |
| Mesa 3D | MIT | No |
| OpenAL Soft | GPLv2 (check upstream terms) | No |
| bhook | MIT | No |
| ANGLE | "All Rights Reserved" (check upstream) | No |

## Rust libraries used by the runtime importer

| Component | License | Used in Lunex today? |
| --- | --- | --- |
| tar, flate2, xz2, lzma-sys | MIT or Apache-2.0 | Yes |
| liblzma (XZ Utils, built into the app by lzma-sys) | Public domain | Yes |
