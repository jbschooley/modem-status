package tech.bitzero.modemstatus;

import java.util.Collections;
import java.util.List;

/** Normalized cellular telemetry returned by any ModemProvider. */
public final class ModemSnapshot {
    public final boolean connected;
    public final String tech;         // e.g. "5G+", "5G", "LTE+", "LTE", "3G", ""
    public final int bars;            // 0..5, or -1 if unknown
    public final Integer rsrp;        // dBm, e.g. -88 (nullable)
    public final Integer rsrq;        // dB, e.g. -10 (nullable)
    public final Double sinr;         // dB, e.g. 14.2 (nullable)
    public final String primaryBand;  // e.g. "B66", "n77" (nullable)
    public final List<String> caBands;// aggregated bands including/excluding primary (never null)
    public final String carrier;      // e.g. "Verizon" (nullable)
    public final String simLabel;     // e.g. "SIM 1" (nullable)
    public final Integer batteryPct;  // 0..100 (nullable)
    public final Boolean charging;    // nullable
    public final String deviceName;   // e.g. "AC791L", "EM12-G" (nullable)
    public final String error;        // non-null when unreachable or auth failed

    private ModemSnapshot(Builder b) {
        this.connected = b.connected;
        this.tech = b.tech != null ? b.tech : "";
        this.bars = b.bars >= 0 ? Math.min(5, b.bars) : (b.rsrp != null ? barsFromRsrp(b.rsrp) : -1);
        this.rsrp = b.rsrp;
        this.rsrq = b.rsrq;
        this.sinr = b.sinr;
        this.primaryBand = b.primaryBand;
        this.caBands = b.caBands != null ? Collections.unmodifiableList(b.caBands) : Collections.emptyList();
        this.carrier = b.carrier;
        this.simLabel = b.simLabel;
        this.batteryPct = b.batteryPct;
        this.charging = b.charging;
        this.deviceName = b.deviceName;
        this.error = b.error;
    }

    public static ModemSnapshot error(String deviceName, String message) {
        return new Builder().deviceName(deviceName).error(message).build();
    }

    /** Standard 5-bar mapping from LTE/NR RSRP (dBm). */
    public static int barsFromRsrp(int rsrp) {
        if (rsrp >= -85) return 5;
        if (rsrp >= -95) return 4;
        if (rsrp >= -105) return 3;
        if (rsrp >= -115) return 2;
        if (rsrp >= -125) return 1;
        return 0;
    }

    /** Short one-line title for the collapsed notification. */
    public String title() {
        if (error != null) return (deviceName != null ? deviceName + ": " : "") + error;
        StringBuilder sb = new StringBuilder();
        if (!tech.isEmpty()) sb.append(tech);
        else sb.append(connected ? "Connected" : "No service");
        if (primaryBand != null && !primaryBand.isEmpty()) sb.append(" · ").append(primaryBand);
        if (rsrp != null) sb.append(" · ").append(rsrp).append(" dBm");
        if (carrier != null && !carrier.isEmpty()) sb.append(" · ").append(carrier);
        return sb.toString();
    }

    /** Expanded detail line for the notification drawer and UI preview. */
    public String details() {
        if (error != null) return "Waiting for modem…";
        StringBuilder sb = new StringBuilder();
        if (bars >= 0) append(sb, bars + "/5 bars");
        if (!caBands.isEmpty()) append(sb, "CA: " + String.join("+", caBands));
        if (sinr != null) append(sb, String.format("SINR %.1f dB", sinr));
        if (rsrq != null) append(sb, "RSRQ " + rsrq + " dB");
        if (simLabel != null && !simLabel.isEmpty()) append(sb, simLabel);
        if (batteryPct != null) {
            append(sb, "Bat " + batteryPct + "%" + (Boolean.TRUE.equals(charging) ? " ⚡" : ""));
        }
        if (deviceName != null && !deviceName.isEmpty()) append(sb, deviceName);
        return sb.length() > 0 ? sb.toString() : "Connected";
    }

    private static void append(StringBuilder sb, String part) {
        if (sb.length() > 0) sb.append(" · ");
        sb.append(part);
    }

    public static final class Builder {
        private boolean connected;
        private String tech;
        private int bars = -1;
        private Integer rsrp, rsrq, batteryPct;
        private Double sinr;
        private String primaryBand, carrier, simLabel, deviceName, error;
        private List<String> caBands;
        private Boolean charging;

        public Builder connected(boolean v) { this.connected = v; return this; }
        public Builder tech(String v) { this.tech = v; return this; }
        public Builder bars(int v) { this.bars = v; return this; }
        public Builder rsrp(Integer v) { this.rsrp = v; return this; }
        public Builder rsrq(Integer v) { this.rsrq = v; return this; }
        public Builder sinr(Double v) { this.sinr = v; return this; }
        public Builder primaryBand(String v) { this.primaryBand = v; return this; }
        public Builder caBands(List<String> v) { this.caBands = v; return this; }
        public Builder carrier(String v) { this.carrier = v; return this; }
        public Builder simLabel(String v) { this.simLabel = v; return this; }
        public Builder batteryPct(Integer v) { this.batteryPct = v; return this; }
        public Builder charging(Boolean v) { this.charging = v; return this; }
        public Builder deviceName(String v) { this.deviceName = v; return this; }
        public Builder error(String v) { this.error = v; return this; }
        public ModemSnapshot build() { return new ModemSnapshot(this); }
    }
}
