package tech.bitzero.modemstatus.providers;

import android.content.Context;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tech.bitzero.modemstatus.Http;
import tech.bitzero.modemstatus.Json;
import tech.bitzero.modemstatus.ModemProvider;
import tech.bitzero.modemstatus.ModemSnapshot;

/**
 * Netgear AirCard / Jetpack hotspots exposing /api/model.json
 * (AC791L, AC815S, Nighthawk M1/MR1100, M2/MR2100, LM1200).
 */
public final class NetgearAirCardProvider implements ModemProvider {
    private static final Field[] FIELDS = {
            new Field("host", "Hotspot IP / Host", "192.168.1.1", FieldType.TEXT, "e.g. 192.168.1.1"),
            new Field("password", "Admin password (optional)", "", FieldType.PASSWORD, "Leave blank if unauthenticated")
    };

    @Override public String id() { return "netgear_aircard"; }
    @Override public String name() { return "Netgear AirCard / Jetpack (model.json)"; }
    @Override public String summary() { return "AC791L, AC815S, Nighthawk M1/M2, LM1200 via /api/model.json"; }
    @Override public boolean tested() { return false; }
    @Override public Field[] fields() { return FIELDS; }

    @Override
    public ModemSnapshot poll(Context context, Map<String, String> config, Map<String, String> session) throws Exception {
        String host = config.getOrDefault("host", "192.168.1.1").trim();
        if (host.isEmpty()) host = "192.168.1.1";
        String base = host.startsWith("http") ? host : "http://" + host;
        String cookie = session.get("cookie");

        Http.Response resp = Http.get(base + "/api/model.json?internalapi=1", cookie, 4000);
        if (resp.cookies != null) session.put("cookie", resp.cookies);

        String pass = config.getOrDefault("password", "");
        if ((resp.code == 401 || resp.code == 403 || !resp.body.trim().startsWith("{")) && !pass.isEmpty()) {
            // Attempt AirCard form login using session secToken if present
            Http.Response pre = Http.get(base + "/api/model.json", null, 4000);
            String token = "";
            if (pre.body.trim().startsWith("{")) {
                Json.Obj j = Json.parseObject(pre.body);
                Json.Obj sec = j.obj("session");
                if (sec != null) token = sec.str("secToken", "");
            }
            String form = "token=" + URLEncoder.encode(token, "UTF-8")
                    + "&ok_redirect=%2Findex.html&err_redirect=%2Findex.html&session.password="
                    + URLEncoder.encode(pass, "UTF-8");
            Http.Response login = Http.postForm(base + "/Forms/config", form, pre.cookies, 4000);
            if (login.cookies != null) session.put("cookie", login.cookies);
            resp = Http.get(base + "/api/model.json?internalapi=1", session.get("cookie"), 4000);
        }

        if (resp.code != 200 || !resp.body.trim().startsWith("{")) {
            return ModemSnapshot.error("Netgear", "HTTP " + resp.code);
        }
        return parse(resp.body);
    }

    /** Pure-Java parser (unit-testable on JVM without Android runtime). */
    public static ModemSnapshot parse(String json) {
        Json.Obj root = Json.parseObject(json);
        Json.Obj wwan = root.obj("wwan");
        Json.Obj wwanAdv = root.obj("wwanadv");
        Json.Obj general = root.obj("general");
        Json.Obj power = root.obj("power");

        String model = general != null ? general.str("model", "Netgear") : "Netgear";
        String conn = wwan != null ? wwan.str("connection", "") : "";
        boolean connected = "Connected".equalsIgnoreCase(conn) || "Connecting".equalsIgnoreCase(conn);
        String carrier = wwan != null ? wwan.str("registerNetworkDisplay", "") : "";

        Json.Obj sig = wwan != null ? wwan.obj("signalStrength") : null;
        Integer rsrp = sig != null ? sig.optInt("rsrp") : null;
        Integer rsrq = sig != null ? sig.optInt("rsrq") : null;
        Double sinr = sig != null ? sig.optDouble("sinr") : null;
        int bars = sig != null ? sig.intVal("bars", -1) : -1;

        String psType = wwan != null ? wwan.str("currentPSserviceType", "") : "";
        String tech = normalizeTech(psType);

        String primaryBand = null;
        List<String> caBands = new ArrayList<>();
        if (wwanAdv != null) {
            String curBand = wwanAdv.str("curBand", "");
            primaryBand = normalizeBand(curBand);
            if (primaryBand != null) caBands.add(primaryBand);
            List<Object> ca = wwanAdv.arr("ca");
            if (ca != null) {
                for (Object rawItem : ca) {
                    if (!(rawItem instanceof Json.Obj)) continue;
                    String b = normalizeBand(((Json.Obj) rawItem).str("band", ""));
                    if (b != null && !caBands.contains(b)) caBands.add(b);
                }
            }
            if (caBands.size() > 1 && "LTE".equals(tech)) tech = "LTE+";
        }

        Integer bat = power != null ? power.optInt("battChargeLevel") : null;
        Boolean charging = power != null ? power.optBool("charging") : null;

        return new ModemSnapshot.Builder()
                .deviceName(model)
                .connected(connected)
                .tech(tech)
                .bars(bars)
                .rsrp(rsrp)
                .rsrq(rsrq)
                .sinr(sinr)
                .primaryBand(primaryBand)
                .caBands(caBands)
                .carrier(carrier)
                .batteryPct(bat)
                .charging(charging)
                .build();
    }

    static String normalizeTech(String raw) {
        if (raw == null) return "";
        String u = raw.toUpperCase();
        if (u.contains("5G") && (u.contains("UW") || u.contains("UC") || u.contains("+"))) return "5G+";
        if (u.contains("5G") || u.contains("NR")) return "5G";
        if (u.contains("LTE+") || u.contains("LTE-A") || u.contains("CA")) return "LTE+";
        if (u.contains("LTE") || u.contains("4G")) return "LTE";
        if (u.contains("WCDMA") || u.contains("HSPA") || u.contains("UMTS") || u.contains("3G")) return "3G";
        return raw.trim();
    }

    static String normalizeBand(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String s = raw.trim();
        // e.g. "LTE B4" or "LTE Band 13" or "WCDMA B2" or "n77"
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?:Band\\s*|\\b[Bn])(\\d+)").matcher(s);
        if (m.find()) {
            boolean nr = s.toLowerCase().contains("nr") || s.toLowerCase().contains("5g") || s.startsWith("n");
            return (nr ? "n" : "B") + m.group(1);
        }
        return s;
    }
}
