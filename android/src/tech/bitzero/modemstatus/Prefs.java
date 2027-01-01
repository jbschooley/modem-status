package tech.bitzero.modemstatus;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent settings for Modem Status, including ordered multi-device profiles. */
public final class Prefs {
    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("modem_status", Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) { return sp(c).getBoolean("enabled", false); }
    public static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean("enabled", v).apply(); }

    public static boolean startOnBoot(Context c) { return sp(c).getBoolean("start_on_boot", true); }
    public static void setStartOnBoot(Context c, boolean v) { sp(c).edit().putBoolean("start_on_boot", v).apply(); }

    public static StatusIcon.Style iconStyle(Context c) {
        return StatusIcon.Style.fromId(sp(c).getString("icon_style", StatusIcon.Style.BARS_TECH.id));
    }
    public static void setIconStyle(Context c, StatusIcon.Style s) { sp(c).edit().putString("icon_style", s.id).apply(); }

    public static StatusIcon.Style secondaryIconStyle(Context c) {
        SharedPreferences prefs = sp(c);
        String raw = prefs.getString("secondary_icon_style", null);
        if (raw == null) {
            return prefs.getBoolean("dual_icon", false) ? StatusIcon.Style.BAND : null;
        }
        return "off".equals(raw) ? null : StatusIcon.Style.fromId(raw);
    }

    public static void setSecondaryIconStyle(Context c, StatusIcon.Style s) {
        sp(c).edit().putString("secondary_icon_style", s == null ? "off" : s.id).apply();
    }

    public static StatusIcon.DisconnectedMode disconnectedMode(Context c) {
        return StatusIcon.DisconnectedMode.fromId(
                sp(c).getString("disconnected_mode", StatusIcon.DisconnectedMode.HIDE.id));
    }
    public static void setDisconnectedMode(Context c, StatusIcon.DisconnectedMode m) {
        sp(c).edit().putString("disconnected_mode", m.id).apply();
    }

    public static int pollSeconds(Context c) {
        int s = sp(c).getInt("poll_seconds", 5);
        return Math.max(2, Math.min(300, s));
    }
    public static void setPollSeconds(Context c, int s) {
        sp(c).edit().putInt("poll_seconds", Math.max(2, Math.min(300, s))).apply();
    }

    public static boolean hostEnabled(Context c) { return sp(c).getBoolean("host_enabled", false); }
    public static void setHostEnabled(Context c, boolean v) { sp(c).edit().putBoolean("host_enabled", v).apply(); }

    public static int hostPort(Context c) {
        int p = sp(c).getInt("host_port", 8765);
        return (p >= 1024 && p <= 65535) ? p : 8765;
    }
    public static void setHostPort(Context c, int p) {
        if (p >= 1024 && p <= 65535) sp(c).edit().putInt("host_port", p).apply();
    }

    public static String hostPin(Context c) { return sp(c).getString("host_pin", ""); }
    public static void setHostPin(Context c, String pin) { sp(c).edit().putString("host_pin", pin != null ? pin.trim() : "").apply(); }

    public static List<Profile> profiles(Context c) {
        SharedPreferences prefs = sp(c);
        String raw = prefs.getString("profiles_json", null);
        if (raw != null) {
            List<Profile> parsed = Profile.fromJson(raw);
            if (!parsed.isEmpty()) return parsed;
        }
        // Migrate legacy single-provider settings or seed a default profile
        String legacyId = prefs.getString("provider_id", "netgear_aircard");
        NativeCore.ProviderMeta p = NativeCore.providerById(legacyId);
        Map<String, String> cfg = new LinkedHashMap<>();
        for (NativeCore.FieldMeta f : p.fields) {
            cfg.put(f.key, prefs.getString("cfg." + p.id + "." + f.key, f.defaultValue));
        }
        List<Profile> list = new ArrayList<>();
        list.add(new Profile("p1", p.name, p.id, true, Profile.TriggerType.AUTO_FALLBACK, "", cfg));
        saveProfiles(c, list);
        return list;
    }

    public static void saveProfiles(Context c, List<Profile> profiles) {
        sp(c).edit().putString("profiles_json", Profile.toJson(profiles)).apply();
    }

    public static Map<String, String> resolvedConfig(Profile profile, NativeCore.ProviderMeta provider) {
        Map<String, String> m = new LinkedHashMap<>();
        for (NativeCore.FieldMeta f : provider.fields) {
            String v = profile.config != null ? profile.config.get(f.key) : null;
            m.put(f.key, v != null ? v : f.defaultValue);
        }
        return m;
    }
}
