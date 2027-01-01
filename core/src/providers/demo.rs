use crate::matcher::PlatformEnv;
use crate::model::{ModemSnapshot, ServiceType};
use crate::provider::{ModemProvider, ProviderMeta};
use std::collections::BTreeMap;
use std::sync::atomic::{AtomicUsize, Ordering};

static TICK: AtomicUsize = AtomicUsize::new(0);

pub struct DemoProvider;

impl ModemProvider for DemoProvider {
    fn meta(&self) -> ProviderMeta {
        ProviderMeta {
            id: "demo".to_string(),
            name: "Demo / Simulator".to_string(),
            summary: "Cycles simulated 5G/LTE signal bars for UI & icon testing".to_string(),
            tested: true,
            fields: Vec::new(),
        }
    }

    fn poll(
        &self,
        _config: &BTreeMap<String, String>,
        _env: &PlatformEnv,
        _session: &mut BTreeMap<String, String>,
    ) -> Result<ModemSnapshot, String> {
        let step = TICK.fetch_add(1, Ordering::Relaxed) % 3;
        let (st, rsrp, sinr, primary, ca) = match step {
            0 => (
                ServiceType::Nr5gPlus,
                -82,
                14.5,
                "n77",
                vec!["n77".into(), "B66".into(), "B2".into()],
            ),
            1 => (
                ServiceType::Nr5g,
                -91,
                12.5,
                "n77",
                vec!["n77".into(), "B66".into(), "B2".into()],
            ),
            _ => (
                ServiceType::LtePlus,
                -102,
                10.5,
                "B66",
                vec!["B66".into(), "B2".into()],
            ),
        };
        Ok(ModemSnapshot {
            connected: true,
            service_type: st,
            tech: String::new(),
            bars: -1,
            max_bars: 5,
            rsrp: Some(rsrp),
            rsrq: Some(-10),
            sinr: Some(sinr),
            primary_band: Some(primary.to_string()),
            ca_bands: ca,
            carrier: Some("Verizon".to_string()),
            sim_label: Some("SIM 1".to_string()),
            battery_pct: Some(78),
            charging: Some(true),
            device_name: Some("Demo Modem".to_string()),
            error: None,
            title: String::new(),
            details: String::new(),
        }
        .finalize())
    }
}
