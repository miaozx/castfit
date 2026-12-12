package com.mz.castfit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/**
 * Starts the always-on CastService at boot (and after an update), so the TV is a
 * background DLNA receiver with no UI until a phone actually casts to it.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "CastFitBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        Log.i(TAG, "boot action: " + action);
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        Intent service = new Intent(context, CastService.class);
        service.putExtra("from_boot", true);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(service);
            } else {
                context.startService(service);
            }
            Log.i(TAG, "started CastService");
        } catch (Throwable t) {
            Log.e(TAG, "could not start CastService", t);
        }
    }
}
