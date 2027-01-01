package tech.bitzero.modemstatus;

import android.content.Context;
import android.os.BatteryManager;
import android.os.Build;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.util.Log;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight local HTTP JSON server for Android "Host mode" so tethered devices
 * (Screenmate, macOS, Windows) can poll this phone's live cellular signal over hotspot/USB tethering.
 */
public final class HostServer {
    private final Context ctx;
    private final int port;
    private final String pin;
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread thread;

    public HostServer(Context ctx, int port, String pin) {
        this.ctx = ctx.getApplicationContext();
        this.port = port;
        this.pin = pin != null ? pin.trim() : "";
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::serveLoop, "ModemStatusHost");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (Exception ignored) { }
            serverSocket = null;
        }
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    private void serveLoop() {
        try {
            serverSocket = new ServerSocket(port);
            while (running) {
                Socket client = serverSocket.accept();
                handleClient(client);
            }
        } catch (Throwable t) {
            if (running) Log.w("ModemStatus", "HostServer stopped: " + t);
        }
    }

    private void handleClient(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(3000);
            BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String reqLine = br.readLine();
            if (reqLine == null) return;
            String[] parts = reqLine.split(" ");
            String path = parts.length >= 2 ? parts[1] : "/";

            if (!path.startsWith("/status")) {
                writeResponse(s.getOutputStream(), "404 Not Found", "{\"error\":\"Not found\"}");
                return;
            }
            if (!pin.isEmpty()) {
                String provided = queryParam(path, "pin");
                if (!pin.equals(provided)) {
                    writeResponse(s.getOutputStream(), "401 Unauthorized", "{\"error\":\"Invalid PIN\"}");
                    return;
                }
            }
            writeResponse(s.getOutputStream(), "200 OK", buildStatusJson());
        } catch (Throwable ignored) { }
    }

    private static void writeResponse(OutputStream os, String status, String json) throws Exception {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String hdr = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        os.write(hdr.getBytes(StandardCharsets.US_ASCII));
        os.write(body);
        os.flush();
    }

    private String buildStatusJson() {
        TelephonyManager tm = ctx.getSystemService(TelephonyManager.class);
        boolean connected = false;
        String tech = "";
        int bars = -1;
        int maxBars = 4;
        Integer rsrp = null, rsrq = null;
        Double sinr = null;
        String primaryBand = null;
        List<String> caBands = new ArrayList<>();
        String carrier = "";

        if (tm != null) {
            try { carrier = tm.getNetworkOperatorName(); } catch (Throwable ignored) { }
            try {
                int nt = tm.getDataNetworkType();
                tech = mapNetworkType(nt);
                if (!tech.isEmpty()) connected = true;
            } catch (Throwable ignored) { }

            try {
                SignalStrength ss = tm.getSignalStrength();
                if (ss != null) {
                    bars = ss.getLevel();
                    if (bars > 0) connected = true;
                    for (CellSignalStrength css : ss.getCellSignalStrengths()) {
                        if (css instanceof CellSignalStrengthNr) {
                            CellSignalStrengthNr nr = (CellSignalStrengthNr) css;
                            if (nr.getSsRsrp() != Integer.MAX_VALUE) rsrp = nr.getSsRsrp();
                            if (nr.getSsRsrq() != Integer.MAX_VALUE) rsrq = nr.getSsRsrq();
                            if (nr.getSsSinr() != Integer.MAX_VALUE) sinr = (double) nr.getSsSinr();
                            if (tech.isEmpty() || "LTE".equals(tech)) tech = "5G";
                            connected = true;
                        } else if (css instanceof CellSignalStrengthLte && rsrp == null) {
                            CellSignalStrengthLte lte = (CellSignalStrengthLte) css;
                            if (lte.getRsrp() != Integer.MAX_VALUE) rsrp = lte.getRsrp();
                            if (lte.getRsrq() != Integer.MAX_VALUE) rsrq = lte.getRsrq();
                            if (lte.getRssnr() != Integer.MAX_VALUE) sinr = (double) lte.getRssnr();
                            if (tech.isEmpty()) tech = "LTE";
                            connected = true;
                        }
                    }
                }
            } catch (Throwable ignored) { }

            try {
                List<CellInfo> cells = tm.getAllCellInfo();
                if (cells != null) {
                    for (CellInfo ci : cells) {
                        if (!ci.isRegistered()) continue;
                        if (ci instanceof CellInfoNr) {
                            CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) ci).getCellIdentity();
                            for (int b : id.getBands()) {
                                String label = "n" + b;
                                if (primaryBand == null) primaryBand = label;
                                if (!caBands.contains(label)) caBands.add(label);
                            }
                        } else if (ci instanceof CellInfoLte) {
                            CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
                            for (int b : id.getBands()) {
                                String label = "B" + b;
                                if (primaryBand == null) primaryBand = label;
                                if (!caBands.contains(label)) caBands.add(label);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) { }
        }

        Integer bat = null;
        Boolean charging = null;
        try {
            BatteryManager bm = ctx.getSystemService(BatteryManager.class);
            if (bm != null) {
                int pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if (pct >= 0 && pct <= 100) bat = pct;
                charging = bm.isCharging();
            }
        } catch (Throwable ignored) { }

        StringBuilder sb = new StringBuilder("{");
        sb.append("\"connected\":").append(connected);
        sb.append(",\"tech\":\"").append(esc(tech)).append('"');
        sb.append(",\"bars\":").append(bars);
        sb.append(",\"maxBars\":").append(maxBars);
        if (rsrp != null) sb.append(",\"rsrp\":").append(rsrp);
        if (rsrq != null) sb.append(",\"rsrq\":").append(rsrq);
        if (sinr != null) sb.append(",\"sinr\":").append(sinr);
        if (primaryBand != null) sb.append(",\"primaryBand\":\"").append(esc(primaryBand)).append('"');
        sb.append(",\"caBands\":[");
        for (int i = 0; i < caBands.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(esc(caBands.get(i))).append('"');
        }
        sb.append(']');
        if (carrier != null && !carrier.isEmpty()) sb.append(",\"carrier\":\"").append(esc(carrier)).append('"');
        if (bat != null) sb.append(",\"batteryPct\":").append(bat);
        if (charging != null) sb.append(",\"charging\":").append(charging);
        sb.append(",\"deviceName\":\"").append(esc(Build.MODEL != null ? Build.MODEL : "Android Host")).append('"');
        sb.append('}');
        return sb.toString();
    }

    private static String mapNetworkType(int nt) {
        switch (nt) {
            case TelephonyManager.NETWORK_TYPE_NR: return "5G";
            case TelephonyManager.NETWORK_TYPE_LTE: return "LTE";
            case TelephonyManager.NETWORK_TYPE_HSPAP: return "H+";
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA: return "H";
            case TelephonyManager.NETWORK_TYPE_UMTS:
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
            case TelephonyManager.NETWORK_TYPE_EVDO_B: return "3G";
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GPRS: return "2G";
            default: return "";
        }
    }

    private static String queryParam(String path, String key) {
        int q = path.indexOf('?');
        if (q < 0) return "";
        for (String pair : path.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                try { return URLDecoder.decode(pair.substring(eq + 1), "UTF-8"); }
                catch (Exception e) { return pair.substring(eq + 1); }
            }
        }
        return "";
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
