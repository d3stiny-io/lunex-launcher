//! Spike: loads a runtime's `libjvm.so`, starts a Java virtual machine in this
//! process, and reads `java.version` through JNI. Nothing in the app calls this
//! yet; it only checks that a runtime can be started from native code.

use std::ffi::{c_void, CStr};
use std::path::Path;
use std::ptr;

use jni_sys::{jint, jstring, JNIEnv, JavaVM, JavaVMInitArgs, JNI_OK, JNI_VERSION_1_8};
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
}

type CreateVm = unsafe extern "system" fn(*mut *mut JavaVM, *mut *mut c_void, *mut c_void) -> jint;

/// Starts a JVM from `libjvm`, returns the `java.version` property, and shuts
/// the JVM down again. A process can only start a JVM once cleanly, so callers
/// should use this once per process.
pub fn java_version(libjvm: &Path) -> Result<String, JvmError> {
    // SAFETY: loading a library runs its initializers. The caller chooses the path.
    let lib = unsafe { Library::new(libjvm) }.map_err(|e| JvmError::Load(e.to_string()))?;
    // SAFETY: the symbol is a standard JNI entry point with this signature.
    let create: Symbol<CreateVm> =
        unsafe { lib.get(b"JNI_CreateJavaVM\0") }.map_err(|e| JvmError::Symbol(e.to_string()))?;

    let mut vm: *mut JavaVM = ptr::null_mut();
    let mut env: *mut c_void = ptr::null_mut();
    let mut args = JavaVMInitArgs {
        version: JNI_VERSION_1_8,
        nOptions: 0,
        options: ptr::null_mut(),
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
        let version = java_version(Path::new(&path)).expect("JVM should start");
        assert!(version.starts_with("17"), "unexpected version {version}");
    }

    #[test]
    fn a_missing_library_is_reported() {
        assert!(matches!(
            java_version(Path::new("/definitely/not/libjvm.so")),
            Err(JvmError::Load(_))
        ));
    }
}
