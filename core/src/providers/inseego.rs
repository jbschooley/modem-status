use crate::http;
use crate::matcher::{resolve_host, PlatformEnv};
use crate::model::{normalize_band, ModemSnapshot, ServiceType};
use crate::provider::{FieldMeta, FieldType, ModemProvider, ProviderMeta};
use serde_json::Value;
use std::collections::BTreeMap;

pub struct InseegoProvider;

impl ModemProvider for InseegoProvider {
    fn meta(&self) -> ProviderMeta {
        ProviderMeta {
            id: "inseego_mifi".to_string(),
            name: "Inseego MiFi (8800L / M2100 / M3100)".to_string(),
            summary: "Polls http://<host>/srv/status JSON".to_string(),
            tested: false,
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
                    "Admin password (optional)",
                    "",
                    FieldType::Password,
                    "Needed on some firmware",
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
            &format!("{base}/srv/status"),
            session.get("cookie").map(|s| s.as_str()),
            4000,
        )?;
        if let Some(c) = resp.cookies.clone() {
            session.insert("cookie".to_string(), c);
        }

        if (resp.code == 401 || resp.code == 403 || !resp.body.trim().starts_with('{'))
            && !pass.is_empty()
        {
            let form = format!(
                "shaPassword={}&password={}",
                urlencoding::encode(pass),
                urlencoding::encode(pass)
            );
            let login = http::post_form(
                &format!("{base}/submitLogin/"),
                &form,
                session.get("cookie").map(|s| s.as_str()),
                4000,
            )?;
            if let Some(c) = login.cookies {
                session.insert("cookie".to_string(), c);
            }
            resp = http::get(
                &format!("{base}/srv/status"),
                session.get("cookie").map(|s| s.as_str()),
                4000,
            )?;
        }

        if resp.code != 200 || !resp.body.trim().starts_with('{') {
            return Ok(ModemSnapshot::error("Inseego", format!("HTTP {}", resp.code)));
        }
        parse(&resp.body)
    }
}

pub fn parse(json: &str) -> Result<ModemSnapshot, String> {
    let root: Value = serde_json::from_str(json).map_err(|e| e.to_string())?;
    let d = root.get("statusData").unwrap_or(&root);

    let conn_state = d
        .get("statusBarConnectionState")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    let bars = opt_i32_clean(d, "statusBarSignalBars").unwrap_or(-1);
    let connected = conn_state.eq_ignore_ascii_case("Connected") || conn_state == "1" || bars > 0;

    let service_type = ServiceType::from_raw(
        d.get("statusBarTechnology")
            .and_then(|v| v.as_str())
            .unwrap_or(""),
    );
    let carrier = d
        .get("statusBarNetwork")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string());
    let battery_pct = opt_i32_clean(d, "statusBarBatteryPercent");
    let charging = d
        .get("statusBarBatteryChargingState")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .map(|s| s.to_ascii_lowercase().contains("charg"));

    let rsrp = opt_i32_clean(d, "statusBarRsrp").or_else(|| opt_i32_clean(d, "rsrp"));
    let rsrq = opt_i32_clean(d, "statusBarRsrq");
    let sinr = opt_f64_clean(d, "statusBarSnr");
    let primary_band = d
        .get("statusBarBand")
        .and_then(|v| v.as_str())
        .and_then(normalize_band);
    let ca_bands = primary_band.iter().cloned().collect();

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
        device_name: Some("Inseego MiFi".to_string()),
        error: None,
        title: String::new(),
        details: String::new(),
    }
    .finalize())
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
