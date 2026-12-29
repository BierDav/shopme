//! shopme's native storage: rocky behind one JSON call.
//!
//! Kotlin reaches [`store::dispatch`] through JNI on the JVM and Android and
//! through a C function on iOS. Every call blocks its thread; callers run
//! it on an IO dispatcher.
mod rendezvous;
mod schema;
mod store;

/// The JSON dispatcher behind both entry points; public for examples and tests.
pub use store::dispatch;

use std::ffi::{CStr, CString, c_char};

/// C entry point (iOS). Returns a string the caller frees with
/// [`shopme_free`].
///
/// # Safety
/// `request` must be a valid NUL-terminated UTF-8 string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn shopme_call(request: *const c_char) -> *mut c_char {
    let request = if request.is_null() {
        String::new()
    } else {
        // SAFETY: the caller passes a NUL-terminated string.
        unsafe { CStr::from_ptr(request) }
            .to_string_lossy()
            .into_owned()
    };
    let response = store::dispatch(&request);
    CString::new(response)
        .unwrap_or_else(|_| CString::from(c"{\"error\":\"response contained NUL\"}"))
        .into_raw()
}

/// Frees a string [`shopme_call`] returned.
///
/// # Safety
/// `response` must come from [`shopme_call`] and be freed once.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn shopme_free(response: *mut c_char) {
    if !response.is_null() {
        // SAFETY: allocated by `CString::into_raw` in `shopme_call`.
        drop(unsafe { CString::from_raw(response) });
    }
}

/// JNI entry point (JVM and Android): `at.quickme.shopme.storage.RockyNative.call`.
#[cfg(not(target_os = "ios"))]
#[unsafe(no_mangle)]
pub extern "system" fn Java_at_quickme_shopme_storage_RockyNative_call<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
    request: jni::objects::JString<'local>,
) -> jni::sys::jstring {
    let request: String = match env.get_string(&request) {
        Ok(request) => request.into(),
        Err(error) => return error_string(&mut env, &error.to_string()),
    };
    let response = store::dispatch(&request);
    match env.new_string(response) {
        Ok(response) => response.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[cfg(not(target_os = "ios"))]
fn error_string(env: &mut jni::JNIEnv<'_>, message: &str) -> jni::sys::jstring {
    let response = serde_json::json!({ "error": message }).to_string();
    env.new_string(response)
        .map(|response| response.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
