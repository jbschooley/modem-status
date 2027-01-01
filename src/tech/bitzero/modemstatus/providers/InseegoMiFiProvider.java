package tech.bitzero.modemstatus.providers;

import android.content.Context;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.Map;
import tech.bitzero.modemstatus.Http;
import tech.bitzero.modemstatus.Json;
import tech.bitzero.modemstatus.ModemProvider;
import tech.bitzero.modemstatus.ModemSnapshot;
import tech.bitzero.modemstatus.TriggerMatcher;

/**
 * Inseego / Novatel MiFi hotspots (8800L, M2100, M3100) via /srv/status.
 */
public final class InseegoMiFiProvider implements ModemProvider {
    private static final Field[] FIELDS = {
            new Field("host", "Hotspot IP / Host (optional)", "", FieldType.TEXT, "Auto (current gateway IP)"),
            new Field("password", "Admin password (optional)", "", FieldType.PASSWORD, "Needed on some firmware")
    };

    @Override public String id() { return "inseego_mifi"; }
    @Override public String name() { return "Inseego MiFi (8800L / M2100 / M3100)"; }
    @Override public String summary() { return "Polls http://<host>/srv/status JSON"; }
    @Override public boolean tested() { return false; }
    @Override public Field[] fields() { return FIELDS; }

    @Override
    public ModemSnapshot poll(Context context, Map<String, String> config, Map<String, String> session) throws Exception {
        String host = TriggerMatcher.resolveHost(context, config.get("host"), "192.168.1.1");
        String base = host.startsWith("http") ? host : "http://" + host;
        String cookie = session.get("cookie");

        Http.Response resp = Http.get(base + "/srv/status", cookie, 4000);
        if (resp.cookies != null) session.put("cookie", resp.cookies);

        String pass = config.getOrDefault("password", "");
        if ((resp.code == 401 || resp.code == 403 || !resp.body.trim().startsWith("{")) && !pass.isEmpty()) {
            String form = "shaPassword=" + URLEncoder.encode(pass, "UTF-8")
                    + "&password=" + URLEncoder.encode(pass, "UTF-8");
            Http.Response login = Http.postForm(base + "/submitLogin/", form, session.get("cookie"), 4000);
            if (login.cookies != null) session.put("cookie", login.cookies);
            resp = Http.get(base + "/srv/status", session.get("cookie"), 4000);
        }

        if (resp.code != 200 || !resp.body.trim().startsWith("{")) {
            return ModemSnapshot.error("Inseego", "HTTP " + resp.code);
        }
        return parse(resp.body);
    }

    /** Pure-Java parser (unit-testable on JVM). */
    public static ModemSnapshot parse(String json) {
        Json.Obj root = Json.parseObject(json);
        Json.Obj d = root.obj("statusData");
        if (d == null) d = root;

        String connState = d.str("statusBarConnectionState", "");
        boolean connected = "Connected".equalsIgnoreCase(connState)
                || "1".equals(connState)
                || d.intVal("statusBarSignalBars", 0) > 0;
        int bars = d.intVal("statusBarSignalBars", -1);
        ModemSnapshot.ServiceType serviceType = ModemSnapshot.ServiceType.fromRaw(d.str("statusBarTechnology", ""));
        String carrier = d.str("statusBarNetwork", "");
        Integer bat = d.optInt("statusBarBatteryPercent");
        String batState = d.str("statusBarBatteryChargingState", "");
        Boolean charging = batState.isEmpty() ? null : batState.toLowerCase().contains("charg");

        Integer rsrp = d.optIntClean("statusBarRsrp");
        if (rsrp == null) rsrp = d.optIntClean("rsrp");
        Integer rsrq = d.optIntClean("statusBarRsrq");
        Double sinr = d.optDoubleClean("statusBarSnr");
        String band = NetgearAirCardProvider.normalizeBand(d.str("statusBarBand", ""));

        return new ModemSnapshot.Builder()
                .deviceName("Inseego MiFi")
                .connected(connected)
                .serviceType(serviceType)
                .bars(bars)
                .rsrp(rsrp)
                .rsrq(rsrq)
                .sinr(sinr)
                .primaryBand(band)
                .caBands(band != null ? Collections.singletonList(band) : Collections.emptyList())
                .carrier(carrier)
                .batteryPct(bat)
                .charging(charging)
                .build();
    }
}
