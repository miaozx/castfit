package com.mz.castfit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

/**
 * Always-on DLNA receiver. It runs in the background (foreground service), owns the
 * UPnP stack + ExoPlayer, and has no UI while idle. When a phone starts casting it
 * opens MainActivity to show the picture and controls.
 */
public class CastService extends Service {

    private static final String TAG = "CastFitService";
    private static final String CHANNEL_ID = "castfit_receiver";
    private static final int NOTIFICATION_ID = 1001;

    /** Set when the service is started by BootReceiver; used to suppress boot-time UI restore. */
    static volatile long bootStartUptime = 0;

    private PlayerController player;
    private UpnpManager upnp;
    static volatile UpnpManager receiver;
    static volatile String failure;

    public static void start(Context context) {
        Intent intent = new Intent(context, CastService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification());

        failure = null;
        try {
            SizePrefs prefs = new SizePrefs(this);
            player = PlayerController.getOrCreate(this, prefs);
            player.setOnCastStarted(this::openPlayerUi);
            upnp = new UpnpManager(this);
            upnp.start();
            receiver = upnp;
        } catch (RuntimeException | LinkageError e) {
            failure = e.getClass().getSimpleName();
            Log.e(TAG, "Receiver initialization failed", e);
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getBooleanExtra("from_boot", false)) {
            bootStartUptime = SystemClock.elapsedRealtime();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        receiver = null;
        if (upnp != null) {
            upnp.stop();
            upnp = null;
        }
        if (player != null) {
            player.setOnCastStarted(null);
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void openPlayerUi() {
        // Prefer the accessibility service: it is system-bound, so this works without
        // SYSTEM_ALERT_WINDOW and survives reboots.
        if (CastLaunchAccessibilityService.launchMainActivity()) {
            return;
        }
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(i);
            Log.i(TAG, "opened MainActivity for cast");
        } catch (Throwable t) {
            Log.w(TAG, "could not open MainActivity from background", t);
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        createChannelApi26(nm);
    }

    @android.annotation.TargetApi(26)
    private void createChannelApi26(NotificationManager nm) {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        channel.setSound(null, null);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, LauncherActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, pendingFlags);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return buildNotificationApi26(pending);
        }
        return new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("投屏接收端运行中 · 等待手机连接")
                .setContentIntent(pending)
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_LOW)
                .build();
    }

    @android.annotation.TargetApi(26)
    private Notification buildNotificationApi26(PendingIntent pending) {
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("投屏接收端运行中 · 等待手机连接")
                .setContentIntent(pending)
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_LOW)
                .build();
    }
}
