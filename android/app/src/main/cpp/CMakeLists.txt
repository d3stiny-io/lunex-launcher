# Builds libpojavexec.so from PojavLauncher's native sources, which
# scripts/fetch-pojavlauncher.sh places in pojavlauncher/. The source list
# matches PojavLauncher's jni/Android.mk for the pojavexec module.
cmake_minimum_required(VERSION 3.22)
project(pojavexec C)

set(POJAV "${CMAKE_CURRENT_SOURCE_DIR}/pojavlauncher")

if(NOT EXISTS "${POJAV}/utils.c")
    message(FATAL_ERROR "PojavLauncher sources missing. Run scripts/fetch-pojavlauncher.sh first.")
endif()

add_library(pojavexec SHARED
    ${POJAV}/bigcoreaffinity.c
    ${POJAV}/egl_bridge.c
    ${POJAV}/ctxbridges/loader_dlopen.c
    ${POJAV}/ctxbridges/gl_bridge.c
    ${POJAV}/ctxbridges/osm_bridge.c
    ${POJAV}/ctxbridges/egl_loader.c
    ${POJAV}/ctxbridges/osmesa_loader.c
    ${POJAV}/ctxbridges/swap_interval_no_egl.c
    ${POJAV}/environ/environ.c
    ${POJAV}/jvm_hooks/emui_iterator_fix_hook.c
    ${POJAV}/jvm_hooks/java_exec_hooks.c
    ${POJAV}/jvm_hooks/lwjgl_dlopen_hook.c
    ${POJAV}/input_bridge_v3.c
    ${POJAV}/jre_launcher.c
    ${POJAV}/utils.c
    ${POJAV}/stdio_is.c
    ${POJAV}/driver_helper/nsbypass.c
    ${POJAV}/lunex_crash.c
)

target_include_directories(pojavexec PRIVATE "${POJAV}")
target_compile_definitions(pojavexec PRIVATE ADRENO_POSSIBLE)
target_link_libraries(pojavexec PRIVATE log dl android EGL GLESv2)
