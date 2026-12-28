package com.mastivideo.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class MastiNotifReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (action == null) return;

        if (MastiNotifHelper.ACTION_DISMISS_NOTIF.equals(action)) {
            String tag = intent.getStringExtra(MastiNotifHelper.EXTRA_NOTIF_TAG);
            String accountUid = intent.getStringExtra(MastiNotifHelper.EXTRA_ACCOUNT_UID);
            String seenKey = intent.getStringExtra(MastiNotifHelper.EXTRA_SEEN_KEY);
            MastiNotifHelper.handleDismiss(context, tag, accountUid, seenKey);
            return;
        }

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
            || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            if (MastiNotifHelper.hasActiveAccount(context)) {
                MastiNotifHelper.scheduleBackgroundPolling(context);
            }
            return;
        }

        if (MastiNotifHelper.ACTION_POLL_NOTIFS.equals(action)) {
            if (!MastiNotifHelper.hasActiveAccount(context)) return;
            final PendingResult pending = goAsync();
            final Context appCtx = context.getApplicationContext();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        MastiNotifHelper.pollNow(appCtx);
                    } finally {
                        try {
                            if (MastiNotifHelper.hasActiveAccount(appCtx)) {
                                MastiNotifHelper.scheduleBackgroundPolling(appCtx);
                            }
                        } catch (Exception ignored) {}
                        try {
                            pending.finish();
                        } catch (Exception ignored) {}
                    }
                }
            }).start();
        }
    }
}
