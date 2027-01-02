use crate::profile::{Profile, TriggerType};
use serde::{Deserialize, Serialize};

/// A nearby phone/tablet offering Personal Hotspot, as reported by the platform.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NearbyHotspot {
    pub name: String,
    /// Apple's Instant Hotspot value: 0 = no service, `None` = in service but not reported.
    pub network_type: Option<u8>,
    pub bars: i32,
    #[serde(default = "default_hotspot_max_bars")]
    pub max_bars: i32,
    pub battery_pct: Option<i32>,
    pub carrier: Option<String>,
}

fn default_hotspot_max_bars() -> i32 {
    4
}

/// Platform-captured snapshot of active LAN gateways, Wi-Fi SSID/BSSID, and USB VID:PIDs.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlatformEnv {
    pub wifi_ssid: Option<String>,
    pub wifi_bssid: Option<String>,
    #[serde(default)]
    pub gateways: Vec<String>,
    #[serde(default)]
    pub usb_ids: Vec<String>,
    /// `None` when the platform cannot report nearby hotspots.
    #[serde(default)]
    pub hotspots: Option<Vec<NearbyHotspot>>,
    /// Why `hotspots` is empty, when the platform knows (e.g. a missing permission).
    pub hotspot_error: Option<String>,
}

impl PlatformEnv {
    pub fn normalized(&self) -> Self {
        Self {
            wifi_ssid: self.wifi_ssid.as_deref().and_then(normalize_ssid),
            wifi_bssid: self.wifi_bssid.as_deref().and_then(normalize_bssid),
            gateways: self
                .gateways
                .iter()
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect(),
            usb_ids: self
                .usb_ids
                .iter()
                .map(|s| s.trim().to_ascii_lowercase())
                .filter(|s| !s.is_empty())
                .collect(),
            hotspots: self.hotspots.clone(),
            hotspot_error: self.hotspot_error.clone(),
        }
    }

    pub fn summary(&self) -> String {
        let env = self.normalized();
        let mut parts = Vec::new();
        if !env.gateways.is_empty() {
            parts.push(format!("GW {}", env.gateways.join(",")));
        }
        if let Some(ssid) = &env.wifi_ssid {
            parts.push(format!("Wi-Fi {ssid}"));
        }
        if !env.usb_ids.is_empty() {
            parts.push(format!("USB {}", env.usb_ids.join(",")));
        }
        if parts.is_empty() {
            "No active network/USB detected".to_string()
        } else {
            parts.join(" · ")
        }
    }
}

/// Resolves a hotspot/router host: uses `configured` if non-blank, otherwise active gateway IP, else `fallback`.
pub fn resolve_host(configured: Option<&str>, env: &PlatformEnv, fallback: &str) -> String {
    if let Some(c) = configured {
        let t = c.trim();
        if !t.is_empty() && !t.eq_ignore_ascii_case("auto") {
            return t.to_string();
        }
    }
    if let Some(gw) = env.gateways.first() {
        if !gw.trim().is_empty() {
            return gw.trim().to_string();
        }
    }
    fallback.to_string()
}

/// Selects candidate profiles in priority order:
/// 1. All enabled strict-trigger profiles matching `env`.
/// 2. If none match, all enabled `Auto` fallback profiles.
pub fn select_candidates<'a>(profiles: &'a [Profile], env: &PlatformEnv) -> Vec<&'a Profile> {
    let norm = env.normalized();
    let mut strict = Vec::new();
    let mut fallback = Vec::new();
    for p in profiles {
        if !p.enabled {
            continue;
        }
        if p.trigger_type == TriggerType::Auto {
            fallback.push(p);
        } else if matches_strict(p, &norm) {
            strict.push(p);
        }
    }
    if !strict.is_empty() {
        strict
    } else {
        fallback
    }
}

pub fn matches_strict(p: &Profile, env: &PlatformEnv) -> bool {
    if !p.enabled {
        return false;
    }
    let raw = p.trigger_value.trim();
    match p.trigger_type {
        TriggerType::Usb => {
            let eff = if raw.is_empty() && p.provider_id == "quectel_usb" {
                "2c7c"
            } else {
                raw
            };
            if eff.is_empty() {
                return !env.usb_ids.is_empty();
            }
            for tok in split_tokens(eff) {
                let t = tok.to_ascii_lowercase().replace("0x", "");
                for id in &env.usb_ids {
                    if t.contains(':') {
                        if id == &t {
                            return true;
                        }
                    } else if id.starts_with(&format!("{t}:")) {
                        return true;
                    }
                }
            }
            false
        }
        TriggerType::Gateway => {
            if raw.is_empty() {
                return false;
            }
            split_tokens(raw).iter().any(|t| env.gateways.iter().any(|g| g == t))
        }
        TriggerType::Ssid => {
            let Some(ssid) = &env.wifi_ssid else {
                return false;
            };
            split_tokens(raw).iter().any(|t| ssid.eq_ignore_ascii_case(t))
        }
        TriggerType::Bssid => {
            let Some(bssid) = &env.wifi_bssid else {
                return false;
            };
            split_tokens(raw).iter().any(|t| bssid.eq_ignore_ascii_case(t))
        }
        TriggerType::Auto => false,
    }
}

fn split_tokens(raw: &str) -> Vec<&str> {
    raw.split(',').map(|s| s.trim()).filter(|s| !s.is_empty()).collect()
}

fn normalize_ssid(s: &str) -> Option<String> {
    let mut t = s.trim();
    if t.len() >= 2 && t.starts_with('"') && t.ends_with('"') {
        t = &t[1..t.len() - 1];
    }
    if t.is_empty() || t.eq_ignore_ascii_case("<unknown ssid>") {
        None
    } else {
        Some(t.to_string())
    }
}

fn normalize_bssid(s: &str) -> Option<String> {
    let t = s.trim().to_ascii_lowercase();
    if t.is_empty() || t == "02:00:00:00:00:00" || t == "00:00:00:00:00:00" {
        None
    } else {
        Some(t)
    }
}
