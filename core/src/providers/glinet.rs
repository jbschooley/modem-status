use crate::http;
use crate::matcher::{resolve_host, PlatformEnv};
use crate::model::{normalize_band, ModemSnapshot, ServiceType};
use crate::provider::{FieldMeta, FieldType, ModemProvider, ProviderMeta};
use md5::{Digest, Md5};
use serde_json::{json, Value};
use std::collections::BTreeMap;

const ITOA64: &[u8] = b"./0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

pub struct GlInetProvider;

impl ModemProvider for GlInetProvider {
    fn meta(&self) -> ProviderMeta {
        ProviderMeta {
            id: "glinet_rpc".to_string(),
            name: "GL.iNet 4.x (Mudi 7 / Spitz AX / Puli AX)".to_string(),
            summary: "JSON-RPC 2.0 via http://<host>/rpc (modem.get_status)".to_string(),
            tested: false,
            fields: vec![
                FieldMeta::new(
                    "host",
                    "Router IP / Host (optional)",
                    "",
                    FieldType::Text,
                    "Auto (current gateway IP)",
                ),
                FieldMeta::new("username", "Username", "root", FieldType::Text, "Default root"),
                FieldMeta::new(
                    "password",
                    "Admin password",
                    "",
                    FieldType::Password,
                    "Router admin password",
                ),
            ],
        }
    }

    fn poll(
        &self,
        config: &BTreeMap<String, String>,
        env: &PlatformEnv,
        session: &mut BTreeMap<String, String>,
    ) -> Result<ModemSnapshot, String> {
        let host = resolve_host(config.get("host").map(|s| s.as_str()), env, "192.168.8.1");
        let base = if host.starts_with("http://") || host.starts_with("https://") {
            host.trim_end_matches('/').to_string()
        } else {
            format!("http://{host}")
        };
        let rpc_url = format!("{base}/rpc");
        let user = config
            .get("username")
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("root");
        let pass = config.get("password").map(|s| s.as_str()).unwrap_or("");

        let mut sid = session.get("sid").cloned().unwrap_or_default();
        if sid.is_empty() {
            sid = match login(&rpc_url, user, pass)? {
                Some(s) => {
                    session.insert("sid".to_string(), s.clone());
                    s
                }
                None => return Ok(ModemSnapshot::error("GL.iNet", "Login failed (check password)")),
            };
        }

        let mut resp = rpc_call(&rpc_url, &sid, "modem", "get_status")?;
        if resp.code == 401 || resp.code == 403 || is_rpc_error(&resp.body) {
            session.remove("sid");
            sid = match login(&rpc_url, user, pass)? {
                Some(s) => {
                    session.insert("sid".to_string(), s.clone());
                    s
                }
                None => return Ok(ModemSnapshot::error("GL.iNet", "Re-login failed")),
            };
            resp = rpc_call(&rpc_url, &sid, "modem", "get_status")?;
        }

        if resp.code != 200 || !resp.body.trim().starts_with('{') {
            return Ok(ModemSnapshot::error("GL.iNet", format!("HTTP {}", resp.code)));
        }
        parse(&resp.body)
    }
}

fn login(rpc_url: &str, user: &str, pass: &str) -> Result<Option<String>, String> {
    let ch_req = json!({"jsonrpc":"2.0","id":1,"method":"challenge","params":{"username":user}}).to_string();
    let ch_resp = http::post_json(rpc_url, &ch_req, None, 4000)?;
    if ch_resp.code != 200 {
        return Ok(None);
    }
    let ch: Value = serde_json::from_str(&ch_resp.body).map_err(|e| e.to_string())?;
    let Some(res) = ch.get("result") else {
        return Ok(None);
    };
    let alg = res.get("alg").and_then(|v| v.as_i64()).unwrap_or(1);
    let salt = res.get("salt").and_then(|v| v.as_str()).unwrap_or("");
    let nonce = res.get("nonce").and_then(|v| v.as_str()).unwrap_or("");
    if salt.is_empty() || nonce.is_empty() {
        return Ok(None);
    }
    if alg != 1 {
        return Err(format!("Unsupported GL.iNet crypt alg={alg}"));
    }
    let crypted = md5_crypt(pass, salt);
    let hash = md5_hex(&format!("{user}:{crypted}:{nonce}"));

    let login_req = json!({"jsonrpc":"2.0","id":2,"method":"login","params":{"username":user,"hash":hash}}).to_string();
    let login_resp = http::post_json(rpc_url, &login_req, ch_resp.cookies.as_deref(), 4000)?;
    if login_resp.code != 200 {
        return Ok(None);
    }
    let lr: Value = serde_json::from_str(&login_resp.body).map_err(|e| e.to_string())?;
    let sid = lr
        .pointer("/result/sid")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string());
    Ok(sid)
}

fn rpc_call(rpc_url: &str, sid: &str, ns: &str, method: &str) -> Result<http::HttpResponse, String> {
    let body = json!({"jsonrpc":"2.0","id":3,"method":"call","params":[sid, ns, method, {}]}).to_string();
    http::post_json(rpc_url, &body, None, 4000)
}

fn is_rpc_error(body: &str) -> bool {
    match serde_json::from_str::<Value>(body) {
        Ok(v) => v.get("error").is_some(),
        Err(_) => true,
    }
}

pub fn parse(json: &str) -> Result<ModemSnapshot, String> {
    let root: Value = serde_json::from_str(json).map_err(|e| e.to_string())?;
    if let Some(err) = root.get("error") {
        let msg = err.get("message").and_then(|v| v.as_str()).unwrap_or("RPC error");
        return Ok(ModemSnapshot::error("GL.iNet", msg));
    }
    let Some(res) = root.get("result") else {
        return Ok(ModemSnapshot::error("GL.iNet", "Empty RPC result"));
    };

    let m = res
        .get("modems")
        .and_then(|v| v.as_array())
        .and_then(|a| a.first())
        .unwrap_or(res);

    let model = first_str(m, &["name", "model"]).unwrap_or("GL.iNet").to_string();
    let state = first_str(m, &["state", "status", "sim_status"]).unwrap_or("");
    let online = m.get("online").and_then(|v| v.as_bool());
    let mut connected = online == Some(true)
        || state.eq_ignore_ascii_case("registered")
        || state.eq_ignore_ascii_case("connected")
        || state.eq_ignore_ascii_case("online")
        || state.eq_ignore_ascii_case("ready");

    let carrier = first_str(m, &["operator", "carrier", "isp"]).map(|s| s.to_string());
    let raw_tech = first_str(m, &["network_type", "type", "rat"]).unwrap_or("");
    let mut service_type = ServiceType::from_raw(raw_tech);

    let mut rsrp = first_i32(m, "rsrp");
    let mut rsrq = first_i32(m, "rsrq");
    let mut sinr = first_f64(m, "sinr");
    let mut bars = opt_i32_clean(m, "bars")
        .or_else(|| opt_i32_clean(m, "signal"))
        .unwrap_or(-1);
    if bars > 5 {
        bars = -1;
    }

    let mut primary_band = m.get("band").and_then(|v| v.as_str()).and_then(normalize_band);
    let mut ca_bands: Vec<String> = primary_band.iter().cloned().collect();

    if let Some(cells) = m.get("cells").and_then(|v| v.as_array()) {
        for cell in cells {
            if rsrp.is_none() {
                rsrp = first_i32(cell, "rsrp");
            }
            if rsrq.is_none() {
                rsrq = first_i32(cell, "rsrq");
            }
            if sinr.is_none() {
                sinr = first_f64(cell, "sinr");
            }
            if let Some(b) = cell.get("band").and_then(|v| v.as_str()).and_then(normalize_band) {
                if primary_band.is_none() {
                    primary_band = Some(b.clone());
                }
                if !ca_bands.contains(&b) {
                    ca_bands.push(b);
                }
            }
        }
    }
    if ca_bands.len() > 1 {
        service_type = service_type.with_ca();
    }
    if !connected && (rsrp.is_some() || bars > 0) {
        connected = true;
    }

    let sim_label = m
        .get("sim_slot")
        .and_then(|v| v.as_str().map(|s| s.to_string()).or_else(|| v.as_i64().map(|n| n.to_string())))
        .filter(|s| !s.is_empty())
        .map(|s| format!("SIM {s}"));
    let battery_pct = opt_i32_clean(res, "battery").or_else(|| opt_i32_clean(m, "battery"));

    Ok(ModemSnapshot {
        connected,
        service_type,
        tech: String::new(),
        bars,
        max_bars: 5,
        rsrp,
        rsrq,
        sinr,
        primary_band,
        ca_bands,
        carrier,
        sim_label,
        battery_pct,
        charging: None,
        device_name: Some(model),
        error: None,
        title: String::new(),
        details: String::new(),
    }
    .finalize())
}

/// Pure-Rust Unix MD5-crypt ($1$salt$hash, Poul-Henning Kamp algorithm).
pub fn md5_crypt(password: &str, salt_in: &str) -> String {
    let mut salt = salt_in.strip_prefix("$1$").unwrap_or(salt_in);
    if let Some(idx) = salt.find('$') {
        salt = &salt[..idx];
    }
    if salt.len() > 8 {
        salt = &salt[..8];
    }
    let pw = password.as_bytes();
    let sl = salt.as_bytes();

    let mut alt = Md5::new();
    alt.update(pw);
    alt.update(sl);
    alt.update(pw);
    let alt_sum = alt.finalize();

    let mut ctx = Md5::new();
    ctx.update(pw);
    ctx.update(b"$1$");
    ctx.update(sl);
    let mut len = pw.len();
    while len > 0 {
        let take = len.min(16);
        ctx.update(&alt_sum[..take]);
        len -= take;
    }
    let mut n = pw.len();
    while n > 0 {
        if (n & 1) != 0 {
            ctx.update([0u8]);
        } else {
            ctx.update([pw[0]]);
        }
        n >>= 1;
    }
    let mut fin = ctx.finalize();

    for i in 0..1000 {
        let mut c = Md5::new();
        if (i & 1) != 0 {
            c.update(pw);
        } else {
            c.update(fin);
        }
        if i % 3 != 0 {
            c.update(sl);
        }
        if i % 7 != 0 {
            c.update(pw);
        }
        if (i & 1) != 0 {
            c.update(fin);
        } else {
            c.update(pw);
        }
        fin = c.finalize();
    }

    let mut out = format!("$1${salt}$");
    to64(&mut out, ((fin[0] as u32) << 16) | ((fin[6] as u32) << 8) | (fin[12] as u32), 4);
    to64(&mut out, ((fin[1] as u32) << 16) | ((fin[7] as u32) << 8) | (fin[13] as u32), 4);
    to64(&mut out, ((fin[2] as u32) << 16) | ((fin[8] as u32) << 8) | (fin[14] as u32), 4);
    to64(&mut out, ((fin[3] as u32) << 16) | ((fin[9] as u32) << 8) | (fin[15] as u32), 4);
    to64(&mut out, ((fin[4] as u32) << 16) | ((fin[10] as u32) << 8) | (fin[5] as u32), 4);
    to64(&mut out, fin[11] as u32, 2);
    out
}

fn to64(out: &mut String, mut v: u32, n: usize) {
    for _ in 0..n {
        out.push(ITOA64[(v & 0x3f) as usize] as char);
        v >>= 6;
    }
}

fn md5_hex(s: &str) -> String {
    let d = Md5::digest(s.as_bytes());
    let mut out = String::with_capacity(32);
    for b in d {
        out.push_str(&format!("{b:02x}"));
    }
    out
}

fn first_str<'a>(obj: &'a Value, keys: &[&str]) -> Option<&'a str> {
    for k in keys {
        if let Some(s) = obj.get(*k).and_then(|v| v.as_str()) {
            let t = s.trim();
            if !t.is_empty() {
                return Some(t);
            }
        }
    }
    None
}

fn first_i32(obj: &Value, key: &str) -> Option<i32> {
    opt_i32_clean(obj, key).or_else(|| obj.get("signal_info").and_then(|si| opt_i32_clean(si, key)))
}

fn first_f64(obj: &Value, key: &str) -> Option<f64> {
    opt_f64_clean(obj, key).or_else(|| obj.get("signal_info").and_then(|si| opt_f64_clean(si, key)))
}

fn opt_i32_clean(obj: &Value, key: &str) -> Option<i32> {
    let v = obj.get(key)?;
    if let Some(n) = v.as_i64() {
        return Some(n as i32);
    }
    let cleaned: String = v
        .as_str()?
        .chars()
        .filter(|c| c.is_ascii_digit() || *c == '-')
        .collect();
    cleaned.parse().ok()
}

fn opt_f64_clean(obj: &Value, key: &str) -> Option<f64> {
    let v = obj.get(key)?;
    if let Some(n) = v.as_f64() {
        return Some(n);
    }
    let cleaned: String = v
        .as_str()?
        .chars()
        .filter(|c| c.is_ascii_digit() || *c == '-' || *c == '.')
        .collect();
    cleaned.parse().ok()
}
