use crate::matcher::PlatformEnv;
use crate::model::{normalize_band, ModemSnapshot, ServiceType};
use crate::provider::{FieldMeta, FieldType, ModemProvider, ProviderMeta};
use std::collections::BTreeMap;

/// Shared Quectel AT response parser & provider descriptor.
/// On Android, UsbManager performs the bulk AT transfer and passes the raw AT text into `parse_at()`.
pub struct QuectelAtProvider;

impl ModemProvider for QuectelAtProvider {
    fn meta(&self) -> ProviderMeta {
        ProviderMeta {
            id: "quectel_usb".to_string(),
            name: "Quectel USB Modem (EM06 / EM12 / RM502Q)".to_string(),
            summary: "Auto-detects USB VID 0x2c7c, polls AT+QENG & AT+QCAINFO".to_string(),
            tested: false,
            fields: vec![FieldMeta::new(
                "at_interface",
                "AT USB interface index (optional)",
                "2",
                FieldType::Number,
                "Default 2 (auto on most Quectel)",
            )],
        }
    }

    fn poll(
        &self,
        _config: &BTreeMap<String, String>,
        _env: &PlatformEnv,
        _session: &mut BTreeMap<String, String>,
    ) -> Result<ModemSnapshot, String> {
        Ok(ModemSnapshot::error(
            "Quectel",
            "USB AT transport must be invoked via platform USB bridge",
        ))
    }
}

pub fn parse_at(device_name: &str, qeng: &str, qcainfo: &str, cops: &str) -> ModemSnapshot {
    let carrier = parse_cops(cops);
    let mut primary_band: Option<String> = None;
    let mut service_type = ServiceType::None;
    let mut connected = false;
    let mut rsrp: Option<i32> = None;
    let mut rsrq: Option<i32> = None;
    let mut sinr: Option<f64> = None;

    for raw_line in qeng.lines() {
        let line = raw_line.trim();
        let Some(rest) = line.strip_prefix("+QENG:") else {
            continue;
        };
        let cleaned = rest.trim().replace('"', "");
        let parts: Vec<&str> = cleaned.split(',').map(|s| s.trim()).collect();
        if parts.len() >= 17 && parts[2].eq_ignore_ascii_case("LTE") {
            connected = true;
            if service_type == ServiceType::None {
                service_type = ServiceType::Lte;
            }
            primary_band = Some(format!("B{}", parts[9]));
            rsrp = parts[13].parse().ok();
            rsrq = parts[14].parse().ok();
            sinr = parts[16].parse().ok();
        } else if parts.len() >= 9 && parts[0].eq_ignore_ascii_case("NR5G-NSA") {
            connected = true;
            service_type = ServiceType::Nr5g;
            let nr_band = format!("n{}", parts[8]);
            if primary_band.is_none() {
                primary_band = Some(nr_band);
            }
            if let Ok(v) = parts[4].parse::<i32>() {
                rsrp = Some(v);
            }
        } else if parts.len() >= 14 && parts[2].eq_ignore_ascii_case("NR5G-SA") {
            connected = true;
            service_type = ServiceType::Nr5g;
            primary_band = Some(format!("n{}", parts[10]));
            rsrp = parts[12].parse().ok();
            rsrq = parts[13].parse().ok();
        }
    }

    let mut ca_bands: Vec<String> = primary_band.iter().cloned().collect();
    for raw_line in qcainfo.lines() {
        let line = raw_line.trim();
        let Some(rest) = line.strip_prefix("+QCAINFO:") else {
            continue;
        };
        let cleaned = rest.trim().replace('"', "");
        let parts: Vec<&str> = cleaned.split(',').map(|s| s.trim()).collect();
        if parts.len() >= 4 {
            if let Some(b) = normalize_band(parts[3]) {
                if !ca_bands.contains(&b) {
                    ca_bands.push(b);
                }
            }
        }
    }
    if ca_bands.len() > 1 {
        service_type = service_type.with_ca();
    }

    ModemSnapshot {
        connected,
        service_type,
        tech: String::new(),
        bars: -1,
        max_bars: 5,
        rsrp,
        rsrq,
        sinr,
        primary_band,
        ca_bands,
        carrier,
        sim_label: None,
        battery_pct: None,
        charging: None,
        device_name: Some(device_name.to_string()),
        error: None,
        title: String::new(),
        details: String::new(),
    }
    .finalize()
}

fn parse_cops(cops: &str) -> Option<String> {
    let q1 = cops.find('"')?;
    let rest = &cops[q1 + 1..];
    let q2 = rest.find('"')?;
    let s = rest[..q2].trim();
    if s.is_empty() {
        None
    } else {
        Some(s.to_string())
    }
}
