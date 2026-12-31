package tech.bitzero.modemstatus;

import android.content.Context;
import java.util.Map;

/**
 * Pluggable backend for a cellular hotspot, router, or USB modem.
 *
 * To add support for a new device:
 *   1. Implement this interface in providers/<YourModem>Provider.java
 *   2. Register an instance in providers/Providers.java
 *   3. Add a plain-JVM parse test in test/tech/bitzero/modemstatus/ProviderTest.java
 */
public interface ModemProvider {
    enum FieldType { TEXT, PASSWORD, NUMBER, TOGGLE }

    /** Describes one provider-specific setting rendered dynamically in the UI. */
    final class Field {
        public final String key;
        public final String label;
        public final String defaultValue;
        public final FieldType type;
        public final String hint;

        public Field(String key, String label, String defaultValue, FieldType type, String hint) {
            this.key = key;
            this.label = label;
            this.defaultValue = defaultValue;
            this.type = type;
            this.hint = hint;
        }
    }

    /** Stable lowercase ID stored in preferences (e.g. "netgear_aircard"). */
    String id();

    /** Display name shown in the device picker. */
    String name();

    /** Short description of supported models and connection method. */
    String summary();

    /** Whether this provider has been verified on physical hardware (shown in UI and README). */
    boolean tested();

    /** Provider-specific settings (empty array for zero-config USB modems). */
    Field[] fields();

    /**
     * Fetches the current cellular status. Runs on a background thread.
     *
     * @param context      Android context (for UsbManager, etc.)
     * @param config       User-configured field values keyed by Field.key
     * @param sessionState Mutable per-provider map preserved across polls (e.g. for auth cookies/tokens)
     */
    ModemSnapshot poll(Context context, Map<String, String> config, Map<String, String> sessionState) throws Exception;
}
