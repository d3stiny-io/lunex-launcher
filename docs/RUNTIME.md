# Java runtime

Researched on 2026-11-29 from upstream READMEs. Re-check before relying on anything here.

## What Lunex needs

- A 64-bit ARM Java runtime for Android. OpenJDK 8, 17 and 21 cover Minecraft's needs.
- Mojang's version JSON names the Java major version a game needs. Versions without it are treated as Java 8.
- A runtime folder is accepted only if its `release` file names an ARM64 build and its `libjvm.so` and `libjli.so` are 64-bit ARM ELF files.
- Desktop Linux (glibc) builds are rejected, detected by `libjli.so` naming `libc.so.6`. Passing the check does not prove that a runtime starts.
- Version policy: Java 8 versions need exactly Java 8. Newer versions use the smallest runtime at or above the required major.

## Candidate sources

- Amethyst (AngelAuraMC/Amethyst-Android, LGPL-3.0) ships OpenJDK 8, 17 and 21 mobile ports for ARM64. Its runtimes are built in a separate repository whose CI artifacts are not stable release downloads.
- PojavLauncher and its OpenJDK build scripts are archived. Amethyst is the named successor.
- Lunex hosts no runtime and downloads none today.

## Options

1. Import: the user supplies a runtime archive, and Lunex validates and unpacks it.
2. Lunex builds the runtime in its own CI from the open build scripts and publishes hashed files for the app to download.
3. Bundle a runtime inside the APK.

**Chosen on 2026-11-29: option 1, import.**

## Import

- Accepts `.tar.xz`, `.tar.gz` and `.tar`. A `.zip` (such as a CI artifact) must be extracted first.
- `release` must be at the top of the archive or inside its only folder. Archives split into parts are not merged.
- The archive is unpacked into a staging folder. Unsafe paths, links leaving the runtime, special files and oversized archives are rejected.
- The class library must be present: `lib/modules`, or `lib/rt.jar` for Java 8. Pack200 (`rt.jar.pack`) is not supported.
- A runtime is installed as `files/runtime/java-<major>` and replaces one of the same major version only after every check passes.

## Not done yet

Nothing starts Java. Android does not let an app targeting API 29 or later execute programs from its writable storage, so `bin/java` cannot simply be run. The next step is to load the JVM libraries into a native process and confirm this on a device.

## Licensing

OpenJDK is listed by Amethyst as GPLv2 with the Classpath Exception. Check every redistributed component against `docs/LICENSING.md`, and keep source and notices available.
