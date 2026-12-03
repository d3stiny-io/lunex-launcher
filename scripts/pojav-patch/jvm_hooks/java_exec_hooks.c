//
// Created by maks on 05.01.2025.
//

#include "jvm_hooks.h"
#include <libgen.h>
#include <string.h>
#include <stdlib.h>
#include <dlfcn.h>

#include "environ/environ.h"
#include "utils.h"

#define TAG "exec_hooks"
#include <log.h>

static jint (*orig_ProcessImpl_forkAndExec)(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream);

// Turn a C-style string into a Java byte array
static jbyteArray stringToBytes(JNIEnv *env, const char* string) {
    const jsize string_data_len = (jsize)(strlen(string) + 1);
    jbyteArray result = (*env)->NewByteArray(env, (jsize)string_data_len);
    (*env)->SetByteArrayRegion(env, result, 0, (jsize)string_data_len, (const jbyte*) string);
    return result;
}

// Replace the env block with the one that has the desired LD_LIBRARY_PATH/PATH.
// (Due to my laziness this ignores the current contents of the block)
static void replaceLibPathInEnvBlock(JNIEnv *env, jbyteArray* envBlock, jint* envc, const char* directory) {
    static bool env_block_replacement_warning = false;
    if(*envBlock != NULL && !env_block_replacement_warning) {
        printf("exec_hooks WARN: replaceLibPathInEnvBlock does not preserve original env. Please notify PojavLauncherTeam if you need that feature\n");
        env_block_replacement_warning = true;
    }
    char envStr[1024];
    jsize new_envl = snprintf(envStr, sizeof(envStr) / sizeof(char), "LD_LIBRARY_PATH=%s%cPATH=%s", directory, 0 ,directory) + 1;
    jbyteArray newBlock = (*env)->NewByteArray(env, new_envl);
    (*env)->SetByteArrayRegion(env, newBlock, 0, new_envl, (jbyte*) envStr);
    *envBlock = newBlock;
    *envc = 2;
}

/**
 * Hooked version of java.lang.UNIXProcess.forkAndExec()
 * which is used to handle the "open" command and "ffmpeg" invocations
 */
static jint hooked_ProcessImpl_forkAndExec(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream) {
    const char *pProg = (char *)((*env)->GetByteArrayElements(env, prog, NULL));
    const char* pProgBaseName = basename(pProg);
    const size_t basename_len = strlen(pProgBaseName);
    char prog_basename[basename_len];
    memcpy(&prog_basename, pProgBaseName, basename_len + 1);
    (*env)->ReleaseByteArrayElements(env, prog, (jbyte *)pProg, 0);

    if(strcmp(prog_basename, "xdg-open") == 0) {
        // When invoking xdg-open, send the open URL into Android
        Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(env, NULL, CLIPBOARD_OPEN, argBlock);
        return 0;
    }else if(strcmp(prog_basename, "ffmpeg") == 0) {
        // When invoking ffmpeg, always replace the program path with the path to ffmpeg from the plugin.
        // This allows us to replace the executable name, which is needed because android doesn't allow
        // us to put files that don't start with "lib" and end with ".so" into folders that we can execute
        // from

        // Also add LD_LIBRARY_PATH and PATH for the lib in order to override the ones from the launcher, since
        // they may interfere with ffmpeg dependencies.
        const char* ffmpeg_path = getenv("POJAV_FFMPEG_PATH");
        if(ffmpeg_path != NULL) {
            replaceLibPathInEnvBlock(env, &envBlock, &envc, dirname(ffmpeg_path));
            prog = stringToBytes(env, ffmpeg_path);
        }
    }
    return orig_ProcessImpl_forkAndExec(env, process, mode, helperpath, prog, argBlock, argc, envBlock, envc, dir, std_fds, redirectErrorStream);
}

// Lunex replacement for the original hookExec().
//
// The original chose between java.lang.UNIXProcess (Java 8) and java.lang.ProcessImpl (9+) by
// which JNI symbol dlsym(RTLD_DEFAULT) could see, and ignored a failed RegisterNatives. On a
// Java 8 runtime that picked ProcessImpl, left a NoSuchMethodError pending, and the next
// System.loadLibrary() (GLFW's) threw it. Choose the class by which one has the native method,
// find the original function in libjava itself, and never leave an exception behind.
static void* find_in_java(const char* symbol) {
    void* fn = dlsym(RTLD_DEFAULT, symbol);
    if (fn != NULL) return fn;
    void* libjava = dlopen("libjava.so", RTLD_NOLOAD | RTLD_LAZY);
    if (libjava != NULL) fn = dlsym(libjava, symbol);
    return fn;
}

void hookExec(JNIEnv *env) {
    static const struct { const char* cls; const char* symbol; } candidates[] = {
        { "java/lang/UNIXProcess", "Java_java_lang_UNIXProcess_forkAndExec" },
        { "java/lang/ProcessImpl", "Java_java_lang_ProcessImpl_forkAndExec" },
    };
    JNINativeMethod methods[] = {
        {"forkAndExec", "(I[B[B[BI[BI[B[IZ)I", (void *)&hooked_ProcessImpl_forkAndExec}
    };
    for (int i = 0; i < 2; i++) {
        void* orig = find_in_java(candidates[i].symbol);
        jclass hookClass = (*env)->FindClass(env, candidates[i].cls);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        if (orig == NULL || hookClass == NULL) continue;
        orig_ProcessImpl_forkAndExec = orig;
        if ((*env)->RegisterNatives(env, hookClass, methods, 1) == 0) {
            LOGI("hooked %s.forkAndExec", candidates[i].cls);
            return;
        }
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        LOGW("could not hook %s.forkAndExec, trying the next class", candidates[i].cls);
        orig_ProcessImpl_forkAndExec = NULL;
    }
    // Starting other programs still works without the hook; only xdg-open/ffmpeg redirection is lost.
    LOGW("forkAndExec was not hooked");
}
