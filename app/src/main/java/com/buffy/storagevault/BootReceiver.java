package com.buffy.storagevault;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the listener after a reboot or an app update when the listener is on. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        if (Store.enabled(context) && Store.hasFolder(context)) {
            VaultService.start(context);
        }
    }
}
