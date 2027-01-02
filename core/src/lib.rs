pub mod engine;
pub mod http;
pub mod matcher;
pub mod model;
pub mod profile;
pub mod provider;
pub mod providers;

#[cfg(test)]
mod tests {
    use crate::matcher::{resolve_host, select_candidates, PlatformEnv};
    use crate::model::{bars_from_rsrp, ServiceType};
    use crate::profile::{Profile, TriggerType};
    use crate::providers::{glinet, host, inseego, ios_tethering, netgear, quectel_at};
    use std::collections::BTreeMap;

    #[test]
    fn test_host_provider_parse() {
        let json = r#"{"connected":true,"tech":"5G","bars":4,"maxBars":4,"rsrp":-86,"rsrq":-9,"sinr":18.0,"primaryBand":"n77","caBands":["n77","B66"],"carrier":"Verizon","batteryPct":85,"charging":true,"deviceName":"Pixel 9 Pro"}"#;
        let s = host::parse(json).unwrap();
        assert!(s.connected);
        assert_eq!(s.tech, "5G");
        assert_eq!(s.bars, 4);
        assert_eq!(s.max_bars, 4);
        assert!(s.details.contains("4/4 bars"));
        assert_eq!(s.primary_band.as_deref(), Some("n77"));
        assert_eq!(s.carrier.as_deref(), Some("Verizon"));
    }

    #[test]
    fn test_bars_and_service_types() {
        assert_eq!(bars_from_rsrp(-80), 5);
        assert_eq!(bars_from_rsrp(-90), 4);
        assert_eq!(bars_from_rsrp(-100), 3);
        assert_eq!(bars_from_rsrp(-110), 2);
        assert_eq!(bars_from_rsrp(-120), 1);
        assert_eq!(bars_from_rsrp(-130), 0);

        assert_eq!(ServiceType::from_raw("5GPLUS"), ServiceType::Nr5gPlus);
        assert_eq!(ServiceType::from_raw("5G UW"), ServiceType::Nr5gPlus);
        assert_eq!(ServiceType::from_raw("NR5G-SA"), ServiceType::Nr5g);
        assert_eq!(ServiceType::from_raw("LTE-A"), ServiceType::LtePlus);
        assert_eq!(ServiceType::from_raw("DC-HSPA+"), ServiceType::HPlus);
        assert_eq!(ServiceType::from_raw("WCDMA"), ServiceType::G3);
        assert_eq!(ServiceType::from_raw("EDGE"), ServiceType::G2);
    }

    #[test]
    fn test_netgear_m8_pro_and_sentinel() {
        let json = r#"{
            "general":{"model":"MR8400","deviceName":"Nighthawk 5G M8 Pro"},
            "power":{"battChargeLevel":100,"charging":false},
            "wwan":{
                "connection":"Connected",
                "registerNetworkDisplay":"AT&T",
                "currentPSserviceType":"5GPLUS",
                "signalStrength":{"rsrp":-90,"rsrq":-11,"bars":4,"sinr":265,"nr5gRsrp":-90,"nr5gRsrq":-11,"nr5gSinr":265},
                "nr5gBandInfo":[{"isPcc":true,"band":77,"channel":"635424","dlBandwidth":"30MHz"},{"isPcc":false,"band":77,"channel":"656736","dlBandwidth":"80MHz"}],
                "lteBandInfo":[{"isPcc":true,"band":2,"channel":"850","dlBandwidth":"20MHz"},{"isPcc":false,"band":30,"channel":"9820","dlBandwidth":"10MHz"},{"isPcc":false,"band":66,"channel":"66985","dlBandwidth":"10MHz"},{"isPcc":false,"band":1,"channel":"0","dlBandwidth":"Unknown"}]
            },
            "wwanadv":{"curBand":"121"}
        }"#;
        let s = netgear::parse(json).unwrap();
        assert!(s.connected);
        assert_eq!(s.tech, "5G+");
        assert_eq!(s.bars, 4);
        assert_eq!(s.rsrp, Some(-90));
        assert_eq!(s.sinr, Some(26.5));
        assert_eq!(s.primary_band.as_deref(), Some("n77"));
        assert_eq!(s.ca_bands, vec!["n77", "B2", "B30", "B66"]);

        let sentinel = r#"{"wwan":{"connection":"Connected","currentPSserviceType":"5GPLUS","signalStrength":{"rsrp":-94,"rsrq":-12,"bars":4,"sinr":120,"nr5gRsrp":-32768,"nr5gRsrq":-32768,"nr5gSinr":-32768}}}"#;
        let s2 = netgear::parse(sentinel).unwrap();
        assert_eq!(s2.rsrp, Some(-94));
        assert_eq!(s2.rsrq, Some(-12));
        assert_eq!(s2.sinr, Some(12.0));
    }

    #[test]
    fn test_inseego_parse() {
        let json = r#"{"statusData":{"statusBarConnectionState":"Connected","statusBarSignalBars":5,"statusBarTechnology":"5G UW","statusBarNetwork":"Verizon","statusBarBatteryPercent":95,"statusBarBatteryChargingState":"Charging","statusBarRsrp":"-83 dBm","statusBarBand":"n77"}}"#;
        let s = inseego::parse(json).unwrap();
        assert!(s.connected);
        assert_eq!(s.tech, "5G+");
        assert_eq!(s.bars, 5);
        assert_eq!(s.rsrp, Some(-83));
        assert_eq!(s.primary_band.as_deref(), Some("n77"));
    }

    #[test]
    fn test_glinet_md5_crypt_and_parse() {
        assert_eq!(
            glinet::md5_crypt("password", "12345678"),
            "$1$12345678$o2n/JiO/h5VviOInWJ4OQ/"
        );
        let json = r#"{"jsonrpc":"2.0","id":3,"result":{"battery":84,"modems":[{"name":"Mudi 7","state":"registered","operator":"T-Mobile","network_type":"5G SA","sim_slot":"1","cells":[{"band":"n41","rsrp":"-86 dBm","rsrq":"-10 dB","sinr":"17.5 dB"},{"band":"n71","rsrp":"-91 dBm"}]}]}}"#;
        let s = glinet::parse(json).unwrap();
        assert!(s.connected);
        assert_eq!(s.tech, "5G+");
        assert_eq!(s.bars, 4);
        assert_eq!(s.primary_band.as_deref(), Some("n41"));
        assert_eq!(s.sim_label.as_deref(), Some("SIM 1"));
    }

    #[test]
    fn test_quectel_at_parse() {
        let qeng = "+QENG: \"servingcell\",\"NOCONN\",\"LTE\",\"FDD\",311,480,337128,208,66536,66,5,5,3330,-84,-10,-58,14,0,-,35\r\nOK\r\n";
        let ca = "+QCAINFO: \"PCC\",66536,100,\"LTE BAND 66\",1,208,-84,-10,-58,14\r\n+QCAINFO: \"SCC\",1000,50,\"LTE BAND 2\",1,297,-92,-12,-65,11\r\nOK\r\n";
        let s = quectel_at::parse_at("EM12-G", qeng, ca, "+COPS: 0,0,\"Verizon\",7\r\nOK\r\n");
        assert!(s.connected);
        assert_eq!(s.tech, "LTE+");
        assert_eq!(s.bars, 5);
        assert_eq!(s.primary_band.as_deref(), Some("B66"));
        assert_eq!(s.ca_bands, vec!["B66", "B2"]);
    }

    #[test]
    fn test_ios_tethering() {
        use crate::provider::ModemProvider;
        let poll = |device: &str, env: &PlatformEnv| {
            let config = BTreeMap::from([("device".to_string(), device.to_string())]);
            ios_tethering::IosTetheringProvider.poll(&config, env, &mut BTreeMap::new())
        };
        let mut env: PlatformEnv = serde_json::from_str(
            r#"{"gateways":["172.20.10.1"],"wifiSsid":"Alex’s iPhone","hotspots":[
                {"name":"Alex’s iPhone","networkType":7,"bars":2,"batteryPct":50},
                {"name":"Alex’s iPad","networkType":8,"bars":3,"batteryPct":75}]}"#,
        )
        .unwrap();

        let s = poll("", &env).unwrap();
        assert!(s.connected);
        assert_eq!((s.tech.as_str(), s.bars, s.max_bars), ("LTE", 2, 4));
        assert_eq!(s.battery_pct, Some(50));
        assert_eq!(poll("alex’s ipad", &env).unwrap().tech, "5G");
        assert!(poll("Other", &env).is_err());

        // Without the SSID, two candidates are ambiguous rather than guessed.
        env.wifi_ssid = None;
        assert!(poll("", &env).unwrap_err().contains("Alex’s iPad"));
        env.hotspots.as_mut().unwrap().truncate(1);
        assert_eq!(poll("", &env).unwrap().tech, "LTE");

        // Android's hands-free data: no radio type, 0-5 scale.
        let hfp: PlatformEnv = serde_json::from_str(
            r#"{"gateways":["172.20.10.1"],"hotspots":[{"name":"Alex’s iPhone","networkType":null,"bars":3,"maxBars":5,"carrier":"AT&T"}]}"#,
        )
        .unwrap();
        let s = poll("", &hfp).unwrap();
        assert!(s.connected);
        assert_eq!((s.tech.as_str(), s.bars, s.max_bars), ("", 3, 5));
        assert_eq!(s.title, "Connected · AT&T");
        let denied: PlatformEnv = serde_json::from_str(
            r#"{"gateways":["172.20.10.1"],"hotspots":[],"hotspotError":"Turn on Bluetooth"}"#,
        )
        .unwrap();
        assert_eq!(poll("", &denied).unwrap_err(), "Turn on Bluetooth");

        // A phone that is merely nearby must not show while on another network.
        env.gateways = vec!["192.168.1.1".into()];
        assert!(poll("", &env).is_err());
        env.hotspots = None;
        assert!(poll("", &env).is_err());
    }

    #[test]
    fn test_trigger_matcher_and_host_resolution() {
        let m8 = Profile {
            id: "m8".into(),
            name: "M8 Pro".into(),
            provider_id: "netgear_aircard".into(),
            enabled: true,
            trigger_type: TriggerType::Gateway,
            trigger_value: "10.50.0.1".into(),
            config: BTreeMap::new(),
        };
        let fb = Profile {
            id: "fb".into(),
            name: "Fallback".into(),
            provider_id: "demo".into(),
            enabled: true,
            trigger_type: TriggerType::Auto,
            trigger_value: String::new(),
            config: BTreeMap::new(),
        };
        let env = PlatformEnv {
            wifi_ssid: Some("\"Jacob's Hotspot\"".into()),
            wifi_bssid: None,
            gateways: vec!["10.50.0.1".into()],
            usb_ids: vec![],
            hotspots: None,
            hotspot_error: None,
        };
        let list = [m8.clone(), fb.clone()];
        let c = select_candidates(&list, &env);
        assert_eq!(c.len(), 1);
        assert_eq!(c[0].id, "m8");
        assert_eq!(resolve_host(None, &env, "192.168.1.1"), "10.50.0.1");
        assert_eq!(resolve_host(Some("192.168.2.1"), &env, "192.168.1.1"), "192.168.2.1");
    }
}
