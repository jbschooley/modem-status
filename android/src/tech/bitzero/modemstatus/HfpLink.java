package tech.bitzero.modemstatus;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads signal bars from a paired iPhone/iPad over Bluetooth hands-free (HFP), for both Wi-Fi and Bluetooth tethering.
 * Head units that already hold the hands-free link (e.g. Screenmate) are listened to instead of opening a second one.
 */
@SuppressLint("MissingPermission") // request() checks BLUETOOTH_CONNECT before starting a link
final class HfpLink {
    private static final ParcelUuid HANDS_FREE_GATEWAY =
            new ParcelUuid(UUID.fromString("0000111f-0000-1000-8000-00805f9b34fb"));
    // Hidden BluetoothProfile.HEADSET_CLIENT and BluetoothHeadsetClient.ACTION_AG_EVENT.
    private static final int PROFILE_HEADSET_CLIENT = 16;
    private static final String AG_EVENT = "android.bluetooth.headsetclient.profile.action.AG_EVENT";
    private static final String AG_EXTRA = "android.bluetooth.headsetclient.extra.";

    private static HfpLink current;
    private static String setupError;

    private final Context ctx;
    private final BluetoothAdapter adapter;
    private final BluetoothDevice device;
    private final String name;

    private volatile BluetoothProfile handsFree;

    // Guarded by this.
    private long leaseUntil;
    private boolean stopped;
    private BluetoothSocket socket;
    private int bars = -1;
    private boolean inService = true;
    private String carrier;
    private String error = "Connecting over Bluetooth…";

    private HfpLink(Context ctx, BluetoothAdapter adapter, BluetoothDevice device, String name) {
        this.ctx = ctx;
        this.adapter = adapter;
        this.device = device;
        this.name = name;
    }

    /** Opens or keeps the link. It closes itself when no poll has renewed it for {@code leaseMs}. */
    static synchronized void request(Context c, String wanted, String ssid, long leaseMs) {
        Context app = c.getApplicationContext();
        setupError = null;
        BluetoothDevice target = null;
        BluetoothManager bm = app.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
        if (!hasPermission(app)) setupError = "Allow the Nearby devices permission";
        else if (adapter == null || !adapter.isEnabled()) setupError = "Turn on Bluetooth to read signal";
        else target = choose(adapter, wanted, ssid);

        if (current != null && (target == null || !current.device.equals(target) || current.isStopped())) {
            current.stop();
            current = null;
        }
        if (target == null) return;
        if (current == null) {
            current = new HfpLink(app, adapter, target, target.getName());
            current.renew(leaseMs);
            Thread t = new Thread(current::run, "HfpLink");
            t.setDaemon(true);
            t.start();
        } else {
            current.renew(leaseMs);
        }
    }

    static boolean hasPermission(Context c) {
        return Build.VERSION.SDK_INT < 31
                || c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    /** "hotspots" and "hotspotError" members for the shared core's PlatformEnv. */
    static synchronized String envJson() {
        if (setupError != null || current == null) {
            return "\"hotspots\":[],\"hotspotError\":" + quote(setupError != null ? setupError : "Searching for hotspot…");
        }
        return current.json();
    }

    private static String quote(String s) { return "\"" + NativeCore.esc(s) + "\""; }

    private static BluetoothDevice choose(BluetoothAdapter adapter, String wanted, String ssid) {
        List<BluetoothDevice> phones = new ArrayList<>();
        BluetoothDevice bySsid = null;
        for (BluetoothDevice d : adapter.getBondedDevices()) {
            String n = d.getName();
            if (n == null) continue;
            if (!wanted.isEmpty() && n.equalsIgnoreCase(wanted)) return d;
            if (n.equalsIgnoreCase(ssid)) bySsid = d; // a Personal Hotspot's SSID is the device's name
            ParcelUuid[] uuids = d.getUuids();
            if (uuids == null) continue;
            for (ParcelUuid u : uuids) {
                if (HANDS_FREE_GATEWAY.equals(u)) { phones.add(d); break; }
            }
        }
        if (!wanted.isEmpty()) {
            setupError = "Pair with " + wanted + " in Bluetooth settings";
            return null;
        }
        if (bySsid != null) return bySsid;
        if (ssid != null) { // on another device's hotspot: never show a different phone's bars
            setupError = "Pair with " + ssid + " in Bluetooth settings";
            return null;
        }
        if (phones.size() == 1) return phones.get(0);
        if (phones.isEmpty()) {
            setupError = "Pair with the iPhone/iPad in Bluetooth settings";
        } else {
            List<String> names = new ArrayList<>();
            for (BluetoothDevice d : phones) names.add(d.getName());
            setupError = "Set device name: " + String.join(" or ", names);
        }
        return null;
    }

    private synchronized void renew(long leaseMs) {
        leaseUntil = SystemClock.elapsedRealtime() + leaseMs;
    }

    private synchronized boolean isStopped() { return stopped; }

    private synchronized boolean active() {
        return !stopped && SystemClock.elapsedRealtime() < leaseUntil;
    }

    private synchronized void stop() {
        stopped = true;
        closeSocket();
    }

    private synchronized void closeSocket() {
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) { }
            socket = null;
        }
    }

    private synchronized void fail(String message) {
        bars = -1;
        error = message;
    }

    private synchronized String json() {
        if (error != null) return "\"hotspots\":[],\"hotspotError\":" + quote(error);
        return "\"hotspots\":[{\"name\":" + quote(name)
                + ",\"networkType\":" + (inService ? "null" : "0")
                + ",\"bars\":" + bars + ",\"maxBars\":5"
                + ",\"carrier\":" + (carrier != null ? quote(carrier) : "null") + "}]";
    }

    private void run() {
        BroadcastReceiver events = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { onSystemEvent(i); }
        };
        IntentFilter filter = new IntentFilter(AG_EVENT);
        // Sent by the Bluetooth app, which is not the system uid, so NOT_EXPORTED would drop it.
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(events, filter, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(events, filter);
        try {
            adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    if (isStopped()) adapter.closeProfileProxy(profile, proxy);
                    else handsFree = proxy;
                }
                @Override public void onServiceDisconnected(int profile) { handsFree = null; }
            }, PROFILE_HEADSET_CLIENT);
            while (active()) {
                if (systemHoldsLink()) {
                    awaitSystemEvents();
                } else {
                    try {
                        pollOverSocket();
                    } catch (IOException | RuntimeException e) {
                        Log.w("ModemStatus", "HFP link: " + e);
                        fail("No Bluetooth link to " + name);
                    } finally {
                        closeSocket();
                    }
                    pause(10_000);
                }
            }
        } catch (InterruptedException ignored) {
        } catch (RuntimeException e) {
            // e.g. permission revoked or Bluetooth restarting; the next poll opens a new link
            Log.w("ModemStatus", "HFP link stopped: " + e);
        } finally {
            ctx.unregisterReceiver(events);
            stop();
            BluetoothProfile p = handsFree;
            if (p != null) adapter.closeProfileProxy(PROFILE_HEADSET_CLIENT, p);
        }
    }

    /** Whether the OS itself is this device's hands-free client; another phone being connected doesn't count. */
    private boolean systemHoldsLink() {
        if (adapter.getProfileConnectionState(PROFILE_HEADSET_CLIENT) != BluetoothProfile.STATE_CONNECTED) return false;
        BluetoothProfile p = handsFree;
        // Until the proxy binds, assume it does rather than open a competing link.
        return p == null || p.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED;
    }

    private void awaitSystemEvents() throws InterruptedException {
        // The current value is only readable by system apps, so wait for the phone's next change.
        fail("Waiting for the next signal change…");
        while (active() && systemHoldsLink()) pause(2_000);
        fail("Connecting over Bluetooth…");
    }

    @SuppressWarnings("deprecation")
    private synchronized void onSystemEvent(Intent i) {
        BluetoothDevice from = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (!device.equals(from)) return;
        if (i.hasExtra(AG_EXTRA + "OPERATOR_NAME")) carrier = i.getStringExtra(AG_EXTRA + "OPERATOR_NAME");
        if (i.hasExtra(AG_EXTRA + "NETWORK_STATUS")) inService = i.getIntExtra(AG_EXTRA + "NETWORK_STATUS", 0) == 1;
        int signal = i.getIntExtra(AG_EXTRA + "NETWORK_SIGNAL_STRENGTH", -1);
        if (signal >= 0) {
            bars = signal;
            error = null;
        }
    }

    private void pollOverSocket() throws IOException, InterruptedException {
        BluetoothSocket s = device.createRfcommSocketToServiceRecord(HANDS_FREE_GATEWAY.getUuid());
        synchronized (this) {
            if (stopped) return;
            socket = s;
        }
        s.connect();
        send(s, "AT+BRSF=0"); // no optional features
        String names = send(s, "AT+CIND=?");
        String values = send(s, "AT+CIND?");
        send(s, "AT+CMER=3,0,0,1"); // completes the HFP handshake
        send(s, "AT+COPS=3,0");
        // iPads answer but always report "no service", even with working cellular data.
        if (send(s, "AT+CGMM").contains("iPad")) {
            closeSocket();
            fail("iPad doesn't share its signal over Bluetooth");
            while (active()) pause(10_000);
            return;
        }
        while (active()) {
            Map<String, Integer> ind = HfpParser.indicators(names, values);
            Integer signal = ind.get("signal");
            if (signal == null) throw new IOException("no signal indicator: " + values.trim());
            String operator = HfpParser.operator(send(s, "AT+COPS?"));
            synchronized (this) {
                bars = signal;
                inService = !Integer.valueOf(0).equals(ind.get("service"));
                carrier = operator;
                error = null;
            }
            pause(3_000);
            values = send(s, "AT+CIND?");
        }
    }

    private static String send(BluetoothSocket s, String command) throws IOException, InterruptedException {
        s.getOutputStream().write((command + "\r").getBytes(StandardCharsets.US_ASCII));
        InputStream in = s.getInputStream();
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[512];
        long deadline = SystemClock.elapsedRealtime() + 5_000;
        while (!HfpParser.isFinal(sb.toString())) {
            if (in.available() > 0) {
                int n = in.read(buf);
                if (n < 0) throw new IOException("closed");
                sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
            } else if (SystemClock.elapsedRealtime() > deadline) {
                throw new IOException(command + " timed out");
            } else {
                Thread.sleep(50);
            }
        }
        return sb.toString();
    }

    private void pause(long ms) throws InterruptedException {
        long until = SystemClock.elapsedRealtime() + ms;
        while (active() && SystemClock.elapsedRealtime() < until) Thread.sleep(250);
    }
}
