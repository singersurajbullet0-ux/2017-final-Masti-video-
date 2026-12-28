package com.mastivideo.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.CacheWriter;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

@SuppressWarnings("UnsafeOptInUsageError")
public final class ReelsMediaCache {
    private static final class PrefetchSupersededException extends RuntimeException {
    }

    private static final String TAG = "ReelsMediaCache";
    private static final long MAX_CACHE_BYTES = 512L * 1024L * 1024L;
    private static final long PREFETCH_SEGMENT_BYTES = 4L * 1024L * 1024L;

    private static SimpleCache simpleCache;
    private static final Object CACHE_LOCK = new Object();

    private static final ExecutorService PREFETCH_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService IMAGE_EXECUTOR = Executors.newFixedThreadPool(3);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final AtomicInteger PREFETCH_GENERATION = new AtomicInteger(0);

    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value != null ? value.getByteCount() : 0;
        }
    };

    private ReelsMediaCache() {
    }

    public static SimpleCache getSimpleCache(Context context) {
        if (context == null) return null;
        synchronized (CACHE_LOCK) {
            if (simpleCache == null) {
                Context appCtx = context.getApplicationContext();
                File cacheDir = new File(appCtx.getCacheDir(), "masti_reels_exo_cache");
                if (!cacheDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    cacheDir.mkdirs();
                }
                LeastRecentlyUsedCacheEvictor evictor = new LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES);
                StandaloneDatabaseProvider dbProvider = new StandaloneDatabaseProvider(appCtx);
                simpleCache = new SimpleCache(cacheDir, evictor, dbProvider);
            }
            return simpleCache;
        }
    }

    public static DataSource.Factory buildCacheDataSourceFactory(Context context) {
        Context appCtx = context.getApplicationContext();
        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10000)
            .setReadTimeoutMs(15000);
        DefaultDataSource.Factory upstreamFactory = new DefaultDataSource.Factory(appCtx, httpFactory);
        SimpleCache cache = getSimpleCache(appCtx);
        if (cache == null) {
            return upstreamFactory;
        }
        return new CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheKeyFactory(dataSpec -> {
                if (dataSpec == null || dataSpec.uri == null) return "";
                if (dataSpec.key != null) return dataSpec.key;
                return ReelsPlayerPool.stripAdaptiveQueryParams(dataSpec.uri.toString());
            })
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
    }

    public static String normalizePlayableUrl(String rawUrl) {
        if (rawUrl == null) return "";
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) return "";
        if (trimmed.startsWith("/assets/")) {
            return "asset:///public" + trimmed;
        }
        if (trimmed.startsWith("assets/")) {
            return "asset:///public/" + trimmed;
        }
        return trimmed;
    }

    public static boolean isUrlCached(Context context, String rawUrl) {
        try {
            SimpleCache cache = getSimpleCache(context);
            if (cache == null || TextUtils.isEmpty(rawUrl)) return false;
            String normalized = normalizePlayableUrl(rawUrl);
            if (normalized.startsWith("asset://") || normalized.startsWith("file://")) {
                return true;
            }
            return cache.getCachedBytes(normalized, 0, 1024) > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void prefetchAhead(final Context context, final List<String> upcomingUrls) {
        if (context == null || upcomingUrls == null || upcomingUrls.isEmpty()) return;
        final int generation = PREFETCH_GENERATION.incrementAndGet();
        final List<String> targets = new ArrayList<>();
        for (int i = 0; i < upcomingUrls.size() && targets.size() < 5; i++) {
            String normalized = normalizePlayableUrl(upcomingUrls.get(i));
            if (
                !normalized.isEmpty() &&
                (normalized.startsWith("http://") || normalized.startsWith("https://")) &&
                !targets.contains(normalized)
            ) {
                targets.add(normalized);
            }
        }
        if (targets.isEmpty()) return;

        final Context appCtx = context.getApplicationContext();
        PREFETCH_EXECUTOR.execute(() -> {
            SimpleCache cache = getSimpleCache(appCtx);
            if (cache == null) return;
            DataSource.Factory factory = buildCacheDataSourceFactory(appCtx);
            for (String url : targets) {
                if (PREFETCH_GENERATION.get() != generation) {
                    return;
                }
                CacheDataSource cacheDataSource = null;
                try {
                    if (cache.getCachedBytes(url, 0, 256 * 1024) >= 256 * 1024) {
                        continue;
                    }
                    DataSource ds = factory.createDataSource();
                    if (!(ds instanceof CacheDataSource)) continue;
                    cacheDataSource = (CacheDataSource) ds;
                    boolean isHls = url.toLowerCase().contains(".m3u8");
                    Uri uri = Uri.parse(url);
                    DataSpec spec = isHls
                        ? new DataSpec.Builder().setUri(uri).build()
                        : new DataSpec.Builder()
                            .setUri(uri)
                            .setPosition(0)
                            .setLength(PREFETCH_SEGMENT_BYTES)
                            .build();
                    final CacheWriter[] writerRef = new CacheWriter[1];
                    writerRef[0] = new CacheWriter(
                        cacheDataSource,
                        spec,
                        null,
                        (requestLength, bytesCached, newBytesCached) -> {
                            if (PREFETCH_GENERATION.get() != generation) {
                                if (writerRef[0] != null) {
                                    writerRef[0].cancel();
                                }
                                throw new PrefetchSupersededException();
                            }
                        }
                    );
                    writerRef[0].cache();
                } catch (PrefetchSupersededException ignored) {
                    return;
                } catch (Throwable err) {
                    if (PREFETCH_GENERATION.get() != generation) {
                        return;
                    }
                    Log.d(TAG, "Prefetch skipped for " + url + ": " + err.getMessage());
                } finally {
                    if (cacheDataSource != null) {
                        try {
                            cacheDataSource.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        });
    }

    public static void cancelPrefetch() {
        PREFETCH_GENERATION.incrementAndGet();
    }

    public interface BitmapLoadCallback {
        void onBitmapLoaded(boolean loaded);
    }

    public static void loadBitmapAsync(final ImageView imageView, final String rawUrl, final String bindTag) {
        loadBitmapAsync(imageView, rawUrl, bindTag, false, null);
    }

    public static void loadBitmapAsync(
        final ImageView imageView,
        final String rawUrl,
        final String bindTag,
        final boolean preserveAlpha,
        final BitmapLoadCallback callback
    ) {
        if (imageView == null) return;
        imageView.setTag(bindTag);
        final String normalizedUrl = normalizeImageUrl(rawUrl);
        if (TextUtils.isEmpty(normalizedUrl)) {
            imageView.setImageDrawable(null);
            if (callback != null) callback.onBitmapLoaded(false);
            return;
        }
        final String cacheKey = normalizedUrl + (preserveAlpha ? "#argb" : "#rgb");
        Bitmap cached = BITMAP_CACHE.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            imageView.setImageBitmap(cached);
            if (callback != null) callback.onBitmapLoaded(true);
            return;
        }
        imageView.setImageDrawable(null);
        if (callback != null) callback.onBitmapLoaded(false);

        final Context rawCtx = imageView.getContext();
        final Context appCtx = rawCtx != null ? rawCtx.getApplicationContext() : null;
        final int maxW = preserveAlpha ? 256 : 720;
        final int maxH = preserveAlpha ? 256 : 1280;

        IMAGE_EXECUTOR.execute(() -> {
            Bitmap decoded = loadScaledBitmapAnySource(appCtx, normalizedUrl, maxW, maxH, preserveAlpha);
            if (decoded == null) {
                if (callback != null) {
                    MAIN_HANDLER.post(() -> {
                        if (bindTag.equals(imageView.getTag())) {
                            callback.onBitmapLoaded(false);
                        }
                    });
                }
                return;
            }
            BITMAP_CACHE.put(cacheKey, decoded);
            MAIN_HANDLER.post(() -> {
                Object currentTag = imageView.getTag();
                if (bindTag.equals(currentTag) && !decoded.isRecycled()) {
                    imageView.setImageBitmap(decoded);
                    if (callback != null) callback.onBitmapLoaded(true);
                }
            });
        });
    }

    private static String normalizeImageUrl(String rawUrl) {
        if (rawUrl == null) return "";
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) return "";
        if (trimmed.startsWith("//")) {
            return "https:" + trimmed;
        }
        return trimmed;
    }

    private static Bitmap loadScaledBitmapAnySource(
        Context appCtx,
        String imageUrl,
        int maxW,
        int maxH,
        boolean preserveAlpha
    ) {
        try {
            byte[] bytes = null;
            if (imageUrl.startsWith("data:")) {
                int commaIdx = imageUrl.indexOf(',');
                if (commaIdx > 0 && commaIdx < imageUrl.length() - 1) {
                    String header = imageUrl.substring(0, commaIdx).toLowerCase(java.util.Locale.US);
                    if (header.contains(";base64")) {
                        String b64 = imageUrl.substring(commaIdx + 1).trim();
                        bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                    }
                }
            } else if (imageUrl.startsWith("asset:///")) {
                if (appCtx != null) {
                    String assetPath = imageUrl.substring("asset:///".length());
                    bytes = readAssetBytesCapped(appCtx, assetPath, 8 * 1024 * 1024);
                }
            } else if (imageUrl.startsWith("/") || imageUrl.startsWith("assets/")) {
                if (appCtx != null) {
                    String rel = imageUrl.startsWith("/") ? imageUrl.substring(1) : imageUrl;
                    int qIdx = rel.indexOf('?');
                    if (qIdx >= 0) rel = rel.substring(0, qIdx);
                    int hIdx = rel.indexOf('#');
                    if (hIdx >= 0) rel = rel.substring(0, hIdx);
                    // Capacitor bundles web assets under assets/public/
                    bytes = readAssetBytesCapped(appCtx, "public/" + rel, 8 * 1024 * 1024);
                    if (bytes == null) {
                        bytes = readAssetBytesCapped(appCtx, rel, 8 * 1024 * 1024);
                    }
                }
            } else if (imageUrl.startsWith("file://") || imageUrl.startsWith("content://")) {
                if (appCtx != null) {
                    InputStream in = null;
                    try {
                        in = appCtx.getContentResolver().openInputStream(Uri.parse(imageUrl));
                        if (in != null) {
                            bytes = readAllBytesCapped(in, 8 * 1024 * 1024);
                        }
                    } finally {
                        if (in != null) {
                            try { in.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            } else if (imageUrl.startsWith("http://") || imageUrl.startsWith("https://")) {
                bytes = fetchHttpBytesWithRedirects(imageUrl, 8 * 1024 * 1024, 5);
            }

            if (bytes == null || bytes.length == 0) return null;
            return decodeScaledBitmap(bytes, maxW, maxH, preserveAlpha);
        } catch (Throwable err) {
            Log.d(TAG, "Image decode failed for " + (imageUrl.startsWith("data:") ? "data-uri" : imageUrl) + ": " + err.getMessage());
            return null;
        }
    }

    private static byte[] readAssetBytesCapped(Context appCtx, String assetPath, int maxBytes) {
        InputStream in = null;
        try {
            in = appCtx.getAssets().open(assetPath);
            return readAllBytesCapped(in, maxBytes);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static byte[] fetchHttpBytesWithRedirects(String initialUrl, int maxBytes, int maxRedirects) {
        String currentUrl = initialUrl;
        for (int hop = 0; hop <= maxRedirects; hop++) {
            HttpURLConnection conn = null;
            InputStream in = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(10000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) MastiVideo/1.0");
                conn.setRequestProperty("Accept", "image/*,*/*;q=0.8");
                int code = conn.getResponseCode();
                if (
                    code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 ||
                    code == 308
                ) {
                    String loc = conn.getHeaderField("Location");
                    if (TextUtils.isEmpty(loc)) return null;
                    currentUrl = new URL(url, loc).toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    return null;
                }
                in = conn.getInputStream();
                return readAllBytesCapped(in, maxBytes);
            } catch (Throwable ignored) {
                return null;
            } finally {
                if (in != null) {
                    try { in.close(); } catch (Throwable ignored) {}
                }
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        return null;
    }

    private static Bitmap decodeScaledBitmap(byte[] bytes, int maxW, int maxH, boolean preserveAlpha) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sampleSize = 1;
        while ((bounds.outWidth / sampleSize) > maxW || (bounds.outHeight / sampleSize) > maxH) {
            sampleSize *= 2;
        }
        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = Math.max(1, sampleSize);
        decodeOpts.inPreferredConfig = preserveAlpha ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, decodeOpts);
    }

    private static byte[] readAllBytesCapped(InputStream in, int maxBytes) {
        try {
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > maxBytes) return null;
                baos.write(buf, 0, read);
            }
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
