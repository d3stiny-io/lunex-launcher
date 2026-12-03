// Lunex replacement for PojavLauncher's log.h (copied over it by fetch-pojavlauncher.sh).
// Same macros, but every line is also appended to the file named by LUNEX_NATIVE_LOG, so the
// native bridge's messages reach the diagnostics even when logcat is not captured.
#ifndef POJAVLAUNCHER_LOG_H
#define POJAVLAUNCHER_LOG_H

#include <android/log.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>

#ifndef TAG
#define TAG "jrelog"
#endif

#ifdef __cplusplus
extern "C" {
#endif

static inline void lunex_log(int prio, const char* tag, const char* fmt, ...) {
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(prio, tag, fmt, args);
    va_end(args);
    const char* path = getenv("LUNEX_NATIVE_LOG");
    if (path == NULL) return;
    FILE* f = fopen(path, "a");
    if (f == NULL) return;
    fprintf(f, "[%s] ", tag);
    va_start(args, fmt);
    vfprintf(f, fmt, args);
    va_end(args);
    fputc('\n', f);
    fclose(f);
}

#define LOGE(...) lunex_log(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGW(...) lunex_log(ANDROID_LOG_WARN,  TAG, __VA_ARGS__)
#define LOGI(...) lunex_log(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGD(...) lunex_log(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)

#ifdef __cplusplus
}
#endif

#endif
