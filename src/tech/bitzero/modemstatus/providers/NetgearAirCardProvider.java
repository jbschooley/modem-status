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
import tech.bitzero.modemstatus.TriggerMatcher;

/**
 * Netgear AirCard / Nighthawk hotspots exposing /api/model.json
 * (Nighthawk M8 Pro/MR8400, AC791L, AC815S, M1/MR1100, M2/MR2100, M6/M7, LM1200).
 */
public final class NetgearAirCardProvider implements ModemProvider {
    private static final Field[] FIELDS = {
            new Field("host", "Hotspot IP / Host (optional)", "", FieldType.TEXT, "Auto (current gateway IP)"),
            new Field("password", "Admin password", "", FieldType.PASSWORD, "Required on M8 Pro; blank if unauthenticated")
    };

    @Override public String id() { return "netgear_aircard"; }
    @Override public String name() { return "Netgear AirCard / Nighthawk (model.json)"; }
    @Override public String summary() { return "Nighthawk M8 Pro (tested), AC791L, AC815S, M1/M2/M6/M7, LM1200"; }
    @Override public boolean tested() { return true; }
    @Override public Field[] fields() { return FIELDS; }

    @Override
    public ModemSnapshot poll(Context context, Map<String, String> config, Map<String, String> session) throws Exception {
        String host = TriggerMatcher.resolveHost(context, config.get("host"), "192.168.1.1");
        String base = host.startsWith("http") ? host : "http://" + host;
        String cookie = session.get("cookie");

        Http.Response resp = Http.get(base + "/api/model.json?internalapi=1", cookie, 4000);
        if (resp.cookies != null) session.put("cookie", resp.cookies);

        String pass = config.getOrDefault("password", "");
        boolean needsAuth = resp.code == 401 || resp.code == 403 || !resp.body.trim().startsWith("{");
        String secToken = "";
        if (!needsAuth) {
            Json.Obj preObj = Json.parseObject(resp.body);
            Json.Obj sec = preObj.obj("session");
            if (sec != null) secToken = sec.str("secToken", "");
            if (preObj.obj("wwan") == null) needsAuth = true;
        }

        if (needsAuth) {
            if (pass.isEmpty()) {
                return ModemSnapshot.error("Netgear", "Admin password required");
            }
            if (secToken.isEmpty()) {
                Http.Response pre = Http.get(base + "/api/model.json", session.get("cookie"), 4000);
                if (pre.cookies != null) session.put("cookie", pre.cookies);
                if (pre.body.trim().startsWith("{")) {
                    Json.Obj sec = Json.parseObject(pre.body).obj("session");
                    if (sec != null) secToken = sec.str("secToken", "");
                }
            }
            String form = "token=" + URLEncoder.encode(secToken, "UTF-8")
                    + "&err_redirect=%2Findex.html%3Floginfailed&ok_redirect=%2Findex.html&session.password="
                    + URLEncoder.encode(pass, "UTF-8");
            Http.Response login = Http.postForm(base + "/Forms/config", form, session.get("cookie"), 4000);
            if (login.cookies != null) session.put("cookie", login.cookies);
            resp = Http.get(base + "/api/model.json?internalapi=1", session.get("cookie"), 4000);
            if (resp.cookies != null) session.put("cookie", resp.cookies);
        }

        if (resp.code != 200 || !resp.body.trim().startsWith("{")) {
            return ModemSnapshot.error("Netgear", "HTTP " + resp.code);
        }
        if (Json.parseObject(resp.body).obj("wwan") == null) {
            session.remove("cookie");
            return ModemSnapshot.error("Netgear", "Login failed (check password)");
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

        String model = general != null ? general.str("deviceName", "") : "";
        if (model.isEmpty()) model = general != null ? general.str("model", "Netgear") : "Netgear";
        String conn = wwan != null ? wwan.str("connection", "") : "";
        boolean connected = "Connected".equalsIgnoreCase(conn) || "Connecting".equalsIgnoreCase(conn);
        String carrier = wwan != null ? wwan.str("registerNetworkDisplay", "") : "";

        Json.Obj sig = wwan != null ? wwan.obj("signalStrength") : null;
        Integer rsrp = validRsrp(sig != null ? sig.optInt("nr5gRsrp") : null);
        if (rsrp == null) rsrp = validRsrp(sig != null ? sig.optInt("rsrp") : null);
        Integer rsrq = validRsrq(sig != null ? sig.optInt("nr5gRsrq") : null);
        if (rsrq == null) rsrq = validRsrq(sig != null ? sig.optInt("rsrq") : null);
        Double sinr = validSinr(sig != null ? sig.optDouble("nr5gSinr") : null);
        if (sinr == null) sinr = validSinr(sig != null ? sig.optDouble("sinr") : null);
        // Nighthawk M6/M7/M8 report SINR in tenths of a dB (e.g. 265 = 26.5 dB)
        if (sinr != null && Math.abs(sinr) > 50.0) sinr = sinr / 10.0;
        int bars = sig != null ? sig.intVal("bars", -1) : -1;

        String psType = wwan != null ? wwan.str("currentPSserviceType", "") : "";
        if (psType.isEmpty() && wwan != null) psType = wwan.str("connectionText", "");
        ModemSnapshot.ServiceType serviceType = ModemSnapshot.ServiceType.fromRaw(psType);

        String primaryBand = null;
        List<String> caBands = new ArrayList<>();

        // Prefer structured 5G NR and LTE band info (Nighthawk M6/M7/M8 Pro)
        if (wwan != null) {
            primaryBand = collectBandInfo(wwan.arr("nr5gBandInfo"), "n", primaryBand, caBands);
            primaryBand = collectBandInfo(wwan.arr("lteBandInfo"), "B", primaryBand, caBands);
        }

        // Fallback to older AirCard wwanadv.curBand + wwanadv.ca
        if (caBands.isEmpty() && wwanAdv != null) {
            String curBand = wwanAdv.str("curBand", "");
            if (!curBand.matches("\\d+")) { // ignore opaque numeric enum like "121"
                primaryBand = normalizeBand(curBand);
                if (primaryBand != null) caBands.add(primaryBand);
            }
            List<Object> ca = wwanAdv.arr("ca");
            if (ca != null) {
                for (Object rawItem : ca) {
                    if (!(rawItem instanceof Json.Obj)) continue;
                    String b = normalizeBand(((Json.Obj) rawItem).str("band", ""));
                    if (b != null && !caBands.contains(b)) caBands.add(b);
                }
            }
        }
        if (caBands.size() > 1) serviceType = serviceType.withCarrierAggregation();

        Integer bat = power != null ? power.optInt("battChargeLevel") : null;
        Boolean charging = power != null ? power.optBool("charging") : null;

        return new ModemSnapshot.Builder()
                .deviceName(model)
                .connected(connected)
                .serviceType(serviceType)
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

    private static Integer validRsrp(Integer v) {
        return (v != null && v < 0 && v > -200) ? v : null;
    }

    private static Integer validRsrq(Integer v) {
        return (v != null && v < 0 && v > -100) ? v : null;
    }

    private static Double validSinr(Double v) {
        return (v != null && v != 0.0 && v > -500.0 && v < 500.0) ? v : null;
    }

    private static String collectBandInfo(List<Object> list, String prefix, String primaryBand, List<String> caBands) {
        if (list == null) return primaryBand;
        for (Object item : list) {
            if (!(item instanceof Json.Obj)) continue;
            Json.Obj o = (Json.Obj) item;
            Integer bandNum = o.optInt("band");
            if (bandNum == null || bandNum <= 0) continue;
            String chan = o.str("channel", "");
            String bw = o.str("dlBandwidth", "");
            if ("0".equals(chan) || "Unknown".equalsIgnoreCase(bw)) continue;
            String label = prefix + bandNum;
            if (primaryBand == null) primaryBand = label;
            if (!caBands.contains(label)) caBands.add(label);
        }
        return primaryBand;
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
