package tech.bitzero.modemstatus;

import tech.bitzero.modemstatus.providers.InseegoMiFiProvider;
import tech.bitzero.modemstatus.providers.NetgearAirCardProvider;
import tech.bitzero.modemstatus.providers.QuectelUsbProvider;

/** Plain-JVM unit tests for Modem Status providers and signal helpers. */
public final class ProviderTest {
    private static int passed = 0;

    public static void main(String[] args) {
        testBarsFromRsrp();
        testNetgearAirCard();
        testInseegoMiFi();
        testQuectelLteCa();
        testQuectelNr5gNsa();
        System.out.println("PASS (" + passed + " assertions)");
    }

    private static void testBarsFromRsrp() {
        eq(5, ModemSnapshot.barsFromRsrp(-80), "rsrp -80");
        eq(4, ModemSnapshot.barsFromRsrp(-90), "rsrp -90");
        eq(3, ModemSnapshot.barsFromRsrp(-100), "rsrp -100");
        eq(2, ModemSnapshot.barsFromRsrp(-110), "rsrp -110");
        eq(1, ModemSnapshot.barsFromRsrp(-120), "rsrp -120");
        eq(0, ModemSnapshot.barsFromRsrp(-130), "rsrp -130");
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

    private static void eq(Object expected, Object actual, String msg) {
        if ((expected == null && actual != null) || (expected != null && !expected.equals(actual))) {
            throw new AssertionError(msg + ": expected <" + expected + "> but was <" + actual + ">");
        }
        passed++;
    }
}
