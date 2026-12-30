//! JNI bridge for Android: exposes one `Nearby` instance (singleton per process) to Kotlin
//! (`com.ferry.transfer.core.NativeBridge`) and forwards `NearbyListener` callbacks as JSON events.
//! The protocol core (lib/proto/transfer/discovery/identity/tls/trust) is unchanged from rf-nearby.

use std::ffi::c_void;
use std::os::raw::{c_char, c_int};
use std::sync::{Arc, Mutex, OnceLock};

use jni::JNIEnv;
use jni::objects::{GlobalRef, JObject, JString, JValue};
use jni::sys::{JNI_VERSION_1_6, jboolean, jint, jlong, jstring};
use jni::JavaVM;
use serde_json::{Value, json};

use crate::{
    Config, LinkKind, Nearby, NearbyListener, NearbyError, NetStatus, Offer, Peer, SpeedResult,
    TransferResult, Visibility,
};

static VM: OnceLock<JavaVM> = OnceLock::new();
static CALLBACK: Mutex<Option<GlobalRef>> = Mutex::new(None);
static NEARBY: Mutex<Option<Arc<Nearby>>> = Mutex::new(None);
static LOGGER: AndroidLogger = AndroidLogger;

// --------------------------------------------------------------------------------------------------------------- logging

const ANDROID_LOG_INFO: c_int = 4;
const ANDROID_LOG_ERROR: c_int = 6;

unsafe extern "C" {
    fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
}

struct AndroidLogger;

impl log::Log for AndroidLogger {
    fn enabled(&self, metadata: &log::Metadata<'_>) -> bool {
        metadata.level() <= log::Level::Info
    }
    fn log(&self, record: &log::Record<'_>) {
        if !self.enabled(record.metadata()) {
            return;
        }
        let tag = b"ferry-core\0";
        let msg = format!("{}\0", record.args());
        let prio = if record.level() <= log::Level::Warn { ANDROID_LOG_INFO } else { ANDROID_LOG_ERROR };
        // (reversed on purpose: Info and below go to INFO; Error goes to ERROR)
        let prio = if record.level() == log::Level::Error { ANDROID_LOG_ERROR } else { prio };
        unsafe {
            __android_log_write(prio, tag.as_ptr() as *const c_char, msg.as_ptr() as *const c_char);
        }
    }
    fn flush(&self) {}
}

fn init_logging() {
    let _ = log::set_logger(&LOGGER);
    log::set_max_level(log::LevelFilter::Info);
}

// --------------------------------------------------------------------------------------------------------------- emitting

fn visibility_str(v: Visibility) -> &'static str {
    match v {
        Visibility::Off => "off",
        Visibility::Trusted => "trusted",
        Visibility::Everyone => "everyone",
    }
}

fn visibility_of(s: &str) -> Visibility {
    match s {
        "off" => Visibility::Off,
        "everyone" => Visibility::Everyone,
        _ => Visibility::Trusted,
    }
}

fn link_kind_str(k: LinkKind) -> &'static str {
    match k {
        LinkKind::Unknown => "unknown",
        LinkKind::Wifi => "wifi",
        LinkKind::Ethernet => "ethernet",
        LinkKind::Other => "other",
    }
}

fn link_kind_of(s: &str) -> LinkKind {
    match s {
        "wifi" => LinkKind::Wifi,
        "ethernet" => LinkKind::Ethernet,
        "other" => LinkKind::Other,
        _ => LinkKind::Unknown,
    }
}

fn estimate_str(e: crate::EstimateSource) -> &'static str {
    match e {
        crate::EstimateSource::Unknown => "unknown",
        crate::EstimateSource::Link => "link",
        crate::EstimateSource::Transfer => "transfer",
        crate::EstimateSource::Measured => "measured",
    }
}

fn peer_json(p: &Peer) -> Value {
    json!({
        "id": p.id,
        "name": p.name,
        "os": p.os,
        "trusted": p.trusted,
        "link_kind": link_kind_str(p.link_kind),
        "link_mbps": p.link_mbps,
        "estimate_bps": p.estimate_bps,
        "estimate_source": estimate_str(p.estimate_source),
        "rtt_ms": p.rtt_ms,
        "ip": p.ip,
    })
}

fn peers_json(peers: &[Peer]) -> String {
    Value::Array(peers.iter().map(peer_json).collect()).to_string()
}

fn offer_json(o: &Offer) -> Value {
    json!({
        "id": o.id,
        "transfer": o.transfer,
        "from_id": o.from_id,
        "from_name": o.from_name,
        "from_os": o.from_os,
        "trusted": o.trusted,
        "names": o.names,
        "file_count": o.file_count,
        "total_bytes": o.total_bytes,
    })
}

fn result_json(r: &TransferResult) -> Value {
    json!({
        "ok": r.ok,
        "cancelled": r.cancelled,
        "error": r.error,
        "paths": r.paths,
    })
}

fn speed_json(r: &SpeedResult) -> Value {
    json!({
        "ok": r.ok,
        "up_bps": r.up_bps,
        "down_bps": r.down_bps,
        "rtt_ms": r.rtt_ms,
        "error": r.error,
    })
}

/// Calls `NativeBridge.onNativeEvent(kind, payload)` on the registered callback object (from any thread).
fn emit(kind: &str, payload: &str) {
    let Some(vm) = VM.get() else { return };
    let guard = match CALLBACK.lock() {
        Ok(g) => g,
        Err(e) => e.into_inner(),
    };
    let Some(cb) = guard.as_ref() else { return };
    let Ok(mut env) = vm.attach_current_thread() else { return };
    let k = match env.new_string(kind) {
        Ok(s) => s,
        Err(_) => return,
    };
    let p = match env.new_string(payload) {
        Ok(s) => s,
        Err(_) => return,
    };
    let res = env.call_method(
        cb.as_obj(),
        "onNativeEvent",
        "(Ljava/lang/String;Ljava/lang/String;)V",
        &[JValue::Object(&k), JValue::Object(&p)],
    );
    if res.is_err() || env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
    }
}

struct Bridge;

impl NearbyListener for Bridge {
    fn peers_changed(&self, peers: Vec<Peer>) {
        emit("peers", &peers_json(&peers));
    }
    fn offer(&self, offer: Offer) {
        emit("offer", &offer_json(&offer).to_string());
    }
    fn receiving(&self, offer: Offer) {
        emit("receiving", &offer_json(&offer).to_string());
    }
    fn progress(&self, transfer: u64, done: u64, total: u64) {
        emit("progress", &json!({ "transfer": transfer, "done": done, "total": total }).to_string());
    }
    fn finished(&self, transfer: u64, result: TransferResult) {
        let mut v = result_json(&result);
        if let Some(obj) = v.as_object_mut() {
            obj.insert("transfer".into(), json!(transfer));
        }
        emit("finished", &v.to_string());
    }
    fn pairing_code(&self, peer: String, code: String) {
        emit("pairing_code", &json!({ "peer": peer, "code": code }).to_string());
    }
    fn paired(&self, peer: String, ok: bool) {
        emit("paired", &json!({ "peer": peer, "ok": ok }).to_string());
    }
    fn visibility_changed(&self, visibility: Visibility) {
        emit("visibility_changed", &json!({ "visibility": visibility_str(visibility) }).to_string());
    }
    fn speed_measured(&self, peer: String, result: SpeedResult) {
        emit("speed_measured", &json!({ "peer": peer, "result": speed_json(&result) }).to_string());
    }
    fn status(&self, status: NetStatus) {
        let v = match status {
            NetStatus::Ready => json!({ "ready": true, "reason": Value::Null }),
            NetStatus::DiscoveryUnavailable { reason } => json!({ "ready": false, "reason": reason }),
        };
        emit("status", &v.to_string());
    }
}

// --------------------------------------------------------------------------------------------------------------- helpers

fn get_string(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|js| js.into()).unwrap_or_default()
}

fn ret_string(env: &mut JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn nearby() -> Option<Arc<Nearby>> {
    NEARBY.lock().unwrap_or_else(|e| e.into_inner()).clone()
}

fn stop_locked_taken() {
    let taken = NEARBY.lock().unwrap_or_else(|e| e.into_inner()).take();
    if let Some(n) = taken {
        n.stop();
    }
}

// --------------------------------------------------------------------------------------------------------------- exports

#[unsafe(no_mangle)]
pub extern "system" fn JNI_OnLoad(vm: JavaVM, _reserved: *mut c_void) -> jint {
    init_logging();
    let _ = VM.set(vm);
    JNI_VERSION_1_6
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeStart(
    mut env: JNIEnv,
    _this: JObject,
    callback: JObject,
    name: JString,
    state_dir: JString,
    inbox: JString,
    auto_accept: jboolean,
    everyone_minutes: jint,
    port: jint,
) -> jstring {
    init_logging();
    if let Ok(vm) = env.get_java_vm() {
        let _ = VM.set(vm);
    }
    stop_locked_taken();
    let name = get_string(&mut env, &name);
    let state_dir = get_string(&mut env, &state_dir);
    let inbox = get_string(&mut env, &inbox);
    match env.new_global_ref(callback) {
        Ok(r) => {
            *CALLBACK.lock().unwrap_or_else(|e| e.into_inner()) = Some(r);
        }
        Err(e) => return ret_string(&mut env, &format!("cannot keep callback: {e}")),
    }
    let config = Config {
        name,
        os: "android".into(),
        state_dir,
        inbox,
        auto_accept_trusted: auto_accept != 0,
        port: if port <= 0 { 0 } else { port.min(65535) as u16 },
        discovery: true,
        everyone_minutes: everyone_minutes.max(0) as u32,
        local_only: false,
    };
    match Nearby::start(config, Arc::new(Bridge)) {
        Ok(n) => {
            *NEARBY.lock().unwrap_or_else(|e| e.into_inner()) = Some(n);
            ret_string(&mut env, "")
        }
        Err(e) => ret_string(&mut env, &e.to_string()),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeStop(_env: JNIEnv, _this: JObject) {
    stop_locked_taken();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeIsRunning(_env: JNIEnv, _this: JObject) -> jboolean {
    if nearby().is_some() { 1 } else { 0 }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeId(mut env: JNIEnv, _this: JObject) -> jstring {
    let id = nearby().map(|n| n.id()).unwrap_or_default();
    ret_string(&mut env, &id)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeFingerprint(mut env: JNIEnv, _this: JObject) -> jstring {
    let fp = nearby().map(|n| n.fingerprint()).unwrap_or_default();
    ret_string(&mut env, &fp)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativePort(_env: JNIEnv, _this: JObject) -> jint {
    nearby().map(|n| n.port() as jint).unwrap_or(0)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeVisibility(mut env: JNIEnv, _this: JObject) -> jstring {
    let v = nearby().map(|n| visibility_str(n.visibility())).unwrap_or("off");
    ret_string(&mut env, v)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeSetVisibility(mut env: JNIEnv, _this: JObject, v: JString) {
    let v = get_string(&mut env, &v);
    if let Some(n) = nearby() {
        n.set_visibility(visibility_of(&v));
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeSetBrowsing(_env: JNIEnv, _this: JObject, on: jboolean) {
    if let Some(n) = nearby() {
        n.set_browsing(on != 0);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeRefresh(_env: JNIEnv, _this: JObject) {
    if let Some(n) = nearby() {
        n.refresh();
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeTrustedJson(mut env: JNIEnv, _this: JObject) -> jstring {
    let json = nearby().map(|n| peers_json(&n.trusted())).unwrap_or_else(|| "[]".into());
    ret_string(&mut env, &json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeSend(mut env: JNIEnv, _this: JObject, peer_id: JString, paths_json: JString) -> jstring {
    let peer_id = get_string(&mut env, &peer_id);
    let paths_json = get_string(&mut env, &paths_json);
    let paths: Vec<String> = match serde_json::from_str(&paths_json) {
        Ok(p) => p,
        Err(e) => return ret_string(&mut env, &format!("bad paths: {e}")),
    };
    let Some(n) = nearby() else { return ret_string(&mut env, "ERR:Ferry is not running") };
    match n.send(peer_id, paths) {
        Ok(tid) => ret_string(&mut env, &tid.to_string()),
        Err(e) => ret_string(&mut env, &format!("ERR:{}", nearby_error(&e))),
    }
}

fn nearby_error(e: &NearbyError) -> String {
    match e {
        NearbyError::Network(m) => format!("network: {m}"),
        NearbyError::UnknownPeer(p) => format!("no device {p} is known"),
        NearbyError::Io(m) => format!("io: {m}"),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeAccept(mut env: JNIEnv, _this: JObject, offer_id: jlong, dest: JString) {
    let dest = get_string(&mut env, &dest);
    if let Some(n) = nearby() {
        n.accept(offer_id as u64, dest);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeReject(_env: JNIEnv, _this: JObject, offer_id: jlong) {
    if let Some(n) = nearby() {
        n.reject(offer_id as u64);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativePair(mut env: JNIEnv, _this: JObject, peer_id: JString) -> jstring {
    let peer_id = get_string(&mut env, &peer_id);
    let Some(n) = nearby() else { return ret_string(&mut env, "Ferry is not running") };
    match n.pair(peer_id) {
        Ok(()) => ret_string(&mut env, ""),
        Err(e) => ret_string(&mut env, &nearby_error(&e)),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeConfirmPairing(mut env: JNIEnv, _this: JObject, peer: JString, ok: jboolean) {
    let peer = get_string(&mut env, &peer);
    if let Some(n) = nearby() {
        n.confirm_pairing(peer, ok != 0);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeForget(mut env: JNIEnv, _this: JObject, peer_id: JString) -> jstring {
    let peer_id = get_string(&mut env, &peer_id);
    let Some(n) = nearby() else { return ret_string(&mut env, "Ferry is not running") };
    match n.forget(peer_id) {
        Ok(()) => ret_string(&mut env, ""),
        Err(e) => ret_string(&mut env, &e.to_string()),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeSetLink(mut env: JNIEnv, _this: JObject, kind: JString, mbps: jint) {
    let kind = get_string(&mut env, &kind);
    if let Some(n) = nearby() {
        n.set_link(link_kind_of(&kind), mbps.max(0) as u32);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeMeasureSpeed(mut env: JNIEnv, _this: JObject, peer_id: JString) -> jstring {
    let peer_id = get_string(&mut env, &peer_id);
    let Some(n) = nearby() else { return ret_string(&mut env, "Ferry is not running") };
    match n.measure_speed(peer_id) {
        Ok(_) => ret_string(&mut env, ""),
        Err(e) => ret_string(&mut env, &nearby_error(&e)),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ferry_transfer_core_NativeBridge_nativeCancel(_env: JNIEnv, _this: JObject, transfer: jlong) {
    if let Some(n) = nearby() {
        n.cancel(transfer as u64);
    }
}