// Lunex replacement for PojavLauncher's egl_loader.c (copied over it by fetch-pojavlauncher.sh).
//
// The original asks eglGetProcAddress for every EGL function. Android is allowed to return NULL
// for the core EGL functions there, and on some drivers it does, which leaves a NULL function
// pointer that the bridge later calls (a SIGSEGV at address 0 on the render thread). This version
// resolves each function from libEGL itself first, falls back to eglGetProcAddress, and refuses
// to continue (with a log line naming the function) if one is still missing.
#include <stddef.h>
#include <stdlib.h>
#include <dlfcn.h>
#include "egl_loader.h"
#include "loader_dlopen.h"

#define TAG "egl_loader"
#include <log.h>

EGLBoolean (*eglMakeCurrent_p) (EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx);
EGLBoolean (*eglDestroyContext_p) (EGLDisplay dpy, EGLContext ctx);
EGLBoolean (*eglDestroySurface_p) (EGLDisplay dpy, EGLSurface surface);
EGLBoolean (*eglTerminate_p) (EGLDisplay dpy);
EGLBoolean (*eglReleaseThread_p) (void);
EGLContext (*eglGetCurrentContext_p) (void);
EGLDisplay (*eglGetDisplay_p) (NativeDisplayType display);
EGLBoolean (*eglInitialize_p) (EGLDisplay dpy, EGLint *major, EGLint *minor);
EGLBoolean (*eglChooseConfig_p) (EGLDisplay dpy, const EGLint *attrib_list, EGLConfig *configs, EGLint config_size, EGLint *num_config);
EGLBoolean (*eglGetConfigAttrib_p) (EGLDisplay dpy, EGLConfig config, EGLint attribute, EGLint *value);
EGLBoolean (*eglBindAPI_p) (EGLenum api);
EGLSurface (*eglCreatePbufferSurface_p) (EGLDisplay dpy, EGLConfig config, const EGLint *attrib_list);
EGLSurface (*eglCreateWindowSurface_p) (EGLDisplay dpy, EGLConfig config, NativeWindowType window, const EGLint *attrib_list);
EGLBoolean (*eglSwapBuffers_p) (EGLDisplay dpy, EGLSurface draw);
EGLint (*eglGetError_p) (void);
EGLContext (*eglCreateContext_p) (EGLDisplay dpy, EGLConfig config, EGLContext share_list, const EGLint *attrib_list);
EGLBoolean (*eglSwapInterval_p) (EGLDisplay dpy, EGLint interval);
EGLSurface (*eglGetCurrentSurface_p) (EGLint readdraw);
EGLBoolean (*eglQuerySurface_p)( 	EGLDisplay display,
                                           EGLSurface surface,
                                           EGLint attribute,
                                           EGLint * value);
__eglMustCastToProperFunctionPointerType (*eglGetProcAddress_p) (const char *procname);

static void* resolve(void* handle, const char* name, int* missing) {
    void* fn = dlsym(handle, name);
    if (fn == NULL && eglGetProcAddress_p != NULL) fn = (void*) eglGetProcAddress_p(name);
    if (fn == NULL) {
        LOGE("libEGL has no %s", name);
        (*missing)++;
    }
    return fn;
}

extern void lunex_install_crash_log(void);

bool dlsym_EGL() {
    lunex_install_crash_log();
    void* dl_handle = loader_dlopen(getenv("POJAVEXEC_EGL"),"libEGL.so", RTLD_LOCAL|RTLD_LAZY);
    if(dl_handle == NULL) {
        LOGE("could not open libEGL.so");
        return false;
    }
    eglGetProcAddress_p = dlsym(dl_handle, "eglGetProcAddress");
    if(eglGetProcAddress_p == NULL) {
        LOGE("libEGL has no eglGetProcAddress: %s", dlerror());
        return false;
    }
    int missing = 0;
#define LOAD(name) name##_p = resolve(dl_handle, #name, &missing)
    LOAD(eglBindAPI);
    LOAD(eglChooseConfig);
    LOAD(eglCreateContext);
    LOAD(eglCreatePbufferSurface);
    LOAD(eglCreateWindowSurface);
    LOAD(eglDestroyContext);
    LOAD(eglDestroySurface);
    LOAD(eglGetConfigAttrib);
    LOAD(eglGetCurrentContext);
    LOAD(eglGetDisplay);
    LOAD(eglGetError);
    LOAD(eglInitialize);
    LOAD(eglMakeCurrent);
    LOAD(eglSwapBuffers);
    LOAD(eglReleaseThread);
    LOAD(eglSwapInterval);
    LOAD(eglTerminate);
    LOAD(eglGetCurrentSurface);
    LOAD(eglQuerySurface);
#undef LOAD
    if (missing > 0) {
        LOGE("%d EGL functions could not be found; the graphics bridge cannot start", missing);
        return false;
    }
    LOGI("libEGL functions resolved");
    return true;
}
