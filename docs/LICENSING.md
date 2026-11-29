# Licensing

Lunex is licensed under **LGPL-3.0-or-later** (decision recorded 2026-11-29).
`LICENSE` holds the LGPL text and `COPYING` the GPL text it builds on.

## Third-party audit

| Upstream | License | Used in Lunex today? |
| --- | --- | --- |
| PojavLauncher (archived) | LGPL-3.0 | No |
| GL4ES | MIT (per third-party listing) | No |
| OpenJDK (Android ports) | GPLv2 with Classpath Exception (per listing) | No |
| LWJGL3 | BSD-3-Clause (per listing) | No |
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
