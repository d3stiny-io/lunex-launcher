//! Loads a runtime's `libjvm.so`, starts a Java virtual machine in this
//! process, and reads `java.version` through JNI. The app calls this from a
//! separate process, so a JVM crash cannot take the launcher down.

use std::ffi::{c_void, CStr, CString};
use std::path::{Path, PathBuf};
use std::ptr;

use jni_sys::{
    jint, jstring, JNIEnv, JavaVM, JavaVMInitArgs, JavaVMOption, JNI_OK, JNI_VERSION_1_8,
};
use libloading::{Library, Symbol};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum JvmError {
    #[error("could not load the JVM library: {0}")]
    Load(String),
    #[error("the JVM library has no JNI_CreateJavaVM: {0}")]
    Symbol(String),
    #[error("the JVM did not start (code {0})")]
    Create(i32),
    #[error("a JNI call failed: {0}")]
    Call(&'static str),
    #[error("a path contains a NUL byte")]
    BadPath,
    #[error("{0}")]
    Game(String),
}

/// The folders that hold a runtime's native libraries. Java 9 and newer keep them in `lib` and
/// `lib/server`; Java 8 keeps them in `lib/<arch>` and `lib/<arch>/server`.
fn jdk_lib_dirs(java_home: &Path) -> Vec<PathBuf> {
    let lib = java_home.join("lib");
    [
        lib.join("aarch64"),
        lib.join("aarch64").join("server"),
        lib.clone(),
        lib.join("server"),
    ]
    .into_iter()
    .filter(|d| d.is_dir())
    .collect()
}

/// Adds the runtime's `lib` folders to the linker's search path, so the
/// `libnet.so` that `libnio.so` names is found by name. Bionic exports
/// `android_update_LD_LIBRARY_PATH` from libdl for this. A missing symbol is
/// skipped, and the preload above still runs.
#[cfg(target_os = "android")]
fn add_runtime_library_path(java_home: &Path) {
    use libloading::os::unix::{Library as RawLibrary, RTLD_NOW};
    use std::ffi::{c_char, CString};

    let Ok(dl) = (unsafe { RawLibrary::open(Some("libdl.so"), RTLD_NOW) }) else {
        return;
    };
    let Ok(sym) = (unsafe {
        dl.get::<unsafe extern "C" fn(*const c_char)>(b"android_update_LD_LIBRARY_PATH\0")
    }) else {
        std::mem::forget(dl);
        return;
    };
    let update = *sym;
    let dirs = jdk_lib_dirs(java_home)
        .iter()
        .map(|d| d.display().to_string())
        .collect::<Vec<_>>()
        .join(":");
    if let Ok(dirs) = CString::new(dirs) {
        // SAFETY: bionic copies the string, and it lives until this call returns.
        unsafe { update(dirs.as_ptr()) };
    }
    std::mem::forget(dl);
}

/// Android's linker searches only the app's own folders for a library's
/// dependencies, so the runtime's `lib/` folder is never searched. `libnio.so`
/// needs `libnet.so`, and `libnet.so` needs `libjava.so` and `libjvm.so`. Those
/// two are loaded once the VM has started, so this runs after that: it loads
/// `libnet.so`, then `libnio.so`, by full path with `RTLD_GLOBAL`, so the
/// JDK's own later load finds them by name. Handles stay open for the process.
/// Each result goes to the game log, with the linker's message on failure.
fn preload_jdk_natives(java_home: &Path) {
    #[cfg(unix)]
    {
        use libloading::os::unix::{Library as RawLibrary, RTLD_GLOBAL, RTLD_NOW};
        for name in ["libnet.so", "libnio.so"] {
            let Some(path) = jdk_lib_dirs(java_home)
                .into_iter()
                .map(|d| d.join(name))
                .find(|p| p.is_file())
            else {
                eprintln!("lunex: {name} is not in the runtime");
                continue;
            };
            // SAFETY: the path is a JDK library shipped in the runtime folder.
            match unsafe { RawLibrary::open(Some(path.as_os_str()), RTLD_NOW | RTLD_GLOBAL) } {
                Ok(lib) => {
                    eprintln!("lunex: preloaded {name}");
                    std::mem::forget(lib);
                }
                Err(e) => eprintln!("lunex: could not preload {name}: {e}"),
            }
        }
    }
    #[cfg(not(unix))]
    let _ = java_home;
}

type CreateVm = unsafe extern "system" fn(*mut *mut JavaVM, *mut *mut c_void, *mut c_void) -> jint;

/// Builds the JVM option strings for a test start. `java.home` points at the
/// runtime, and a crash report goes into `log_dir` instead of being lost.
fn test_options(java_home: &Path, log_dir: &Path) -> Result<Vec<CString>, JvmError> {
    let texts = [
        format!("-Djava.home={}", java_home.display()),
        format!("-XX:ErrorFile={}/hs_err.log", log_dir.display()),
        "-Xshare:off".to_string(),
        "-XX:+UseSerialGC".to_string(),
        "-Xmx64m".to_string(),
        // 8u ARM64 HotSpot assumes its generated code is within 128 MB of
        // libjvm.so (else: "Field too big for insn"). Keep every reservation
        // that is made before the code cache small, so it stays in reach.
        "-XX:CompressedClassSpaceSize=16m".to_string(),
        "-XX:MaxMetaspaceSize=64m".to_string(),
        "-XX:ReservedCodeCacheSize=32m".to_string(),
    ];
    texts
        .into_iter()
        .map(|t| CString::new(t).map_err(|_| JvmError::BadPath))
        .collect()
}

/// Starts a JVM from `libjvm`, returns the `java.version` property, and shuts
/// the JVM down again. A process can only start a JVM once cleanly, so callers
/// should use this once per process.
pub fn java_version(libjvm: &Path, java_home: &Path, log_dir: &Path) -> Result<String, JvmError> {
    let options = test_options(java_home, log_dir)?;
    let mut raw: Vec<JavaVMOption> = options
        .iter()
        .map(|o| JavaVMOption {
            optionString: o.as_ptr().cast_mut(),
            extraInfo: ptr::null_mut(),
        })
        .collect();
    // SAFETY: loading a library runs its initializers. The caller chooses the path.
    #[cfg(target_os = "android")]
    add_runtime_library_path(java_home);
    let lib = unsafe { Library::new(libjvm) }.map_err(|e| JvmError::Load(e.to_string()))?;
    // SAFETY: the symbol is a standard JNI entry point with this signature.
    let create: Symbol<CreateVm> =
        unsafe { lib.get(b"JNI_CreateJavaVM\0") }.map_err(|e| JvmError::Symbol(e.to_string()))?;

    let mut vm: *mut JavaVM = ptr::null_mut();
    let mut env: *mut c_void = ptr::null_mut();
    let mut args = JavaVMInitArgs {
        version: JNI_VERSION_1_8,
        nOptions: raw.len() as jint,
        options: raw.as_mut_ptr(),
        ignoreUnrecognized: 0,
    };
    // SAFETY: the pointers refer to valid locals, as JNI_CreateJavaVM expects.
    let code = unsafe {
        create(
            &mut vm,
            &mut env,
            (&mut args as *mut JavaVMInitArgs).cast::<c_void>(),
        )
    };
    if code != JNI_OK {
        return Err(JvmError::Create(code));
    }
    // SAFETY: the VM started above, so its environment and table are valid.
    let result = unsafe { read_java_version(env.cast::<JNIEnv>()) };
    // SAFETY: `vm` is the live VM created above; it is not used after this.
    unsafe {
        if let Some(destroy) = (**vm).DestroyJavaVM {
            destroy(vm);
        }
    }
    drop(lib);
    result
}

/// SAFETY: `env` must be a valid JNIEnv for a thread attached to a live VM.
unsafe fn read_java_version(env: *mut JNIEnv) -> Result<String, JvmError> {
    let table = &**env;
    let missing = |name| JvmError::Call(name);
    let find_class = table.FindClass.ok_or(missing("FindClass"))?;
    let get_static = table
        .GetStaticMethodID
        .ok_or(missing("GetStaticMethodID"))?;
    let call_static = table
        .CallStaticObjectMethod
        .ok_or(missing("CallStaticObjectMethod"))?;
    let new_string = table.NewStringUTF.ok_or(missing("NewStringUTF"))?;
    let get_chars = table
        .GetStringUTFChars
        .ok_or(missing("GetStringUTFChars"))?;
    let release = table
        .ReleaseStringUTFChars
        .ok_or(missing("ReleaseStringUTFChars"))?;
    let exception = table.ExceptionCheck.ok_or(missing("ExceptionCheck"))?;
    let failed = || exception(env) != 0;

    let class = find_class(env, c"java/lang/System".as_ptr());
    if class.is_null() || failed() {
        return Err(JvmError::Call("FindClass java/lang/System"));
    }
    let method = get_static(
        env,
        class,
        c"getProperty".as_ptr(),
        c"(Ljava/lang/String;)Ljava/lang/String;".as_ptr(),
    );
    if method.is_null() || failed() {
        return Err(JvmError::Call("GetStaticMethodID getProperty"));
    }
    let key = new_string(env, c"java.version".as_ptr());
    if key.is_null() || failed() {
        return Err(JvmError::Call("NewStringUTF"));
    }
    let value = call_static(env, class, method, key) as jstring;
    if value.is_null() || failed() {
        return Err(JvmError::Call("getProperty java.version"));
    }
    let chars = get_chars(env, value, ptr::null_mut());
    if chars.is_null() {
        return Err(JvmError::Call("GetStringUTFChars"));
    }
    let text = CStr::from_ptr(chars).to_string_lossy().into_owned();
    release(env, value, chars);
    Ok(text)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn java_8_and_newer_library_folders_are_both_found() {
        let root = std::env::temp_dir().join(format!("lunex-libdirs-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        std::fs::create_dir_all(root.join("java8/lib/aarch64/server")).unwrap();
        std::fs::create_dir_all(root.join("java17/lib/server")).unwrap();
        let eight = jdk_lib_dirs(&root.join("java8"));
        assert!(eight.contains(&root.join("java8/lib/aarch64")));
        assert!(eight.contains(&root.join("java8/lib/aarch64/server")));
        let seventeen = jdk_lib_dirs(&root.join("java17"));
        assert_eq!(
            seventeen,
            vec![root.join("java17/lib"), root.join("java17/lib/server")]
        );
        let _ = std::fs::remove_dir_all(&root);
    }

    /// Runs only when `LUNEX_TEST_LIBJVM` names a libjvm.so, so CI skips it.
    #[test]
    fn starts_a_jvm_and_reads_its_version() {
        let Ok(path) = std::env::var("LUNEX_TEST_LIBJVM") else {
            eprintln!("skipped: set LUNEX_TEST_LIBJVM to a libjvm.so to run this");
            return;
        };
        let home = Path::new(&path)
            .ancestors()
            .find(|p| p.join("release").exists())
            .expect("a runtime root with a release file");
        let logs = std::env::temp_dir();
        let version = java_version(Path::new(&path), home, &logs).expect("JVM should start");
        assert!(
            version.chars().next().is_some_and(|c| c.is_ascii_digit()),
            "unexpected version {version}"
        );
    }

    #[test]
    fn a_missing_library_is_reported() {
        assert!(matches!(
            java_version(
                Path::new("/definitely/not/libjvm.so"),
                Path::new("/definitely"),
                Path::new("/tmp")
            ),
            Err(JvmError::Load(_))
        ));
    }
}

#[cfg(test)]
mod option_tests {
    use super::*;

    #[test]
    fn options_name_the_runtime_and_the_crash_log() {
        let opts = test_options(Path::new("/rt/jdk"), Path::new("/logs")).unwrap();
        let texts: Vec<_> = opts.iter().map(|o| o.to_str().unwrap()).collect();
        assert!(texts.contains(&"-Djava.home=/rt/jdk"));
        assert!(texts.contains(&"-XX:ErrorFile=/logs/hs_err.log"));
    }

    #[test]
    fn reservations_stay_small_so_code_stays_in_branch_range() {
        let opts = test_options(Path::new("/rt/jdk"), Path::new("/logs")).unwrap();
        let texts: Vec<_> = opts.iter().map(|o| o.to_str().unwrap()).collect();
        assert!(texts.contains(&"-XX:CompressedClassSpaceSize=16m"));
        assert!(texts.contains(&"-XX:ReservedCodeCacheSize=32m"));
        assert!(!texts.contains(&"-Xint"));
    }

    #[test]
    fn a_nul_byte_in_a_path_is_rejected() {
        assert!(matches!(
            test_options(Path::new("/rt/\0x"), Path::new("/logs")),
            Err(JvmError::BadPath)
        ));
    }
}

/// What to run in the JVM: the launch command's JVM options, its main class and
/// its game arguments. The JVM keeps running until the game's threads exit.
#[derive(Debug, Clone)]
pub struct MainSpec {
    pub jvm_options: Vec<String>,
    pub main_class: String,
    pub program_args: Vec<String>,
}

#[cfg(unix)]
extern "C" {
    fn dup2(old_fd: i32, new_fd: i32) -> i32;
}

/// Sends this process's stdout and stderr to `log_file`, so the app can show
/// what the game printed. Only the game process calls this.
#[cfg(unix)]
fn redirect_output(log_file: &Path) -> Result<(), JvmError> {
    use std::os::unix::io::IntoRawFd;
    // Append, so lines the launcher wrote before the game started are kept.
    let file = std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(log_file)
        .map_err(|_| JvmError::BadPath)?;
    let fd = file.into_raw_fd();
    // SAFETY: both descriptors are open; fd 1 and 2 are this process's output.
    unsafe {
        if dup2(fd, 1) < 0 || dup2(fd, 2) < 0 {
            return Err(JvmError::Call("dup2"));
        }
    }
    Ok(())
}

/// The launch command writes `-cp <path>` as two entries. The JNI interface
/// does not read that form, so it becomes `-Djava.class.path=<path>`.
fn class_path_options(options: &[String]) -> Vec<String> {
    let mut out = Vec::with_capacity(options.len());
    let mut iter = options.iter();
    while let Some(opt) = iter.next() {
        if opt == "-cp" || opt == "-classpath" {
            if let Some(path) = iter.next() {
                out.push(format!("-Djava.class.path={path}"));
            }
        } else {
            out.push(opt.clone());
        }
    }
    out
}

/// Starts a JVM with `spec.jvm_options` and calls the game's `main`. Returns
/// when the game's non-daemon threads have ended. Output goes to `log_file`.
pub fn run_main(
    libjvm: &Path,
    java_home: &Path,
    log_file: &Path,
    spec: &MainSpec,
) -> Result<(), JvmError> {
    #[cfg(unix)]
    redirect_output(log_file)?;

    let mut texts: Vec<String> = vec![
        format!("-Djava.home={}", java_home.display()),
        format!(
            "-XX:ErrorFile={}/hs_err.log",
            log_file.parent().unwrap_or(Path::new(".")).display()
        ),
        "-XX:+UseSerialGC".to_string(),
        "-XX:ReservedCodeCacheSize=32m".to_string(),
        "-XX:CompressedClassSpaceSize=16m".to_string(),
    ];
    texts.extend(class_path_options(&spec.jvm_options));
    let options: Vec<CString> = texts
        .into_iter()
        .map(|t| CString::new(t).map_err(|_| JvmError::BadPath))
        .collect::<Result<_, _>>()?;
    let mut raw: Vec<JavaVMOption> = options
        .iter()
        .map(|o| JavaVMOption {
            optionString: o.as_ptr().cast_mut(),
            extraInfo: ptr::null_mut(),
        })
        .collect();

    // SAFETY: loading a library runs its initializers. The caller chooses the path.
    #[cfg(target_os = "android")]
    add_runtime_library_path(java_home);
    let lib = unsafe { Library::new(libjvm) }.map_err(|e| JvmError::Load(e.to_string()))?;
    // SAFETY: the symbol is a standard JNI entry point with this signature.
    let create: Symbol<CreateVm> =
        unsafe { lib.get(b"JNI_CreateJavaVM\0") }.map_err(|e| JvmError::Symbol(e.to_string()))?;
    let mut vm: *mut JavaVM = ptr::null_mut();
    let mut env: *mut c_void = ptr::null_mut();
    let mut args = JavaVMInitArgs {
        version: JNI_VERSION_1_8,
        nOptions: raw.len() as jint,
        options: raw.as_mut_ptr(),
        ignoreUnrecognized: 0,
    };
    // SAFETY: the pointers refer to valid locals, as JNI_CreateJavaVM expects.
    let code = unsafe {
        create(
            &mut vm,
            &mut env,
            (&mut args as *mut JavaVMInitArgs).cast::<c_void>(),
        )
    };
    if code != JNI_OK {
        return Err(JvmError::Create(code));
    }
    preload_jdk_natives(java_home);
    // SAFETY: the VM started above, so its environment and table are valid.
    let result = unsafe { call_main(env.cast::<JNIEnv>(), spec) };
    // SAFETY: `vm` is the live VM created above; it is not used after this.
    // DestroyJavaVM waits for the game's remaining non-daemon threads.
    unsafe {
        if let Some(destroy) = (**vm).DestroyJavaVM {
            destroy(vm);
        }
    }
    drop(lib);
    result
}

/// SAFETY: `env` must be a valid JNIEnv for a thread attached to a live VM.
unsafe fn call_main(env: *mut JNIEnv, spec: &MainSpec) -> Result<(), JvmError> {
    let table = &**env;
    let missing = |name| JvmError::Call(name);
    let find_class = table.FindClass.ok_or(missing("FindClass"))?;
    let get_static = table
        .GetStaticMethodID
        .ok_or(missing("GetStaticMethodID"))?;
    let call_static_void = table
        .CallStaticVoidMethod
        .ok_or(missing("CallStaticVoidMethod"))?;
    let new_string = table.NewStringUTF.ok_or(missing("NewStringUTF"))?;
    let new_array = table.NewObjectArray.ok_or(missing("NewObjectArray"))?;
    let set_element = table
        .SetObjectArrayElement
        .ok_or(missing("SetObjectArrayElement"))?;
    let exception_check = table.ExceptionCheck.ok_or(missing("ExceptionCheck"))?;
    let exception_describe = table
        .ExceptionDescribe
        .ok_or(missing("ExceptionDescribe"))?;
    let exception_clear = table.ExceptionClear.ok_or(missing("ExceptionClear"))?;

    let class_name =
        CString::new(spec.main_class.replace('.', "/")).map_err(|_| JvmError::BadPath)?;
    let class = find_class(env, class_name.as_ptr());
    if class.is_null() || exception_check(env) != 0 {
        exception_describe(env);
        exception_clear(env);
        return Err(JvmError::Game(format!(
            "could not find the main class {}",
            spec.main_class
        )));
    }
    let main = get_static(
        env,
        class,
        c"main".as_ptr(),
        c"([Ljava/lang/String;)V".as_ptr(),
    );
    if main.is_null() || exception_check(env) != 0 {
        exception_clear(env);
        return Err(JvmError::Game(
            "the main class has no main(String[]) method".to_string(),
        ));
    }

    let string_class = find_class(env, c"java/lang/String".as_ptr());
    if string_class.is_null() || exception_check(env) != 0 {
        exception_clear(env);
        return Err(JvmError::Call("FindClass java/lang/String"));
    }
    let array = new_array(
        env,
        spec.program_args.len() as jint,
        string_class,
        ptr::null_mut(),
    );
    if array.is_null() || exception_check(env) != 0 {
        exception_clear(env);
        return Err(JvmError::Call("NewObjectArray"));
    }
    for (i, arg) in spec.program_args.iter().enumerate() {
        let text = CString::new(arg.as_str()).map_err(|_| JvmError::BadPath)?;
        let value = new_string(env, text.as_ptr());
        if value.is_null() || exception_check(env) != 0 {
            exception_clear(env);
            return Err(JvmError::Call("NewStringUTF"));
        }
        set_element(env, array, i as jint, value);
    }

    call_static_void(env, class, main, array);
    if exception_check(env) != 0 {
        exception_describe(env);
        exception_clear(env);
        return Err(JvmError::Game(
            "the game stopped with an exception (see the log)".to_string(),
        ));
    }
    Ok(())
}
