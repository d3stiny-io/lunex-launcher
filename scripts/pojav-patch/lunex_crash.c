// Lunex addition: when the game crashes inside the native bridge, the graphics driver or gl4es,
// write where (module + offset, with a short stack walk) to the native log before the normal
// crash handling continues. Installed after the JVM has set up its own handlers, and it always
// passes the signal on to them, so JVM behaviour (implicit null checks etc.) is unchanged.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <signal.h>
#include <stdint.h>
#include <string.h>
#include <ucontext.h>

#define TAG "lunex_crash"
#include <log.h>

static struct sigaction old_segv, old_bus, old_abrt;
static volatile int installed = 0;

static void describe(const char* what, uintptr_t addr) {
    Dl_info info;
    if (addr != 0 && dladdr((void*) addr, &info) && info.dli_fname != NULL) {
        uintptr_t base = (uintptr_t) info.dli_fbase;
        const char* sym = info.dli_sname != NULL ? info.dli_sname : "?";
        LOGE("  %s = %p  %s+0x%lx  (%s)", what, (void*) addr, info.dli_fname,
             (unsigned long) (addr - base), sym);
    } else {
        LOGE("  %s = %p  (unknown module)", what, (void*) addr);
    }
}

static int interesting(uintptr_t pc, uintptr_t lr) {
    if (pc == 0) return 1;
    Dl_info info;
    uintptr_t addrs[2] = { pc, lr };
    for (int i = 0; i < 2; i++) {
        if (addrs[i] != 0 && dladdr((void*) addrs[i], &info) && info.dli_fname != NULL) {
            if (strstr(info.dli_fname, "libpojavexec") || strstr(info.dli_fname, "libgl4es") ||
                strstr(info.dli_fname, "libEGL") || strstr(info.dli_fname, "libGLES"))
                return 1;
        }
    }
    return 0;
}

static void handler(int sig, siginfo_t* si, void* ctx) {
    ucontext_t* uc = (ucontext_t*) ctx;
#if defined(__aarch64__)
    uintptr_t pc = (uintptr_t) uc->uc_mcontext.pc;
    uintptr_t lr = (uintptr_t) uc->uc_mcontext.regs[30];
    uintptr_t fp = (uintptr_t) uc->uc_mcontext.regs[29];
    if (interesting(pc, lr)) {
        LOGE("signal %d, fault address %p", sig, si->si_addr);
        describe("pc", pc);
        describe("lr", lr);
        LOGE("  x0=%p x1=%p x2=%p x8=%p", (void*) uc->uc_mcontext.regs[0],
             (void*) uc->uc_mcontext.regs[1], (void*) uc->uc_mcontext.regs[2],
             (void*) uc->uc_mcontext.regs[8]);
        for (int i = 0; i < 12 && fp != 0 && (fp & 7) == 0; i++) {
            uintptr_t* frame = (uintptr_t*) fp;
            describe("caller", frame[1]);
            if (frame[0] <= fp) break;
            fp = frame[0];
        }
    }
#else
    (void) uc;
#endif
    struct sigaction* old = sig == SIGSEGV ? &old_segv : sig == SIGBUS ? &old_bus : &old_abrt;
    if (old->sa_flags & SA_SIGINFO) {
        if (old->sa_sigaction != NULL) old->sa_sigaction(sig, si, ctx);
    } else if (old->sa_handler != SIG_DFL && old->sa_handler != SIG_IGN && old->sa_handler != NULL) {
        old->sa_handler(sig);
        return;
    }
    // No earlier handler took it: restore the default and re-raise so the process still dies normally.
    signal(sig, SIG_DFL);
    raise(sig);
}

void lunex_install_crash_log(void) {
    if (installed) return;
    installed = 1;
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = handler;
    sa.sa_flags = SA_SIGINFO | SA_ONSTACK;
    sigemptyset(&sa.sa_mask);
    sigaction(SIGSEGV, &sa, &old_segv);
    sigaction(SIGBUS, &sa, &old_bus);
    sigaction(SIGABRT, &sa, &old_abrt);
    LOGI("crash log installed");
}
