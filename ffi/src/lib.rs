use modem_status_core::engine::ModemEngine;
use modem_status_core::matcher::PlatformEnv;
use modem_status_core::model::ModemSnapshot;
use modem_status_core::profile::{Profile, ProfileStore};
use modem_status_core::providers::{self, quectel_at};
use std::ffi::{CStr, CString};
use std::os::raw::c_char;
use std::sync::{Mutex, OnceLock};

static GLOBAL_ENGINE: OnceLock<Mutex<ModemEngine>> = OnceLock::new();

fn global_engine() -> &'static Mutex<ModemEngine> {
    GLOBAL_ENGINE.get_or_init(|| Mutex::new(ModemEngine::new()))
}

fn cstr_to_str<'a>(ptr: *const c_char) -> &'a str {
    if ptr.is_null() {
        return "";
    }
    unsafe { CStr::from_ptr(ptr) }.to_str().unwrap_or("")
}

fn into_c_string(s: String) -> *mut c_char {
    CString::new(s)
        .unwrap_or_else(|_| CString::new("{}").unwrap())
        .into_raw()
}

pub fn providers_json_impl() -> String {
    serde_json::to_string(&providers::all_metas()).unwrap_or_else(|_| "[]".to_string())
}

pub fn poll_best_json_impl(engine: &mut ModemEngine, profiles_json: &str, env_json: &str) -> String {
    let profiles: Vec<Profile> = serde_json::from_str::<ProfileStore>(profiles_json)
        .map(|s| s.profiles)
        .or_else(|_| serde_json::from_str::<Vec<Profile>>(profiles_json))
        .unwrap_or_default();
    let env: PlatformEnv = serde_json::from_str(env_json).unwrap_or_default();
    let outcome = engine.poll_best(&profiles, &env);
    serde_json::to_string(&outcome).unwrap_or_else(|_| "{}".to_string())
}

pub fn poll_profile_json_impl(engine: &mut ModemEngine, profile_json: &str, env_json: &str) -> String {
    let snap = match serde_json::from_str::<Profile>(profile_json) {
        Ok(prof) => {
            let env: PlatformEnv = serde_json::from_str(env_json).unwrap_or_default();
            engine.poll_profile(&prof, &env)
        }
        Err(e) => ModemSnapshot::error("Modem Status", format!("Invalid profile: {e}")),
    };
    serde_json::to_string(&snap).unwrap_or_else(|_| "{}".to_string())
}

pub fn parse_quectel_at_json_impl(device: &str, qeng: &str, qcainfo: &str, cops: &str) -> String {
    let snap = quectel_at::parse_at(device, qeng, qcainfo, cops);
    serde_json::to_string(&snap).unwrap_or_else(|_| "{}".to_string())
}

// --- Thin C-ABI (used by macOS Swift and future Windows C#/Win32) ---

#[no_mangle]
pub extern "C" fn ms_providers_json() -> *mut c_char {
    into_c_string(providers_json_impl())
}

#[no_mangle]
pub extern "C" fn ms_poll_best_json(
    profiles_json: *const c_char,
    env_json: *const c_char,
) -> *mut c_char {
    let mut eng = global_engine().lock().unwrap_or_else(|e| e.into_inner());
    into_c_string(poll_best_json_impl(
        &mut eng,
        cstr_to_str(profiles_json),
        cstr_to_str(env_json),
    ))
}

#[no_mangle]
pub extern "C" fn ms_poll_profile_json(
    profile_json: *const c_char,
    env_json: *const c_char,
) -> *mut c_char {
    let mut eng = global_engine().lock().unwrap_or_else(|e| e.into_inner());
    into_c_string(poll_profile_json_impl(
        &mut eng,
        cstr_to_str(profile_json),
        cstr_to_str(env_json),
    ))
}

#[no_mangle]
pub extern "C" fn ms_parse_quectel_at_json(
    device: *const c_char,
    qeng: *const c_char,
    qcainfo: *const c_char,
    cops: *const c_char,
) -> *mut c_char {
    into_c_string(parse_quectel_at_json_impl(
        cstr_to_str(device),
        cstr_to_str(qeng),
        cstr_to_str(qcainfo),
        cstr_to_str(cops),
    ))
}

#[no_mangle]
pub extern "C" fn ms_string_free(ptr: *mut c_char) {
    if !ptr.is_null() {
        unsafe {
            let _ = CString::from_raw(ptr);
        }
    }
}

// --- Android JNI Bridge (tech.bitzero.modemstatus.NativeCore) ---

#[cfg(target_os = "android")]
mod android_jni {
    use super::*;
    use jni::objects::{JClass, JString};
    use jni::sys::jstring;
    use jni::JNIEnv;

    fn jstr(env: &mut JNIEnv, s: JString) -> String {
        if s.is_null() {
            return String::new();
        }
        env.get_string(&s).map(|v| v.into()).unwrap_or_default()
    }

    fn to_jstring(env: &mut JNIEnv, s: String) -> jstring {
        env.new_string(s)
            .map(|js| js.into_raw())
            .unwrap_or(std::ptr::null_mut())
    }

    #[no_mangle]
    pub extern "system" fn Java_tech_bitzero_modemstatus_NativeCore_nativeProvidersJson(
        mut env: JNIEnv,
        _cls: JClass,
    ) -> jstring {
        to_jstring(&mut env, providers_json_impl())
    }

    #[no_mangle]
    pub extern "system" fn Java_tech_bitzero_modemstatus_NativeCore_nativePollBestJson(
        mut env: JNIEnv,
        _cls: JClass,
        profiles_json: JString,
        env_json: JString,
    ) -> jstring {
        let p = jstr(&mut env, profiles_json);
        let e = jstr(&mut env, env_json);
        let mut eng = global_engine().lock().unwrap_or_else(|err| err.into_inner());
        let out = poll_best_json_impl(&mut eng, &p, &e);
        to_jstring(&mut env, out)
    }

    #[no_mangle]
    pub extern "system" fn Java_tech_bitzero_modemstatus_NativeCore_nativePollProfileJson(
        mut env: JNIEnv,
        _cls: JClass,
        profile_json: JString,
        env_json: JString,
    ) -> jstring {
        let p = jstr(&mut env, profile_json);
        let e = jstr(&mut env, env_json);
        let mut eng = global_engine().lock().unwrap_or_else(|err| err.into_inner());
        let out = poll_profile_json_impl(&mut eng, &p, &e);
        to_jstring(&mut env, out)
    }

    #[no_mangle]
    pub extern "system" fn Java_tech_bitzero_modemstatus_NativeCore_nativeParseQuectelAtJson(
        mut env: JNIEnv,
        _cls: JClass,
        device: JString,
        qeng: JString,
        qcainfo: JString,
        cops: JString,
    ) -> jstring {
        let d = jstr(&mut env, device);
        let q = jstr(&mut env, qeng);
        let ca = jstr(&mut env, qcainfo);
        let co = jstr(&mut env, cops);
        let out = parse_quectel_at_json_impl(&d, &q, &ca, &co);
        to_jstring(&mut env, out)
    }
}
