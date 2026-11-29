//! Loads a runtime's `libjvm.so`, starts a Java virtual machine in this
//! process, and reads `java.version` through JNI. The app calls this from a
//! separate process, so a JVM crash cannot take the launcher down.

use std::ffi::{c_void, CStr, CString};
use std::path::Path;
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
