use crate::http;
use crate::matcher::{resolve_host, PlatformEnv};
use crate::model::{normalize_band, ModemSnapshot, ServiceType};
use crate::provider::{FieldMeta, FieldType, ModemProvider, ProviderMeta};
use serde_json::Value;
use std::collections::BTreeMap;

pub struct NetgearProvider;

impl ModemProvider for NetgearProvider {
    fn meta(&self) -> ProviderMeta {
        ProviderMeta {
            id: "netgear_aircard".to_string(),
            name: "Netgear AirCard / Nighthawk (model.json)".to_string(),
            summary: "Nighthawk M8 Pro (tested), AC791L, AC815S, M1/M2/M6/M7, LM1200".to_string(),
            tested: true,
            fields: vec![
                FieldMeta::new(
                    "host",
                    "Hotspot IP / Host (optional)",
                    "",
                    FieldType::Text,
                    "Auto (current gateway IP)",
                ),
                FieldMeta::new(
                    "password",
                    "Admin password",
                    "",
                    FieldType::Password,
                    "Required on M8 Pro; blank if unauthenticated",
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
        let host = resolve_host(config.get("host").map(|s| s.as_str()), env, "192.168.1.1");
        let base = if host.starts_with("http://") || host.starts_with("https://") {
            host.trim_end_matches('/').to_string()
        } else {
            format!("http://{host}")
        };
        let pass = config.get("password").map(|s| s.as_str()).unwrap_or("");

        let mut resp = http::get(
            &format!("{base}/api/model.json?internalapi=1"),
            session.get("cookie").map(|s| s.as_str()),
            4000,
        )?;
        if let Some(c) = resp.cookies.clone() {
            session.insert("cookie".to_string(), c);
        }

        let mut needs_auth = resp.code == 401 || resp.code == 403 || !resp.body.trim().starts_with('{');
        let mut sec_token = String::new();
        if !needs_auth {
            if let Ok(v) = serde_json::from_str::<Value>(&resp.body) {
                if let Some(tok) = v.pointer("/session/secToken").and_then(|x| x.as_str()) {
                    sec_token = tok.to_string();
                }
                if v.get("wwan").is_none() {
                    needs_auth = true;
                }
            } else {
                needs_auth = true;
            }
        }

        if needs_auth {
            if pass.is_empty() {
                return Ok(ModemSnapshot::error("Netgear", "Admin password required"));
            }
            if sec_token.is_empty() {
                let pre = http::get(
                    &format!("{base}/api/model.json"),
                    session.get("cookie").map(|s| s.as_str()),
                    4000,
                )?;
                if let Some(c) = pre.cookies {
                    session.insert("cookie".to_string(), c);
                }
                if let Ok(v) = serde_json::from_str::<Value>(&pre.body) {
                    if let Some(tok) = v.pointer("/session/secToken").and_then(|x| x.as_str()) {
                        sec_token = tok.to_string();
                    }
                }
            }
            let form = format!(
                "token={}&err_redirect=%2Findex.html%3Floginfailed&ok_redirect=%2Findex.html&session.password={}",
                urlencoding::encode(&sec_token),
                urlencoding::encode(pass)
            );
            let login = http::post_form(
                &format!("{base}/Forms/config"),
                &form,
                session.get("cookie").map(|s| s.as_str()),
                4000,
            )?;
            if let Some(c) = login.cookies {
                session.insert("cookie".to_string(), c);
            }
            resp = http::get(
                &format!("{base}/api/model.json?internalapi=1"),
                session.get("cookie").map(|s| s.as_str()),
                4000,
            )?;
            if let Some(c) = resp.cookies.clone() {
                session.insert("cookie".to_string(), c);
            }
        }

        if resp.code != 200 || !resp.body.trim().starts_with('{') {
            return Ok(ModemSnapshot::error("Netgear", format!("HTTP {}", resp.code)));
        }
        let root: Value = serde_json::from_str(&resp.body).map_err(|e| e.to_string())?;
        if root.get("wwan").is_none() {
            session.remove("cookie");
            return Ok(ModemSnapshot::error("Netgear", "Login failed (check password)"));
        }
        parse(&resp.body)
    }
}

pub fn parse(json: &str) -> Result<ModemSnapshot, String> {
    let root: Value = serde_json::from_str(json).map_err(|e| e.to_string())?;
    let general = root.get("general");
    let power = root.get("power");
    let wwan = root.get("wwan");
    let wwan_adv = root.get("wwanadv");

    let model = general
        .and_then(|g| g.get("deviceName"))
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .or_else(|| general.and_then(|g| g.get("model")).and_then(|v| v.as_str()))
        .unwrap_or("Netgear")
        .to_string();

    let conn = wwan
        .and_then(|w| w.get("connection"))
        .and_then(|v| v.as_str())
        .unwrap_or("");
    let connected = conn.eq_ignore_ascii_case("Connected") || conn.eq_ignore_ascii_case("Connecting");

    let carrier = wwan
        .and_then(|w| w.get("registerNetworkDisplay"))
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string());

    let sig = wwan.and_then(|w| w.get("signalStrength"));
    let rsrp = valid_rsrp(opt_i32(sig, "nr5gRsrp")).or_else(|| valid_rsrp(opt_i32(sig, "rsrp")));
    let rsrq = valid_rsrq(opt_i32(sig, "nr5gRsrq")).or_else(|| valid_rsrq(opt_i32(sig, "rsrq")));
    let mut sinr =
        valid_sinr(opt_f64(sig, "nr5gSinr")).or_else(|| valid_sinr(opt_f64(sig, "sinr")));
    if let Some(s) = sinr {
        if s.abs() > 50.0 {
            sinr = Some(s / 10.0);
        }
    }
    let bars = opt_i32(sig, "bars").unwrap_or(-1);

    let ps_type = wwan
        .and_then(|w| w.get("currentPSserviceType"))
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .or_else(|| wwan.and_then(|w| w.get("connectionText")).and_then(|v| v.as_str()))
        .unwrap_or("");
    let mut service_type = ServiceType::from_raw(ps_type);

    let mut primary_band: Option<String> = None;
    let mut ca_bands: Vec<String> = Vec::new();

    if let Some(w) = wwan {
        collect_band_info(w.get("nr5gBandInfo"), "n", &mut primary_band, &mut ca_bands);
        collect_band_info(w.get("lteBandInfo"), "B", &mut primary_band, &mut ca_bands);
    }

    if ca_bands.is_empty() {
        if let Some(adv) = wwan_adv {
            if let Some(cur) = adv.get("curBand").and_then(|v| v.as_str()) {
                if !cur.chars().all(|c| c.is_ascii_digit()) {
                    if let Some(b) = normalize_band(cur) {
                        primary_band = Some(b.clone());
                        ca_bands.push(b);
                    }
                }
            }
            if let Some(ca) = adv.get("ca").and_then(|v| v.as_array()) {
                for item in ca {
                    if let Some(raw) = item.get("band").and_then(|v| v.as_str()) {
                        if let Some(b) = normalize_band(raw) {
                            if !ca_bands.contains(&b) {
                                ca_bands.push(b);
                            }
                        }
                    }
                }
            }
        }
    }
    if ca_bands.len() > 1 {
        service_type = service_type.with_ca();
    }

    let battery_pct = opt_i32(power, "battChargeLevel");
    let charging = power.and_then(|p| p.get("charging")).and_then(|v| v.as_bool());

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
        sim_label: None,
        battery_pct,
        charging,
        device_name: Some(model),
        error: None,
        title: String::new(),
        details: String::new(),
    }
    .finalize())
}

fn collect_band_info(
    val: Option<&Value>,
    prefix: &str,
    primary: &mut Option<String>,
    ca: &mut Vec<String>,
) {
    let Some(arr) = val.and_then(|v| v.as_array()) else {
        return;
    };
    for item in arr {
        let Some(band_num) = opt_i32(Some(item), "band") else {
            continue;
        };
        if band_num <= 0 {
            continue;
        }
        let chan = item.get("channel").and_then(|v| v.as_str()).unwrap_or("");
        let bw = item.get("dlBandwidth").and_then(|v| v.as_str()).unwrap_or("");
        if chan == "0" || bw.eq_ignore_ascii_case("Unknown") {
            continue;
        }
        let label = format!("{prefix}{band_num}");
        if primary.is_none() {
            *primary = Some(label.clone());
        }
        if !ca.contains(&label) {
            ca.push(label);
        }
    }
}

fn valid_rsrp(v: Option<i32>) -> Option<i32> {
    v.filter(|&x| x < 0 && x > -200)
}

fn valid_rsrq(v: Option<i32>) -> Option<i32> {
    v.filter(|&x| x < 0 && x > -100)
}

fn valid_sinr(v: Option<f64>) -> Option<f64> {
    v.filter(|&x| x != 0.0 && x > -500.0 && x < 500.0)
}

fn opt_i32(obj: Option<&Value>, key: &str) -> Option<i32> {
    let v = obj?.get(key)?;
    if let Some(n) = v.as_i64() {
        return Some(n as i32);
    }
    v.as_str()?.trim().parse::<i32>().ok()
}

fn opt_f64(obj: Option<&Value>, key: &str) -> Option<f64> {
    let v = obj?.get(key)?;
    if let Some(n) = v.as_f64() {
        return Some(n);
    }
    v.as_str()?.trim().parse::<f64>().ok()
}
