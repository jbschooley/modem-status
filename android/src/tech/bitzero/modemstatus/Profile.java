package tech.bitzero.modemstatus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A named modem configuration with an optional auto-activation trigger.
 * Profiles are evaluated in list order (priority order).
 */
public final class Profile {
    public enum TriggerType {
        AUTO_FALLBACK("auto", "Auto / Fallback (no trigger)", ""),
        USB_DEVICE("usb", "USB Device (VID or VID:PID)", "e.g. 2c7c or 0846:68e1"),
        GATEWAY_IP("gateway", "Gateway IP", "e.g. 192.168.1.1"),
        WIFI_SSID("ssid", "Wi-Fi SSID (network name)", "e.g. Nighthawk-M8"),
        WIFI_BSSID("bssid", "Wi-Fi BSSID (AP MAC)", "e.g. aa:bb:cc:dd:ee:ff");

        public final String id, label, hint;
        TriggerType(String id, String label, String hint) {
            this.id = id;
            this.label = label;
            this.hint = hint;
        }

        public static TriggerType fromId(String id) {
            for (TriggerType t : values()) if (t.id.equals(id)) return t;
            return AUTO_FALLBACK;
        }
    }

    public String id;
    public String name;
    public String providerId;
    public boolean enabled;
    public TriggerType triggerType;
    public String triggerValue;
    public Map<String, String> config;

    public Profile(String id, String name, String providerId, boolean enabled,
                   TriggerType triggerType, String triggerValue, Map<String, String> config) {
        this.id = id;
        this.name = name != null ? name : "";
        this.providerId = providerId != null ? providerId : "netgear_aircard";
        this.enabled = enabled;
        this.triggerType = triggerType != null ? triggerType : TriggerType.AUTO_FALLBACK;
        this.triggerValue = triggerValue != null ? triggerValue : "";
        this.config = config != null ? new LinkedHashMap<>(config) : new LinkedHashMap<>();
    }

    public String triggerSummary() {
        if (triggerType == TriggerType.AUTO_FALLBACK) return "Auto";
        String v = triggerValue.trim();
        return triggerType.id.toUpperCase() + (v.isEmpty() ? "" : ": " + v);
    }

    public static String toJson(List<Profile> profiles) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"profiles\":[");
        for (int i = 0; i < profiles.size(); i++) {
            if (i > 0) sb.append(',');
            appendProfile(sb, profiles.get(i));
        }
        sb.append("]}");
        return sb.toString();
    }

    public static String toSingleJson(Profile p) {
        StringBuilder sb = new StringBuilder();
        appendProfile(sb, p);
        return sb.toString();
    }

    private static void appendProfile(StringBuilder sb, Profile p) {
        sb.append('{');
        appendField(sb, "id", p.id); sb.append(',');
        appendField(sb, "name", p.name); sb.append(',');
        appendField(sb, "providerId", p.providerId); sb.append(',');
        sb.append("\"enabled\":").append(p.enabled).append(',');
        appendField(sb, "triggerType", p.triggerType.id); sb.append(',');
        appendField(sb, "triggerValue", p.triggerValue); sb.append(',');
        sb.append("\"config\":{");
        int j = 0;
        for (Map.Entry<String, String> e : p.config.entrySet()) {
            if (j++ > 0) sb.append(',');
            appendField(sb, e.getKey(), e.getValue());
        }
        sb.append("}}");
    }

    public static List<Profile> fromJson(String json) {
        List<Profile> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return out;
        Json.Obj root = Json.parseObject(json);
        List<Object> arr = root.arr("profiles");
        if (arr == null) return out;
        for (Object item : arr) {
            if (!(item instanceof Json.Obj)) continue;
            Json.Obj o = (Json.Obj) item;
            String id = o.str("id", "p" + (out.size() + 1));
            String name = o.str("name", "Profile " + (out.size() + 1));
            String providerId = o.str("providerId", "netgear_aircard");
            Boolean en = o.optBool("enabled");
            boolean enabled = en == null || en;
            TriggerType tt = TriggerType.fromId(o.str("triggerType", "auto"));
            String tv = o.str("triggerValue", "");
            Map<String, String> cfg = new LinkedHashMap<>();
            Json.Obj cObj = o.obj("config");
            if (cObj != null) {
                for (String k : cObj.keys()) {
                    cfg.put(k, cObj.str(k, ""));
                }
            }
            out.add(new Profile(id, name, providerId, enabled, tt, tv, cfg));
        }
        return out;
    }

    private static void appendField(StringBuilder sb, String k, String v) {
        sb.append('"').append(escape(k)).append("\":\"").append(escape(v != null ? v : "")).append('"');
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }
}
