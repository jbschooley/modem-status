package tech.bitzero.modemstatus.providers;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import tech.bitzero.modemstatus.ModemProvider;

/** Central registry of all ModemProvider implementations. Add new providers here. */
public final class Providers {
    public static final List<ModemProvider> ALL = Collections.unmodifiableList(Arrays.asList(
            new NetgearAirCardProvider(),
            new InseegoMiFiProvider(),
            new GlInetProvider(),
            new QuectelUsbProvider(),
            new DemoProvider()
    ));

    public static ModemProvider byId(String id) {
        for (ModemProvider p : ALL) if (p.id().equals(id)) return p;
        return ALL.get(0);
    }
}
