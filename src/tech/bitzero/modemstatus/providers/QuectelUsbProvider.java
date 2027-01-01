package tech.bitzero.modemstatus.providers;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tech.bitzero.modemstatus.ModemProvider;
import tech.bitzero.modemstatus.ModemSnapshot;

/**
 * Zero-config USB Quectel modem provider (EM06-A, EM12-G, RM502Q-AE, RM520N-GL, etc.).
 * Auto-detects Quectel USB VID 0x2c7c via Android UsbManager and polls AT+QENG="servingcell" & AT+QCAINFO
 * over the AT bulk interface (no kernel usbserial driver or root required).
 */
public final class QuectelUsbProvider implements ModemProvider {
    private static final int QUECTEL_VID = 0x2c7c;
    private static final Field[] FIELDS = {
            new Field("at_interface", "AT USB interface index (optional)", "2", FieldType.NUMBER, "Default 2 (auto on most Quectel)")
    };

    @Override public String id() { return "quectel_usb"; }
    @Override public String name() { return "Quectel USB Modem (EM06 / EM12 / RM502Q)"; }
    @Override public String summary() { return "Auto-detects USB VID 0x2c7c, polls AT+QENG & AT+QCAINFO"; }
    @Override public boolean tested() { return false; }
    @Override public Field[] fields() { return FIELDS; }

    @Override
    public ModemSnapshot poll(Context context, Map<String, String> config, Map<String, String> session) throws Exception {
        UsbManager usb = context.getSystemService(UsbManager.class);
        if (usb == null) return ModemSnapshot.error("Quectel", "No UsbManager");
        UsbDevice dev = null;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (d.getVendorId() == QUECTEL_VID) { dev = d; break; }
        }
        if (dev == null) return ModemSnapshot.error("Quectel", "No Quectel USB modem found");
        if (!usb.hasPermission(dev)) return ModemSnapshot.error("Quectel", "Grant USB permission in app");

        int ifaceIdx = 2;
        try { ifaceIdx = Integer.parseInt(config.getOrDefault("at_interface", "2").trim()); }
        catch (Exception ignored) { }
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
            return parse(model, qeng, ca, cops);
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

    /** Pure-Java AT response parser (unit-testable on JVM). */
    public static ModemSnapshot parse(String deviceName, String qeng, String qcainfo, String cops) {
        ModemSnapshot.Builder b = new ModemSnapshot.Builder().deviceName(deviceName);
        String carrier = parseCops(cops);
        if (carrier != null) b.carrier(carrier);

        String primaryBand = null;
        ModemSnapshot.ServiceType serviceType = ModemSnapshot.ServiceType.NONE;
        boolean connected = false;
        Integer rsrp = null, rsrq = null;
        Double sinr = null;

        // Example LTE: +QENG: "servingcell","NOCONN","LTE","FDD",311,480,337128,208,66536,66,5,5,3330,-84,-10,-58,14,0,-,35
        // Example NR5G-NSA: +QENG: "NR5G-NSA",311,480,208,-82,16,-11,648672,77,12,1
        if (qeng != null) {
            for (String line : qeng.split("\n")) {
                line = line.trim();
                if (!line.startsWith("+QENG:")) continue;
                String[] parts = line.substring(6).trim().replace("\"", "").split(",");
                if (parts.length >= 17 && "LTE".equalsIgnoreCase(parts[2])) {
                    connected = true;
                    if (serviceType == ModemSnapshot.ServiceType.NONE) serviceType = ModemSnapshot.ServiceType.LTE;
                    primaryBand = "B" + parts[9].trim();
                    rsrp = parseInt(parts[13]);
                    rsrq = parseInt(parts[14]);
                    sinr = parseDouble(parts[16]);
                } else if (parts.length >= 9 && "NR5G-NSA".equalsIgnoreCase(parts[0])) {
                    connected = true;
                    serviceType = ModemSnapshot.ServiceType.NR5G;
                    String nrBand = "n" + parts[8].trim();
                    if (primaryBand == null) primaryBand = nrBand;
                    Integer nrRsrp = parseInt(parts[4]);
                    if (nrRsrp != null) rsrp = nrRsrp;
                } else if (parts.length >= 14 && "NR5G-SA".equalsIgnoreCase(parts[2])) {
                    connected = true;
                    serviceType = ModemSnapshot.ServiceType.NR5G;
                    primaryBand = "n" + parts[10].trim();
                    rsrp = parseInt(parts[12]);
                    rsrq = parseInt(parts[13]);
                }
            }
        }

        List<String> caBands = new ArrayList<>();
        if (primaryBand != null) caBands.add(primaryBand);
        if (qcainfo != null) {
            for (String line : qcainfo.split("\n")) {
                line = line.trim();
                if (!line.startsWith("+QCAINFO:")) continue;
                // e.g. +QCAINFO: "PCC",66536,100,"LTE BAND 66",1,208,-84,-10,-58,14
                //      +QCAINFO: "SCC",1000,50,"LTE BAND 2",1,297,-92,-12,-65,11
                String[] parts = line.substring(9).trim().replace("\"", "").split(",");
                if (parts.length >= 4) {
                    String band = NetgearAirCardProvider.normalizeBand(parts[3]);
                    if (band != null && !caBands.contains(band)) caBands.add(band);
                }
            }
        }
        if (caBands.size() > 1) serviceType = serviceType.withCarrierAggregation();

        return b.connected(connected).serviceType(serviceType).rsrp(rsrp).rsrq(rsrq).sinr(sinr)
                .primaryBand(primaryBand).caBands(caBands).build();
    }

    private static String parseCops(String cops) {
        if (cops == null) return null;
        int q1 = cops.indexOf('"');
        if (q1 < 0) return null;
        int q2 = cops.indexOf('"', q1 + 1);
        return q2 > q1 ? cops.substring(q1 + 1, q2).trim() : null;
    }

    private static Integer parseInt(String s) {
        try { return Integer.valueOf(s.trim()); } catch (Exception e) { return null; }
    }

    private static Double parseDouble(String s) {
        try { return Double.valueOf(s.trim()); } catch (Exception e) { return null; }
    }
}
