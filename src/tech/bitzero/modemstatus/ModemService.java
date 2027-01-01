package tech.bitzero.modemstatus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.hardware.usb.UsbManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import tech.bitzero.modemstatus.providers.Providers;

/**
 * Lightweight background poller that evaluates profile triggers (USB, Gateway IP, Wi-Fi SSID/BSSID,
 * or Auto-probe fallback) and updates the IMPORTANCE_LOW status-bar signal notification.
 */
public final class ModemService extends Service {
    public static final String CHANNEL_ID = "modem_status";
    private static final int NOTIF_PRIMARY = 1;
    private static final int NOTIF_BADGE = 2;

    private ScheduledExecutorService exec;
    private final Map<String, Map<String, String>> sessions = new HashMap<>();
    private volatile String lastWorkingProfileId;
    private ConnectivityManager.NetworkCallback netCallback;
    private BroadcastReceiver usbReceiver;

    public static void start(Context c) {
        c.startForegroundService(new Intent(c, ModemService.class));
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, ModemService.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        ensureChannel();
        registerEnvironmentListeners();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        ModemSnapshot initial = ModemSnapshot.error("Modem Status", "Connecting…");
        Notification n = buildPrimary(initial, null);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_PRIMARY, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_PRIMARY, n);
        }
        restartPoller();
        return START_STICKY;
    }

    private void registerEnvironmentListeners() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm != null) {
                netCallback = new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network network) { triggerImmediatePoll(); }
                    @Override public void onLinkPropertiesChanged(Network network, LinkProperties lp) { triggerImmediatePoll(); }
                    @Override public void onLost(Network network) { triggerImmediatePoll(); }
                };
                cm.registerNetworkCallback(new NetworkRequest.Builder().build(), netCallback);
            }
        } catch (Throwable t) {
            Log.w("ModemStatus", "NetworkCallback registration failed: " + t);
        }

        try {
            usbReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    triggerImmediatePoll();
                }
            };
            IntentFilter f = new IntentFilter();
            f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(usbReceiver, f, RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(usbReceiver, f);
            }
        } catch (Throwable t) {
            Log.w("ModemStatus", "USB receiver registration failed: " + t);
        }
    }

    private void triggerImmediatePoll() {
        ScheduledExecutorService e = exec;
        if (e != null && !e.isShutdown()) {
            e.execute(this::pollOnce);
        }
    }

    private void restartPoller() {
        if (exec != null) exec.shutdownNow();
        int interval = Prefs.pollSeconds(this);
        exec = Executors.newSingleThreadScheduledExecutor();
        exec.scheduleWithFixedDelay(this::pollOnce, 0, interval, TimeUnit.SECONDS);
    }

    private void pollOnce() {
        List<Profile> allProfiles = Prefs.profiles(this);
        TriggerMatcher.Env env = TriggerMatcher.capture(this);
        List<Profile> candidates = TriggerMatcher.selectCandidates(allProfiles, env);

        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;

        if (candidates.isEmpty()) {
            ModemSnapshot idle = new ModemSnapshot.Builder()
                    .deviceName("Modem Status")
                    .error("Idle (no matching profile)")
                    .build();
            nm.notify(NOTIF_PRIMARY, buildPrimary(idle, env.summary()));
            nm.cancel(NOTIF_BADGE);
            return;
        }

        // Put last working profile first if it is still among the matching candidates
        List<Profile> ordered = new ArrayList<>(candidates);
        if (lastWorkingProfileId != null && ordered.size() > 1) {
            for (int i = 1; i < ordered.size(); i++) {
                if (lastWorkingProfileId.equals(ordered.get(i).id)) {
                    ordered.add(0, ordered.remove(i));
                    break;
                }
            }
        }

        ModemSnapshot best = null;
        Profile used = ordered.get(0);
        for (Profile prof : ordered) {
            ModemSnapshot snap = pollProfile(prof);
            if (snap.error == null) {
                best = snap;
                used = prof;
                lastWorkingProfileId = prof.id;
                break;
            }
            if (best == null) {
                best = snap;
                used = prof;
            }
        }

        String subtitleOverride = null;
        if (best.error != null) {
            subtitleOverride = used.name + " · " + env.summary();
        }
        nm.notify(NOTIF_PRIMARY, buildPrimary(best, subtitleOverride));
        if (Prefs.dualIcon(this) && best.connected && best.error == null) {
            nm.notify(NOTIF_BADGE, buildBadge(best));
        } else {
            nm.cancel(NOTIF_BADGE);
        }
    }

    private ModemSnapshot pollProfile(Profile prof) {
        ModemProvider provider = Providers.byId(prof.providerId);
        Map<String, String> cfg = Prefs.resolvedConfig(prof, provider);
        Map<String, String> session = sessions.computeIfAbsent(prof.id, k -> new HashMap<>());
        try {
            return provider.poll(this, cfg, session);
        } catch (Throwable t) {
            Log.w("ModemStatus", "poll failed (" + prof.name + "/" + provider.id() + "): " + t);
            return ModemSnapshot.error(prof.name.isEmpty() ? provider.name() : prof.name,
                    t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        }
    }

    private Notification buildPrimary(ModemSnapshot s, String detailsOverride) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(StatusIcon.iconFor(s, Prefs.iconStyle(this)))
                .setContentTitle(s.title())
                .setContentText(detailsOverride != null ? detailsOverride : s.details())
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
    }

    private Notification buildBadge(ModemSnapshot s) {
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String label = (s.primaryBand != null && !s.primaryBand.isEmpty()) ? s.primaryBand : s.tech;
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(StatusIcon.badgeIconFor(s))
                .setContentTitle("Band: " + (label.isEmpty() ? "--" : label))
                .setContentText(s.details())
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
    }

    private void ensureChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Modem signal",
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    @Override public void onDestroy() {
        if (exec != null) exec.shutdownNow();
        if (netCallback != null) {
            try {
                ConnectivityManager cm = getSystemService(ConnectivityManager.class);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            } catch (Throwable ignored) { }
        }
        if (usbReceiver != null) {
            try { unregisterReceiver(usbReceiver); } catch (Throwable ignored) { }
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF_BADGE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
