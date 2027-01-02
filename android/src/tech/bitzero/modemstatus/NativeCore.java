package tech.bitzero.modemstatus;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.SystemClock;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Thin JNI bridge to the shared Rust modem-status-core library (libmodem_status_ffi.so). */
public final class NativeCore {
    static {
        System.loadLibrary("modem_status_ffi");
    }

    private static native String nativeProvidersJson();
    private static native String nativePollBestJson(String profilesJson, String envJson);
    private static native String nativePollProfileJson(String profileJson, String envJson);
    private static native String nativeParseQuectelAtJson(String device, String qeng, String qcainfo, String cops);

    public enum FieldType { TEXT, PASSWORD, NUMBER, TOGGLE }

    public static final class FieldMeta {
        public final String key, label, defaultValue, hint;
        public final FieldType type;
        FieldMeta(String key, String label, String defaultValue, FieldType type, String hint) {
            this.key = key;
            this.label = label;
            this.defaultValue = defaultValue;
            this.type = type;
            this.hint = hint;
        }
    }

    public static final class ProviderMeta {
        public final String id, name, summary;
        public final boolean tested;
        public final List<FieldMeta> fields;
        ProviderMeta(String id, String name, String summary, boolean tested, List<FieldMeta> fields) {
            this.id = id;
            this.name = name;
            this.summary = summary;
            this.tested = tested;
            this.fields = fields;
        }
    }

    public static final class PollOutcome {
        public final String profileId, profileName, envSummary;
        public final ModemSnapshot snapshot;
        PollOutcome(String profileId, String profileName, String envSummary, ModemSnapshot snapshot) {
            this.profileId = profileId;
            this.profileName = profileName;
            this.envSummary = envSummary;
            this.snapshot = snapshot;
        }
    }

    private static volatile List<ProviderMeta> cachedProviders;

    public static List<ProviderMeta> providers() {
        if (cachedProviders != null) return cachedProviders;
        String raw = nativeProvidersJson();
        Json.Obj wrap = Json.parseObject("{\"items\":" + raw + "}");
        List<Object> items = wrap.arr("items");
        List<ProviderMeta> out = new ArrayList<>();
        if (items != null) {
            for (Object it : items) {
                if (!(it instanceof Json.Obj)) continue;
                Json.Obj o = (Json.Obj) it;
                List<FieldMeta> fields = new ArrayList<>();
                List<Object> fArr = o.arr("fields");
                if (fArr != null) {
                    for (Object fi : fArr) {
                        if (!(fi instanceof Json.Obj)) continue;
                        Json.Obj fo = (Json.Obj) fi;
                        FieldType ft = parseFieldType(fo.str("fieldType", "TEXT"));
                        fields.add(new FieldMeta(
                                fo.str("key", ""),
                                fo.str("label", ""),
                                fo.str("defaultValue", ""),
                                ft,
                                fo.str("hint", "")
                        ));
                    }
                }
                Boolean tested = o.optBool("tested");
                out.add(new ProviderMeta(
                        o.str("id", ""),
                        o.str("name", ""),
                        o.str("summary", ""),
                        Boolean.TRUE.equals(tested),
                        Collections.unmodifiableList(fields)
                ));
            }
        }
        cachedProviders = Collections.unmodifiableList(out);
        return cachedProviders;
    }

    public static ProviderMeta providerById(String id) {
        List<ProviderMeta> all = providers();
        for (ProviderMeta p : all) if (p.id.equals(id)) return p;
        return all.get(0);
    }

    public static PollOutcome pollBest(Context ctx, List<Profile> profiles, TriggerMatcher.Env env) {
        // If the highest-priority matched profile is quectel_usb, use Android UsbManager + Rust AT parser
        List<Profile> matched = TriggerMatcher.selectCandidates(profiles, env);
        if (!matched.isEmpty() && "quectel_usb".equals(matched.get(0).providerId)) {
            Profile q = matched.get(0);
            ModemSnapshot snap = pollQuectelUsb(ctx, q);
            return new PollOutcome(q.id, q.name, env.summary(), snap);
        }
        Profile ios = null;
        for (Profile p : matched) if (isIosTethering(p, env)) { ios = p; break; }
        // Outlive the poll interval so the Bluetooth link stays open between polls.
        if (ios != null) requestHfp(ctx, ios, env, Prefs.pollSeconds(ctx) * 1000L + 15_000);
        String raw = nativePollBestJson(Profile.toJson(profiles), envToJson(env, ios != null));
        Json.Obj o = Json.parseObject(raw);
        String pid = o.str("profileId", null);
        String pname = o.str("profileName", null);
        String envSum = o.str("envSummary", env.summary());
        Json.Obj snapObj = o.obj("snapshot");
        ModemSnapshot snap = snapObj != null ? parseSnapshot(snapObj) : ModemSnapshot.error("Modem Status", "No response");
        return new PollOutcome(pid, pname, envSum, snap);
    }

    public static ModemSnapshot pollProfile(Context ctx, Profile profile, TriggerMatcher.Env env) {
        if ("quectel_usb".equals(profile.providerId)) {
            return pollQuectelUsb(ctx, profile);
        }
        boolean ios = isIosTethering(profile, env);
        ModemSnapshot snap;
        long deadline = SystemClock.elapsedRealtime() + 15_000;
        do {
            if (ios) requestHfp(ctx, profile, env, 20_000);
            String raw = nativePollProfileJson(Profile.toSingleJson(profile), envToJson(env, ios));
            snap = parseSnapshot(Json.parseObject(raw));
            // A new Bluetooth link takes a few seconds to answer.
            if (!ios || snap.error == null) break;
            SystemClock.sleep(500);
        } while (SystemClock.elapsedRealtime() < deadline);
        return snap;
    }

    private static boolean isIosTethering(Profile p, TriggerMatcher.Env env) {
        return "ios_tethering".equals(p.providerId) && env.gateways.contains("172.20.10.1");
    }

    private static void requestHfp(Context ctx, Profile p, TriggerMatcher.Env env, long leaseMs) {
        String device = p.config != null ? p.config.get("device") : null;
        HfpLink.request(ctx, device != null ? device.trim() : "", env.wifiSsid, leaseMs);
    }

    /** Android UsbManager bulk AT transport feeding raw AT text into Rust's shared Quectel parser. */
    private static ModemSnapshot pollQuectelUsb(Context context, Profile profile) {
        UsbManager usb = context.getSystemService(UsbManager.class);
        if (usb == null) return ModemSnapshot.error("Quectel", "No UsbManager");
        UsbDevice dev = null;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (d.getVendorId() == 0x2c7c) { dev = d; break; }
        }
        if (dev == null) return ModemSnapshot.error("Quectel", "No Quectel USB modem found");
        if (!usb.hasPermission(dev)) return ModemSnapshot.error("Quectel", "Grant USB permission in app");

        int ifaceIdx = 2;
        try {
            String v = profile.config != null ? profile.config.get("at_interface") : null;
            if (v != null && !v.trim().isEmpty()) ifaceIdx = Integer.parseInt(v.trim());
        } catch (Exception ignored) { }
        if (ifaceIdx >= dev.getInterfaceCount()) ifaceIdx = dev.getInterfaceCount() - 1;

        UsbInterface iface = dev.getInterface(ifaceIdx);
        UsbEndpoint inEp = null, outEp = null;
        for (int i = 0; i < iface.getEndpointCount(); i++) {
            UsbEndpoint ep = iface.getEndpoint(i);
            if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (ep.getDirection() == UsbConstants.USB_DIR_IN) inEp = ep;
            else outEp = ep;
        }
        if (inEp == null || outEp == null) return ModemSnapshot.error("Quectel", "No bulk endpoints on iface " + ifaceIdx);

        UsbDeviceConnection conn = usb.openDevice(dev);
        if (conn == null) return ModemSnapshot.error("Quectel", "Cannot open USB device");
        try {
            if (!conn.claimInterface(iface, true)) return ModemSnapshot.error("Quectel", "Cannot claim USB iface " + ifaceIdx);
            String qeng = sendAt(conn, outEp, inEp, "AT+QENG=\"servingcell\"");
            String ca = sendAt(conn, outEp, inEp, "AT+QCAINFO");
            String cops = sendAt(conn, outEp, inEp, "AT+COPS?");
            String model = dev.getProductName() != null ? dev.getProductName() : "Quectel";
            String json = nativeParseQuectelAtJson(model, qeng, ca, cops);
            return parseSnapshot(Json.parseObject(json));
        } finally {
            conn.releaseInterface(iface);
            conn.close();
        }
    }

    private static String sendAt(UsbDeviceConnection conn, UsbEndpoint out, UsbEndpoint in, String cmd) {
        byte[] tx = (cmd + "\r\n").getBytes(StandardCharsets.US_ASCII);
        conn.bulkTransfer(out, tx, tx.length, 1000);
        byte[] buf = new byte[1024];
        StringBuilder sb = new StringBuilder();
        long deadline = System.currentTimeMillis() + 800;
        while (System.currentTimeMillis() < deadline) {
            int n = conn.bulkTransfer(in, buf, buf.length, 250);
            if (n <= 0) break;
            sb.append(new String(buf, 0, n, StandardCharsets.US_ASCII));
            if (sb.indexOf("OK") >= 0 || sb.indexOf("ERROR") >= 0) break;
        }
        return sb.toString();
    }

    private static ModemSnapshot parseSnapshot(Json.Obj o) {
        List<String> ca = new ArrayList<>();
        List<Object> caArr = o.arr("caBands");
        if (caArr != null) {
            for (Object item : caArr) if (item != null) ca.add(String.valueOf(item));
        }
        return new ModemSnapshot.Builder()
                .connected(Boolean.TRUE.equals(o.optBool("connected")))
                .tech(o.str("tech", ""))
                .bars(o.intVal("bars", -1))
                .maxBars(o.intVal("maxBars", 5))
                .rsrp(o.optInt("rsrp"))
                .rsrq(o.optInt("rsrq"))
                .sinr(o.optDouble("sinr"))
                .primaryBand(o.str("primaryBand", null))
                .caBands(ca)
                .carrier(o.str("carrier", null))
                .simLabel(o.str("simLabel", null))
                .batteryPct(o.optInt("batteryPct"))
                .charging(o.optBool("charging"))
                .deviceName(o.str("deviceName", null))
                .error(o.str("error", null))
                .build();
    }

    private static String envToJson(TriggerMatcher.Env env, boolean iosTethering) {
        StringBuilder sb = new StringBuilder("{");
        if (env.wifiSsid != null) sb.append("\"wifiSsid\":\"").append(esc(env.wifiSsid)).append("\",");
        if (env.wifiBssid != null) sb.append("\"wifiBssid\":\"").append(esc(env.wifiBssid)).append("\",");
        sb.append("\"gateways\":[");
        int i = 0;
        for (String g : env.gateways) {
            if (i++ > 0) sb.append(',');
            sb.append('"').append(esc(g)).append('"');
        }
        sb.append("],\"usbIds\":[");
        i = 0;
        for (String u : env.usbIds) {
            if (i++ > 0) sb.append(',');
            sb.append('"').append(esc(u)).append('"');
        }
        sb.append("],").append(iosTethering ? HfpLink.envJson() : "\"hotspots\":[]").append('}');
        return sb.toString();
    }

    private static FieldType parseFieldType(String raw) {
        if ("PASSWORD".equalsIgnoreCase(raw)) return FieldType.PASSWORD;
        if ("NUMBER".equalsIgnoreCase(raw)) return FieldType.NUMBER;
        if ("TOGGLE".equalsIgnoreCase(raw)) return FieldType.TOGGLE;
        return FieldType.TEXT;
    }

    static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
