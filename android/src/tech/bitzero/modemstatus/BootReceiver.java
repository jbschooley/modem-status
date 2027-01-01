package tech.bitzero.modemstatus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts ModemService after reboot or app update when enabled. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        String a = intent != null ? intent.getAction() : null;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        if ((Prefs.enabled(c) || Prefs.hostEnabled(c)) && Prefs.startOnBoot(c)) {
            ModemService.start(c);
        }
    }
}
