package com.mastivideo.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;

public class MastiNotifService extends Service {
    public static final String BG_CHANNEL_ID = "masti_bg_sync_channel";
    public static final int BG_SERVICE_NOTIF_ID = 99002;

    private static final long POLL_INTERVAL_BACKGROUND_MS = 8_000L;
    private static final long POLL_INTERVAL_FOREGROUND_MS = 12_000L;

    private HandlerThread workerThread;
    private Handler workerHandler;
    private volatile boolean destroyed = false;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            Context app = getApplicationContext();
            if (!MastiNotifHelper.hasActiveAccount(app) || !MastiNotifHelper.areNotificationsAllowed(app)) {
                stopSelf();
                return;
            }
            boolean inFg = MastiNotifHelper.isAppInForeground();
            try {
                if (!inFg) {
                    MastiNotifHelper.pollNow(app);
                }
            } catch (Exception ignored) {}

            if (!destroyed && workerHandler != null) {
                long delay = inFg ? POLL_INTERVAL_FOREGROUND_MS : POLL_INTERVAL_BACKGROUND_MS;
                workerHandler.postDelayed(this, delay);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        destroyed = false;
        ensureBgSyncChannel();
        startForegroundSafe();
        workerThread = new HandlerThread("MastiNotifPoller");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        workerHandler.postDelayed(pollTask, 1500L);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!MastiNotifHelper.hasActiveAccount(this) || !MastiNotifHelper.areNotificationsAllowed(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundSafe();
        if (workerHandler != null) {
            workerHandler.removeCallbacks(pollTask);
            workerHandler.postDelayed(pollTask, MastiNotifHelper.isAppInForeground() ? POLL_INTERVAL_FOREGROUND_MS : 1000L);
        }
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        MastiNotifHelper.setAppInForeground(false);
        if (MastiNotifHelper.hasActiveAccount(this)) {
            MastiNotifHelper.scheduleImmediatePoll(this, 1500L);
            MastiNotifHelper.scheduleBackgroundPolling(this);
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        if (workerHandler != null) {
            workerHandler.removeCallbacksAndMessages(null);
        }
        if (workerThread != null) {
            try {
                workerThread.quitSafely();
            } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureBgSyncChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(BG_CHANNEL_ID) != null) return;
            NotificationChannel ch = new NotificationChannel(
                BG_CHANNEL_ID,
                "Instant Alerts Sync",
                NotificationManager.IMPORTANCE_MIN
            );
            ch.setDescription("Keeps messages and activity notifications instant when app is closed");
            ch.setShowBadge(false);
            ch.enableLights(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {}
    }

    private void startForegroundSafe() {
        try {
            Intent openIntent = new Intent(this, MainActivity.class);
            openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                piFlags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(this, 99003, openIntent, piFlags);

            Notification notif = new NotificationCompat.Builder(this, BG_CHANNEL_ID)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Masti Video")
                .setContentText("Instant messages & notifications active")
                .setOngoing(true)
                .setSilent(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setColor(Color.parseColor("#A855F7"))
                .setContentIntent(pi)
                .build();

            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(BG_SERVICE_NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
            } else {
                startForeground(BG_SERVICE_NOTIF_ID, notif);
            }
        } catch (Exception ignored) {
            stopSelf();
        }
    }
}
