#!/usr/bin/env bash
# Fetches the pieces of PojavLauncher that Lunex builds on, at a pinned commit.
# Source: https://github.com/PojavLauncherTeam/PojavLauncher (LGPL-3.0). See docs/LICENSING.md.
set -euo pipefail

POJAV_REPO="https://github.com/PojavLauncherTeam/PojavLauncher"
POJAV_COMMIT="b12ad048157b3aa255d078c235dd4571e1900309"

root="$(cd "$(dirname "$0")/.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

git init -q "$tmp"
git -C "$tmp" remote add origin "$POJAV_REPO"
git -C "$tmp" fetch -q --depth 1 origin "$POJAV_COMMIT"
git -C "$tmp" checkout -q FETCH_HEAD

src="$tmp/app_pojavlauncher/src/main"
dst_jni="$root/android/app/src/main/cpp/pojavlauncher"
dst_glfw="$root/android/app/src/main/assets/glfw"

rm -rf "$dst_jni"
mkdir -p "$dst_jni" "$dst_glfw"
cp -r "$src/jni/." "$dst_jni/"
cp "$src/assets/components/lwjgl3/lwjgl-glfw-classes.jar" "$dst_glfw/"
cp "$tmp/LICENSE" "$dst_jni/PojavLauncher-LICENSE.txt"

# Lunex changes to the native bridge (see the comments in each file): logging to a file, and
# EGL functions resolved from libEGL itself so none is left NULL.
cp -r "$root/scripts/pojav-patch/." "$dst_jni/"
python3 - "$dst_jni/input_bridge_v3.c" <<'PY'
import sys
p = sys.argv[1]
s = open(p).read()
old = "if(pojav_environ->shouldUpdateMouse) {\n        pojav_environ->GLFW_invoke_CursorPos("
new = "if(pojav_environ->shouldUpdateMouse && pojav_environ->GLFW_invoke_CursorPos) {\n        pojav_environ->GLFW_invoke_CursorPos("
assert old in s, "pojavPumpEvents changed upstream"
open(p, "w").write(s.replace(old, new, 1))
PY

# GL4ES turns the game's desktop OpenGL into OpenGL ES. Packed into the APK by Gradle.
dst_libs="$root/android/app/third_party/jniLibs/arm64-v8a"
mkdir -p "$dst_libs"
cp "$src/jniLibs/arm64-v8a/libgl4es_114.so" "$dst_libs/"
# OpenAL Soft, which Minecraft's LWJGL loads for sound. Without it the game stops when it starts
# the sound engine.
cp "$src/jniLibs/arm64-v8a/libopenal.so" "$dst_libs/"

# The shipped jar's CallbackBridge predates the natives in input_bridge_v3.c.
# Replace that one class with Lunex's build (scripts/lwjgl-patch). Needs javac and jar (JDK 8+).
build="$(mktemp -d)"
trap 'rm -rf "$tmp" "$build"' EXIT
javac --release 8 -d "$build" "$root/scripts/lwjgl-patch/org/lwjgl/glfw/CallbackBridge.java"
jar uf "$(cd "$dst_glfw" && pwd)/lwjgl-glfw-classes.jar" -C "$build" org/lwjgl/glfw/CallbackBridge.class

sha256sum "$dst_glfw/lwjgl-glfw-classes.jar" "$dst_libs/libgl4es_114.so" "$dst_libs/libopenal.so"
echo "Fetched PojavLauncher $POJAV_COMMIT"
