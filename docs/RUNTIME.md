# Java runtime

Researched on 2026-11-29 from upstream READMEs. Re-check before relying on anything here.

## What Lunex needs

- A 64-bit ARM Java runtime for Android. OpenJDK 8, 17 and 21 cover Minecraft's needs.
- Mojang's version JSON names the Java major version a game needs. Versions without it are treated as Java 8.
- A runtime folder is accepted only if its `release` file names an ARM64 build and its `libjvm.so` and `libjli.so` are 64-bit ARM ELF files.
- Version policy: Java 8 versions need exactly Java 8. Newer versions use the smallest runtime at or above the required major.

## Candidate sources

- Amethyst (AngelAuraMC/Amethyst-Android, LGPL-3.0) ships OpenJDK 8, 17 and 21 mobile ports for ARM64. Its runtimes are built in a separate repository whose CI artifacts are not stable release downloads.
- PojavLauncher and its OpenJDK build scripts are archived. Amethyst is the named successor.
- Lunex hosts no runtime and downloads none today.

## Options

1. Import: the user supplies a runtime archive, and Lunex validates and unpacks it.
2. Lunex builds the runtime in its own CI from the open build scripts and publishes hashed files for the app to download.
3. Bundle a runtime inside the APK.

No option is chosen yet.

## Licensing

OpenJDK is listed by Amethyst as GPLv2 with the Classpath Exception. Check every redistributed component against `docs/LICENSING.md`, and keep source and notices available.
