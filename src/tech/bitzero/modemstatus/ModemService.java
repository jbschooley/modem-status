package tech.bitzero.modemstatus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import tech.bitzero.modemstatus.providers.Providers;

/** Lightweight background poller that updates the IMPORTANCE_LOW status-bar signal notification. */
public final class ModemService extends Service {
    public static final String CHANNEL_ID = "modem_status";
    private static final int NOTIF_PRIMARY = 1;
    private static final int NOTIF_BADGE = 2;

    private ScheduledExecutorService exec;
    private final Map<String, String> session = new HashMap<>();
    private String activeProviderId;

    public static void start(Context c) {
        Intent i = new Intent(c, ModemService.class);
        c.startForegroundService(i);
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, ModemService.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        ensureChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        ModemSnapshot initial = ModemSnapshot.error("Modem Status", "Connecting…");
        Notification n = buildPrimary(initial);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_PRIMARY, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_PRIMARY, n);
        }
        restartPoller();
        return START_STICKY;
    }

    private void restartPoller() {
        if (exec != null) exec.shutdownNow();
        String pid = Prefs.providerId(this);
        if (!pid.equals(activeProviderId)) {
            session.clear();
            activeProviderId = pid;
        }
        int interval = Prefs.pollSeconds(this);
        exec = Executors.newSingleThreadScheduledExecutor();
        exec.scheduleWithFixedDelay(this::pollOnce, 0, interval, TimeUnit.SECONDS);
    }

    private void pollOnce() {
        ModemProvider provider = Providers.byId(Prefs.providerId(this));
        Map<String, String> cfg = Prefs.providerConfig(this, provider);
        ModemSnapshot snap;
        try {
            snap = provider.poll(this, cfg, session);
        } catch (Throwable t) {
            Log.w("ModemStatus", "poll failed (" + provider.id() + "): " + t);
            snap = ModemSnapshot.error(provider.name(), t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.notify(NOTIF_PRIMARY, buildPrimary(snap));
        if (Prefs.dualIcon(this) && snap.connected && snap.error == null) {
            nm.notify(NOTIF_BADGE, buildBadge(snap));
        } else {
            nm.cancel(NOTIF_BADGE);
        }
    }

    private Notification buildPrimary(ModemSnapshot s) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(StatusIcon.iconFor(s, Prefs.iconStyle(this)))
                .setContentTitle(s.title())
                .setContentText(s.details())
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
        // IMPORTANCE_LOW keeps the status-bar icon visible without sound or heads-up pop-up.
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Modem signal",
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    @Override public void onDestroy() {
        if (exec != null) exec.shutdownNow();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF_BADGE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
