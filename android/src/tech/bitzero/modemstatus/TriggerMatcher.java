package tech.bitzero.modemstatus;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.TransportInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Evaluates profile triggers (USB VID[:PID], Gateway IP, Wi-Fi SSID/BSSID, Auto/Fallback)
 * against the device's current network and USB environment.
 */
public final class TriggerMatcher {
    private static volatile long cachedWifiNetHandle = -1L;
    private static volatile String cachedWifiSsid;
    private static volatile String cachedWifiBssid;

    public static final class UsbInfo {
        public final String vidPid;
        public final String label;
        public UsbInfo(String vidPid, String label) {
            this.vidPid = vidPid;
            this.label = label;
        }
    }

    /** Lists attached USB devices with human-readable product names (known modem vendors sorted first). */
    public static List<UsbInfo> listUsbDevices(Context c) {
        List<UsbInfo> out = new ArrayList<>();
        try {
            UsbManager um = c.getSystemService(UsbManager.class);
            if (um != null) {
                for (UsbDevice d : um.getDeviceList().values()) {
                    String vp = String.format(Locale.US, "%04x:%04x", d.getVendorId(), d.getProductId());
                    String mfg = d.getManufacturerName();
                    String prod = d.getProductName();
                    String name = (prod != null && !prod.trim().isEmpty())
                            ? ((mfg != null && !mfg.trim().isEmpty() && !prod.startsWith(mfg)) ? (mfg.trim() + " " + prod.trim()) : prod.trim())
                            : "USB Device";
                    out.add(new UsbInfo(vp, name + " (" + vp + ")"));
                }
            }
        } catch (Throwable ignored) { }
        out.sort((a, b) -> Integer.compare(modemVendorRank(a.vidPid), modemVendorRank(b.vidPid)));
        return out;
    }

    private static int modemVendorRank(String vidPid) {
        if (vidPid.startsWith("2c7c:") || vidPid.startsWith("0846:") || vidPid.startsWith("1410:")
                || vidPid.startsWith("1199:") || vidPid.startsWith("12d1:") || vidPid.startsWith("19d2:")) {
            return 0; // Quectel, Netgear, Inseego, Sierra, Huawei, ZTE
        }
        return 1;
    }

    /** Immutable snapshot of active network/USB environment (pure Java, unit-testable). */
    public static final class Env {
        public final String wifiSsid;       // unquoted, nullable
        public final String wifiBssid;      // lowercase aa:bb:cc:dd:ee:ff, nullable
        public final Set<String> gateways;  // e.g. ["192.168.1.1"]
        public final Set<String> usbIds;    // lowercase "vid:pid", e.g. ["2c7c:0512"]

        public Env(String wifiSsid, String wifiBssid, Set<String> gateways, Set<String> usbIds) {
            this.wifiSsid = normalizeSsid(wifiSsid);
            this.wifiBssid = normalizeBssid(wifiBssid);
            this.gateways = gateways != null ? Collections.unmodifiableSet(new LinkedHashSet<>(gateways)) : Collections.emptySet();
            Set<String> u = new LinkedHashSet<>();
            if (usbIds != null) {
                for (String s : usbIds) if (s != null && !s.trim().isEmpty()) u.add(s.trim().toLowerCase(Locale.US));
            }
            this.usbIds = Collections.unmodifiableSet(u);
        }

        public String summary() {
            List<String> parts = new ArrayList<>();
            if (!gateways.isEmpty()) parts.add("GW " + String.join(",", gateways));
            if (wifiSsid != null) parts.add("Wi-Fi " + wifiSsid);
            if (!usbIds.isEmpty()) parts.add("USB " + String.join(",", usbIds));
            return parts.isEmpty() ? "No active network/USB detected" : String.join(" · ", parts);
        }
    }

    /** Captures live LAN Gateway IPs (Wi-Fi/Ethernet/USB/Bluetooth only — excluding VPN and internal cellular), Wi-Fi SSID/BSSID, and USB VID:PIDs. */
    @SuppressWarnings("deprecation")
    public static Env capture(Context c) {
        Set<String> gateways = new LinkedHashSet<>();
        String ssid = null, bssid = null;
        long wifiNetHandle = -1L;
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            if (cm != null) {
                // Only inspect non-VPN, non-cellular networks (Wi-Fi, Ethernet, USB/Bluetooth tethering)
                for (Network n : cm.getAllNetworks()) {
                    NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                    if (nc == null) continue;
                    if (nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                    if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) continue;
                    boolean isLan = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                            || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                            || nc.hasTransport(NetworkCapabilities.TRANSPORT_USB)
                            || nc.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH);
                    if (!isLan) continue;

                    collectGateways(cm.getLinkProperties(n), gateways);
                    if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        wifiNetHandle = n.getNetworkHandle();
                        TransportInfo ti = nc.getTransportInfo();
                        if (ti instanceof WifiInfo) {
                            WifiInfo wi = (WifiInfo) ti;
                            if (normalizeSsid(wi.getSSID()) != null) ssid = wi.getSSID();
                            if (normalizeBssid(wi.getBSSID()) != null) bssid = wi.getBSSID();
                        }
                    }
                }
            }
        } catch (Throwable ignored) { }

        if (wifiNetHandle != -1L && (ssid == null || bssid == null)) {
            try {
                WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
                if (wm != null) {
                    WifiInfo info = wm.getConnectionInfo();
                    if (info != null) {
                        if (ssid == null && normalizeSsid(info.getSSID()) != null) ssid = info.getSSID();
                        if (bssid == null && normalizeBssid(info.getBSSID()) != null) bssid = info.getBSSID();
                    }
                }
            } catch (Throwable ignored) { }
        }

        // Preserve SSID/BSSID in background while still attached to the exact same Wi-Fi Network handle
        if (wifiNetHandle == -1L) {
            cachedWifiNetHandle = -1L;
            cachedWifiSsid = null;
            cachedWifiBssid = null;
        } else if (wifiNetHandle == cachedWifiNetHandle) {
            if (ssid == null) ssid = cachedWifiSsid;
            else cachedWifiSsid = ssid;
            if (bssid == null) bssid = cachedWifiBssid;
            else cachedWifiBssid = bssid;
        } else {
            cachedWifiNetHandle = wifiNetHandle;
            cachedWifiSsid = ssid;
            cachedWifiBssid = bssid;
        }

        Set<String> usbIds = new LinkedHashSet<>();
        try {
            UsbManager um = c.getSystemService(UsbManager.class);
            if (um != null) {
                for (UsbDevice d : um.getDeviceList().values()) {
                    usbIds.add(String.format(Locale.US, "%04x:%04x", d.getVendorId(), d.getProductId()));
                }
            }
        } catch (Throwable ignored) { }

        return new Env(ssid, bssid, gateways, usbIds);
    }

    /**
     * Resolves a hotspot/router host: uses {@code configured} if non-blank, otherwise
     * auto-detects the active network's default IPv4 gateway, falling back to {@code fallback}.
     */
    public static String resolveHost(Context c, String configured, String fallback) {
        if (configured != null) {
            String t = configured.trim();
            if (!t.isEmpty() && !"auto".equalsIgnoreCase(t)) return t;
        }
        if (c != null) {
            Env env = capture(c);
            if (!env.gateways.isEmpty()) return env.gateways.iterator().next();
        }
        return fallback;
    }

    private static void collectGateways(LinkProperties lp, Set<String> out) {
        if (lp == null) return;
        for (RouteInfo r : lp.getRoutes()) {
            InetAddress gw = r.getGateway();
            if (gw instanceof Inet4Address && !gw.isAnyLocalAddress() && !gw.isLoopbackAddress()) {
                out.add(gw.getHostAddress());
            }
        }
    }

    /**
     * Returns candidate profiles to poll in priority order:
     * 1. All enabled profiles with a strict trigger matching {@code env}.
     * 2. If no strict trigger matches, all enabled AUTO_FALLBACK profiles.
     */
    public static List<Profile> selectCandidates(List<Profile> profiles, Env env) {
        List<Profile> strict = new ArrayList<>();
        List<Profile> fallback = new ArrayList<>();
        for (Profile p : profiles) {
            if (!p.enabled) continue;
            if (p.triggerType == Profile.TriggerType.AUTO_FALLBACK) {
                fallback.add(p);
            } else if (matchesStrict(p, env)) {
                strict.add(p);
            }
        }
        return !strict.isEmpty() ? strict : fallback;
    }

    public static boolean matchesStrict(Profile p, Env env) {
        if (p == null || !p.enabled || env == null) return false;
        String raw = p.triggerValue != null ? p.triggerValue.trim() : "";
        switch (p.triggerType) {
            case USB_DEVICE: {
                if (raw.isEmpty() && "quectel_usb".equals(p.providerId)) raw = "2c7c";
                if (raw.isEmpty()) return !env.usbIds.isEmpty();
                for (String token : splitTokens(raw)) {
                    String t = token.toLowerCase(Locale.US).replace("0x", "");
                    for (String id : env.usbIds) {
                        if (t.contains(":")) {
                            if (id.equals(t)) return true;
                        } else {
                            if (id.startsWith(t + ":")) return true;
                        }
                    }
                }
                return false;
            }
            case GATEWAY_IP: {
                if (raw.isEmpty()) return false;
                for (String token : splitTokens(raw)) {
                    if (env.gateways.contains(token)) return true;
                }
                return false;
            }
            case WIFI_SSID: {
                if (raw.isEmpty() || env.wifiSsid == null) return false;
                for (String token : splitTokens(raw)) {
                    if (env.wifiSsid.equalsIgnoreCase(token)) return true;
                }
                return false;
            }
            case WIFI_BSSID: {
                if (raw.isEmpty() || env.wifiBssid == null) return false;
                for (String token : splitTokens(raw)) {
                    if (env.wifiBssid.equalsIgnoreCase(token)) return true;
                }
                return false;
            }
            case AUTO_FALLBACK:
            default:
                return false;
        }
    }

    private static List<String> splitTokens(String raw) {
        List<String> out = new ArrayList<>();
        for (String part : raw.split(",")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    static String normalizeSsid(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1);
        }
        if (s.isEmpty() || "<unknown ssid>".equalsIgnoreCase(s)) return null;
        return s;
    }

    static String normalizeBssid(String s) {
        if (s == null) return null;
        s = s.trim().toLowerCase(Locale.US);
        if (s.isEmpty() || "02:00:00:00:00:00".equals(s) || "00:00:00:00:00:00".equals(s)) return null;
        return s;
    }
}
