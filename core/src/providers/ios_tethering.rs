use crate::matcher::{NearbyHotspot, PlatformEnv};
use crate::model::{ModemSnapshot, ServiceType};
use crate::provider::{FieldMeta, FieldType, ModemProvider, ProviderMeta};
use std::collections::BTreeMap;

/// iOS always hands out this gateway for Personal Hotspot (Wi-Fi, USB and Bluetooth).
const IOS_GATEWAY: &str = "172.20.10.1";

/// iPhone / iPad Personal Hotspot. The platform shell supplies `PlatformEnv::hotspots`
/// (macOS: Instant Hotspot data; Android: Bluetooth hands-free, which has no LTE/5G); this picks the tethered device and normalizes it.
pub struct IosTetheringProvider;

impl ModemProvider for IosTetheringProvider {
    fn meta(&self) -> ProviderMeta {
        ProviderMeta {
            id: "ios_tethering".to_string(),
            name: "iPhone / iPad Tethering".to_string(),
            summary: if cfg!(target_os = "android") {
                "Reads signal bars over Bluetooth. Pair with the iPhone or iPad first.".to_string()
            } else {
                "Reads Instant Hotspot signal from an iPhone or iPad on the same Apple Account".to_string()
            },
            tested: cfg!(target_os = "macos"),
            fields: vec![FieldMeta::new(
                "device",
                "Device name (optional)",
                "",
                FieldType::Text,
                "Auto (connected hotspot)",
            )],
        }
    }

    fn poll(
        &self,
        config: &BTreeMap<String, String>,
        env: &PlatformEnv,
        _session: &mut BTreeMap<String, String>,
    ) -> Result<ModemSnapshot, String> {
        let hotspots = env.hotspots.as_deref().ok_or("Not available on this platform yet")?;
        if !env.gateways.iter().any(|g| g == IOS_GATEWAY) {
            return Err("Not connected to an iPhone/iPad hotspot".into());
        }
        if let (true, Some(e)) = (hotspots.is_empty(), &env.hotspot_error) {
            return Err(e.clone());
        }
        let wanted = config.get("device").map(|s| s.trim()).unwrap_or("");
        pick(hotspots, wanted, env.normalized().wifi_ssid.as_deref()).map(snapshot)
    }
}

fn pick<'a>(
    hotspots: &'a [NearbyHotspot],
    wanted: &str,
    ssid: Option<&str>,
) -> Result<&'a NearbyHotspot, String> {
    let named = |n: &str| hotspots.iter().find(|h| h.name.eq_ignore_ascii_case(n));
    if !wanted.is_empty() {
        return named(wanted).ok_or_else(|| format!("{wanted} not found nearby"));
    }
    // A Personal Hotspot's SSID is the device's name.
    if let Some(h) = ssid.and_then(named) {
        return Ok(h);
    }
    match hotspots {
        [] => Err("Searching for hotspot…".into()),
        [only] => Ok(only),
        many => {
            let names: Vec<&str> = many.iter().map(|h| h.name.as_str()).collect();
            Err(format!("Set device name: {}", names.join(" or ")))
        }
    }
}

fn snapshot(h: &NearbyHotspot) -> ModemSnapshot {
    // Values and labels from macOS 27's SFRemoteHotspotDevice.
    let service_type = match h.network_type.unwrap_or(0) {
        1..=3 => ServiceType::G2, // 1x, GPRS, EDGE
        4 => ServiceType::G3,
        5 => ServiceType::H,
        6 | 7 => ServiceType::Lte, // 4G, LTE
        8 => ServiceType::Nr5g,
        _ => ServiceType::None,
    };
    ModemSnapshot {
        connected: h.network_type != Some(0),
        service_type,
        tech: String::new(),
        bars: h.bars,
        max_bars: h.max_bars,
        rsrp: None,
        rsrq: None,
        sinr: None,
        primary_band: None,
        ca_bands: Vec::new(),
        carrier: h.carrier.clone(),
        sim_label: None,
        battery_pct: h.battery_pct,
        charging: None,
        device_name: Some(h.name.clone()),
        error: None,
        title: String::new(),
        details: String::new(),
    }
    .finalize()
}
