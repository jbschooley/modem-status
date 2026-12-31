package tech.bitzero.modemstatus.providers;

import android.content.Context;
import java.util.Arrays;
import java.util.Map;
import tech.bitzero.modemstatus.ModemProvider;
import tech.bitzero.modemstatus.ModemSnapshot;

/** Built-in simulator for testing status bar icons and notification layouts without hardware. */
public final class DemoProvider implements ModemProvider {
    private static final int[] RSRPS = {-82, -91, -102, -112, -88};
    private static final String[] TECHS = {"5G+", "5G", "LTE+", "LTE", "5G+"};
    private static final String[] BANDS = {"n77", "n77", "B66", "B13", "n77"};

    @Override public String id() { return "demo"; }
    @Override public String name() { return "Demo / Simulator"; }
    @Override public String summary() { return "Cycles sample 5G/LTE signal values for testing icons"; }
    @Override public boolean tested() { return true; }
    @Override public Field[] fields() { return new Field[0]; }

    @Override
    public ModemSnapshot poll(Context context, Map<String, String> config, Map<String, String> session) {
        int step = Integer.parseInt(session.getOrDefault("step", "0"));
        session.put("step", String.valueOf((step + 1) % RSRPS.length));
        return new ModemSnapshot.Builder()
                .deviceName("Demo Modem")
                .connected(true)
                .tech(TECHS[step])
                .rsrp(RSRPS[step])
                .rsrq(-10)
                .sinr(14.5 - step * 2.0)
                .primaryBand(BANDS[step])
                .caBands(Arrays.asList(BANDS[step], "B66", "B2"))
                .carrier("Verizon")
                .simLabel("SIM 1")
                .batteryPct(78)
                .charging(true)
                .build();
    }
}
