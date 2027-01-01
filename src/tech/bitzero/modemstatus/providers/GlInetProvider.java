package tech.bitzero.modemstatus.providers;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tech.bitzero.modemstatus.Http;
import tech.bitzero.modemstatus.Json;
import tech.bitzero.modemstatus.ModemProvider;
import tech.bitzero.modemstatus.ModemSnapshot;

/**
 * GL.iNet 4.x cellular routers/hotspots (Mudi 7 GL-E5800, Mudi V2, Puli AX, Spitz AX)
 * via the oui-httpd JSON-RPC 2.0 endpoint at http://<host>/rpc.
 */
public final class GlInetProvider implements ModemProvider {
    private static final String ITOA64 = "./0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private static final Field[] FIELDS = {
            new Field("host", "Router IP / Host", "192.168.8.1", FieldType.TEXT, "Default 192.168.8.1"),
            new Field("username", "Username", "root", FieldType.TEXT, "Default root"),
            new Field("password", "Admin password", "", FieldType.PASSWORD, "Router admin password")
    };

    @Override public String id() { return "glinet_rpc"; }
    @Override public String name() { return "GL.iNet 4.x (Mudi 7 / Spitz AX / Puli AX)"; }
    @Override public String summary() { return "JSON-RPC 2.0 via http://<host>/rpc (modem.get_status)"; }
    @Override public boolean tested() { return false; }
    @Override public Field[] fields() { return FIELDS; }

    @Override
    public ModemSnapshot poll(Context context, Map<String, String> config, Map<String, String> session) throws Exception {
        String host = config.getOrDefault("host", "192.168.8.1").trim();
        if (host.isEmpty()) host = "192.168.8.1";
        String rpcUrl = (host.startsWith("http") ? host : "http://" + host) + "/rpc";
        String user = config.getOrDefault("username", "root").trim();
        if (user.isEmpty()) user = "root";
        String pass = config.getOrDefault("password", "");

        String sid = session.get("sid");
        if (sid == null || sid.isEmpty()) {
            sid = login(rpcUrl, user, pass);
            if (sid == null) return ModemSnapshot.error("GL.iNet", "Login failed (check password)");
            session.put("sid", sid);
        }

        Http.Response resp = rpcCall(rpcUrl, sid, "modem", "get_status");
        if (resp.code == 401 || resp.code == 403 || isSessionError(resp.body)) {
            session.remove("sid");
            sid = login(rpcUrl, user, pass);
            if (sid == null) return ModemSnapshot.error("GL.iNet", "Re-login failed");
            session.put("sid", sid);
            resp = rpcCall(rpcUrl, sid, "modem", "get_status");
        }

        if (resp.code != 200 || !resp.body.trim().startsWith("{")) {
            return ModemSnapshot.error("GL.iNet", "HTTP " + resp.code);
        }
        return parse(resp.body);
    }

    private static String login(String rpcUrl, String user, String pass) throws Exception {
        String chReq = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"challenge\",\"params\":{\"username\":\""
                + esc(user) + "\"}}";
        Http.Response chResp = Http.postJson(rpcUrl, chReq, null, 4000);
        if (chResp.code != 200) return null;
        Json.Obj ch = Json.parseObject(chResp.body).obj("result");
        if (ch == null) return null;

        int alg = ch.intVal("alg", 1);
        String salt = ch.str("salt", "");
        String nonce = ch.str("nonce", "");
        if (salt.isEmpty() || nonce.isEmpty()) return null;
        if (alg != 1) {
            throw new IllegalStateException("Unsupported GL.iNet crypt alg=" + alg);
        }

        String crypted = md5Crypt(pass, salt);
        String hash = md5Hex(user + ":" + crypted + ":" + nonce);

        String loginReq = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"login\",\"params\":{\"username\":\""
                + esc(user) + "\",\"hash\":\"" + hash + "\"}}";
        Http.Response loginResp = Http.postJson(rpcUrl, loginReq, chResp.cookies, 4000);
        if (loginResp.code != 200) return null;
        Json.Obj res = Json.parseObject(loginResp.body).obj("result");
        if (res == null) return null;
        String sid = res.str("sid", "");
        return sid.isEmpty() ? null : sid;
    }

    private static Http.Response rpcCall(String rpcUrl, String sid, String ns, String method) throws Exception {
        String body = "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"call\",\"params\":[\""
                + esc(sid) + "\",\"" + ns + "\",\"" + method + "\",{}]}";
        return Http.postJson(rpcUrl, body, null, 4000);
    }

    private static boolean isSessionError(String body) {
        if (body == null || !body.trim().startsWith("{")) return true;
        Json.Obj err = Json.parseObject(body).obj("error");
        return err != null;
    }

    /** Pure-Java parser for GL.iNet 4.x modem.get_status JSON-RPC responses (unit-testable). */
    public static ModemSnapshot parse(String json) {
        Json.Obj root = Json.parseObject(json);
        Json.Obj err = root.obj("error");
        if (err != null) {
            return ModemSnapshot.error("GL.iNet", err.str("message", "RPC error"));
        }

        Json.Obj res = root.obj("result");
        if (res == null) return ModemSnapshot.error("GL.iNet", "Empty RPC result");

        // GL.iNet 4.x commonly nests modems inside result.modems[0]
        Json.Obj m = res;
        List<Object> modems = res.arr("modems");
        if (modems != null && !modems.isEmpty() && modems.get(0) instanceof Json.Obj) {
            m = (Json.Obj) modems.get(0);
        }

        String model = firstNonEmpty(m.str("name", ""), m.str("model", ""), "GL.iNet");
        String state = firstNonEmpty(m.str("state", ""), m.str("status", ""), m.str("sim_status", ""));
        Boolean online = m.optBool("online");
        boolean connected = Boolean.TRUE.equals(online)
                || "registered".equalsIgnoreCase(state)
                || "connected".equalsIgnoreCase(state)
                || "online".equalsIgnoreCase(state)
                || "ready".equalsIgnoreCase(state);

        String carrier = firstNonEmpty(m.str("operator", ""), m.str("carrier", ""), m.str("isp", ""));
        String rawTech = firstNonEmpty(m.str("network_type", ""), m.str("type", ""), m.str("rat", ""));
        String tech = NetgearAirCardProvider.normalizeTech(rawTech);

        Integer rsrp = firstInt(m, "rsrp");
        Integer rsrq = firstInt(m, "rsrq");
        Double sinr = firstDouble(m, "sinr");
        int bars = m.intVal("bars", m.intVal("signal", -1));
        if (bars > 5) bars = -1; // ignore raw CSQ/percentage so rsrp computes bars accurately

        String primaryBand = NetgearAirCardProvider.normalizeBand(m.str("band", ""));
        List<String> caBands = new ArrayList<>();
        if (primaryBand != null) caBands.add(primaryBand);

        // Optional nested cells array (serving + CA cells)
        List<Object> cells = m.arr("cells");
        if (cells != null) {
            for (Object item : cells) {
                if (!(item instanceof Json.Obj)) continue;
                Json.Obj cell = (Json.Obj) item;
                if (rsrp == null) rsrp = firstInt(cell, "rsrp");
                if (rsrq == null) rsrq = firstInt(cell, "rsrq");
                if (sinr == null) sinr = firstDouble(cell, "sinr");
                String b = NetgearAirCardProvider.normalizeBand(cell.str("band", ""));
                if (b != null) {
                    if (primaryBand == null) primaryBand = b;
                    if (!caBands.contains(b)) caBands.add(b);
                }
            }
        }
        if (caBands.size() > 1) {
            if ("LTE".equals(tech)) tech = "LTE+";
            else if ("5G".equals(tech)) tech = "5G+";
        }
        if (!connected && (rsrp != null || bars > 0)) connected = true;

        String simSlot = m.str("sim_slot", "");
        String simLabel = simSlot.isEmpty() ? null : ("SIM " + simSlot);
        Integer bat = res.optInt("battery");
        if (bat == null) bat = m.optInt("battery");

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
                .simLabel(simLabel)
                .batteryPct(bat)
                .build();
    }

    /** Pure-Java Unix MD5-crypt ($1$salt$hash, Poul-Henning Kamp algorithm). */
    public static String md5Crypt(String password, String salt) throws Exception {
        if (salt.startsWith("$1$")) salt = salt.substring(3);
        int dollar = salt.indexOf('$');
        if (dollar >= 0) salt = salt.substring(0, dollar);
        if (salt.length() > 8) salt = salt.substring(0, 8);

        byte[] pw = password.getBytes(StandardCharsets.UTF_8);
        byte[] sl = salt.getBytes(StandardCharsets.UTF_8);

        MessageDigest alt = MessageDigest.getInstance("MD5");
        alt.update(pw);
        alt.update(sl);
        alt.update(pw);
        byte[] altSum = alt.digest();

        MessageDigest ctx = MessageDigest.getInstance("MD5");
        ctx.update(pw);
        ctx.update("$1$".getBytes(StandardCharsets.US_ASCII));
        ctx.update(sl);
        for (int len = pw.length; len > 0; len -= 16) {
            ctx.update(altSum, 0, Math.min(len, 16));
        }
        for (int len = pw.length; len > 0; len >>= 1) {
            if ((len & 1) != 0) ctx.update((byte) 0);
            else ctx.update(pw[0]);
        }
        byte[] fin = ctx.digest();

        for (int i = 0; i < 1000; i++) {
            MessageDigest c = MessageDigest.getInstance("MD5");
            if ((i & 1) != 0) c.update(pw);
            else c.update(fin);
            if (i % 3 != 0) c.update(sl);
            if (i % 7 != 0) c.update(pw);
            if ((i & 1) != 0) c.update(fin);
            else c.update(pw);
            fin = c.digest();
        }

        StringBuilder out = new StringBuilder("$1$").append(salt).append('$');
        to64(out, ((fin[0] & 0xff) << 16) | ((fin[6] & 0xff) << 8) | (fin[12] & 0xff), 4);
        to64(out, ((fin[1] & 0xff) << 16) | ((fin[7] & 0xff) << 8) | (fin[13] & 0xff), 4);
        to64(out, ((fin[2] & 0xff) << 16) | ((fin[8] & 0xff) << 8) | (fin[14] & 0xff), 4);
        to64(out, ((fin[3] & 0xff) << 16) | ((fin[9] & 0xff) << 8) | (fin[15] & 0xff), 4);
        to64(out, ((fin[4] & 0xff) << 16) | ((fin[10] & 0xff) << 8) | (fin[5] & 0xff), 4);
        to64(out, fin[11] & 0xff, 2);
        return out.toString();
    }

    private static void to64(StringBuilder sb, int v, int n) {
        while (--n >= 0) {
            sb.append(ITOA64.charAt(v & 0x3f));
            v >>= 6;
        }
    }

    private static String md5Hex(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(32);
        for (byte b : d) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private static Integer firstInt(Json.Obj o, String key) {
        Integer v = o.optIntClean(key);
        if (v != null) return v;
        Json.Obj si = o.obj("signal_info");
        return si != null ? si.optIntClean(key) : null;
    }

    private static Double firstDouble(Json.Obj o, String key) {
        Double v = o.optDoubleClean(key);
        if (v != null) return v;
        Json.Obj si = o.obj("signal_info");
        return si != null ? si.optDoubleClean(key) : null;
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
