package com.mastivideo.app;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.MediaScannerConnection;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyDisplayInfo;
import android.telephony.TelephonyManager;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;
import com.getcapacitor.WebViewListener;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.CommonStatusCodes;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;

public class MainActivity extends BridgeActivity {
    private static final int PERMISSION_REQUEST_CODE = 123;
    private static final int REQ_PERM_MEDIA = 1001;
    private static final int REQ_PERM_CAMERA = 1002;
    private static final int REQ_PERM_MIC = 1003;
    private static final int REQ_PERM_NOTIF = 1004;
    private static final String DEFAULT_WEB_CLIENT_ID = "752630587269-ngjvrtso3v36ginm9jgoel9j0m67obnq.apps.googleusercontent.com";
    private static final String AUTH_PREFS_NAME = "masti_auth_prefs";
    private static final String AUTH_SESSION_KEY = "persisted_auth_user";
    private static final String AUTH_EXPLICIT_LOGOUT_KEY = "explicit_logout";
    private static final String OTA_PREFS_NAME = "masti_ota_prefs";
    private static final String OTA_ACTIVE_PATH_KEY = "active_ota_path";
    private static final String OTA_ACTIVE_VERSION_KEY = "active_ota_version";
    private static final String OTA_ACTIVE_VERSION_CODE_KEY = "active_ota_version_code";
    private static final String OTA_ACTIVE_HASH_KEY = "active_ota_hash";
    private static final String OTA_ACTIVE_BASE_APK_CODE_KEY = "active_ota_base_apk_code";
    private static final String OTA_PENDING_PATH_KEY = "pending_ota_path";
    private static final String OTA_PENDING_VERSION_KEY = "pending_ota_version";
    private static final String OTA_PENDING_VERSION_CODE_KEY = "pending_ota_version_code";
    private static final String OTA_PENDING_HASH_KEY = "pending_ota_hash";
    private static final String OTA_PENDING_BASE_APK_CODE_KEY = "pending_ota_base_apk_code";
    private final ConcurrentHashMap<String, File> pendingVideoSaves = new ConcurrentHashMap<>();
    private static final String EXTRA_NOTIF_PAYLOAD = MastiNotifHelper.EXTRA_NOTIF_PAYLOAD;
    private volatile String pendingNotifClickPayload = null;
    private int lastTopInsetDp = 0;
    private ValueCallback<Uri[]> pendingFilePathCallback = null;
    private ActivityResultLauncher<Intent> fileChooserLauncher = null;
    private ActivityResultLauncher<PickVisualMediaRequest> pickSingleMediaLauncher = null;
    private ActivityResultLauncher<PickVisualMediaRequest> pickMultipleMediaLauncher = null;
    private ActivityResultLauncher<Intent> googleSignInLauncher = null;
    private volatile boolean googleSignInInFlight = false;
    private volatile boolean otaDownloadInFlight = false;
    private volatile boolean apkDownloadInFlight = false;
    private volatile boolean apkDownloadCancelRequested = false;
    private volatile File pendingApkInstallFile = null;
    private volatile boolean waitingForInstallPermission = false;
    private volatile String lastCellularRadioGen = "";
    private volatile boolean lastCellularRadioExact = false;
    private volatile boolean forceNextDisplayInfoNotify = false;
    private volatile long lastDisplayInfoAt = 0L;
    private volatile String lastNotifiedNetworkKey = "";
    private volatile int registeredDataSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    private ConnectivityManager.NetworkCallback activeNetworkCallback = null;
    private Object telephonyCallbackObj = null;
    private final Handler networkWatchHandler = new Handler(Looper.getMainLooper());
    private final Runnable networkWatchRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            try {
                registerTelephonyDisplayCallbackIfNeeded();
                if (telephonyCallbackObj == null || lastDisplayInfoAt == 0L) {
                    String prev = lastCellularRadioGen;
                    String fresh = queryCurrentCellularRadioGen(true);
                    if (!fresh.isEmpty() && !fresh.equals(prev)) {
                        notifyWebViewNetworkChanged("cell:" + fresh, true);
                    }
                }
            } catch (Throwable ignored) {}
            networkWatchHandler.postDelayed(this, 1500L);
        }
    };

    private String mapTelephonyNetworkType(int networkType) {
        if (networkType == TelephonyManager.NETWORK_TYPE_NR) {
            return "5g";
        }
        switch (networkType) {
            case TelephonyManager.NETWORK_TYPE_LTE:
            case TelephonyManager.NETWORK_TYPE_IWLAN:
                return "4g";
            case TelephonyManager.NETWORK_TYPE_UMTS:
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_EVDO_B:
            case TelephonyManager.NETWORK_TYPE_EHRPD:
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_TD_SCDMA:
                return "3g";
            case TelephonyManager.NETWORK_TYPE_GPRS:
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_CDMA:
            case TelephonyManager.NETWORK_TYPE_1xRTT:
            case TelephonyManager.NETWORK_TYPE_IDEN:
            case TelephonyManager.NETWORK_TYPE_GSM:
                return "2g";
            default:
                return "";
        }
    }

    private String mapDisplayInfoToNetworkGen(TelephonyDisplayInfo displayInfo) {
        if (displayInfo == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "";
        }
        int overrideType = displayInfo.getOverrideNetworkType();
        if (
            overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
            overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED
        ) {
            return "5g";
        }
        if (
            overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA ||
            overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO
        ) {
            return "4g";
        }
        return mapTelephonyNetworkType(displayInfo.getNetworkType());
    }

    private TelephonyManager getActiveDataTelephonyManager() {
        try {
            TelephonyManager base = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (base == null) return null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                int subId = SubscriptionManager.getDefaultDataSubscriptionId();
                if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    return base.createForSubscriptionId(subId);
                }
            }
            return base;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String queryCurrentCellularRadioGen() {
        return queryCurrentCellularRadioGen(false);
    }

    private String queryCurrentCellularRadioGen(boolean forceFresh) {
        if (!forceFresh && !lastCellularRadioGen.isEmpty()) {
            return lastCellularRadioGen;
        }
        // Keep a very recent active DisplayInfoListener reading (e.g. NR_NSA "5g" where
        // getDataNetworkType() only reports LTE). Once stale or unregistered, re-query directly.
        long ageMs = lastDisplayInfoAt > 0L ? (System.currentTimeMillis() - lastDisplayInfoAt) : Long.MAX_VALUE;
        if (forceFresh && telephonyCallbackObj != null && ageMs < 5000L && !lastCellularRadioGen.isEmpty()) {
            return lastCellularRadioGen;
        }
        try {
            TelephonyManager tm = getActiveDataTelephonyManager();
            if (tm == null) return "";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                int dataType = tm.getDataNetworkType();
                String mapped = mapTelephonyNetworkType(dataType);
                if (!mapped.isEmpty()) {
                    lastCellularRadioGen = mapped;
                    lastCellularRadioExact = true;
                    return mapped;
                }
            }
        } catch (SecurityException ignored) {
        } catch (Throwable ignored) {}
        return lastCellularRadioGen;
    }

    private void notifyWebViewNetworkChanged(String networkKey) {
        notifyWebViewNetworkChanged(networkKey, false);
    }

    private void notifyWebViewNetworkChanged(String networkKey, boolean force) {
        if (!force && networkKey != null && !networkKey.isEmpty() && networkKey.equals(lastNotifiedNetworkKey)) {
            return;
        }
        lastNotifiedNetworkKey = networkKey != null ? networkKey : "";
        if (bridge == null || bridge.getWebView() == null) return;
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed() && bridge != null && bridge.getWebView() != null) {
                try {
                    bridge.getWebView().evaluateJavascript(
                        "try{window.__onNativeNetworkChanged&&window.__onNativeNetworkChanged();}catch(e){}",
                        null
                    );
                } catch (Throwable ignored) {}
            }
        });
    }

    private void unregisterTelephonyDisplayCallback() {
        if (telephonyCallbackObj == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                TelephonyManager base = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
                if (base != null && registeredDataSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    base.createForSubscriptionId(registeredDataSubId).unregisterTelephonyCallback((TelephonyCallback) telephonyCallbackObj);
                } else if (base != null) {
                    base.unregisterTelephonyCallback((TelephonyCallback) telephonyCallbackObj);
                }
            }
        } catch (Throwable ignored) {}
        telephonyCallbackObj = null;
        registeredDataSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    }

    private void registerTelephonyDisplayCallbackIfNeeded() {
        registerTelephonyDisplayCallbackIfNeeded(false);
    }

    private void registerTelephonyDisplayCallbackIfNeeded(boolean forceReregister) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            int subId = SubscriptionManager.getDefaultDataSubscriptionId();
            if (!forceReregister && telephonyCallbackObj != null && registeredDataSubId == subId) {
                return;
            }
            boolean subChanged = registeredDataSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && registeredDataSubId != subId;
            unregisterTelephonyDisplayCallback();
            if (subChanged) {
                // Default data SIM switched (e.g. SIM2 5G -> SIM1 4G): drop stale cached radio immediately
                lastCellularRadioGen = "";
                lastCellularRadioExact = false;
                lastDisplayInfoAt = 0L;
                lastNotifiedNetworkKey = "";
            } else if (forceReregister) {
                // Returning from Phone Settings: keep last value momentarily to avoid flicker,
                // and force the fresh callback reading to notify WebView immediately.
                forceNextDisplayInfoNotify = true;
            }
            TelephonyManager tm = getActiveDataTelephonyManager();
            if (tm == null) return;
            final class MastiDisplayInfoCallback extends TelephonyCallback implements TelephonyCallback.DisplayInfoListener {
                @Override
                public void onDisplayInfoChanged(@NonNull TelephonyDisplayInfo displayInfo) {
                    String mapped = mapDisplayInfoToNetworkGen(displayInfo);
                    if (!mapped.isEmpty()) {
                        boolean changed = !mapped.equals(lastCellularRadioGen) || !lastCellularRadioExact;
                        boolean shouldForce = forceNextDisplayInfoNotify;
                        forceNextDisplayInfoNotify = false;
                        lastCellularRadioGen = mapped;
                        lastCellularRadioExact = true;
                        lastDisplayInfoAt = System.currentTimeMillis();
                        if (changed || shouldForce) {
                            notifyWebViewNetworkChanged("cell:" + mapped, shouldForce);
                        }
                    }
                }
            }
            MastiDisplayInfoCallback displayCb = new MastiDisplayInfoCallback();
            tm.registerTelephonyCallback(getMainExecutor(), displayCb);
            telephonyCallbackObj = displayCb;
            registeredDataSubId = subId;
            if (subChanged) {
                String fresh = queryCurrentCellularRadioGen(true);
                notifyWebViewNetworkChanged(fresh.isEmpty() ? ("sub:" + subId) : ("cell:" + fresh), true);
            }
        } catch (SecurityException ignored) {
        } catch (Throwable ignored) {}
    }

    private void registerNetworkMonitor() {
        registerTelephonyDisplayCallbackIfNeeded();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || activeNetworkCallback != null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            activeNetworkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    registerTelephonyDisplayCallbackIfNeeded();
                    if (lastDisplayInfoAt == 0L) {
                        queryCurrentCellularRadioGen(true);
                    }
                    notifyWebViewNetworkChanged("avail:" + network.toString());
                }

                @Override
                public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities caps) {
                    registerTelephonyDisplayCallbackIfNeeded();
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && lastDisplayInfoAt == 0L) {
                        queryCurrentCellularRadioGen(true);
                    }
                    String transportKey = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        ? "wifi"
                        : caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                            ? ("cell:" + (!lastCellularRadioGen.isEmpty() ? lastCellularRadioGen : String.valueOf(caps.getLinkDownstreamBandwidthKbps() >= 50000)))
                            : "other";
                    notifyWebViewNetworkChanged(transportKey);
                }

                @Override
                public void onLost(@NonNull Network network) {
                    lastCellularRadioGen = "";
                    lastCellularRadioExact = false;
                    lastDisplayInfoAt = 0L;
                    notifyWebViewNetworkChanged("lost");
                }
            };
            cm.registerDefaultNetworkCallback(activeNetworkCallback);
        } catch (Throwable ignored) {}
    }

    private void unregisterNetworkMonitor() {
        networkWatchHandler.removeCallbacks(networkWatchRunnable);
        unregisterTelephonyDisplayCallback();
        if (activeNetworkCallback == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                cm.unregisterNetworkCallback(activeNetworkCallback);
            }
        } catch (Throwable ignored) {}
        activeNetworkCallback = null;
    }

    public class WebAppInterface {
        @JavascriptInterface
        public String getNetworkInfoJson() {
            try {
                JSONObject obj = new JSONObject();
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm == null) {
                    obj.put("transport", "unknown");
                    obj.put("networkGen", "4g");
                    obj.put("radioGenExact", false);
                    obj.put("isValidated", true);
                    obj.put("systemDataSaver", false);
                    return obj.toString();
                }
                boolean systemDataSaver = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    systemDataSaver = cm.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Network active = cm.getActiveNetwork();
                    if (active == null) {
                        obj.put("transport", "none");
                        obj.put("networkGen", "offline");
                        obj.put("radioGenExact", true);
                        obj.put("isValidated", false);
                        obj.put("isMetered", cm.isActiveNetworkMetered());
                        obj.put("systemDataSaver", systemDataSaver);
                        return obj.toString();
                    }
                    NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                    if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        obj.put("transport", "none");
                        obj.put("networkGen", "offline");
                        obj.put("radioGenExact", true);
                        obj.put("isValidated", false);
                        obj.put("isMetered", cm.isActiveNetworkMetered());
                        obj.put("systemDataSaver", systemDataSaver);
                        return obj.toString();
                    }
                    boolean isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                    int downstreamKbps = caps.getLinkDownstreamBandwidthKbps();
                    int upstreamKbps = caps.getLinkUpstreamBandwidthKbps();
                    boolean isMetered = cm.isActiveNetworkMetered()
                            || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
                    boolean tempNotMetered = false;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        tempNotMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED);
                    }
                    String transport = "unknown";
                    String networkGen = "4g";
                    boolean radioGenExact = false;
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        transport = "wifi";
                        networkGen = "wifi";
                        radioGenExact = true;
                    } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                        transport = "ethernet";
                        networkGen = "wifi";
                        radioGenExact = true;
                    } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        transport = "cellular";
                        String radioGen = queryCurrentCellularRadioGen();
                        if (!radioGen.isEmpty()) {
                            networkGen = radioGen;
                            radioGenExact = true;
                        } else {
                            networkGen = (downstreamKbps >= 50000) ? "5g" : "4g";
                            radioGenExact = false;
                        }
                    }
                    obj.put("transport", transport);
                    obj.put("networkGen", networkGen);
                    obj.put("radioGenExact", radioGenExact);
                    obj.put("downstreamKbps", downstreamKbps);
                    obj.put("upstreamKbps", upstreamKbps);
                    obj.put("isMetered", isMetered);
                    obj.put("tempNotMetered", tempNotMetered);
                    obj.put("isValidated", isValidated);
                    obj.put("systemDataSaver", systemDataSaver);
                    return obj.toString();
                }
                obj.put("transport", "unknown");
                obj.put("networkGen", "4g");
                obj.put("radioGenExact", false);
                obj.put("isValidated", true);
                obj.put("isMetered", cm.isActiveNetworkMetered());
                obj.put("systemDataSaver", systemDataSaver);
                return obj.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public String getDevicePerformanceInfoJson() {
            try {
                JSONObject obj = new JSONObject();
                ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                long totalRamMb = 0;
                long availRamMb = 0;
                boolean lowRamDevice = false;
                if (am != null) {
                    ActivityManager.MemoryInfo memInfo = new ActivityManager.MemoryInfo();
                    am.getMemoryInfo(memInfo);
                    totalRamMb = memInfo.totalMem / (1024L * 1024L);
                    availRamMb = memInfo.availMem / (1024L * 1024L);
                    lowRamDevice = am.isLowRamDevice();
                }
                int cpuCores = Math.max(1, Runtime.getRuntime().availableProcessors());
                obj.put("totalRamMb", totalRamMb);
                obj.put("availRamMb", availRamMb);
                obj.put("lowRamDevice", lowRamDevice);
                obj.put("cpuCores", cpuCores);
                obj.put("sdkInt", Build.VERSION.SDK_INT);
                return obj.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    finishAffinity();
                }
            });
        }

        @JavascriptInterface
        public void showToast(final String message) {
            if (message == null) return;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT).show();
                        }
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public boolean copyText(final String text) {
            try {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    ClipData clip = ClipData.newPlainText("Masti Video", text != null ? text : "");
                    clipboard.setPrimaryClip(clip);
                    return true;
                }
            } catch (Exception ignored) {}
            return false;
        }

        @JavascriptInterface
        public boolean openExternalUrl(final String rawUrl) {
            try {
                if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
                final Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl.trim()));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public void downloadVideo(final String videoUrl, final String fileName, final String requestId) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    boolean success = false;
                    String resultMessage = "Download failed";
                    HttpURLConnection conn = null;
                    InputStream input = null;
                    OutputStream output = null;
                    Uri insertedUri = null;
                    try {
                        if (videoUrl == null || (!videoUrl.startsWith("http://") && !videoUrl.startsWith("https://"))) {
                            throw new IllegalArgumentException("Invalid video URL");
                        }
                        String safeName = (fileName != null && !fileName.trim().isEmpty())
                            ? fileName.trim().replaceAll("[^a-zA-Z0-9._-]", "_")
                            : ("masti_" + System.currentTimeMillis() + ".mp4");
                        if (!safeName.toLowerCase(Locale.US).endsWith(".mp4")) {
                            safeName = safeName + ".mp4";
                        }

                        URL url = new URL(videoUrl);
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setInstanceFollowRedirects(true);
                        conn.setConnectTimeout(20000);
                        conn.setReadTimeout(60000);
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                        conn.connect();

                        int code = conn.getResponseCode();
                        if (code < 200 || code >= 300) {
                            throw new IllegalStateException("HTTP " + code);
                        }

                        input = conn.getInputStream();

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ContentResolver resolver = getContentResolver();
                            ContentValues values = new ContentValues();
                            values.put(MediaStore.Video.Media.DISPLAY_NAME, safeName);
                            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                            values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MastiVideo");
                            values.put(MediaStore.Video.Media.IS_PENDING, 1);

                            insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                            if (insertedUri == null) {
                                throw new IllegalStateException("Could not create MediaStore entry");
                            }
                            output = resolver.openOutputStream(insertedUri);
                            if (output == null) {
                                throw new IllegalStateException("Could not open MediaStore stream");
                            }

                            byte[] buffer = new byte[16384];
                            int bytesRead;
                            while ((bytesRead = input.read(buffer)) != -1) {
                                output.write(buffer, 0, bytesRead);
                            }
                            output.flush();
                            output.close();
                            output = null;

                            ContentValues doneValues = new ContentValues();
                            doneValues.put(MediaStore.Video.Media.IS_PENDING, 0);
                            resolver.update(insertedUri, doneValues, null, null);
                            success = true;
                            resultMessage = "Video gallery mein save ho gayi!";
                        } else {
                            File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                            if (downloadsDir != null && !downloadsDir.exists()) {
                                downloadsDir.mkdirs();
                            }
                            File outFile = new File(downloadsDir, safeName);
                            output = new FileOutputStream(outFile);
                            byte[] buffer = new byte[16384];
                            int bytesRead;
                            while ((bytesRead = input.read(buffer)) != -1) {
                                output.write(buffer, 0, bytesRead);
                            }
                            output.flush();
                            output.close();
                            output = null;

                            MediaScannerConnection.scanFile(
                                MainActivity.this,
                                new String[]{outFile.getAbsolutePath()},
                                new String[]{"video/mp4"},
                                null
                            );
                            success = true;
                            resultMessage = "Video Downloads mein save ho gayi!";
                        }
                    } catch (Exception e) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && insertedUri != null) {
                            try {
                                getContentResolver().delete(insertedUri, null, null);
                            } catch (Exception ignored) {}
                        }
                        resultMessage = e.getMessage() != null ? e.getMessage() : "Video download failed";
                    } finally {
                        try { if (input != null) input.close(); } catch (Exception ignored) {}
                        try { if (output != null) output.close(); } catch (Exception ignored) {}
                        try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
                    }

                    final boolean finalSuccess = success;
                    final String finalMsg = resultMessage;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing() && !isDestroyed() && bridge != null && bridge.getWebView() != null) {
                                try {
                                    String js = "try{window.__onNativeVideoDownloadResult&&window.__onNativeVideoDownloadResult("
                                        + JSONObject.quote(requestId != null ? requestId : "") + ","
                                        + (finalSuccess ? "true" : "false") + ","
                                        + JSONObject.quote(finalMsg)
                                        + ");}catch(e){}";
                                    bridge.getWebView().evaluateJavascript(js, null);
                                } catch (Exception ignored) {}
                            }
                        }
                    });
                }
            }).start();
        }

        @JavascriptInterface
        public boolean beginVideoSave(final String sessionId, final String fileName) {
            if (sessionId == null || sessionId.trim().isEmpty()) return false;
            try {
                File old = pendingVideoSaves.remove(sessionId);
                if (old != null && old.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    old.delete();
                }
                String safeExt = (fileName != null && fileName.toLowerCase(Locale.US).endsWith(".webm")) ? ".webm" : ".mp4";
                File tempFile = new File(getCacheDir(), "masti_save_" + System.currentTimeMillis() + "_" + sessionId.replaceAll("[^a-zA-Z0-9_-]", "") + safeExt);
                if (tempFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                }
                if (!tempFile.createNewFile()) return false;
                pendingVideoSaves.put(sessionId, tempFile);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean appendVideoSaveChunk(final String sessionId, final String base64Chunk) {
            if (sessionId == null || base64Chunk == null) return false;
            File tempFile = pendingVideoSaves.get(sessionId);
            if (tempFile == null) return false;
            FileOutputStream fos = null;
            try {
                byte[] decoded = Base64.decode(base64Chunk, Base64.DEFAULT);
                fos = new FileOutputStream(tempFile, true);
                fos.write(decoded);
                fos.flush();
                return true;
            } catch (Exception e) {
                return false;
            } finally {
                try { if (fos != null) fos.close(); } catch (Exception ignored) {}
            }
        }

        @JavascriptInterface
        public void cancelVideoSave(final String sessionId) {
            if (sessionId == null) return;
            File tempFile = pendingVideoSaves.remove(sessionId);
            if (tempFile != null && tempFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
        }

        @JavascriptInterface
        public void finishVideoSave(final String sessionId, final String fileName, final String mimeType, final String requestId) {
            final File tempFile = sessionId != null ? pendingVideoSaves.remove(sessionId) : null;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    boolean success = false;
                    String resultMessage = "Video save nahi ho payi";
                    InputStream input = null;
                    OutputStream output = null;
                    Uri insertedUri = null;
                    try {
                        if (tempFile == null || !tempFile.exists() || tempFile.length() == 0) {
                            throw new IllegalStateException("Empty recorded video");
                        }
                        String safeMime = (mimeType != null && mimeType.toLowerCase(Locale.US).startsWith("video/"))
                            ? mimeType.split(";")[0].trim()
                            : "video/mp4";
                        String ext = "video/webm".equalsIgnoreCase(safeMime) ? ".webm" : ".mp4";
                        String safeName = (fileName != null && !fileName.trim().isEmpty())
                            ? fileName.trim().replaceAll("[^a-zA-Z0-9._-]", "_")
                            : ("masti_hd_" + System.currentTimeMillis() + ext);
                        if (!safeName.toLowerCase(Locale.US).endsWith(".mp4") && !safeName.toLowerCase(Locale.US).endsWith(".webm")) {
                            safeName = safeName + ext;
                        }

                        input = new BufferedInputStream(new FileInputStream(tempFile));

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ContentResolver resolver = getContentResolver();
                            ContentValues values = new ContentValues();
                            values.put(MediaStore.Video.Media.DISPLAY_NAME, safeName);
                            values.put(MediaStore.Video.Media.MIME_TYPE, safeMime);
                            values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MastiVideo");
                            values.put(MediaStore.Video.Media.IS_PENDING, 1);

                            insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                            if (insertedUri == null) {
                                throw new IllegalStateException("Could not create MediaStore entry");
                            }
                            output = resolver.openOutputStream(insertedUri);
                            if (output == null) {
                                throw new IllegalStateException("Could not open MediaStore stream");
                            }

                            byte[] buffer = new byte[16384];
                            int bytesRead;
                            while ((bytesRead = input.read(buffer)) != -1) {
                                output.write(buffer, 0, bytesRead);
                            }
                            output.flush();
                            output.close();
                            output = null;

                            ContentValues doneValues = new ContentValues();
                            doneValues.put(MediaStore.Video.Media.IS_PENDING, 0);
                            resolver.update(insertedUri, doneValues, null, null);
                            success = true;
                            resultMessage = "HD video gallery mein save ho gayi!";
                        } else {
                            File moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES);
                            File outDir = new File(moviesDir, "MastiVideo");
                            if (!outDir.exists()) {
                                //noinspection ResultOfMethodCallIgnored
                                outDir.mkdirs();
                            }
                            File outFile = new File(outDir, safeName);
                            output = new FileOutputStream(outFile);
                            byte[] buffer = new byte[16384];
                            int bytesRead;
                            while ((bytesRead = input.read(buffer)) != -1) {
                                output.write(buffer, 0, bytesRead);
                            }
                            output.flush();
                            output.close();
                            output = null;

                            MediaScannerConnection.scanFile(
                                MainActivity.this,
                                new String[]{outFile.getAbsolutePath()},
                                new String[]{safeMime},
                                null
                            );
                            success = true;
                            resultMessage = "HD video gallery mein save ho gayi!";
                        }
                    } catch (Exception e) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && insertedUri != null) {
                            try {
                                getContentResolver().delete(insertedUri, null, null);
                            } catch (Exception ignored) {}
                        }
                        resultMessage = e.getMessage() != null ? e.getMessage() : "Video save nahi ho payi";
                    } finally {
                        try { if (input != null) input.close(); } catch (Exception ignored) {}
                        try { if (output != null) output.close(); } catch (Exception ignored) {}
                        if (tempFile != null && tempFile.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            tempFile.delete();
                        }
                    }

                    final boolean finalSuccess = success;
                    final String finalMsg = resultMessage;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing() && !isDestroyed() && bridge != null && bridge.getWebView() != null) {
                                try {
                                    String js = "try{window.__onNativeVideoDownloadResult&&window.__onNativeVideoDownloadResult("
                                        + JSONObject.quote(requestId != null ? requestId : "") + ","
                                        + (finalSuccess ? "true" : "false") + ","
                                        + JSONObject.quote(finalMsg)
                                        + ");}catch(e){}";
                                    bridge.getWebView().evaluateJavascript(js, null);
                                } catch (Exception ignored) {}
                            }
                        }
                    });
                }
            }).start();
        }

        @JavascriptInterface
        public String consumePendingNotificationClick() {
            String val = pendingNotifClickPayload;
            pendingNotifClickPayload = null;
            return val != null ? val : "";
        }

        @JavascriptInterface
        public void showNotification(
            final String title,
            final String body,
            final String imageUrl,
            final String tag,
            final String kind,
            final String payloadJson
        ) {
            showNotificationWithKey(title, body, imageUrl, tag, kind, payloadJson, null, null);
        }

        @JavascriptInterface
        public void showNotificationWithKey(
            final String title,
            final String body,
            final String imageUrl,
            final String tag,
            final String kind,
            final String payloadJson,
            final String accountUid,
            final String seenKey
        ) {
            if (!isPermissionKeyGranted("notifications")) return;
            MastiNotifHelper.ensureChannel(MainActivity.this);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    MastiNotifHelper.showNotificationSync(
                        MainActivity.this,
                        title,
                        body,
                        imageUrl,
                        tag,
                        kind,
                        payloadJson,
                        accountUid,
                        seenKey
                    );
                }
            }).start();
        }

        @JavascriptInterface
        public void syncNotificationAccount(final String accountJson, final String baseUrl) {
            try {
                MastiNotifHelper.syncAccount(MainActivity.this, accountJson, baseUrl);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void clearNotificationAccount() {
            try {
                MastiNotifHelper.clearAccount(MainActivity.this);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void markNotifSeen(final String accountUid, final String seenKey) {
            try {
                MastiNotifHelper.markSeen(MainActivity.this, accountUid, seenKey);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public boolean isNotifSeen(final String accountUid, final String seenKey) {
            try {
                return MastiNotifHelper.isSeen(MainActivity.this, accountUid, seenKey);
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public String getSeenNotifKeysJson(final String accountUid) {
            try {
                return MastiNotifHelper.getSeenKeysJson(MainActivity.this, accountUid);
            } catch (Exception ignored) {
                return "[]";
            }
        }

        @JavascriptInterface
        public void cancelNotification(final String tag) {
            try {
                MastiNotifHelper.cancelNotification(MainActivity.this, tag);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String getPermissionStatesJson() {
            try {
                JSONObject obj = new JSONObject();
                obj.put("media", isPermissionKeyGranted("media"));
                obj.put("camera", isPermissionKeyGranted("camera"));
                obj.put("microphone", isPermissionKeyGranted("microphone"));
                obj.put("notifications", isPermissionKeyGranted("notifications"));
                return obj.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public void requestSinglePermission(final String permissionKey) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    requestSingleRuntimePermission(permissionKey);
                }
            });
        }

        @JavascriptInterface
        public boolean openAppPermissionSettings() {
            try {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                Uri uri = Uri.fromParts("package", getPackageName(), null);
                intent.setData(uri);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean hasNativeGoogleSignIn() {
            return true;
        }

        @JavascriptInterface
        public boolean startGoogleSignIn() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    launchNativeGoogleSignIn();
                }
            });
            return true;
        }

        @JavascriptInterface
        public void signOutGoogle() {
            try {
                GoogleSignInClient client = buildGoogleSignInClient();
                if (client != null) {
                    client.signOut();
                }
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public boolean silentGoogleSignIn() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        GoogleSignInClient client = buildGoogleSignInClient();
                        if (client == null) {
                            dispatchSilentGoogleResultToWeb(false, "", "", "", "");
                            return;
                        }
                        client.silentSignIn().addOnCompleteListener(MainActivity.this, new OnCompleteListener<GoogleSignInAccount>() {
                            @Override
                            public void onComplete(@NonNull Task<GoogleSignInAccount> task) {
                                try {
                                    GoogleSignInAccount account = task.getResult(ApiException.class);
                                    String idToken = account != null ? account.getIdToken() : null;
                                    if (account != null && idToken != null && !idToken.trim().isEmpty()) {
                                        dispatchSilentGoogleResultToWeb(
                                            true,
                                            idToken,
                                            account.getEmail() != null ? account.getEmail() : "",
                                            account.getDisplayName() != null ? account.getDisplayName() : "",
                                            account.getPhotoUrl() != null ? account.getPhotoUrl().toString() : ""
                                        );
                                        return;
                                    }
                                } catch (Exception ignored) {}
                                dispatchSilentGoogleResultToWeb(false, "", "", "", "");
                            }
                        });
                    } catch (Exception ignored) {
                        dispatchSilentGoogleResultToWeb(false, "", "", "", "");
                    }
                }
            });
            return true;
        }

        @JavascriptInterface
        public void saveAuthSession(final String userJson) {
            try {
                if (userJson == null || userJson.trim().isEmpty()) return;
                SharedPreferences prefs = getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE);
                prefs.edit()
                    .putString(AUTH_SESSION_KEY, userJson)
                    .putBoolean(AUTH_EXPLICIT_LOGOUT_KEY, false)
                    .commit();
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String getAuthSession() {
            return readStoredAuthSessionJson();
        }

        @JavascriptInterface
        public void clearAuthSession() {
            try {
                SharedPreferences prefs = getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE);
                prefs.edit()
                    .remove(AUTH_SESSION_KEY)
                    .putBoolean(AUTH_EXPLICIT_LOGOUT_KEY, true)
                    .commit();
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String getAppUpdateNativeInfoJson() {
            try {
                PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
                long apkVersionCode = PackageInfoCompat.getLongVersionCode(pInfo);
                String apkVersionName = pInfo.versionName != null ? pInfo.versionName : "";
                SharedPreferences prefs = getSharedPreferences(OTA_PREFS_NAME, Context.MODE_PRIVATE);
                String activePath = prefs.getString(OTA_ACTIVE_PATH_KEY, "");
                String pendingPath = prefs.getString(OTA_PENDING_PATH_KEY, "");
                boolean activeValid = activePath != null && !activePath.isEmpty() && new File(activePath, "index.html").isFile();
                boolean pendingValid = pendingPath != null && !pendingPath.isEmpty() && new File(pendingPath, "index.html").isFile();
                boolean canInstallApks = true;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    canInstallApks = getPackageManager().canRequestPackageInstalls();
                }

                JSONObject obj = new JSONObject();
                obj.put("apkVersionName", apkVersionName);
                obj.put("apkVersionCode", apkVersionCode);
                obj.put("activeOtaPath", activeValid ? activePath : "");
                obj.put("activeOtaVersion", activeValid ? prefs.getString(OTA_ACTIVE_VERSION_KEY, "") : "");
                obj.put("activeOtaVersionCode", activeValid ? prefs.getInt(OTA_ACTIVE_VERSION_CODE_KEY, 0) : 0);
                obj.put("activeOtaHash", activeValid ? prefs.getString(OTA_ACTIVE_HASH_KEY, "") : "");
                obj.put("hasPendingOta", pendingValid);
                obj.put("pendingOtaVersion", pendingValid ? prefs.getString(OTA_PENDING_VERSION_KEY, "") : "");
                obj.put("pendingOtaVersionCode", pendingValid ? prefs.getInt(OTA_PENDING_VERSION_CODE_KEY, 0) : 0);
                obj.put("pendingOtaHash", pendingValid ? prefs.getString(OTA_PENDING_HASH_KEY, "") : "");
                obj.put("canRequestPackageInstalls", canInstallApks);
                return obj.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public boolean installOtaBundleFromUrl(
            final String bundleUrl,
            final String version,
            final int versionCode,
            final String expectedHash,
            final boolean applyImmediately
        ) {
            if (bundleUrl == null || (!bundleUrl.startsWith("http://") && !bundleUrl.startsWith("https://"))) {
                return false;
            }
            if (otaDownloadInFlight) {
                return true;
            }
            otaDownloadInFlight = true;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    downloadAndStageOtaBundle(bundleUrl.trim(), version, versionCode, expectedHash, applyImmediately);
                }
            }).start();
            return true;
        }

        @JavascriptInterface
        public boolean applyPendingOtaUpdate() {
            return activatePendingOtaNow(true);
        }

        @JavascriptInterface
        public void clearOtaBundles() {
            try {
                SharedPreferences otaPrefs = getSharedPreferences(OTA_PREFS_NAME, Context.MODE_PRIVATE);
                otaPrefs.edit().clear().commit();
                SharedPreferences capPrefs = getSharedPreferences(com.getcapacitor.plugin.WebView.WEBVIEW_PREFS_NAME, Context.MODE_PRIVATE);
                capPrefs.edit().putString(com.getcapacitor.plugin.WebView.CAP_SERVER_PATH, "").commit();
                cleanupOldOtaDirs("");
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (!isFinishing() && !isDestroyed() && bridge != null) {
                                bridge.setServerAssetPath("public");
                            }
                        } catch (Exception ignored) {}
                    }
                });
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public boolean downloadAndInstallApk(final String apkUrl, final String versionName) {
            if (apkUrl == null || (!apkUrl.startsWith("http://") && !apkUrl.startsWith("https://"))) {
                return false;
            }
            if (apkDownloadInFlight) {
                return true;
            }
            apkDownloadCancelRequested = false;
            apkDownloadInFlight = true;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    performApkDownloadAndInstall(apkUrl.trim(), versionName);
                }
            }).start();
            return true;
        }

        @JavascriptInterface
        public void cancelApkDownload() {
            apkDownloadCancelRequested = true;
        }

        @JavascriptInterface
        public boolean installPendingDownloadedApk() {
            final File apkFile = pendingApkInstallFile;
            if (apkFile == null || !apkFile.exists() || apkFile.length() < 1024L) {
                return false;
            }
            launchApkPackageInstaller(apkFile);
            return true;
        }

        @JavascriptInterface
        public boolean openInstallPermissionSettings() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                return installPendingDownloadedApk();
            }
            try {
                waitingForInstallPermission = true;
                Intent intent = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())
                );
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return true;
            } catch (Exception e) {
                waitingForInstallPermission = false;
                return openAppPermissionSettings();
            }
        }
    }

    private long getCurrentApkVersionCode() {
        try {
            PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            return PackageInfoCompat.getLongVersionCode(pInfo);
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private void preparePendingOtaBeforeBridgeInit() {
        try {
            long currentApkCode = getCurrentApkVersionCode();
            SharedPreferences otaPrefs = getSharedPreferences(OTA_PREFS_NAME, Context.MODE_PRIVATE);
            SharedPreferences capPrefs = getSharedPreferences(com.getcapacitor.plugin.WebView.WEBVIEW_PREFS_NAME, Context.MODE_PRIVATE);

            String pendingPath = otaPrefs.getString(OTA_PENDING_PATH_KEY, "");
            long pendingBaseCode = otaPrefs.getLong(OTA_PENDING_BASE_APK_CODE_KEY, -1L);
            if (pendingPath != null && !pendingPath.isEmpty() && pendingBaseCode == currentApkCode && new File(pendingPath, "index.html").isFile()) {
                otaPrefs.edit()
                    .putString(OTA_ACTIVE_PATH_KEY, pendingPath)
                    .putString(OTA_ACTIVE_VERSION_KEY, otaPrefs.getString(OTA_PENDING_VERSION_KEY, ""))
                    .putInt(OTA_ACTIVE_VERSION_CODE_KEY, otaPrefs.getInt(OTA_PENDING_VERSION_CODE_KEY, 0))
                    .putString(OTA_ACTIVE_HASH_KEY, otaPrefs.getString(OTA_PENDING_HASH_KEY, ""))
                    .putLong(OTA_ACTIVE_BASE_APK_CODE_KEY, currentApkCode)
                    .remove(OTA_PENDING_PATH_KEY)
                    .remove(OTA_PENDING_VERSION_KEY)
                    .remove(OTA_PENDING_VERSION_CODE_KEY)
                    .remove(OTA_PENDING_HASH_KEY)
                    .remove(OTA_PENDING_BASE_APK_CODE_KEY)
                    .commit();
                capPrefs.edit()
                    .putString(com.getcapacitor.plugin.WebView.CAP_SERVER_PATH, pendingPath)
                    .commit();
                cleanupOldOtaDirs(pendingPath);
                return;
            }

            String activePath = otaPrefs.getString(OTA_ACTIVE_PATH_KEY, "");
            long activeBaseCode = otaPrefs.getLong(OTA_ACTIVE_BASE_APK_CODE_KEY, -1L);
            if (activePath != null && !activePath.isEmpty()) {
                if (activeBaseCode != currentApkCode || !new File(activePath, "index.html").isFile()) {
                    otaPrefs.edit().clear().commit();
                    capPrefs.edit().putString(com.getcapacitor.plugin.WebView.CAP_SERVER_PATH, "").commit();
                    cleanupOldOtaDirs("");
                } else {
                    capPrefs.edit().putString(com.getcapacitor.plugin.WebView.CAP_SERVER_PATH, activePath).commit();
                }
            }
        } catch (Exception ignored) {}
    }

    private void deleteDirectoryRecursive(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    deleteDirectoryRecursive(child);
                } else {
                    try { child.delete(); } catch (Exception ignored) {}
                }
            }
        }
        try { dir.delete(); } catch (Exception ignored) {}
    }

    private void cleanupOldOtaDirs(String keepPath) {
        try {
            File otaRoot = new File(getFilesDir(), "masti_ota");
            if (!otaRoot.exists() || !otaRoot.isDirectory()) return;
            File[] children = otaRoot.listFiles();
            if (children == null) return;
            String keepCanonical = (keepPath != null && !keepPath.isEmpty()) ? new File(keepPath).getCanonicalPath() : "";
            for (File child : children) {
                if (child.isDirectory()) {
                    String cPath = child.getCanonicalPath();
                    if (keepCanonical.isEmpty() || !cPath.equals(keepCanonical)) {
                        deleteDirectoryRecursive(child);
                    }
                } else if (child.getName().endsWith(".zip")) {
                    try { child.delete(); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
    }

    private void dispatchOtaStatusToWeb(final String status, final String version, final int versionCode, final String hash, final int progress, final String errorMessage) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (bridge != null && bridge.getWebView() != null) {
                        JSONObject payload = new JSONObject();
                        payload.put("status", status != null ? status : "");
                        payload.put("version", version != null ? version : "");
                        payload.put("versionCode", versionCode);
                        payload.put("bundleHash", hash != null ? hash : "");
                        payload.put("progress", progress);
                        payload.put("error", errorMessage != null ? errorMessage : "");
                        String js = "try{window.__onNativeOtaUpdateStatus&&window.__onNativeOtaUpdateStatus("
                            + payload.toString()
                            + ");}catch(e){}";
                        bridge.getWebView().evaluateJavascript(js, null);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void dispatchApkDownloadToWeb(final String status, final int progress, final String errorMessage) {
        dispatchApkDownloadToWeb(status, progress, errorMessage, 0L, 0L);
    }

    private void dispatchApkDownloadToWeb(
        final String status,
        final int progress,
        final String errorMessage,
        final long downloadedBytes,
        final long totalBytes
    ) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (bridge != null && bridge.getWebView() != null) {
                        JSONObject payload = new JSONObject();
                        payload.put("status", status != null ? status : "");
                        payload.put("progress", progress);
                        payload.put("error", errorMessage != null ? errorMessage : "");
                        payload.put("downloadedBytes", Math.max(0L, downloadedBytes));
                        payload.put("totalBytes", Math.max(0L, totalBytes));
                        String js = "try{window.__onNativeApkDownloadProgress&&window.__onNativeApkDownloadProgress("
                            + payload.toString()
                            + ");}catch(e){}";
                        bridge.getWebView().evaluateJavascript(js, null);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void downloadAndStageOtaBundle(String bundleUrl, String version, int versionCode, String expectedHash, boolean applyImmediately) {
        HttpURLConnection conn = null;
        InputStream input = null;
        FileOutputStream fos = null;
        File tempZip = null;
        File extractDir = null;
        try {
            long currentApkCode = getCurrentApkVersionCode();
            SharedPreferences otaPrefs = getSharedPreferences(OTA_PREFS_NAME, Context.MODE_PRIVATE);
            String cleanExpectedHash = expectedHash != null ? expectedHash.trim().toLowerCase(Locale.US) : "";

            String existingActiveHash = otaPrefs.getString(OTA_ACTIVE_HASH_KEY, "");
            String existingActivePath = otaPrefs.getString(OTA_ACTIVE_PATH_KEY, "");
            if (!cleanExpectedHash.isEmpty() && cleanExpectedHash.equalsIgnoreCase(existingActiveHash)
                && existingActivePath != null && new File(existingActivePath, "index.html").isFile()) {
                dispatchOtaStatusToWeb("applied", version, versionCode, cleanExpectedHash, 100, "");
                return;
            }

            String existingPendingHash = otaPrefs.getString(OTA_PENDING_HASH_KEY, "");
            String existingPendingPath = otaPrefs.getString(OTA_PENDING_PATH_KEY, "");
            if (!cleanExpectedHash.isEmpty() && cleanExpectedHash.equalsIgnoreCase(existingPendingHash)
                && existingPendingPath != null && new File(existingPendingPath, "index.html").isFile()) {
                if (applyImmediately) {
                    activatePendingOtaNow(true);
                } else {
                    dispatchOtaStatusToWeb("ready", version, versionCode, cleanExpectedHash, 100, "");
                }
                return;
            }

            dispatchOtaStatusToWeb("downloading", version, versionCode, cleanExpectedHash, 5, "");

            File otaRoot = new File(getFilesDir(), "masti_ota");
            if (!otaRoot.exists()) otaRoot.mkdirs();
            tempZip = new File(otaRoot, "tmp_" + System.currentTimeMillis() + ".zip");

            URL url = new URL(bundleUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(90000);
            conn.setRequestProperty("User-Agent", "MastiVideo-Updater/1.0");
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.connect();

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("HTTP " + code);
            }

            int contentLength = conn.getContentLength();
            input = new BufferedInputStream(conn.getInputStream());
            fos = new FileOutputStream(tempZip);
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");

            byte[] buffer = new byte[16384];
            long totalRead = 0;
            int lastReportedPct = 5;
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                fos.write(buffer, 0, bytesRead);
                sha256.update(buffer, 0, bytesRead);
                totalRead += bytesRead;
                if (contentLength > 0) {
                    int pct = Math.min(85, 5 + (int) ((totalRead * 80L) / contentLength));
                    if (pct >= lastReportedPct + 10) {
                        lastReportedPct = pct;
                        dispatchOtaStatusToWeb("downloading", version, versionCode, cleanExpectedHash, pct, "");
                    }
                }
            }
            fos.flush();
            fos.close();
            fos = null;

            byte[] digestBytes = sha256.digest();
            StringBuilder hexBuilder = new StringBuilder();
            for (byte b : digestBytes) {
                hexBuilder.append(String.format(Locale.US, "%02x", b));
            }
            String actualHash = hexBuilder.toString().toLowerCase(Locale.US);
            if (!cleanExpectedHash.isEmpty() && !cleanExpectedHash.equalsIgnoreCase(actualHash)) {
                throw new IllegalStateException("Update bundle checksum mismatch");
            }

            dispatchOtaStatusToWeb("downloading", version, versionCode, actualHash, 90, "");

            extractDir = new File(otaRoot, "bundle_" + System.currentTimeMillis());
            if (!extractDir.exists()) extractDir.mkdirs();
            String canonicalExtractPath = extractDir.getCanonicalPath();

            try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(tempZip)))) {
                ZipEntry entry;
                byte[] zbuf = new byte[16384];
                while ((entry = zis.getNextEntry()) != null) {
                    String entryName = entry.getName();
                    if (entryName == null || entryName.trim().isEmpty()) continue;
                    File destFile = new File(extractDir, entryName);
                    String canonicalDest = destFile.getCanonicalPath();
                    if (!canonicalDest.startsWith(canonicalExtractPath + File.separator)) {
                        throw new SecurityException("Invalid zip entry path: " + entryName);
                    }
                    if (entry.isDirectory()) {
                        if (!destFile.exists()) destFile.mkdirs();
                    } else {
                        File parent = destFile.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        try (FileOutputStream out = new FileOutputStream(destFile)) {
                            int len;
                            while ((len = zis.read(zbuf)) != -1) {
                                out.write(zbuf, 0, len);
                            }
                        }
                    }
                    zis.closeEntry();
                }
            }

            try { tempZip.delete(); } catch (Exception ignored) {}
            tempZip = null;

            File bundleRoot = extractDir;
            if (!new File(bundleRoot, "index.html").isFile()) {
                File[] topEntries = extractDir.listFiles();
                if (topEntries != null && topEntries.length == 1 && topEntries[0].isDirectory()
                    && new File(topEntries[0], "index.html").isFile()) {
                    bundleRoot = topEntries[0];
                }
            }

            File indexFile = new File(bundleRoot, "index.html");
            if (!indexFile.isFile() || indexFile.length() < 50) {
                throw new IllegalStateException("Invalid OTA bundle: index.html missing");
            }

            String finalBundlePath = bundleRoot.getCanonicalPath();
            String cleanVersion = (version != null && !version.trim().isEmpty()) ? version.trim() : "1.0.10";

            if (applyImmediately) {
                otaPrefs.edit()
                    .putString(OTA_ACTIVE_PATH_KEY, finalBundlePath)
                    .putString(OTA_ACTIVE_VERSION_KEY, cleanVersion)
                    .putInt(OTA_ACTIVE_VERSION_CODE_KEY, versionCode)
                    .putString(OTA_ACTIVE_HASH_KEY, actualHash)
                    .putLong(OTA_ACTIVE_BASE_APK_CODE_KEY, currentApkCode)
                    .remove(OTA_PENDING_PATH_KEY)
                    .remove(OTA_PENDING_VERSION_KEY)
                    .remove(OTA_PENDING_VERSION_CODE_KEY)
                    .remove(OTA_PENDING_HASH_KEY)
                    .remove(OTA_PENDING_BASE_APK_CODE_KEY)
                    .commit();
                SharedPreferences capPrefs = getSharedPreferences(com.getcapacitor.plugin.WebView.WEBVIEW_PREFS_NAME, Context.MODE_PRIVATE);
                capPrefs.edit().putString(com.getcapacitor.plugin.WebView.CAP_SERVER_PATH, finalBundlePath).commit();
                cleanupOldOtaDirs(extractDir.getCanonicalPath());

                final String pathToApply = finalBundlePath;
                dispatchOtaStatusToWeb("applied", cleanVersion, versionCode, actualHash, 100, "");
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (!isFinishing() && !isDestroyed() && bridge != null) {
                                bridge.setServerBasePath(pathToApply);
                            }
                        } catch (Exception ignored) {}
                    }
                });
            } else {
                otaPrefs.edit()
                    .putString(OTA_PENDING_PATH_KEY, finalBundlePath)
                    .putString(OTA_PENDING_VERSION_KEY, cleanVersion)
                    .putInt(OTA_PENDING_VERSION_CODE_KEY, versionCode)
                    .putString(OTA_PENDING_HASH_KEY, actualHash)
                    .putLong(OTA_PENDING_BASE_APK_CODE_KEY, currentApkCode)
                    .commit();
                dispatchOtaStatusToWeb("ready", cleanVersion, versionCode, actualHash, 100, "");
            }
        } catch (Exception e) {
            if (extractDir != null) {
                deleteDirectoryRecursive(extractDir);
            }
            dispatchOtaStatusToWeb("error", version, versionCode, expectedHash, 0, e.getMessage() != null ? e.getMessage() : "OTA update failed");
        } finally {
            if (tempZip != null && tempZip.exists()) {
                try { tempZip.delete(); } catch (Exception ignored) {}
            }
            try { if (input != null) input.close(); } catch (Exception ignored) {}
            try { if (fos != null) fos.close(); } catch (Exception ignored) {}
            try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
            otaDownloadInFlight = false;
        }
    }

    private boolean activatePendingOtaNow(boolean reloadBridge) {
        try {
            long currentApkCode = getCurrentApkVersionCode();
            SharedPreferences otaPrefs = getSharedPreferences(OTA_PREFS_NAME, Context.MODE_PRIVATE);
            String pendingPath = otaPrefs.getString(OTA_PENDING_PATH_KEY, "");
            long pendingBaseCode = otaPrefs.getLong(OTA_PENDING_BASE_APK_CODE_KEY, -1L);
            if (pendingPath == null || pendingPath.isEmpty() || pendingBaseCode != currentApkCode || !new File(pendingPath, "index.html").isFile()) {
                return false;
            }
            String pendingVersion = otaPrefs.getString(OTA_PENDING_VERSION_KEY, "");
            int pendingVersionCode = otaPrefs.getInt(OTA_PENDING_VERSION_CODE_KEY, 0);
            String pendingHash = otaPrefs.getString(OTA_PENDING_HASH_KEY, "");

            otaPrefs.edit()
                .putString(OTA_ACTIVE_PATH_KEY, pendingPath)
                .putString(OTA_ACTIVE_VERSION_KEY, pendingVersion)
                .putInt(OTA_ACTIVE_VERSION_CODE_KEY, pendingVersionCode)
                .putString(OTA_ACTIVE_HASH_KEY, pendingHash)
                .putLong(OTA_ACTIVE_BASE_APK_CODE_KEY, currentApkCode)
                .remove(OTA_PENDING_PATH_KEY)
                .remove(OTA_PENDING_VERSION_KEY)
                .remove(OTA_PENDING_VERSION_CODE_KEY)
                .remove(OTA_PENDING_HASH_KEY)
                .remove(OTA_PENDING_BASE_APK_CODE_KEY)
                .commit();

            SharedPreferences capPrefs = getSharedPreferences(com.getcapacitor.plugin.WebView.WEBVIEW_PREFS_NAME, Context.MODE_PRIVATE);
            capPrefs.edit().putString(com.getcapacitor.plugin.WebView.CAP_SERVER_PATH, pendingPath).commit();

            File rootKeep = new File(pendingPath);
            File otaRoot = new File(getFilesDir(), "masti_ota");
            String keepDirPath = rootKeep.getParentFile() != null && rootKeep.getParentFile().getParentFile() != null
                && rootKeep.getParentFile().getParentFile().getCanonicalPath().equals(otaRoot.getCanonicalPath())
                ? rootKeep.getParentFile().getCanonicalPath()
                : rootKeep.getCanonicalPath();
            cleanupOldOtaDirs(keepDirPath);

            if (reloadBridge) {
                final String finalPath = pendingPath;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (!isFinishing() && !isDestroyed() && bridge != null) {
                                bridge.setServerBasePath(finalPath);
                            }
                        } catch (Exception ignored) {}
                    }
                });
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private String normalizeGoogleDriveApkUrl(String rawUrl) {
        if (rawUrl == null) return "";
        String url = rawUrl.trim();
        try {
            if (!url.contains("drive.google.com") && !url.contains("drive.usercontent.google.com")) {
                return url;
            }
            Matcher fileMatcher = Pattern.compile("/file/d/([a-zA-Z0-9_-]{10,})").matcher(url);
            if (fileMatcher.find()) {
                return "https://drive.usercontent.google.com/download?id="
                    + URLEncoder.encode(fileMatcher.group(1), "UTF-8")
                    + "&export=download&confirm=t";
            }
            Matcher idMatcher = Pattern.compile("[?&]id=([a-zA-Z0-9_-]{10,})").matcher(url);
            if (idMatcher.find() && !url.contains("drive.usercontent.google.com")) {
                return "https://drive.usercontent.google.com/download?id="
                    + URLEncoder.encode(idMatcher.group(1), "UTF-8")
                    + "&export=download&confirm=t";
            }
        } catch (Exception ignored) {}
        return url;
    }

    private void openApkInExternalBrowser(final String targetUrl) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl));
                    browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(browserIntent);
                    dispatchApkDownloadToWeb("installing", 100, "");
                } catch (Exception err) {
                    dispatchApkDownloadToWeb("error", 0, "Download link open nahi ho paya.");
                }
            }
        });
    }

    private void cleanupOldApkUpdates(File updatesDir, String keepName) {
        try {
            if (updatesDir == null || !updatesDir.exists()) return;
            File[] files = updatesDir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (keepName != null && keepName.equals(f.getName())) continue;
                try {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private void launchApkPackageInstaller(final File apkFile) {
        if (apkFile == null || !apkFile.exists() || apkFile.length() < 1024L) {
            dispatchApkDownloadToWeb("error", 0, "Downloaded APK file missing hai. Dobara try karein.");
            return;
        }
        pendingApkInstallFile = apkFile;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            dispatchApkDownloadToWeb("needs_install_permission", 100, "", apkFile.length(), apkFile.length());
            return;
        }
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Uri apkUri = FileProvider.getUriForFile(
                        MainActivity.this,
                        getPackageName() + ".fileprovider",
                        apkFile
                    );
                    Intent installIntent = new Intent(Intent.ACTION_VIEW);
                    installIntent.setDataAndType(apkUri, "application/vnd.android.package-archive");
                    installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    installIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    startActivity(installIntent);
                    dispatchApkDownloadToWeb("installing", 100, "", apkFile.length(), apkFile.length());
                } catch (Exception err) {
                    dispatchApkDownloadToWeb(
                        "error",
                        0,
                        err.getMessage() != null ? err.getMessage() : "Installer open nahi ho paya."
                    );
                }
            }
        });
    }

    private void performApkDownloadAndInstall(final String rawApkUrl, final String versionName) {
        final String initialUrl = normalizeGoogleDriveApkUrl(rawApkUrl);
        HttpURLConnection conn = null;
        InputStream input = null;
        FileOutputStream fos = null;
        File tempFile = null;
        try {
            String safeVersion = (versionName != null && !versionName.trim().isEmpty())
                ? versionName.trim().replaceAll("[^a-zA-Z0-9._-]", "_")
                : String.valueOf(System.currentTimeMillis());
            File updatesDir = new File(getCacheDir(), "masti_updates");
            if (!updatesDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                updatesDir.mkdirs();
            }
            String finalName = "masti-video-" + safeVersion + ".apk";
            File finalApk = new File(updatesDir, finalName);

            // Reuse an already completed APK for the exact same version if valid
            if (finalApk.exists() && finalApk.length() > 1024L * 1024L) {
                try (FileInputStream checkFis = new FileInputStream(finalApk)) {
                    byte[] magic = new byte[4];
                    int n = checkFis.read(magic);
                    if (n == 4 && magic[0] == 'P' && magic[1] == 'K' && magic[2] == 0x03 && magic[3] == 0x04) {
                        cleanupOldApkUpdates(updatesDir, finalName);
                        dispatchApkDownloadToWeb("downloading", 100, "", finalApk.length(), finalApk.length());
                        launchApkPackageInstaller(finalApk);
                        return;
                    }
                } catch (Exception ignored) {}
            }

            cleanupOldApkUpdates(updatesDir, "");
            tempFile = new File(updatesDir, finalName + ".part");
            dispatchApkDownloadToWeb("downloading", 0, "", 0L, 0L);

            String currentUrl = initialUrl;
            int responseCode = -1;
            for (int redirectCount = 0; redirectCount < 8; redirectCount++) {
                if (apkDownloadCancelRequested) {
                    dispatchApkDownloadToWeb("cancelled", 0, "", 0L, 0L);
                    return;
                }
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                conn.setRequestProperty("User-Agent", "MastiVideo-Updater/1.0 (Android)");
                conn.setRequestProperty("Accept-Encoding", "identity");
                conn.setRequestProperty("Cache-Control", "no-cache");
                conn.connect();

                responseCode = conn.getResponseCode();
                if (responseCode == HttpURLConnection.HTTP_MOVED_TEMP
                    || responseCode == HttpURLConnection.HTTP_MOVED_PERM
                    || responseCode == HttpURLConnection.HTTP_SEE_OTHER
                    || responseCode == 307
                    || responseCode == 308) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (location == null || location.trim().isEmpty()) {
                        throw new IllegalStateException("Invalid download redirect");
                    }
                    currentUrl = new URL(url, location.trim()).toString();
                    continue;
                }
                break;
            }

            if (conn == null || responseCode < 200 || responseCode >= 300) {
                throw new IllegalStateException("Download server error (HTTP " + responseCode + ")");
            }

            String contentType = conn.getContentType();
            if (contentType != null && contentType.toLowerCase(Locale.US).contains("text/html")) {
                throw new IllegalStateException("Direct APK link nahi mila.");
            }

            long contentLength = -1L;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                contentLength = conn.getContentLengthLong();
            } else {
                contentLength = conn.getContentLength();
            }

            input = new BufferedInputStream(conn.getInputStream());
            fos = new FileOutputStream(tempFile);

            byte[] buffer = new byte[32768];
            long totalRead = 0L;
            int lastReportedPct = -1;
            long lastReportAt = 0L;
            boolean headerChecked = false;
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                if (apkDownloadCancelRequested) {
                    try { fos.close(); } catch (Exception ignored) {}
                    fos = null;
                    try { tempFile.delete(); } catch (Exception ignored) {}
                    dispatchApkDownloadToWeb("cancelled", 0, "", 0L, 0L);
                    return;
                }
                if (!headerChecked && totalRead == 0L && bytesRead >= 2) {
                    headerChecked = true;
                    if (!(buffer[0] == 'P' && buffer[1] == 'K')) {
                        throw new IllegalStateException("Invalid APK file received.");
                    }
                }
                fos.write(buffer, 0, bytesRead);
                totalRead += bytesRead;

                long now = System.currentTimeMillis();
                if (contentLength > 0L) {
                    int pct = Math.min(99, (int) ((totalRead * 100L) / contentLength));
                    if (pct != lastReportedPct || (now - lastReportAt) >= 200L) {
                        lastReportedPct = pct;
                        lastReportAt = now;
                        dispatchApkDownloadToWeb("downloading", pct, "", totalRead, contentLength);
                    }
                } else if ((now - lastReportAt) >= 250L) {
                    lastReportAt = now;
                    int pseudoPct = Math.min(95, (int) (totalRead / (200L * 1024L)));
                    dispatchApkDownloadToWeb("downloading", pseudoPct, "", totalRead, 0L);
                }
            }
            fos.flush();
            fos.close();
            fos = null;

            if (totalRead < 1024L * 100L) {
                throw new IllegalStateException("Downloaded APK incomplete hai.");
            }
            if (finalApk.exists()) {
                //noinspection ResultOfMethodCallIgnored
                finalApk.delete();
            }
            if (!tempFile.renameTo(finalApk)) {
                try (FileInputStream copyIn = new FileInputStream(tempFile);
                     FileOutputStream copyOut = new FileOutputStream(finalApk)) {
                    int len;
                    while ((len = copyIn.read(buffer)) != -1) {
                        copyOut.write(buffer, 0, len);
                    }
                    copyOut.flush();
                }
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
            tempFile = null;

            dispatchApkDownloadToWeb("downloading", 100, "", finalApk.length(), finalApk.length());
            launchApkPackageInstaller(finalApk);
        } catch (Exception e) {
            if (tempFile != null && tempFile.exists()) {
                try { tempFile.delete(); } catch (Exception ignored) {}
            }
            dispatchApkDownloadToWeb(
                "error",
                0,
                e.getMessage() != null ? e.getMessage() : "APK download failed"
            );
        } finally {
            try { if (input != null) input.close(); } catch (Exception ignored) {}
            try { if (fos != null) fos.close(); } catch (Exception ignored) {}
            try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
            apkDownloadInFlight = false;
            apkDownloadCancelRequested = false;
        }
    }

    private String readStoredAuthSessionJson() {
        try {
            SharedPreferences prefs = getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE);
            if (prefs.getBoolean(AUTH_EXPLICIT_LOGOUT_KEY, false)) {
                return "";
            }
            String stored = prefs.getString(AUTH_SESSION_KEY, "");
            return stored != null ? stored : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private void pushStoredAuthSessionToWebView() {
        final String stored = readStoredAuthSessionJson();
        if (stored == null || stored.trim().isEmpty()) return;
        if (this.bridge == null || this.bridge.getWebView() == null) return;
        final String script = "try{window.__MASTI_NATIVE_AUTH_SESSION__="
            + JSONObject.quote(stored)
            + ";window.__onNativeAuthSessionRestored&&window.__onNativeAuthSessionRestored(window.__MASTI_NATIVE_AUTH_SESSION__);}catch(e){}";
        this.bridge.getWebView().post(() -> {
            try {
                if (!isFinishing() && !isDestroyed() && this.bridge != null && this.bridge.getWebView() != null) {
                    this.bridge.getWebView().evaluateJavascript(script, null);
                }
            } catch (Exception ignored) {}
        });
    }

    private void dispatchSilentGoogleResultToWeb(
        final boolean success,
        final String idToken,
        final String email,
        final String displayName,
        final String photoUrl
    ) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject payload = new JSONObject();
                    payload.put("success", success);
                    payload.put("idToken", idToken != null ? idToken : "");
                    payload.put("email", email != null ? email : "");
                    payload.put("displayName", displayName != null ? displayName : "");
                    payload.put("photoUrl", photoUrl != null ? photoUrl : "");
                    if (bridge != null && bridge.getWebView() != null) {
                        String js = "try{window.__onNativeSilentGoogleSignInResult&&window.__onNativeSilentGoogleSignInResult("
                            + payload.toString()
                            + ");}catch(e){}";
                        bridge.getWebView().evaluateJavascript(js, null);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private String resolveGoogleWebClientId() {
        try {
            int resId = getResources().getIdentifier("default_web_client_id", "string", getPackageName());
            if (resId != 0) {
                String value = getString(resId);
                if (value != null && !value.trim().isEmpty()) {
                    return value.trim();
                }
            }
        } catch (Exception ignored) {}
        return DEFAULT_WEB_CLIENT_ID;
    }

    private GoogleSignInClient buildGoogleSignInClient() {
        String webClientId = resolveGoogleWebClientId();
        GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webClientId)
            .requestEmail()
            .requestProfile()
            .build();
        return GoogleSignIn.getClient(MainActivity.this, gso);
    }

    private void dispatchGoogleSignInResultToWeb(
        final boolean success,
        final boolean cancelled,
        final String idToken,
        final String email,
        final String displayName,
        final String photoUrl,
        final int statusCode,
        final String errorMessage
    ) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject payload = new JSONObject();
                    payload.put("success", success);
                    payload.put("cancelled", cancelled);
                    payload.put("idToken", idToken != null ? idToken : "");
                    payload.put("email", email != null ? email : "");
                    payload.put("displayName", displayName != null ? displayName : "");
                    payload.put("photoUrl", photoUrl != null ? photoUrl : "");
                    payload.put("statusCode", statusCode);
                    payload.put("error", errorMessage != null ? errorMessage : "");
                    if (bridge != null && bridge.getWebView() != null) {
                        String js = "try{window.__onNativeGoogleSignInResult&&window.__onNativeGoogleSignInResult("
                            + payload.toString()
                            + ");}catch(e){}";
                        bridge.getWebView().evaluateJavascript(js, null);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void launchNativeGoogleSignIn() {
        if (googleSignInLauncher == null) {
            dispatchGoogleSignInResultToWeb(false, false, "", "", "", "", -1, "Google Sign-In launcher unavailable.");
            return;
        }
        if (googleSignInInFlight) {
            return;
        }
        googleSignInInFlight = true;
        try {
            final GoogleSignInClient client = buildGoogleSignInClient();
            client.signOut().addOnCompleteListener(this, new OnCompleteListener<Void>() {
                @Override
                public void onComplete(@NonNull Task<Void> task) {
                    try {
                        Intent signInIntent = client.getSignInIntent();
                        googleSignInLauncher.launch(signInIntent);
                    } catch (Exception launchErr) {
                        googleSignInInFlight = false;
                        dispatchGoogleSignInResultToWeb(
                            false,
                            false,
                            "",
                            "",
                            "",
                            "",
                            -1,
                            launchErr.getMessage() != null ? launchErr.getMessage() : "Could not open Google Sign-In picker."
                        );
                    }
                }
            });
        } catch (Exception err) {
            googleSignInInFlight = false;
            dispatchGoogleSignInResultToWeb(
                false,
                false,
                "",
                "",
                "",
                "",
                -1,
                err.getMessage() != null ? err.getMessage() : "Google Sign-In failed to initialize."
            );
        }
    }

    private boolean isPermissionKeyGranted(String key) {
        if ("camera".equals(key)) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        }
        if ("microphone".equals(key)) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }
        if ("notifications".equals(key)) {
            if (Build.VERSION.SDK_INT >= 33) {
                return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
            }
            return NotificationManagerCompat.from(this).areNotificationsEnabled();
        }
        if ("media".equals(key)) {
            if (Build.VERSION.SDK_INT >= 33) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            }
            return true;
        }
        return false;
    }

    private void dispatchPermissionResultToWeb(final String permissionKey, final boolean granted) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing() && !isDestroyed() && bridge != null && bridge.getWebView() != null) {
                    try {
                        String js = "try{window.__onNativePermissionResult&&window.__onNativePermissionResult("
                            + JSONObject.quote(permissionKey != null ? permissionKey : "") + ","
                            + (granted ? "true" : "false")
                            + ");}catch(e){}";
                        bridge.getWebView().evaluateJavascript(js, null);
                    } catch (Exception ignored) {}
                }
            }
        });
    }

    private void requestSingleRuntimePermission(String permissionKey) {
        if (permissionKey == null) return;
        if (isPermissionKeyGranted(permissionKey)) {
            dispatchPermissionResultToWeb(permissionKey, true);
            return;
        }

        if ("camera".equals(permissionKey)) {
            ActivityCompat.requestPermissions(this, new String[]{ Manifest.permission.CAMERA }, REQ_PERM_CAMERA);
            return;
        }
        if ("microphone".equals(permissionKey)) {
            ActivityCompat.requestPermissions(this, new String[]{ Manifest.permission.RECORD_AUDIO }, REQ_PERM_MIC);
            return;
        }
        if ("notifications".equals(permissionKey)) {
            if (Build.VERSION.SDK_INT >= 33) {
                ActivityCompat.requestPermissions(this, new String[]{ Manifest.permission.POST_NOTIFICATIONS }, REQ_PERM_NOTIF);
            } else {
                dispatchPermissionResultToWeb("notifications", NotificationManagerCompat.from(this).areNotificationsEnabled());
            }
            return;
        }
        if ("media".equals(permissionKey)) {
            if (Build.VERSION.SDK_INT >= 33) {
                dispatchPermissionResultToWeb("media", true);
                return;
            }
            List<String> perms = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                    perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
                }
            }
            if (perms.isEmpty()) {
                dispatchPermissionResultToWeb("media", true);
            } else {
                ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), REQ_PERM_MEDIA);
            }
        }
    }

    private void triggerJsBackPress() {
        if (this.bridge != null && this.bridge.getWebView() != null) {
            final String script = "if (window.__handleAndroidBackPress) { window.__handleAndroidBackPress(); } else { window.dispatchEvent(new CustomEvent('hardwareBackPress')); }";
            this.bridge.getWebView().post(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !isDestroyed() && bridge != null && bridge.getWebView() != null) {
                        try {
                            bridge.getWebView().evaluateJavascript(script, null);
                        } catch (Exception ignored) {}
                    }
                }
            });
        } else {
            finishAffinity();
        }
    }

    private void applyEdgeToEdgeCutoutMode() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }

        WindowInsetsControllerCompat insetsController = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (insetsController != null) {
            insetsController.show(WindowInsetsCompat.Type.statusBars());
            insetsController.show(WindowInsetsCompat.Type.navigationBars());
            insetsController.setAppearanceLightStatusBars(false);
            insetsController.setAppearanceLightNavigationBars(false);
        }
    }

    private void pushSafeAreaTopToWebView(int topDp) {
        lastTopInsetDp = Math.max(0, topDp);
        if (this.bridge == null || this.bridge.getWebView() == null) {
            return;
        }
        final String script = String.format(
            Locale.US,
            "try{document.documentElement.style.setProperty('--safe-area-inset-top','%dpx');document.documentElement.style.setProperty('--sat','%dpx');document.documentElement.style.setProperty('--safe-area-inset-bottom','0px');document.documentElement.style.setProperty('--sab','0px');}catch(e){}",
            lastTopInsetDp,
            lastTopInsetDp
        );
        this.bridge.getWebView().post(() -> {
            if (!isFinishing() && !isDestroyed() && this.bridge != null && this.bridge.getWebView() != null) {
                try {
                    this.bridge.getWebView().evaluateJavascript(script, null);
                } catch (Exception ignored) {}
            }
        });
    }

    private void pushAppVersionToWebView() {
        if (this.bridge == null || this.bridge.getWebView() == null) {
            return;
        }
        try {
            PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            String vName = pInfo.versionName != null ? pInfo.versionName.replace("\\", "\\\\").replace("\"", "\\\"") : "";
            long vCode = PackageInfoCompat.getLongVersionCode(pInfo);
            final String script = String.format(
                Locale.US,
                "try{window.__MASTI_APP_VERSION__=\"%s\";window.__MASTI_APP_VERSION_CODE__=%d;window.dispatchEvent(new Event('masti-app-version-ready'));}catch(e){}",
                vName,
                vCode
            );
            this.bridge.getWebView().post(() -> {
                if (!isFinishing() && !isDestroyed() && this.bridge != null && this.bridge.getWebView() != null) {
                    try {
                        this.bridge.getWebView().evaluateJavascript(script, null);
                    } catch (Exception ignored) {}
                }
            });
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        preparePendingOtaBeforeBridgeInit();
        registerPlugin(ReelsNativeAdPlugin.class);
        super.onCreate(savedInstanceState);

        MastiNotifHelper.ensureChannel(this);
        registerNetworkMonitor();
        handleNotificationIntent(getIntent());
        applyEdgeToEdgeCutoutMode();

        View decorView = getWindow().getDecorView();
        ViewCompat.setOnApplyWindowInsetsListener(decorView, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            boolean imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime());

            // Always reserve the top status bar / front camera strip in solid black
            // across Auto fit, Display front camera, and Hide front camera modes,
            // so the status bar never disappears or gets covered by video content.
            v.setBackgroundColor(Color.BLACK);
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, imeVisible ? ime.bottom : systemBars.bottom);

            pushSafeAreaTopToWebView(0);

            return new WindowInsetsCompat.Builder(insets)
                .setInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout(), Insets.of(0, 0, 0, 0))
                .build();
        });
        ViewCompat.requestApplyInsets(decorView);

        // Register reliable ActivityResultLaunchers for WebView <input type="file"> (Direct Gallery & Media Pickers)
        pickSingleMediaLauncher = registerForActivityResult(
            new ActivityResultContracts.PickVisualMedia(),
            new ActivityResultCallback<Uri>() {
                @Override
                public void onActivityResult(Uri uri) {
                    ValueCallback<Uri[]> callback = pendingFilePathCallback;
                    pendingFilePathCallback = null;
                    if (callback == null) return;
                    if (uri != null) {
                        callback.onReceiveValue(new Uri[]{ uri });
                    } else {
                        callback.onReceiveValue(null);
                    }
                }
            }
        );

        pickMultipleMediaLauncher = registerForActivityResult(
            new ActivityResultContracts.PickMultipleVisualMedia(),
            new ActivityResultCallback<List<Uri>>() {
                @Override
                public void onActivityResult(List<Uri> uris) {
                    ValueCallback<Uri[]> callback = pendingFilePathCallback;
                    pendingFilePathCallback = null;
                    if (callback == null) return;
                    if (uris != null && !uris.isEmpty()) {
                        callback.onReceiveValue(uris.toArray(new Uri[0]));
                    } else {
                        callback.onReceiveValue(null);
                    }
                }
            }
        );

        fileChooserLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultCallback<ActivityResult>() {
                @Override
                public void onActivityResult(ActivityResult result) {
                    ValueCallback<Uri[]> callback = pendingFilePathCallback;
                    pendingFilePathCallback = null;
                    if (callback == null) return;

                    Uri[] uris = null;
                    try {
                        if (result != null && result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                            Intent data = result.getData();
                            if (data.getClipData() != null) {
                                int count = data.getClipData().getItemCount();
                                uris = new Uri[count];
                                for (int i = 0; i < count; i++) {
                                    uris[i] = data.getClipData().getItemAt(i).getUri();
                                }
                            } else if (data.getData() != null) {
                                uris = new Uri[]{ data.getData() };
                            } else {
                                uris = WebChromeClient.FileChooserParams.parseResult(result.getResultCode(), data);
                            }
                        }
                    } catch (Exception ignored) {
                        uris = null;
                    }
                    callback.onReceiveValue(uris);
                }
            }
        );

        googleSignInLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultCallback<ActivityResult>() {
                @Override
                public void onActivityResult(ActivityResult result) {
                    googleSignInInFlight = false;
                    Intent data = result != null ? result.getData() : null;
                    if (result != null && result.getResultCode() == Activity.RESULT_CANCELED && data == null) {
                        dispatchGoogleSignInResultToWeb(false, true, "", "", "", "", GoogleSignInStatusCodes.SIGN_IN_CANCELLED, "auth/popup-closed-by-user");
                        return;
                    }
                    try {
                        Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(data);
                        GoogleSignInAccount account = task.getResult(ApiException.class);
                        String idToken = account != null ? account.getIdToken() : null;
                        if (account == null || idToken == null || idToken.trim().isEmpty()) {
                            dispatchGoogleSignInResultToWeb(
                                false,
                                false,
                                "",
                                "",
                                "",
                                "",
                                -1,
                                "Google account token was empty. Verify Firebase Web Client ID and SHA-1 setup."
                            );
                            return;
                        }
                        String email = account.getEmail() != null ? account.getEmail() : "";
                        String displayName = account.getDisplayName() != null ? account.getDisplayName() : "";
                        String photoUrl = account.getPhotoUrl() != null ? account.getPhotoUrl().toString() : "";
                        dispatchGoogleSignInResultToWeb(true, false, idToken, email, displayName, photoUrl, 0, "");
                    } catch (ApiException apiErr) {
                        int code = apiErr.getStatusCode();
                        if (code == GoogleSignInStatusCodes.SIGN_IN_CANCELLED || code == CommonStatusCodes.CANCELED) {
                            dispatchGoogleSignInResultToWeb(false, true, "", "", "", "", code, "auth/popup-closed-by-user");
                            return;
                        }
                        String msg;
                        if (code == CommonStatusCodes.DEVELOPER_ERROR) {
                            msg = "Google Sign-In SHA-1 mismatch (code 10). Add this APK keystore SHA-1 in Firebase Console for com.mastivideo.app2.";
                        } else if (code == CommonStatusCodes.NETWORK_ERROR) {
                            msg = "Network error during Google Sign-In. Internet connection check karein.";
                        } else if (code == GoogleSignInStatusCodes.SIGN_IN_CURRENTLY_IN_PROGRESS) {
                            msg = "Google Sign-In already in progress.";
                        } else if (code == GoogleSignInStatusCodes.SIGN_IN_FAILED) {
                            msg = "Google Sign-In failed on this device (code 12500). Ensure Google Play Services and Firebase SHA-1 are configured.";
                        } else {
                            msg = "Google Sign-In failed (code " + code + ").";
                        }
                        dispatchGoogleSignInResultToWeb(false, false, "", "", "", "", code, msg);
                    } catch (Exception err) {
                        dispatchGoogleSignInResultToWeb(
                            false,
                            false,
                            "",
                            "",
                            "",
                            "",
                            -1,
                            err.getMessage() != null ? err.getMessage() : "Google Sign-In failed."
                        );
                    }
                }
            }
        );

        if (this.bridge != null) {
            this.bridge.addWebViewListener(new WebViewListener() {
                @Override
                public void onPageCommitVisible(WebView view, String url) {
                    super.onPageCommitVisible(view, url);
                    pushSafeAreaTopToWebView(lastTopInsetDp);
                    pushAppVersionToWebView();
                    pushStoredAuthSessionToWebView();
                }

                @Override
                public void onPageLoaded(WebView webView) {
                    super.onPageLoaded(webView);
                    pushSafeAreaTopToWebView(lastTopInsetDp);
                    pushAppVersionToWebView();
                    pushStoredAuthSessionToWebView();
                }
            });
        }

        if (this.bridge != null && this.bridge.getWebView() != null) {
            WebView webView = this.bridge.getWebView();
            webView.addJavascriptInterface(new WebAppInterface(), "AndroidBridge");
            pushAppVersionToWebView();
            webView.setBackgroundColor(Color.TRANSPARENT);
            webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
            }

            CookieManager cookieManager = CookieManager.getInstance();
            cookieManager.setAcceptCookie(true);
            cookieManager.setAcceptThirdPartyCookies(webView, true);

            WebSettings settings = webView.getSettings();
            settings.setMediaPlaybackRequiresUserGesture(false);
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setDatabaseEnabled(true);
            settings.setAllowFileAccess(true);
            settings.setAllowContentAccess(true);
            settings.setCacheMode(WebSettings.LOAD_DEFAULT);

            this.bridge.getWebView().setWebChromeClient(new BridgeWebChromeClient(this.bridge) {
                @Override
                public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams
                ) {
                    if (fileChooserParams != null && fileChooserParams.isCaptureEnabled()) {
                        return super.onShowFileChooser(webView, filePathCallback, fileChooserParams);
                    }

                    if (pendingFilePathCallback != null) {
                        try {
                            pendingFilePathCallback.onReceiveValue(null);
                        } catch (Exception ignored) {}
                        pendingFilePathCallback = null;
                    }
                    pendingFilePathCallback = filePathCallback;

                    StringBuilder joinedAccept = new StringBuilder();
                    if (fileChooserParams != null && fileChooserParams.getAcceptTypes() != null) {
                        for (String t : fileChooserParams.getAcceptTypes()) {
                            if (t != null) {
                                joinedAccept.append(t.toLowerCase(Locale.US)).append(",");
                            }
                        }
                    }
                    String accept = joinedAccept.toString();
                    boolean wantsVideo = accept.contains("video");
                    boolean wantsImage = accept.contains("image");
                    boolean allowMultiple = fileChooserParams != null
                        && fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;

                    try {
                        if ((wantsVideo || wantsImage)
                            && ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(MainActivity.this)) {
                            ActivityResultContracts.PickVisualMedia.VisualMediaType mediaType;
                            if (wantsVideo && !wantsImage) {
                                mediaType = ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE;
                            } else if (wantsImage && !wantsVideo) {
                                mediaType = ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE;
                            } else {
                                mediaType = ActivityResultContracts.PickVisualMedia.ImageAndVideo.INSTANCE;
                            }
                            PickVisualMediaRequest request = new PickVisualMediaRequest.Builder()
                                .setMediaType(mediaType)
                                .build();
                            if (allowMultiple) {
                                pickMultipleMediaLauncher.launch(request);
                            } else {
                                pickSingleMediaLauncher.launch(request);
                            }
                            return true;
                        }

                        if (wantsVideo || wantsImage) {
                            Intent pickIntent = new Intent(Intent.ACTION_PICK);
                            if (wantsVideo && !wantsImage) {
                                pickIntent.setDataAndType(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/*");
                            } else if (wantsImage && !wantsVideo) {
                                pickIntent.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
                            } else {
                                pickIntent.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
                                pickIntent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
                            }
                            pickIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            if (allowMultiple) {
                                pickIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                            }

                            String galleryPkg = resolvePreferredGalleryPackage(pickIntent);
                            if (galleryPkg != null) {
                                pickIntent.setPackage(galleryPkg);
                            }
                            if (pickIntent.resolveActivity(getPackageManager()) != null) {
                                fileChooserLauncher.launch(pickIntent);
                                return true;
                            }
                        }

                        Intent getContentIntent = new Intent(Intent.ACTION_GET_CONTENT);
                        getContentIntent.addCategory(Intent.CATEGORY_OPENABLE);
                        getContentIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        if (allowMultiple) {
                            getContentIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        }
                        if (wantsVideo && !wantsImage) {
                            getContentIntent.setType("video/*");
                        } else if (wantsImage && !wantsVideo) {
                            getContentIntent.setType("image/*");
                        } else {
                            getContentIntent.setType("*/*");
                        }
                        fileChooserLauncher.launch(getContentIntent);
                        return true;
                    } catch (ActivityNotFoundException e) {
                        pendingFilePathCallback = null;
                        boolean handled = super.onShowFileChooser(webView, filePathCallback, fileChooserParams);
                        if (!handled && filePathCallback != null) {
                            try { filePathCallback.onReceiveValue(null); } catch (Exception ignored) {}
                        }
                        return handled;
                    } catch (Exception e) {
                        pendingFilePathCallback = null;
                        boolean handled = super.onShowFileChooser(webView, filePathCallback, fileChooserParams);
                        if (!handled && filePathCallback != null) {
                            try { filePathCallback.onReceiveValue(null); } catch (Exception ignored) {}
                        }
                        return handled;
                    }
                }

                @Override
                public void onPermissionRequest(final PermissionRequest request) {
                    if (request == null) return;
                    final String[] resources = request.getResources();
                    boolean needsCamera = false;
                    boolean needsAudio = false;
                    if (resources != null) {
                        for (String r : resources) {
                            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) needsCamera = true;
                            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) needsAudio = true;
                        }
                    }
                    final boolean cameraGranted = !needsCamera || ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
                    final boolean audioGranted = !needsAudio || ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;

                    if (cameraGranted && audioGranted) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (!isFinishing() && !isDestroyed()) {
                                        request.grant(resources != null ? resources : new String[0]);
                                    }
                                } catch (Exception ignored) {}
                            }
                        });
                    } else {
                        super.onPermissionRequest(request);
                    }
                }
            });
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                triggerJsBackPress();
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM_MEDIA) {
            dispatchPermissionResultToWeb("media", isPermissionKeyGranted("media"));
        } else if (requestCode == REQ_PERM_CAMERA) {
            dispatchPermissionResultToWeb("camera", isPermissionKeyGranted("camera"));
        } else if (requestCode == REQ_PERM_MIC) {
            dispatchPermissionResultToWeb("microphone", isPermissionKeyGranted("microphone"));
        } else if (requestCode == REQ_PERM_NOTIF) {
            dispatchPermissionResultToWeb("notifications", isPermissionKeyGranted("notifications"));
        }
    }

    private String resolvePreferredGalleryPackage(Intent pickIntent) {
        try {
            PackageManager pm = getPackageManager();
            List<ResolveInfo> resolved = pm.queryIntentActivities(pickIntent, 0);
            if (resolved == null || resolved.isEmpty()) return null;

            String[] preferredPackages = new String[]{
                "com.miui.gallery",
                "com.sec.android.gallery3d",
                "com.google.android.apps.photos",
                "com.coloros.gallery3d",
                "com.oplus.gallery3d",
                "com.vivo.gallery",
                "com.oneplus.gallery",
                "com.android.gallery3d",
                "com.htc.album",
                "com.sonyericsson.album"
            };
            for (String preferred : preferredPackages) {
                for (ResolveInfo info : resolved) {
                    if (info != null && info.activityInfo != null
                        && preferred.equals(info.activityInfo.packageName)) {
                        return preferred;
                    }
                }
            }
            for (ResolveInfo info : resolved) {
                if (info == null || info.activityInfo == null) continue;
                String pkg = info.activityInfo.packageName;
                if (pkg == null) continue;
                String lower = pkg.toLowerCase(Locale.US);
                if (lower.contains("share") || lower.contains("file") || lower.contains("documentsui")) {
                    continue;
                }
                if (!"android".equals(pkg)) {
                    return pkg;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    @Override
    public void onBackPressed() {
        triggerJsBackPress();
    }

    @Override
    public void onResume() {
        super.onResume();
        MastiNotifHelper.setAppInForeground(true);
        try {
            if (MastiNotifHelper.hasActiveAccount(this)) {
                MastiNotifHelper.ensureBackgroundServiceRunning(this);
            }
        } catch (Exception ignored) {}
        applyEdgeToEdgeCutoutMode();
        ViewCompat.requestApplyInsets(getWindow().getDecorView());
        registerTelephonyDisplayCallbackIfNeeded(true);
        networkWatchHandler.removeCallbacks(networkWatchRunnable);
        notifyWebViewNetworkChanged("resume", true);
        networkWatchHandler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) {
                if (telephonyCallbackObj == null || lastDisplayInfoAt == 0L) {
                    queryCurrentCellularRadioGen(true);
                }
                notifyWebViewNetworkChanged("resume_sync", true);
            }
        }, 300L);
        networkWatchHandler.postDelayed(networkWatchRunnable, 1500L);
        pushStoredAuthSessionToWebView();
        if (waitingForInstallPermission && pendingApkInstallFile != null && pendingApkInstallFile.exists()) {
            waitingForInstallPermission = false;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls()) {
                launchApkPackageInstaller(pendingApkInstallFile);
            } else {
                dispatchApkDownloadToWeb("needs_install_permission", 100, "", pendingApkInstallFile.length(), pendingApkInstallFile.length());
            }
        }
    }

    @Override
    public void onPause() {
        networkWatchHandler.removeCallbacks(networkWatchRunnable);
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {}
        super.onPause();
    }

    @Override
    public void onStop() {
        MastiNotifHelper.setAppInForeground(false);
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {}
        try {
            if (MastiNotifHelper.hasActiveAccount(this)) {
                MastiNotifHelper.ensureBackgroundServiceRunning(this);
                MastiNotifHelper.scheduleImmediatePoll(this, 2000L);
                MastiNotifHelper.scheduleBackgroundPolling(this);
            }
        } catch (Exception ignored) {}
        super.onStop();
    }

    private void handleNotificationIntent(Intent intent) {
        if (intent == null) return;
        try {
            String payload = intent.getStringExtra(EXTRA_NOTIF_PAYLOAD);
            if (payload == null || payload.trim().isEmpty()) return;
            intent.removeExtra(EXTRA_NOTIF_PAYLOAD);
            pendingNotifClickPayload = payload;
            if (bridge != null && bridge.getWebView() != null) {
                final String safePayload = payload;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing() && !isDestroyed() && bridge != null && bridge.getWebView() != null) {
                            try {
                                String js = "try{window.__onNativeNotificationClick&&window.__onNativeNotificationClick("
                                    + JSONObject.quote(safePayload) + ");}catch(e){}";
                                bridge.getWebView().evaluateJavascript(js, null);
                            } catch (Exception ignored) {}
                        }
                    }
                });
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleNotificationIntent(intent);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyEdgeToEdgeCutoutMode();
            ViewCompat.requestApplyInsets(getWindow().getDecorView());
        }
    }

    @Override
    public void onDestroy() {
        MastiNotifHelper.setAppInForeground(false);
        try {
            if (MastiNotifHelper.hasActiveAccount(this)) {
                MastiNotifHelper.scheduleImmediatePoll(this, 1500L);
                MastiNotifHelper.scheduleBackgroundPolling(this);
            }
        } catch (Exception ignored) {}
        if (pendingFilePathCallback != null) {
            try {
                pendingFilePathCallback.onReceiveValue(null);
            } catch (Exception ignored) {}
            pendingFilePathCallback = null;
        }
        unregisterNetworkMonitor();
        super.onDestroy();
    }
}
