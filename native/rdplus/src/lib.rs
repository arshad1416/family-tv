//! GPL-3.0-only RD+ resolver JNI boundary. No key is stored beyond a call.
mod discovery;
mod filename;
mod http;
mod names;
mod rd_plus;
#[cfg(test)]
mod test_server;
mod title_match;

use discovery::{Identity, Source};
use http::{Error, Result};
use jni::{
    JNIEnv,
    objects::{JClass, JObject, JString},
    sys::jstring,
};
use std::{
    cell::{Cell, RefCell},
    panic::{AssertUnwindSafe, catch_unwind},
    sync::Once,
};
const MAX_IDENTITY: usize = 16 * 1024;
const MAX_SELECTION: usize = 4 * 1024;
const MAX_KEY: usize = 512;

fn decode_json<T: serde::de::DeserializeOwned>(input: &str, limit: usize) -> Result<T> {
    if input.len() > limit {
        return Err(Error::InvalidResponse);
    }
    serde_json::from_str(input).map_err(|_| Error::InvalidResponse)
}
fn validate_key(key: &str) -> Result<()> {
    if !(16..=MAX_KEY).contains(&key.len()) || !key.bytes().all(|b| b.is_ascii_alphanumeric()) {
        return Err(Error::InvalidResponse);
    }
    Ok(())
}
fn error_json(error: Error) -> String {
    format!("{{\"ok\":false,\"code\":\"{}\"}}", error.code())
}
thread_local! {
    // Only this thread's current JNI scope may contain provider/key-bearing state.
    static SUPPRESS_PANIC_DIAGNOSTICS: Cell<bool> = const { Cell::new(false) };
}

fn forward_panic_diagnostic(previous_hook: impl FnOnce()) {
    if !SUPPRESS_PANIC_DIAGNOSTICS
        .try_with(Cell::get)
        .unwrap_or(false)
    {
        previous_hook();
    }
}

struct PanicDiagnosticScope(bool);
impl PanicDiagnosticScope {
    fn enter() -> Self {
        static INSTALL_HOOK: Once = Once::new();
        INSTALL_HOOK.call_once(|| {
            let previous = std::panic::take_hook();
            // catch_unwind runs after the hook. Never inspect, format, or forward a
            // panic payload inside JNI; outside it preserve the existing hook.
            std::panic::set_hook(Box::new(move |info| {
                forward_panic_diagnostic(|| previous(info));
            }));
        });
        Self(SUPPRESS_PANIC_DIAGNOSTICS.with(|suppressed| suppressed.replace(true)))
    }
}
impl Drop for PanicDiagnosticScope {
    fn drop(&mut self) {
        SUPPRESS_PANIC_DIAGNOSTICS.with(|suppressed| suppressed.set(self.0));
    }
}

fn safe_call(run: impl FnOnce() -> Result<String>) -> String {
    let _diagnostics = PanicDiagnosticScope::enter();
    match catch_unwind(AssertUnwindSafe(run)) {
        Ok(Ok(json)) => json,
        Ok(Err(error)) => error_json(error),
        Err(_) => error_json(Error::ProviderFailure),
    }
}
fn bounded_string(env: &mut JNIEnv<'_>, input: &JString<'_>, limit: usize) -> Result<String> {
    if input.is_null() {
        return Err(Error::InvalidResponse);
    }
    // Bound UTF-16 length before allocating a Rust copy, then bound UTF-8 bytes.
    let length = env
        .call_method(input, "length", "()I", &[])
        .and_then(|v| v.i())
        .map_err(|_| Error::InvalidResponse)?;
    if length < 0 || length as usize > limit {
        return Err(Error::InvalidResponse);
    }
    let value: String = env
        .get_string(input)
        .map_err(|_| Error::InvalidResponse)?
        .into();
    if value.len() > limit {
        return Err(Error::InvalidResponse);
    }
    Ok(value)
}
fn check_guard(env: &RefCell<&mut JNIEnv<'_>>, guard: &JObject<'_>) -> Result<()> {
    if guard.is_null() {
        return Err(Error::SessionChanged);
    }
    let mut env = env.borrow_mut();
    let valid = env
        .call_method(guard, "verify", "()Z", &[])
        .and_then(|value| value.z());
    // Never propagate a callback exception or its message through the native boundary.
    if env.exception_check().unwrap_or(true) {
        let _ = env.exception_clear();
        return Err(Error::SessionChanged);
    }
    if matches!(valid, Ok(true)) {
        Ok(())
    } else {
        Err(Error::SessionChanged)
    }
}
fn invoke(
    mut env: JNIEnv<'_>,
    identity: JString<'_>,
    selection: Option<JString<'_>>,
    api_key: JString<'_>,
    guard: JObject<'_>,
) -> jstring {
    let output = safe_call(|| {
        let identity: Identity = decode_json(
            &bounded_string(&mut env, &identity, MAX_IDENTITY)?,
            MAX_IDENTITY,
        )?;
        let api_key = bounded_string(&mut env, &api_key, MAX_KEY)?;
        validate_key(&api_key)?;
        if !discovery::valid_imdb(&identity.imdb)
            || identity.title.name.trim().is_empty()
            || identity.title.name.len() > 1024
            || (identity.title.show && (identity.season < 0 || identity.episode <= 0))
        {
            return Err(Error::InvalidResponse);
        }
        let source = selection
            .as_ref()
            .map(|s| {
                decode_json::<Source>(&bounded_string(&mut env, s, MAX_SELECTION)?, MAX_SELECTION)
            })
            .transpose()?;
        let env = RefCell::new(&mut env);
        let verify = || check_guard(&env, &guard);
        verify()?;
        match source {
            Some(source) => rd_plus::resolve_selection(&api_key, source, &identity, verify),
            None => rd_plus::list_json(&api_key, &identity, verify),
        }
    });
    // Clear argument-conversion exceptions before returning a fixed error envelope.
    if env.exception_check().unwrap_or(true) {
        let _ = env.exception_clear();
    }
    // Allocation failure cannot safely allocate a fallback; return JNI null in that case.
    env.new_string(output)
        .map(JString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_familytv_addon_rdplus_NativeResolver_list(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    identity: JString<'_>,
    api_key: JString<'_>,
    guard: JObject<'_>,
) -> jstring {
    invoke(env, identity, None, api_key, guard)
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_familytv_addon_rdplus_NativeResolver_resolve(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    identity: JString<'_>,
    selection: JString<'_>,
    api_key: JString<'_>,
    guard: JObject<'_>,
) -> jstring {
    invoke(env, identity, Some(selection), api_key, guard)
}
#[cfg(test)]
#[path = "bridge_tests.rs"]
mod bridge_tests;
