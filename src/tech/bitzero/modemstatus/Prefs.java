package tech.bitzero.modemstatus;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.LinkedHashMap;
import java.util.Map;

/** Persistent settings for Modem Status, including arbitrary per-provider fields. */
public final class Prefs {
    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("modem_status", Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) { return sp(c).getBoolean("enabled", false); }
    public static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean("enabled", v).apply(); }

    public static boolean startOnBoot(Context c) { return sp(c).getBoolean("start_on_boot", true); }
    public static void setStartOnBoot(Context c, boolean v) { sp(c).edit().putBoolean("start_on_boot", v).apply(); }

    public static String providerId(Context c) { return sp(c).getString("provider_id", "netgear_aircard"); }
    public static void setProviderId(Context c, String id) { sp(c).edit().putString("provider_id", id).apply(); }

    public static StatusIcon.Style iconStyle(Context c) {
        return StatusIcon.Style.fromId(sp(c).getString("icon_style", StatusIcon.Style.BARS_TECH.id));
    }
    public static void setIconStyle(Context c, StatusIcon.Style s) { sp(c).edit().putString("icon_style", s.id).apply(); }

    public static boolean dualIcon(Context c) { return sp(c).getBoolean("dual_icon", false); }
    public static void setDualIcon(Context c, boolean v) { sp(c).edit().putBoolean("dual_icon", v).apply(); }

    public static int pollSeconds(Context c) {
        int s = sp(c).getInt("poll_seconds", 5);
        return Math.max(2, Math.min(300, s));
    }
    public static void setPollSeconds(Context c, int s) {
        sp(c).edit().putInt("poll_seconds", Math.max(2, Math.min(300, s))).apply();
    }

    public static String fieldKey(String providerId, String key) {
        return "cfg." + providerId + "." + key;
    }

    public static Map<String, String> providerConfig(Context c, ModemProvider p) {
        SharedPreferences prefs = sp(c);
        Map<String, String> m = new LinkedHashMap<>();
        for (ModemProvider.Field f : p.fields()) {
            m.put(f.key, prefs.getString(fieldKey(p.id(), f.key), f.defaultValue));
        }
        return m;
    }

    public static void saveProviderField(Context c, String providerId, String key, String value) {
        sp(c).edit().putString(fieldKey(providerId, key), value).apply();
    }
}
