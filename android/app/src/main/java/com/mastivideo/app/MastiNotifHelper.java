package com.mastivideo.app;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.SystemClock;
import android.util.Base64;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MastiNotifHelper {
    public static final String CHANNEL_ID = "masti_social_notifications";
    public static final String GROUP_KEY = "masti_social_group";
    public static final int SUMMARY_ID = 99001;
    public static final int BG_JOB_ID = 99401;
    public static final int BG_ALARM_REQ_CODE = 99402;
    public static final int BG_IMMEDIATE_REQ_CODE = 99403;
    public static final long BG_ALARM_INTERVAL_MS = 15_000L;

    public static final String ACTION_POLL_NOTIFS = "com.mastivideo.app.ACTION_POLL_NOTIFS";
    public static final String ACTION_DISMISS_NOTIF = "com.mastivideo.app.ACTION_DISMISS_NOTIF";

    public static final String EXTRA_NOTIF_PAYLOAD = "masti_notif_payload";
    public static final String EXTRA_NOTIF_TAG = "masti_notif_tag";
    public static final String EXTRA_ACCOUNT_UID = "masti_notif_account_uid";
    public static final String EXTRA_SEEN_KEY = "masti_notif_seen_key";

    private static final String PREFS_NAME = "masti_bg_notif_prefs";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_ACTIVE_UID = "active_uid";
    private static final String KEY_ACCOUNT_JSON = "account_json";
    private static final String KEY_COUNTS_BY_TAG = "counts_by_tag";
    private static final String KEY_SEEN_PREFIX = "seen_keys_";
    private static final String KEY_SEEDED_PREFIX = "seeded_";
    private static final String KEY_SYNCED_AT_PREFIX = "synced_at_";
    private static final String DEFAULT_BASE_URL = "https://mastibase8.lovable.app";
    private static final int MAX_SEEN_KEYS = 400;

    private static final Object LOCK = new Object();
    private static volatile boolean appInForeground = false;

    private MastiNotifHelper() {}

    public static void setAppInForeground(boolean inForeground) {
        appInForeground = inForeground;
    }

    public static boolean isAppInForeground() {
        return appInForeground;
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String normalizeUid(String raw) {
        if (raw == null) return "";
        return raw.trim().replaceAll("^@+", "").toLowerCase(Locale.US);
    }

    public static int notifIdForTag(String tag) {
        String safe = (tag != null && !tag.trim().isEmpty()) ? tag.trim() : "masti_default";
        int id = safe.hashCode() & 0x7fffffff;
        return id == 0 ? 1001 : id;
    }

    public static boolean areNotificationsAllowed(Context ctx) {
        if (ctx == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                    return false;
                }
            }
            return NotificationManagerCompat.from(ctx).areNotificationsEnabled();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void ensureChannel(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return;
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Messages & Activity",
                NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Messages, likes, comments, follows, milestones and MastiBase alerts");
            channel.enableVibration(true);
            channel.setShowBadge(true);
            nm.createNotificationChannel(channel);
        } catch (Exception ignored) {}
    }

    public static void syncAccount(Context ctx, String accountJson, String baseUrl) {
        if (ctx == null) return;
        try {
            SharedPreferences p = prefs(ctx);
            String cleanBase = (baseUrl != null && baseUrl.trim().startsWith("http"))
                ? baseUrl.trim().replaceAll("/+$", "")
                : DEFAULT_BASE_URL;
            if (accountJson == null || accountJson.trim().isEmpty()) {
                clearAccount(ctx);
                return;
            }
            JSONObject obj = new JSONObject(accountJson);
            String uid = normalizeUid(obj.optString("uid", ""));
            if (uid.isEmpty()) {
                uid = normalizeUid(obj.optString("mastiBaseUserId", obj.optString("email", "")));
            }
            if (uid.isEmpty()) {
                clearAccount(ctx);
                return;
            }
            String prevUid = normalizeUid(p.getString(KEY_ACTIVE_UID, ""));
            long now = System.currentTimeMillis();
            SharedPreferences.Editor ed = p.edit()
                .putString(KEY_BASE_URL, cleanBase)
                .putString(KEY_ACTIVE_UID, uid)
                .putString(KEY_ACCOUNT_JSON, obj.toString());
            if (!uid.equals(prevUid) || p.getLong(KEY_SYNCED_AT_PREFIX + uid, 0L) <= 0L) {
                ed.putLong(KEY_SYNCED_AT_PREFIX + uid, now);
            }
            ed.apply();
            ensureBackgroundServiceRunning(ctx);
            scheduleBackgroundPolling(ctx);
        } catch (Exception ignored) {}
    }

    public static void clearAccount(Context ctx) {
        if (ctx == null) return;
        try {
            prefs(ctx).edit()
                .remove(KEY_ACTIVE_UID)
                .remove(KEY_ACCOUNT_JSON)
                .apply();
            stopBackgroundService(ctx);
            cancelBackgroundPolling(ctx);
        } catch (Exception ignored) {}
    }

    public static void ensureBackgroundServiceRunning(Context ctx) {
        if (ctx == null || !hasActiveAccount(ctx) || !areNotificationsAllowed(ctx)) return;
        try {
            Context app = ctx.getApplicationContext();
            Intent svc = new Intent(app, MastiNotifService.class);
            ContextCompat.startForegroundService(app, svc);
        } catch (Exception ignored) {}
    }

    public static void stopBackgroundService(Context ctx) {
        if (ctx == null) return;
        try {
            Context app = ctx.getApplicationContext();
            app.stopService(new Intent(app, MastiNotifService.class));
        } catch (Exception ignored) {}
    }

    public static void scheduleImmediatePoll(Context ctx, long delayMs) {
        if (ctx == null || !hasActiveAccount(ctx)) return;
        try {
            Context app = ctx.getApplicationContext();
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(app, MastiNotifReceiver.class);
            intent.setAction(ACTION_POLL_NOTIFS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(app, BG_IMMEDIATE_REQ_CODE, intent, flags);
            long triggerAt = SystemClock.elapsedRealtime() + Math.max(500L, delayMs);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            }
        } catch (Exception ignored) {}
    }

    public static boolean hasActiveAccount(Context ctx) {
        if (ctx == null) return false;
        SharedPreferences p = prefs(ctx);
        String uid = p.getString(KEY_ACTIVE_UID, "");
        String json = p.getString(KEY_ACCOUNT_JSON, "");
        return uid != null && !uid.trim().isEmpty() && json != null && !json.trim().isEmpty();
    }

    public static LinkedHashSet<String> getSeenKeys(Context ctx, String accountUid) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String uid = normalizeUid(accountUid);
        if (ctx == null || uid.isEmpty()) return out;
        try {
            String raw = prefs(ctx).getString(KEY_SEEN_PREFIX + uid, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String val = arr.optString(i, "").trim();
                if (!val.isEmpty()) out.add(val);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static boolean isSeen(Context ctx, String accountUid, String seenKey) {
        if (ctx == null || seenKey == null || seenKey.trim().isEmpty()) return false;
        String uid = normalizeUid(accountUid);
        if (uid.isEmpty()) uid = prefs(ctx).getString(KEY_ACTIVE_UID, "");
        if (uid == null || uid.isEmpty()) return false;
        synchronized (LOCK) {
            return getSeenKeys(ctx, uid).contains(seenKey.trim());
        }
    }

    public static void markSeen(Context ctx, String accountUid, String seenKey) {
        if (ctx == null || seenKey == null || seenKey.trim().isEmpty()) return;
        String uid = normalizeUid(accountUid);
        if (uid.isEmpty()) uid = prefs(ctx).getString(KEY_ACTIVE_UID, "");
        if (uid == null || uid.isEmpty()) return;
        String cleanKey = seenKey.trim();
        synchronized (LOCK) {
            try {
                LinkedHashSet<String> set = getSeenKeys(ctx, uid);
                if (set.contains(cleanKey)) return;
                set.add(cleanKey);
                List<String> list = new ArrayList<>(set);
                if (list.size() > MAX_SEEN_KEYS) {
                    list = list.subList(list.size() - MAX_SEEN_KEYS, list.size());
                }
                JSONArray arr = new JSONArray();
                for (String k : list) arr.put(k);
                prefs(ctx).edit().putString(KEY_SEEN_PREFIX + uid, arr.toString()).apply();
            } catch (Exception ignored) {}
        }
    }

    public static String getSeenKeysJson(Context ctx, String accountUid) {
        String uid = normalizeUid(accountUid);
        if (uid.isEmpty()) return "[]";
        synchronized (LOCK) {
            try {
                return prefs(ctx).getString(KEY_SEEN_PREFIX + uid, "[]");
            } catch (Exception ignored) {
                return "[]";
            }
        }
    }

    private static JSONObject loadCountsMap(Context ctx) {
        try {
            String raw = prefs(ctx).getString(KEY_COUNTS_BY_TAG, "{}");
            return new JSONObject(raw != null ? raw : "{}");
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private static void saveCountsMap(Context ctx, JSONObject map) {
        try {
            prefs(ctx).edit().putString(KEY_COUNTS_BY_TAG, map.toString()).apply();
        } catch (Exception ignored) {}
    }

    private static int sumCounts(JSONObject map) {
        int total = 0;
        try {
            Iterator<String> it = map.keys();
            while (it.hasNext()) {
                String k = it.next();
                total += Math.max(0, map.optInt(k, 0));
            }
        } catch (Exception ignored) {}
        return Math.min(99, total);
    }

    public static void handleDismiss(Context ctx, String tag, String accountUid, String seenKey) {
        if (ctx == null) return;
        try {
            if (seenKey != null && !seenKey.trim().isEmpty()) {
                markSeen(ctx, accountUid, seenKey);
            }
            if (tag != null && !tag.trim().isEmpty()) {
                int remaining;
                synchronized (LOCK) {
                    JSONObject map = loadCountsMap(ctx);
                    map.remove(tag.trim());
                    saveCountsMap(ctx, map);
                    remaining = sumCounts(map);
                }
                NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && remaining < 2) {
                    nm.cancel(SUMMARY_ID);
                }
            }
        } catch (Exception ignored) {}
    }

    public static void cancelNotification(Context ctx, String tag) {
        if (ctx == null || tag == null || tag.trim().isEmpty()) return;
        String cleanTag = tag.trim();
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(notifIdForTag(cleanTag));
            }
            int remaining;
            synchronized (LOCK) {
                JSONObject map = loadCountsMap(ctx);
                map.remove(cleanTag);
                saveCountsMap(ctx, map);
                remaining = sumCounts(map);
            }
            if (nm != null && remaining < 2) {
                nm.cancel(SUMMARY_ID);
            }
        } catch (Exception ignored) {}
    }

    public static void showNotificationSync(
        Context ctx,
        String title,
        String body,
        String imageUrl,
        String tag,
        String kind,
        String payloadJson,
        String accountUid,
        String seenKey
    ) {
        if (ctx == null || !areNotificationsAllowed(ctx)) return;
        ensureChannel(ctx);
        try {
            String effectiveUid = normalizeUid(accountUid);
            if (effectiveUid.isEmpty()) effectiveUid = prefs(ctx).getString(KEY_ACTIVE_UID, "");
            String cleanSeenKey = seenKey != null ? seenKey.trim() : "";
            NotificationManager nmCheck = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nmCheck == null) return;
            if (!cleanSeenKey.isEmpty() && !effectiveUid.isEmpty()) {
                synchronized (LOCK) {
                    if (isSeen(ctx, effectiveUid, cleanSeenKey)) {
                        return;
                    }
                    markSeen(ctx, effectiveUid, cleanSeenKey);
                }
            }

            String safeTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : "Masti Video";
            String safeBody = body != null ? body.trim() : "";
            String safeTag = (tag != null && !tag.trim().isEmpty()) ? tag.trim() : ("masti_" + System.currentTimeMillis());
            boolean isMessage = "message".equalsIgnoreCase(kind);
            boolean useCircularAvatar = isMessage || "social".equalsIgnoreCase(kind);

            Bitmap largeIcon = loadNotificationBitmap(imageUrl, useCircularAvatar);
            int notifId = notifIdForTag(safeTag);

            int totalBadgeCount;
            synchronized (LOCK) {
                JSONObject map = loadCountsMap(ctx);
                int prev = map.optInt(safeTag, 0);
                map.put(safeTag, Math.min(99, prev + 1));
                saveCountsMap(ctx, map);
                totalBadgeCount = Math.max(1, sumCounts(map));
            }
            long nowMs = System.currentTimeMillis();

            Intent tapIntent = new Intent(ctx, MainActivity.class);
            tapIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (payloadJson != null && !payloadJson.trim().isEmpty()) {
                tapIntent.putExtra(EXTRA_NOTIF_PAYLOAD, payloadJson);
            }
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                piFlags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent contentIntent = PendingIntent.getActivity(ctx, notifId, tapIntent, piFlags);

            Intent deleteIntent = new Intent(ctx, MastiNotifReceiver.class);
            deleteIntent.setAction(ACTION_DISMISS_NOTIF);
            deleteIntent.putExtra(EXTRA_NOTIF_TAG, safeTag);
            deleteIntent.putExtra(EXTRA_ACCOUNT_UID, effectiveUid);
            deleteIntent.putExtra(EXTRA_SEEN_KEY, cleanSeenKey);
            PendingIntent dismissPi = PendingIntent.getBroadcast(
                ctx,
                (notifId ^ 0x5A5A5A) & 0x7fffffff,
                deleteIntent,
                piFlags
            );

            NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(ctx.getApplicationInfo().icon)
                .setContentTitle(safeTitle)
                .setContentText(safeBody)
                .setAutoCancel(true)
                .setWhen(nowMs)
                .setShowWhen(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(false)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setNumber(totalBadgeCount)
                .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
                .setGroup(GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setCategory(isMessage ? NotificationCompat.CATEGORY_MESSAGE : NotificationCompat.CATEGORY_SOCIAL)
                .setContentIntent(contentIntent)
                .setDeleteIntent(dismissPi)
                .setColor(Color.parseColor("#A855F7"));

            if (safeBody.length() > 70) {
                builder.setStyle(new NotificationCompat.BigTextStyle().bigText(safeBody));
            }
            if (largeIcon != null) {
                builder.setLargeIcon(largeIcon);
            }

            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(notifId, builder.build());

                if (totalBadgeCount >= 2) {
                    NotificationCompat.Builder summaryBuilder = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                        .setSmallIcon(ctx.getApplicationInfo().icon)
                        .setContentTitle("Masti Video")
                        .setContentText(totalBadgeCount + " new notifications")
                        .setWhen(nowMs)
                        .setShowWhen(true)
                        .setNumber(totalBadgeCount)
                        .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
                        .setGroup(GROUP_KEY)
                        .setGroupSummary(true)
                        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                        .setOnlyAlertOnce(true)
                        .setAutoCancel(true)
                        .setContentIntent(contentIntent)
                        .setColor(Color.parseColor("#A855F7"));
                    nm.notify(SUMMARY_ID, summaryBuilder.build());
                }
            }
        } catch (Exception ignored) {}
    }

    public static void scheduleBackgroundPolling(Context ctx) {
        if (ctx == null || !hasActiveAccount(ctx)) return;
        Context app = ctx.getApplicationContext();

        // 1. Guaranteed periodic JobScheduler fallback (survives Doze & device reboot)
        try {
            JobScheduler js = (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                ComponentName svc = new ComponentName(app, MastiNotifJobService.class);
                JobInfo.Builder builder = new JobInfo.Builder(BG_JOB_ID, svc)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setPeriodic(15 * 60 * 1000L);
                js.schedule(builder.build());
            }
        } catch (Exception ignored) {}

        // 2. Fast inexact alarm wakeup (~60s) so messages & likes appear quickly when app is closed
        try {
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(app, MastiNotifReceiver.class);
            intent.setAction(ACTION_POLL_NOTIFS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(app, BG_ALARM_REQ_CODE, intent, flags);
            long triggerAt = SystemClock.elapsedRealtime() + BG_ALARM_INTERVAL_MS;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            }
        } catch (Exception ignored) {}
    }

    public static void cancelBackgroundPolling(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        try {
            JobScheduler js = (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(BG_JOB_ID);
        } catch (Exception ignored) {}
        try {
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                Intent intent = new Intent(app, MastiNotifReceiver.class);
                intent.setAction(ACTION_POLL_NOTIFS);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    flags |= PendingIntent.FLAG_IMMUTABLE;
                }
                PendingIntent pi = PendingIntent.getBroadcast(app, BG_ALARM_REQ_CODE, intent, flags);
                am.cancel(pi);
            }
        } catch (Exception ignored) {}
    }

    private static boolean isNetworkConnected(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network active = cm.getActiveNetwork();
                if (active == null) return false;
                NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
            return cm.getActiveNetworkInfo() != null && cm.getActiveNetworkInfo().isConnected();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String httpGetJson(String urlStr, String token, String apiKey, String userId) {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json");
            if (token != null && !token.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token.trim());
            }
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                conn.setRequestProperty("x-api-key", apiKey.trim());
            }
            if (userId != null && !userId.trim().isEmpty()) {
                conn.setRequestProperty("x-user-id", userId.trim());
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return "";
            InputStream in = conn.getInputStream();
            reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
                if (sb.length() > 512_000) break;
            }
            return sb.toString();
        } catch (Exception ignored) {
            return "";
        } finally {
            try { if (reader != null) reader.close(); } catch (Exception ignored) {}
            try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static boolean isBadLabel(String val) {
        if (val == null) return true;
        String clean = val.trim().toLowerCase(Locale.US).replaceAll("^@+", "");
        return clean.isEmpty() || "user".equals(clean) || "masti user".equals(clean)
            || "unknown".equals(clean) || "anonymous".equals(clean) || "usr_anonymous".equals(clean);
    }

    private static String actionFallback(String type) {
        if ("like".equals(type)) return "liked your reel.";
        if ("comment".equals(type)) return "commented on your reel.";
        if ("reply".equals(type)) return "replied to your comment.";
        if ("mention".equals(type)) return "mentioned you in a reel.";
        if ("follow".equals(type)) return "started following you.";
        if ("share".equals(type)) return "shared your reel.";
        if ("remix".equals(type)) return "remixed your reel.";
        if ("save".equals(type) || "bookmark".equals(type)) return "saved your reel.";
        if ("verification".equals(type)) return "Your verification status was updated";
        if ("monetization".equals(type)) return "Your monetization status was updated";
        if ("payout".equals(type)) return "You have a payout update";
        if ("views_milestone".equals(type) || "likes_milestone".equals(type) || "milestone".equals(type)) {
            return "New achievement on your reel";
        }
        return "sent you a notification.";
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    private static JSONArray extractNotifArray(String rawJson) {
        if (rawJson == null || rawJson.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(rawJson);
            JSONArray a = root.optJSONArray("data");
            if (a != null) return a;
            a = root.optJSONArray("notifications");
            if (a != null) return a;
            JSONObject nested = root.optJSONObject("data");
            if (nested != null) {
                a = nested.optJSONArray("notifications");
                if (a != null) return a;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static JSONArray extractThreadArray(String rawJson) {
        if (rawJson == null || rawJson.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(rawJson);
            JSONArray a = root.optJSONArray("threads");
            if (a != null) return a;
            a = root.optJSONArray("data");
            if (a != null) return a;
            a = root.optJSONArray("chatThreads");
            if (a != null) return a;
        } catch (Exception ignored) {}
        return null;
    }

    private static long parseTimestampMs(String raw) {
        if (raw == null || raw.trim().isEmpty()) return 0L;
        String s = raw.trim();
        try {
            if (s.matches("^\\d{10,13}$")) {
                long v = Long.parseLong(s);
                return s.length() <= 10 ? v * 1000L : v;
            }
        } catch (Exception ignored) {}
        String[] patterns = new String[] {
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss"
        };
        for (String pat : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(pat, Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(s);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {}
        }
        return 0L;
    }

    private static List<String> distinctNonEmpty(String... candidates) {
        List<String> out = new ArrayList<>();
        Set<String> seenLower = new HashSet<>();
        for (String c : candidates) {
            if (c == null) continue;
            String trimmed = c.trim();
            if (trimmed.isEmpty()) continue;
            String lower = trimmed.toLowerCase(Locale.US);
            if (seenLower.add(lower)) {
                out.add(trimmed);
            }
        }
        return out;
    }

    public static void pollNow(Context ctx) {
        if (ctx == null || !hasActiveAccount(ctx)) return;
        if (!areNotificationsAllowed(ctx)) return;
        if (!isNetworkConnected(ctx)) return;

        SharedPreferences p = prefs(ctx);
        String baseUrl = p.getString(KEY_BASE_URL, DEFAULT_BASE_URL);
        if (baseUrl == null || baseUrl.trim().isEmpty()) baseUrl = DEFAULT_BASE_URL;
        String uid = p.getString(KEY_ACTIVE_UID, "");
        String accountJson = p.getString(KEY_ACCOUNT_JSON, "");
        if (uid == null || uid.trim().isEmpty() || accountJson == null || accountJson.trim().isEmpty()) return;

        try {
            JSONObject acc = new JSONObject(accountJson);
            String token = acc.optString("token", "");
            String apiKey = acc.optString("apiKey", "");
            String mbUserId = acc.optString("mastiBaseUserId", "");
            String email = acc.optString("email", "");
            String handle = acc.optString("userId", "").replaceAll("^@+", "");

            Set<String> myAliases = new HashSet<>();
            if (!uid.isEmpty()) myAliases.add(normalizeUid(uid));
            if (!mbUserId.isEmpty()) myAliases.add(normalizeUid(mbUserId));
            if (!email.isEmpty()) myAliases.add(normalizeUid(email));
            if (!handle.isEmpty()) myAliases.add(normalizeUid(handle));
            JSONArray arrAliases = acc.optJSONArray("aliases");
            if (arrAliases != null) {
                for (int i = 0; i < arrAliases.length(); i++) {
                    String al = normalizeUid(arrAliases.optString(i, ""));
                    if (!al.isEmpty()) myAliases.add(al);
                }
            }

            List<String> notifLookupIds = distinctNonEmpty(mbUserId, email, handle, uid);
            List<String> threadLookupIds = distinctNonEmpty(email, mbUserId, handle, uid);
            if (notifLookupIds.isEmpty()) return;

            boolean seeded = p.getBoolean(KEY_SEEDED_PREFIX + uid, false);
            long syncedAtMs = p.getLong(KEY_SYNCED_AT_PREFIX + uid, 0L);
            long now = System.currentTimeMillis();

            List<JSONObject> mergedNotifObjs = new ArrayList<>();
            Set<String> dedupeNotifIds = new HashSet<>();
            boolean anyNotifFetchOk = false;
            int notifLimit = Math.min(2, notifLookupIds.size());
            for (int q = 0; q < notifLimit; q++) {
                String qId = notifLookupIds.get(q);
                String encodedNotifId = URLEncoder.encode(qId, "UTF-8");
                String notifRaw = httpGetJson(
                    baseUrl + "/api/v1/social/notifications/" + encodedNotifId + "?_t=" + now,
                    token, apiKey, qId
                );
                JSONArray arr = extractNotifArray(notifRaw);
                if (arr != null) {
                    anyNotifFetchOk = true;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        String nid = firstNonEmpty(item.optString("notificationId", ""), item.optString("id", ""), item.optString("_id", "")).replaceFirst("^fs_", "");
                        if (nid.isEmpty() || dedupeNotifIds.add(nid)) {
                            mergedNotifObjs.add(item);
                        }
                    }
                }
            }

            List<JSONObject> mergedThreadObjs = new ArrayList<>();
            Set<String> dedupeThreadPeers = new HashSet<>();
            boolean anyThreadFetchOk = false;
            int threadLimit = Math.min(2, threadLookupIds.size());
            for (int q = 0; q < threadLimit; q++) {
                String qId = threadLookupIds.get(q);
                String encodedThreadId = URLEncoder.encode(qId, "UTF-8");
                String threadsRaw = httpGetJson(
                    baseUrl + "/api/v1/social/chat/threads/" + encodedThreadId + "?_t=" + now,
                    token, apiKey, qId
                );
                JSONArray arr = extractThreadArray(threadsRaw);
                if (arr != null) {
                    anyThreadFetchOk = true;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject t = arr.optJSONObject(i);
                        if (t == null) continue;
                        String pKey = normalizeUid(firstNonEmpty(t.optString("peerId", ""), t.optString("peerEmail", ""), t.optString("otherUserId", ""), t.optString("userId", "")));
                        if (pKey.isEmpty() || dedupeThreadPeers.add(pKey)) {
                            mergedThreadObjs.add(t);
                        }
                    }
                }
            }

            if (!seeded) {
                // Only silently mark historical items older than account sync; anything new after sync fires!
                long cutoffMs = syncedAtMs > 0L ? (syncedAtMs - 15_000L) : (now - 15_000L);
                for (JSONObject n : mergedNotifObjs) {
                    String id = firstNonEmpty(n.optString("notificationId", ""), n.optString("id", ""), n.optString("_id", "")).replaceFirst("^fs_", "");
                    if (id.isEmpty()) continue;
                    long createdMs = parseTimestampMs(n.optString("createdAt", ""));
                    if (createdMs == 0L || createdMs < cutoffMs) {
                        String rawType = n.optString("type", n.optString("notificationType", "")).trim().toLowerCase(Locale.US);
                        markSeen(ctx, uid, ("chat".equals(rawType) || "direct_chat_message".equals(rawType) ? "chatnotif::" : "mb::") + id);
                    }
                }
                for (JSONObject t : mergedThreadObjs) {
                    String peer = normalizeUid(firstNonEmpty(t.optString("peerId", ""), t.optString("peerEmail", ""), t.optString("peerUserId", "")));
                    String lastMsg = t.optString("lastMessage", t.optString("message", t.optString("text", ""))).trim();
                    String lastAt = t.optString("lastMessageAt", t.optString("updatedAt", t.optString("createdAt", ""))).trim();
                    long msgMs = parseTimestampMs(lastAt);
                    if (!peer.isEmpty() && (!lastMsg.isEmpty() || !lastAt.isEmpty()) && (msgMs == 0L || msgMs < cutoffMs)) {
                        markSeen(ctx, uid, "dm::" + peer + "::" + lastAt + "::" + lastMsg);
                    }
                }
                if (anyNotifFetchOk || anyThreadFetchOk) {
                    p.edit().putBoolean(KEY_SEEDED_PREFIX + uid, true).apply();
                }
            }

            // 1. Check unread/recent incoming direct message threads
            int pushedCount = 0;
            for (int i = 0; i < mergedThreadObjs.size() && pushedCount < 3; i++) {
                JSONObject t = mergedThreadObjs.get(i);
                boolean isMine = t.optBoolean("lastMessageIsMine", false) || t.optBoolean("lastSenderIsMine", false);
                if (isMine) continue;
                String lastMsg = t.optString("lastMessage", t.optString("message", t.optString("text", ""))).trim();
                String lastAt = t.optString("lastMessageAt", t.optString("updatedAt", t.optString("createdAt", ""))).trim();
                if (lastMsg.isEmpty() && lastAt.isEmpty()) continue;

                int unread = t.optInt("unreadCount", (t.optBoolean("isRead", true) && t.optBoolean("read", true)) ? 0 : 1);
                long msgMs = parseTimestampMs(lastAt);
                boolean isVeryRecent = msgMs > 0L && (now - msgMs) <= 5 * 60_000L;
                if (unread <= 0 && !isVeryRecent) continue;

                String peerRaw = firstNonEmpty(
                    t.optString("peerId", ""),
                    t.optString("peerEmail", ""),
                    t.optString("otherUserId", ""),
                    t.optString("userId", "")
                );
                String peerNorm = normalizeUid(peerRaw);
                if (peerNorm.isEmpty() || myAliases.contains(peerNorm)) continue;

                String seenKey = "dm::" + peerNorm + "::" + lastAt + "::" + lastMsg;
                if (isSeen(ctx, uid, seenKey)) continue;

                    String peerName = firstNonEmpty(t.optString("peerName", ""), t.optString("name", ""), t.optString("userName", ""));
                    String title = !isBadLabel(peerName) ? peerName : peerRaw.replaceAll("^@+", "");
                    String body = lastMsg.isEmpty()
                        ? "Sent you a message"
                        : (lastMsg.startsWith("[masti-photo](") ? "Sent a photo" : (lastMsg.contains("masti-video") ? "Sent a reel" : lastMsg));
                    String avatar = firstNonEmpty(t.optString("peerAvatar", ""), t.optString("avatarUrl", ""), t.optString("avatar", ""));

                    JSONObject payload = new JSONObject();
                    payload.put("kind", "message");
                    payload.put("peerId", peerRaw.replaceAll("^@+", ""));
                    payload.put("peerName", title);
                    payload.put("peerAvatar", avatar);
                    payload.put("peerEmail", t.optString("peerEmail", ""));
                    payload.put("peerUserId", t.optString("peerUserId", ""));

                showNotificationSync(ctx, title, body, avatar, "msg_" + peerNorm, "message", payload.toString(), uid, seenKey);
                pushedCount++;
            }

            // 2. Check unread MastiBase notifications (likes, comments, follows, shares, saves, milestones, chat)
            for (int i = 0; i < mergedNotifObjs.size() && pushedCount < 4; i++) {
                JSONObject n = mergedNotifObjs.get(i);
                if (n.optBoolean("read", false) || n.optBoolean("isRead", false)) continue;

                    String rawType = n.optString("type", n.optString("notificationType", "")).trim().toLowerCase(Locale.US);
                    if ("welcome".equals(rawType)) continue;
                    boolean isChatNotif = "chat".equals(rawType) || "direct_chat_message".equals(rawType);

                    String actorId = normalizeUid(firstNonEmpty(
                        n.optString("actorId", ""),
                        n.optString("senderId", ""),
                        n.optString("fromUserId", ""),
                        n.optString("senderEmail", "")
                    ));
                    if (!actorId.isEmpty() && myAliases.contains(actorId)) continue;

                    String id = firstNonEmpty(n.optString("notificationId", ""), n.optString("id", ""), n.optString("_id", "")).replaceFirst("^fs_", "");
                    if (id.isEmpty()) continue;

                    String seenKey = (isChatNotif ? "chatnotif::" : "mb::") + id;
                    if (isSeen(ctx, uid, seenKey)) continue;

                    String actorName = firstNonEmpty(
                        n.optString("senderName", ""),
                        n.optString("fromUserName", ""),
                        n.optString("actorName", ""),
                        n.optString("fromUserId", "")
                    ).replaceAll("^@+", "");
                    String rawMsg = firstNonEmpty(n.optString("message", ""), n.optString("body", ""), n.optString("text", ""));
                    String avatar = firstNonEmpty(
                        n.optString("senderAvatar", ""),
                        n.optString("fromProfilePic", ""),
                        n.optString("avatar", ""),
                        n.optString("profilePic", "")
                    );
                    String thumb = firstNonEmpty(
                        n.optString("mediaThumbnail", ""),
                        n.optString("videoThumbnail", ""),
                        n.optString("thumbnail", ""),
                        n.optString("coverUrl", "")
                    );
                    String videoId = firstNonEmpty(n.optString("mediaId", ""), n.optString("videoId", ""));

                    if (isChatNotif) {
                        String createdAt = n.optString("createdAt", "").trim();
                        String dmKey = "dm::" + actorId + "::" + createdAt + "::" + rawMsg;
                        if (!actorId.isEmpty() && isSeen(ctx, uid, dmKey)) {
                            markSeen(ctx, uid, seenKey);
                            continue;
                        }
                        if (!actorId.isEmpty()) markSeen(ctx, uid, dmKey);
                        String title = !isBadLabel(actorName) ? actorName : (!actorId.isEmpty() ? actorId : "New message");
                        String body = rawMsg.isEmpty()
                            ? "Sent you a message"
                            : (rawMsg.startsWith("[masti-photo](") ? "Sent a photo" : rawMsg);
                        JSONObject payload = new JSONObject();
                        payload.put("kind", "message");
                        payload.put("peerId", firstNonEmpty(n.optString("senderId", ""), n.optString("actorId", ""), actorName));
                        payload.put("peerName", title);
                        payload.put("peerAvatar", avatar);
                        showNotificationSync(ctx, title, body, avatar, "msg_" + (actorId.isEmpty() ? id : actorId), "message", payload.toString(), uid, seenKey);
                        pushedCount++;
                        continue;
                    }

                    boolean isMilestone = "views_milestone".equals(rawType) || "likes_milestone".equals(rawType)
                        || "milestone".equals(rawType) || "1k_views".equals(rawType);
                    String title = isMilestone
                        ? firstNonEmpty(n.optString("title", ""), "New milestone")
                        : "Masti Video";
                    String body;
                    if (isMilestone) {
                        body = "New achievement on your reel";
                    } else if (rawMsg.isEmpty()) {
                        body = !isBadLabel(actorName) ? (actorName + " " + actionFallback(rawType)) : actionFallback(rawType);
                    } else if (!isBadLabel(actorName) && !rawMsg.toLowerCase(Locale.US).startsWith(actorName.toLowerCase(Locale.US))) {
                        body = actorName + " " + rawMsg;
                    } else {
                        body = rawMsg;
                    }

                    String kind = isMilestone ? "views_milestone" : "social";
                    String tag = isMilestone && !videoId.isEmpty() ? ("milestone_1k_" + videoId) : ("mb_notif_" + id);
                    JSONObject payload = new JSONObject();
                    payload.put("kind", kind);
                    payload.put("notificationId", id);
                    payload.put("notificationType", rawType);
                    if (!videoId.isEmpty()) payload.put("videoId", videoId);
                    if (!actorName.isEmpty()) payload.put("peerName", actorName);
                    if (!avatar.isEmpty()) payload.put("peerAvatar", avatar);

                showNotificationSync(
                    ctx,
                    title,
                    body,
                    isMilestone ? firstNonEmpty(thumb, avatar) : firstNonEmpty(avatar, thumb),
                    tag,
                    kind,
                    payload.toString(),
                    uid,
                    seenKey
                );
                pushedCount++;
            }
        } catch (Exception ignored) {}
    }

    public static Bitmap loadNotificationBitmap(String imageUrl, boolean circular) {
        if (imageUrl == null || imageUrl.trim().isEmpty()) return null;
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            Bitmap raw = null;
            if (imageUrl.startsWith("data:image/")) {
                int commaIdx = imageUrl.indexOf(',');
                if (commaIdx > 0) {
                    byte[] decoded = Base64.decode(imageUrl.substring(commaIdx + 1), Base64.DEFAULT);
                    raw = BitmapFactory.decodeByteArray(decoded, 0, decoded.length);
                }
            } else if (imageUrl.startsWith("http://") || imageUrl.startsWith("https://")) {
                URL url = new URL(imageUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.connect();
                in = conn.getInputStream();
                raw = BitmapFactory.decodeStream(in);
            }
            if (raw == null) return null;
            int size = 192;
            int minSide = Math.min(raw.getWidth(), raw.getHeight());
            int x = (raw.getWidth() - minSide) / 2;
            int y = (raw.getHeight() - minSide) / 2;
            Bitmap square = Bitmap.createBitmap(raw, x, y, minSide, minSide);
            Bitmap scaled = Bitmap.createScaledBitmap(square, size, size, true);
            Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(output);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            Rect rect = new Rect(0, 0, size, size);
            if (circular) {
                canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
            } else {
                canvas.drawRoundRect(new RectF(rect), 28f, 28f, paint);
            }
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
            canvas.drawBitmap(scaled, rect, rect, paint);
            return output;
        } catch (Exception ignored) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
        }
    }
}
