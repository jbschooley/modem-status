use crate::http;
use crate::matcher::{resolve_host, PlatformEnv};
use crate::model::{ModemSnapshot, ServiceType};
use crate::provider::{FieldMeta, FieldType, ModemProvider, ProviderMeta};
use serde_json::Value;
use std::collections::BTreeMap;

/// Polls another Android phone running Modem Status in "Host mode" over hotspot/tethering.
pub struct HostProvider;

impl ModemProvider for HostProvider {
    fn meta(&self) -> ProviderMeta {
        ProviderMeta {
            id: "modem_status_host".to_string(),
            name: "Modem Status Host (Android Tethering)".to_string(),
            summary: "Polls an Android phone running Modem Status in Host mode (GET /status)".to_string(),
            tested: false,
            fields: vec![
                FieldMeta::new(
                    "host",
                    "Host IP (optional)",
                    "",
                    FieldType::Text,
                    "Auto (current gateway IP)",
                ),
                FieldMeta::new("port", "Port", "8765", FieldType::Number, "Default 8765"),
                FieldMeta::new(
                    "pin",
                    "PIN (optional)",
                    "",
                    FieldType::Password,
                    "Leave blank if no PIN set on host",
                ),
            ],
        }
    }

    fn poll(
        &self,
        config: &BTreeMap<String, String>,
        env: &PlatformEnv,
        _session: &mut BTreeMap<String, String>,
    ) -> Result<ModemSnapshot, String> {
        let host = resolve_host(config.get("host").map(|s| s.as_str()), env, "192.168.43.1");
        let port = config
            .get("port")
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("8765");
        let pin = config.get("pin").map(|s| s.trim()).unwrap_or("");

        let base = if host.starts_with("http://") || host.starts_with("https://") {
            host.trim_end_matches('/').to_string()
        } else {
            format!("http://{host}:{port}")
        };
        let url = if pin.is_empty() {
            format!("{base}/status")
        } else {
            format!("{base}/status?pin={}", urlencoding::encode(pin))
        };

        let resp = http::get(&url, None, 3500)?;
        if resp.code == 401 || resp.code == 403 {
            return Ok(ModemSnapshot::error("Host", "Invalid PIN"));
        }
        if resp.code != 200 || !resp.body.trim().starts_with('{') {
            return Ok(ModemSnapshot::error("Host", format!("HTTP {}", resp.code)));
        }
        parse(&resp.body)
    }
}

pub fn parse(json: &str) -> Result<ModemSnapshot, String> {
    let v: Value = serde_json::from_str(json).map_err(|e| e.to_string())?;
    let connected = v.get("connected").and_then(|x| x.as_bool()).unwrap_or(false);
    let tech = v.get("tech").and_then(|x| x.as_str()).unwrap_or("");
    let service_type = ServiceType::from_raw(tech);
    let bars = v.get("bars").and_then(|x| x.as_i64()).map(|n| n as i32).unwrap_or(-1);
    let max_bars = v.get("maxBars").and_then(|x| x.as_i64()).map(|n| n as i32).unwrap_or(4);
    let rsrp = v.get("rsrp").and_then(|x| x.as_i64()).map(|n| n as i32);
    let rsrq = v.get("rsrq").and_then(|x| x.as_i64()).map(|n| n as i32);
    let sinr = v.get("sinr").and_then(|x| x.as_f64());
    let primary_band = v.get("primaryBand").and_then(|x| x.as_str()).map(|s| s.to_string());
    let ca_bands: Vec<String> = v
        .get("caBands")
        .and_then(|x| x.as_array())
        .map(|arr| arr.iter().filter_map(|i| i.as_str().map(|s| s.to_string())).collect())
        .unwrap_or_default();
    let carrier = v.get("carrier").and_then(|x| x.as_str()).filter(|s| !s.is_empty()).map(|s| s.to_string());
    let battery_pct = v.get("batteryPct").and_then(|x| x.as_i64()).map(|n| n as i32);
    let charging = v.get("charging").and_then(|x| x.as_bool());
    let device_name = v
        .get("deviceName")
        .and_then(|x| x.as_str())
        .filter(|s| !s.is_empty())
        .unwrap_or("Android Host")
        .to_string();

    Ok(ModemSnapshot {
        connected,
        service_type,
        tech: String::new(),
        bars,
        max_bars,
        rsrp,
        rsrq,
        sinr,
        primary_band,
        ca_bands,
        carrier,
        sim_label: None,
        battery_pct,
        charging,
        device_name: Some(device_name),
        error: None,
        title: String::new(),
        details: String::new(),
    }
    .finalize())
}
