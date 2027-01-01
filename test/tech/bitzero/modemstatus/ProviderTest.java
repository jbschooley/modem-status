package tech.bitzero.modemstatus;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tech.bitzero.modemstatus.providers.GlInetProvider;
import tech.bitzero.modemstatus.providers.InseegoMiFiProvider;
import tech.bitzero.modemstatus.providers.NetgearAirCardProvider;
import tech.bitzero.modemstatus.providers.QuectelUsbProvider;

/** Plain-JVM unit tests for Modem Status providers, profiles, and triggers. */
public final class ProviderTest {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        testBarsFromRsrp();
        testNetgearAirCard();
        testNetgearM8Pro();
        testInseegoMiFi();
        testGlInet();
        testQuectelLteCa();
        testQuectelNr5gNsa();
        testProfileJsonRoundTrip();
        testTriggerMatching();
        System.out.println("PASS (" + passed + " assertions)");
    }

    private static void testBarsFromRsrp() {
        eq(5, ModemSnapshot.barsFromRsrp(-80), "rsrp -80");
        eq(4, ModemSnapshot.barsFromRsrp(-90), "rsrp -90");
        eq(3, ModemSnapshot.barsFromRsrp(-100), "rsrp -100");
        eq(2, ModemSnapshot.barsFromRsrp(-110), "rsrp -110");
        eq(1, ModemSnapshot.barsFromRsrp(-120), "rsrp -120");
        eq(0, ModemSnapshot.barsFromRsrp(-130), "rsrp -130");
        eq(ModemSnapshot.ServiceType.NR5G_PLUS, ModemSnapshot.ServiceType.fromRaw("5GPLUS"), "5GPLUS");
        eq(ModemSnapshot.ServiceType.NR5G_PLUS, ModemSnapshot.ServiceType.fromRaw("5G UW"), "5G UW");
        eq(ModemSnapshot.ServiceType.NR5G, ModemSnapshot.ServiceType.fromRaw("NR5G-SA"), "NR5G-SA");
        eq(ModemSnapshot.ServiceType.LTE_PLUS, ModemSnapshot.ServiceType.fromRaw("LTE-A"), "LTE-A");
        eq(ModemSnapshot.ServiceType.H_PLUS, ModemSnapshot.ServiceType.fromRaw("DC-HSPA+"), "DC-HSPA+");
        eq(ModemSnapshot.ServiceType.G3, ModemSnapshot.ServiceType.fromRaw("WCDMA"), "WCDMA");
        eq(ModemSnapshot.ServiceType.G2, ModemSnapshot.ServiceType.fromRaw("EDGE"), "EDGE");
        eq("10.50.0.1", TriggerMatcher.resolveHost(null, "10.50.0.1", "192.168.1.1"), "explicit host");
        eq("192.168.1.1", TriggerMatcher.resolveHost(null, "", "192.168.1.1"), "fallback host");
    }

    private static void testNetgearAirCard() {
        String json = "{"
                + "\"general\":{\"model\":\"AC791L\"},"
                + "\"power\":{\"battChargeLevel\":82,\"charging\":true},"
                + "\"wwan\":{"
                + "  \"connection\":\"Connected\","
                + "  \"registerNetworkDisplay\":\"Verizon\","
                + "  \"currentPSserviceType\":\"LTE\","
                + "  \"signalStrength\":{\"bars\":4,\"rsrp\":-89,\"rsrq\":-9,\"sinr\":15.4}"
                + "},"
                + "\"wwanadv\":{"
                + "  \"curBand\":\"LTE B66\","
                + "  \"ca\":[{\"band\":\"LTE B66\"},{\"band\":\"LTE Band 13\"}]"
                + "}"
                + "}";
        ModemSnapshot s = NetgearAirCardProvider.parse(json);
        eq(true, s.connected, "netgear connected");
        eq("AC791L", s.deviceName, "netgear model");
        eq("LTE+", s.tech, "netgear CA upgrades LTE to LTE+");
        eq(4, s.bars, "netgear bars");
        eq(-89, s.rsrp, "netgear rsrp");
        eq("B66", s.primaryBand, "netgear primaryBand");
        eq(2, s.caBands.size(), "netgear ca count");
        eq("B13", s.caBands.get(1), "netgear scc band");
        eq("Verizon", s.carrier, "netgear carrier");
        eq(82, s.batteryPct, "netgear battery");
        eq(true, s.charging, "netgear charging");
    }

    private static void testNetgearM8Pro() {
        String json = "{"
                + "\"general\":{\"model\":\"MR8400\",\"deviceName\":\"Nighthawk 5G M8 Pro\"},"
                + "\"power\":{\"battChargeLevel\":100,\"charging\":false},"
                + "\"wwan\":{"
                + "  \"connection\":\"Connected\","
                + "  \"registerNetworkDisplay\":\"AT&T\","
                + "  \"currentPSserviceType\":\"5GPLUS\","
                + "  \"signalStrength\":{\"rsrp\":-90,\"rsrq\":-11,\"bars\":4,\"sinr\":265,\"nr5gRsrp\":-90,\"nr5gRsrq\":-11,\"nr5gSinr\":265},"
                + "  \"nr5gBandInfo\":[{\"isPcc\":true,\"band\":77,\"channel\":\"635424\",\"dlBandwidth\":\"30MHz\"},{\"isPcc\":false,\"band\":77,\"channel\":\"656736\",\"dlBandwidth\":\"80MHz\"}],"
                + "  \"lteBandInfo\":[{\"isPcc\":true,\"band\":2,\"channel\":\"850\",\"dlBandwidth\":\"20MHz\"},{\"isPcc\":false,\"band\":30,\"channel\":\"9820\",\"dlBandwidth\":\"10MHz\"},{\"isPcc\":false,\"band\":66,\"channel\":\"66985\",\"dlBandwidth\":\"10MHz\"},{\"isPcc\":false,\"band\":1,\"channel\":\"0\",\"dlBandwidth\":\"Unknown\"}]"
                + "},"
                + "\"wwanadv\":{\"curBand\":\"121\"}"
                + "}";
        ModemSnapshot s = NetgearAirCardProvider.parse(json);
        eq(true, s.connected, "m8 connected");
        eq("Nighthawk 5G M8 Pro", s.deviceName, "m8 name");
        eq("5G+", s.tech, "m8 5GPLUS -> 5G+");
        eq(4, s.bars, "m8 bars");
        eq(-90, s.rsrp, "m8 rsrp");
        eq(26.5, s.sinr, "m8 sinr tenths -> 26.5");
        eq("n77", s.primaryBand, "m8 primaryBand");
        eq(4, s.caBands.size(), "m8 ca count (n77+B2+B30+B66, ignoring inactive B1)");
        eq("AT&T", s.carrier, "m8 carrier");
        eq(100, s.batteryPct, "m8 battery");

        // Sentinel -32768 on nr5gRsrp/nr5gRsrq/nr5gSinr must fall back to LTE values
        String lteFallbackJson = "{"
                + "\"wwan\":{"
                + "  \"connection\":\"Connected\","
                + "  \"currentPSserviceType\":\"5GPLUS\","
                + "  \"signalStrength\":{\"rsrp\":-94,\"rsrq\":-12,\"bars\":4,\"sinr\":120,\"nr5gRsrp\":-32768,\"nr5gRsrq\":-32768,\"nr5gSinr\":-32768}"
                + "}}";
        ModemSnapshot s2 = NetgearAirCardProvider.parse(lteFallbackJson);
        eq(-94, s2.rsrp, "m8 fallback lte rsrp");
        eq(-12, s2.rsrq, "m8 fallback lte rsrq");
        eq(12.0, s2.sinr, "m8 fallback lte sinr");
    }

    private static void testInseegoMiFi() {
        String json = "{"
                + "\"statusData\":{"
                + "  \"statusBarConnectionState\":\"Connected\","
                + "  \"statusBarSignalBars\":5,"
                + "  \"statusBarTechnology\":\"5G UW\","
                + "  \"statusBarNetwork\":\"Verizon\","
                + "  \"statusBarBatteryPercent\":95,"
                + "  \"statusBarBatteryChargingState\":\"Charging\","
                + "  \"statusBarRsrp\":\"-83 dBm\","
                + "  \"statusBarBand\":\"n77\""
                + "}"
                + "}";
        ModemSnapshot s = InseegoMiFiProvider.parse(json);
        eq(true, s.connected, "inseego connected");
        eq("5G+", s.tech, "inseego 5G UW -> 5G+");
        eq(5, s.bars, "inseego bars");
        eq(-83, s.rsrp, "inseego rsrp");
        eq("n77", s.primaryBand, "inseego band");
        eq("Verizon", s.carrier, "inseego carrier");
        eq(95, s.batteryPct, "inseego bat");
        eq(true, s.charging, "inseego charging");
    }

    private static void testGlInet() throws Exception {
        // Verified against: openssl passwd -1 -salt 12345678 password
        eq("$1$12345678$o2n/JiO/h5VviOInWJ4OQ/", GlInetProvider.md5Crypt("password", "12345678"), "md5Crypt vector");

        String json = "{"
                + "\"jsonrpc\":\"2.0\",\"id\":3,\"result\":{"
                + "  \"battery\":84,"
                + "  \"modems\":[{"
                + "    \"name\":\"Mudi 7\","
                + "    \"state\":\"registered\","
                + "    \"operator\":\"T-Mobile\","
                + "    \"network_type\":\"5G SA\","
                + "    \"sim_slot\":\"1\","
                + "    \"cells\":["
                + "      {\"band\":\"n41\",\"rsrp\":\"-86 dBm\",\"rsrq\":\"-10 dB\",\"sinr\":\"17.5 dB\"},"
                + "      {\"band\":\"n71\",\"rsrp\":\"-91 dBm\"}"
                + "    ]"
                + "  }]"
                + "}"
                + "}";
        ModemSnapshot s = GlInetProvider.parse(json);
        eq(true, s.connected, "glinet connected");
        eq("Mudi 7", s.deviceName, "glinet model");
        eq("5G+", s.tech, "glinet 5G CA");
        eq(4, s.bars, "glinet bars from -86 rsrp");
        eq(-86, s.rsrp, "glinet rsrp");
        eq("n41", s.primaryBand, "glinet primary band");
        eq(2, s.caBands.size(), "glinet ca count");
        eq("T-Mobile", s.carrier, "glinet carrier");
        eq("SIM 1", s.simLabel, "glinet sim");
        eq(84, s.batteryPct, "glinet bat");
    }

    private static void testQuectelLteCa() {
        String qeng = "+QENG: \"servingcell\",\"NOCONN\",\"LTE\",\"FDD\",311,480,337128,208,66536,66,5,5,3330,-84,-10,-58,14,0,-,35\r\nOK\r\n";
        String ca = "+QCAINFO: \"PCC\",66536,100,\"LTE BAND 66\",1,208,-84,-10,-58,14\r\n"
                + "+QCAINFO: \"SCC\",1000,50,\"LTE BAND 2\",1,297,-92,-12,-65,11\r\nOK\r\n";
        String cops = "+COPS: 0,0,\"Verizon\",7\r\nOK\r\n";
        ModemSnapshot s = QuectelUsbProvider.parse("EM12-G", qeng, ca, cops);
        eq(true, s.connected, "quectel lte connected");
        eq("LTE+", s.tech, "quectel lte CA");
        eq(5, s.bars, "quectel bars from -84 rsrp");
        eq("B66", s.primaryBand, "quectel primary band");
        eq(2, s.caBands.size(), "quectel ca count");
        eq("B2", s.caBands.get(1), "quectel scc band");
        eq("Verizon", s.carrier, "quectel carrier");
    }

    private static void testQuectelNr5gNsa() {
        String qeng = "+QENG: \"servingcell\",\"CONNECT\"\r\n"
                + "+QENG: \"LTE\",\"FDD\",311,480,337128,208,66536,66,5,5,3330,-88,-10,-58,14\r\n"
                + "+QENG: \"NR5G-NSA\",311,480,208,-82,16,-11,648672,77,12,1\r\nOK\r\n";
        ModemSnapshot s = QuectelUsbProvider.parse("RM502Q-AE", qeng, "", "+COPS: 0,0,\"T-Mobile\",7");
        eq(true, s.connected, "quectel nr5g connected");
        eq("5G", s.tech, "quectel nr5g tech");
        eq(-82, s.rsrp, "quectel nr5g rsrp");
        eq("n77", s.primaryBand, "quectel nr5g band");
        eq("T-Mobile", s.carrier, "quectel nr5g carrier");
    }

    private static void testProfileJsonRoundTrip() {
        Map<String, String> c1 = new LinkedHashMap<>();
        c1.put("host", "192.168.1.1");
        c1.put("password", "p\"w\\1");
        Profile p1 = new Profile("p1", "M8 Pro", "netgear_aircard", true,
                Profile.TriggerType.WIFI_SSID, "Nighthawk-M8", c1);
        Profile p2 = new Profile("p2", "Quectel", "quectel_usb", false,
                Profile.TriggerType.USB_DEVICE, "2c7c", Collections.emptyMap());

        String json = Profile.toJson(Arrays.asList(p1, p2));
        List<Profile> parsed = Profile.fromJson(json);
        eq(2, parsed.size(), "profile count");
        eq("M8 Pro", parsed.get(0).name, "p1 name");
        eq(Profile.TriggerType.WIFI_SSID, parsed.get(0).triggerType, "p1 trigger");
        eq("Nighthawk-M8", parsed.get(0).triggerValue, "p1 trigger value");
        eq("p\"w\\1", parsed.get(0).config.get("password"), "p1 escaped password");
        eq(false, parsed.get(1).enabled, "p2 disabled");
        eq(Profile.TriggerType.USB_DEVICE, parsed.get(1).triggerType, "p2 trigger");
    }

    private static void testTriggerMatching() {
        Profile usb = new Profile("u1", "Quectel", "quectel_usb", true,
                Profile.TriggerType.USB_DEVICE, "2c7c", Collections.emptyMap());
        Profile m8 = new Profile("m8", "M8 Pro", "netgear_aircard", true,
                Profile.TriggerType.WIFI_SSID, "Nighthawk-M8", Collections.emptyMap());
        Profile ac = new Profile("ac", "AC791L", "netgear_aircard", true,
                Profile.TriggerType.GATEWAY_IP, "192.168.2.1", Collections.emptyMap());
        Profile bssid = new Profile("bs", "Exact AP", "netgear_aircard", true,
                Profile.TriggerType.WIFI_BSSID, "AA:BB:CC:DD:EE:FF", Collections.emptyMap());
        Profile fb = new Profile("fb", "Fallback", "demo", true,
                Profile.TriggerType.AUTO_FALLBACK, "", Collections.emptyMap());
        List<Profile> all = Arrays.asList(usb, m8, ac, bssid, fb);

        // USB attached beats fallback
        TriggerMatcher.Env usbEnv = new TriggerMatcher.Env("\"HomeWiFi\"", null,
                new HashSet<>(Collections.singletonList("192.168.1.1")),
                new HashSet<>(Collections.singletonList("2c7c:0512")));
        List<Profile> c1 = TriggerMatcher.selectCandidates(all, usbEnv);
        eq(1, c1.size(), "usb strict match");
        eq("u1", c1.get(0).id, "usb profile selected");

        // Wi-Fi SSID match (quotes stripped, case-insensitive)
        TriggerMatcher.Env wifiEnv = new TriggerMatcher.Env("\"nighthawk-m8\"", "11:22:33:44:55:66",
                new HashSet<>(Collections.singletonList("192.168.1.1")), Collections.emptySet());
        List<Profile> c2 = TriggerMatcher.selectCandidates(all, wifiEnv);
        eq(1, c2.size(), "ssid match");
        eq("m8", c2.get(0).id, "m8 selected");

        // Gateway match
        TriggerMatcher.Env gwEnv = new TriggerMatcher.Env(null, null,
                new HashSet<>(Collections.singletonList("192.168.2.1")), Collections.emptySet());
        eq("ac", TriggerMatcher.selectCandidates(all, gwEnv).get(0).id, "gateway match");

        // BSSID match
        TriggerMatcher.Env bssidEnv = new TriggerMatcher.Env("<unknown ssid>", "aa:bb:cc:dd:ee:ff",
                Collections.emptySet(), Collections.emptySet());
        eq("bs", TriggerMatcher.selectCandidates(all, bssidEnv).get(0).id, "bssid match");

        // Nothing matches strict -> falls back to AUTO_FALLBACK
        TriggerMatcher.Env homeEnv = new TriggerMatcher.Env("\"HomeWiFi\"", "00:11:22:33:44:55",
                new HashSet<>(Collections.singletonList("10.0.0.1")), Collections.emptySet());
        eq("fb", TriggerMatcher.selectCandidates(all, homeEnv).get(0).id, "fallback selected");

        // Without fallback -> empty (idle)
        eq(0, TriggerMatcher.selectCandidates(Arrays.asList(usb, m8, ac), homeEnv).size(), "idle when no match");
    }

    private static void eq(Object expected, Object actual, String msg) {
        if ((expected == null && actual != null) || (expected != null && !expected.equals(actual))) {
            throw new AssertionError(msg + ": expected <" + expected + "> but was <" + actual + ">");
        }
        passed++;
    }
}
