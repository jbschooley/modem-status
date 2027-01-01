use serde::{Deserialize, Serialize};

/// Standardized cellular radio service types mapped by every ModemProvider.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ServiceType {
    #[default]
    None,
    G2,
    G3,
    H,
    HPlus,
    Lte,
    LtePlus,
    Nr5g,
    Nr5gPlus,
}

impl ServiceType {
    pub fn badge(self) -> &'static str {
        match self {
            ServiceType::None => "",
            ServiceType::G2 => "2G",
            ServiceType::G3 => "3G",
            ServiceType::H => "H",
            ServiceType::HPlus => "H+",
            ServiceType::Lte => "LTE",
            ServiceType::LtePlus => "LTE+",
            ServiceType::Nr5g => "5G",
            ServiceType::Nr5gPlus => "5G+",
        }
    }

    /// Upgrades LTE -> LTE+ or 5G -> 5G+ when carrier aggregation is active.
    pub fn with_ca(self) -> Self {
        match self {
            ServiceType::Lte => ServiceType::LtePlus,
            ServiceType::Nr5g => ServiceType::Nr5gPlus,
            other => other,
        }
    }

    /// Maps common modem/router service-type strings to a standard ServiceType.
    pub fn from_raw(raw: &str) -> Self {
        let u = raw.trim().to_ascii_uppercase();
        if u.is_empty() {
            return ServiceType::None;
        }
        if (u.contains("5G") || u.contains("NR"))
            && (u.contains("UW")
                || u.contains("UC")
                || u.contains("PLUS")
                || u.contains('+')
                || u.contains("CA"))
        {
            return ServiceType::Nr5gPlus;
        }
        if u.contains("5G") || u.contains("NR") {
            return ServiceType::Nr5g;
        }
        if u.contains("LTE+")
            || u.contains("LTE-A")
            || u.contains("LTE_CA")
            || u.contains("4G+")
        {
            return ServiceType::LtePlus;
        }
        if u.contains("LTE") || u.contains("4G") {
            return ServiceType::Lte;
        }
        if u.contains("HSPA+") || u.contains("DC-HSPA") || u == "H+" {
            return ServiceType::HPlus;
        }
        if u.contains("HSPA") || u.contains("HSDPA") || u.contains("HSUPA") || u == "H" {
            return ServiceType::H;
        }
        if u.contains("WCDMA") || u.contains("UMTS") || u.contains("EVDO") || u.contains("3G") {
            return ServiceType::G3;
        }
        if u.contains("EDGE") || u.contains("GPRS") || u.contains("GSM") || u.contains("2G") {
            return ServiceType::G2;
        }
        ServiceType::None
    }
}

/// Normalized cellular telemetry returned by any ModemProvider.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ModemSnapshot {
    pub connected: bool,
    pub service_type: ServiceType,
    pub tech: String,
    pub bars: i32,
    #[serde(default = "default_max_bars")]
    pub max_bars: i32,
    pub rsrp: Option<i32>,
    pub rsrq: Option<i32>,
    pub sinr: Option<f64>,
    pub primary_band: Option<String>,
    pub ca_bands: Vec<String>,
    pub carrier: Option<String>,
    pub sim_label: Option<String>,
    pub battery_pct: Option<i32>,
    pub charging: Option<bool>,
    pub device_name: Option<String>,
    pub error: Option<String>,
    pub title: String,
    pub details: String,
}

impl ModemSnapshot {
    pub fn error(device_name: impl Into<String>, message: impl Into<String>) -> Self {
        let dev = device_name.into();
        let msg = message.into();
        let title = if dev.is_empty() {
            msg.clone()
        } else {
            format!("{dev}: {msg}")
        };
        Self {
            connected: false,
            service_type: ServiceType::None,
            tech: String::new(),
            bars: -1,
            max_bars: 5,
            rsrp: None,
            rsrq: None,
            sinr: None,
            primary_band: None,
            ca_bands: Vec::new(),
            carrier: None,
            sim_label: None,
            battery_pct: None,
            charging: None,
            device_name: Some(dev),
            error: Some(msg),
            title,
            details: "Waiting for modem…".to_string(),
        }
    }

    pub fn finalize(mut self) -> Self {
        if self.max_bars < 3 || self.max_bars > 5 {
            self.max_bars = 5;
        }
        if self.tech.is_empty() && self.service_type != ServiceType::None {
            self.tech = self.service_type.badge().to_string();
        }
        if self.bars < 0 {
            if let Some(rsrp) = self.rsrp {
                self.bars = bars_from_rsrp(rsrp);
                self.max_bars = 5;
            }
        } else if self.bars > self.max_bars {
            self.bars = self.max_bars;
        }
        self.title = self.format_title();
        self.details = self.format_details();
        self
    }

    fn format_title(&self) -> String {
        if let Some(err) = &self.error {
            return match &self.device_name {
                Some(d) if !d.is_empty() => format!("{d}: {err}"),
                _ => err.clone(),
            };
        }
        let mut parts = Vec::new();
        if !self.tech.is_empty() {
            parts.push(self.tech.clone());
        } else {
            parts.push(if self.connected { "Connected" } else { "No service" }.to_string());
        }
        if let Some(b) = &self.primary_band {
            if !b.is_empty() {
                parts.push(b.clone());
            }
        }
        if let Some(r) = self.rsrp {
            parts.push(format!("{r} dBm"));
        }
        if let Some(c) = &self.carrier {
            if !c.is_empty() {
                parts.push(c.clone());
            }
        }
        parts.join(" · ")
    }

    fn format_details(&self) -> String {
        if self.error.is_some() {
            return "Waiting for modem…".to_string();
        }
        let mut parts = Vec::new();
        if self.bars >= 0 {
            parts.push(format!("{}/{} bars", self.bars, self.max_bars));
        }
        if !self.ca_bands.is_empty() {
            parts.push(format!("CA: {}", self.ca_bands.join("+")));
        }
        if let Some(s) = self.sinr {
            parts.push(format!("SINR {s:.1} dB"));
        }
        if let Some(q) = self.rsrq {
            parts.push(format!("RSRQ {q} dB"));
        }
        if let Some(sim) = &self.sim_label {
            if !sim.is_empty() {
                parts.push(sim.clone());
            }
        }
        if let Some(bat) = self.battery_pct {
            let bolt = if self.charging == Some(true) { " ⚡" } else { "" };
            parts.push(format!("Bat {bat}%{bolt}"));
        }
        if let Some(dev) = &self.device_name {
            if !dev.is_empty() {
                parts.push(dev.clone());
            }
        }
        if parts.is_empty() {
            "Connected".to_string()
        } else {
            parts.join(" · ")
        }
    }
}

fn default_max_bars() -> i32 {
    5
}

/// Standard 5-bar mapping from LTE/NR RSRP (dBm).
pub fn bars_from_rsrp(rsrp: i32) -> i32 {
    if rsrp >= -85 {
        5
    } else if rsrp >= -95 {
        4
    } else if rsrp >= -105 {
        3
    } else if rsrp >= -115 {
        2
    } else if rsrp >= -125 {
        1
    } else {
        0
    }
}

/// Normalizes band strings like "LTE B4", "LTE Band 13", "n77" -> "B4", "B13", "n77".
pub fn normalize_band(raw: &str) -> Option<String> {
    let s = raw.trim();
    if s.is_empty() {
        return None;
    }
    let lower = s.to_ascii_lowercase();
    let is_nr = lower.contains("nr") || lower.contains("5g") || s.starts_with('n');
    let bytes = s.as_bytes();
    for i in 0..bytes.len() {
        let b = bytes[i];
        if b.is_ascii_digit() {
            // Ensure preceded by Band/B/n or whitespace
            let prev = if i > 0 { bytes[i - 1] } else { b' ' };
            if prev == b'B' || prev == b'b' || prev == b'n' || prev == b'N' || prev == b' ' {
                let mut end = i;
                while end < bytes.len() && bytes[end].is_ascii_digit() {
                    end += 1;
                }
                let digits = &s[i..end];
                return Some(format!("{}{digits}", if is_nr { "n" } else { "B" }));
            }
        }
    }
    Some(s.to_string())
}
