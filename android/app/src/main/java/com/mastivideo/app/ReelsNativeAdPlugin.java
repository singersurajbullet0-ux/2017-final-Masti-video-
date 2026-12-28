package com.mastivideo.app;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdLoader;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MediaContent;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.RequestConfiguration;
import com.google.android.gms.ads.VideoController;
import com.google.android.gms.ads.VideoOptions;
import com.google.android.gms.ads.nativead.AdChoicesView;
import com.google.android.gms.ads.nativead.MediaView;
import com.google.android.gms.ads.nativead.NativeAd;
import com.google.android.gms.ads.nativead.NativeAdOptions;
import com.google.android.gms.ads.nativead.NativeAdView;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@CapacitorPlugin(name = "ReelsNativeAd")
public class ReelsNativeAdPlugin extends Plugin {
    private static final String TAG = "ReelsNativeAd";
    private static final String TEST_NATIVE_VIDEO_UNIT_ID = "ca-app-pub-3940256099942544/1044960115";
    private static final String TEST_NATIVE_ADVANCED_UNIT_ID = "ca-app-pub-3940256099942544/2247696110";

    private static class AdSlotEntry {
        final String slotKey;
        final String adUnitId;
        final boolean testMode;
        NativeAd nativeAd;
        SwipePassthroughContainer container;
        NativeAdView nativeAdView;
        FrameLayout mediaStage;
        FrameLayout mediaCenterBox;
        ImageView ambientBackdropView;
        View ambientDimmer;
        MediaView mediaView;
        ImageView fallbackImageView;
        LinearLayout loadingOverlay;
        LinearLayout noMediaFallbackCard;
        AdChoicesView adChoicesView;
        LinearLayout topRightControls;
        TextView muteToggleButton;
        TextView skipAdButton;
        boolean isMuted = false;
        boolean userToggledMute = false;
        boolean requiresSkip = false;
        boolean skipUnlocked = true;
        boolean skipTriggered = false;
        boolean adPlaybackStarted = false;
        boolean playbackStartedEventEmitted = false;
        boolean countdownStarted = false;
        int skipTotalSeconds = 5;
        int skipRemainingSeconds = 0;
        long countdownStartedAtMs = 0L;
        Runnable skipCountdownRunnable;
        Runnable pendingSwipeLockRunnable;
        Runnable mediaStartFallbackRunnable;
        final List<Runnable> pendingPlayCallbacks = new ArrayList<>();
        boolean videoStarted = false;
        boolean nativeAdBound = false;
        boolean layoutListenerAttached = false;
        boolean mediaListenersAttached = false;
        boolean ambientBackdropPopulated = false;
        float creativeAspectRatio = 0f;
        float lastTranslationYDp = 0f;
        SocialRailHolder socialRail;
        boolean isDestroyed = false;

        AdSlotEntry(String slotKey, String adUnitId, boolean testMode) {
            this.slotKey = slotKey;
            this.adUnitId = adUnitId;
            this.testMode = testMode;
        }
    }

    private static class HeaderHolder {
        FrameLayout root;
        TextView followingTab;
        TextView forYouTab;
        View activeLine;
    }

    private static class SocialRailHolder {
        LinearLayout root;
        SocialIconView likeIcon;
        TextView likeCount;
        TextView commentCount;
        SocialIconView saveIcon;
        TextView saveCount;
        TextView shareCount;
    }

    private final Map<String, AdSlotEntry> loadedSlots = new HashMap<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Runnable> pendingInitCallbacks = new ArrayList<>();
    private FrameLayout viewportClipContainer;
    private HeaderHolder sharedHeaderHolder;
    private String activeSlotKey = null;
    private boolean sdkInitialized = false;
    private boolean sdkInitInProgress = false;
    private Boolean initializedTestMode = null;
    private int currentTopInsetDp = 0;
    private int currentBottomInsetDp = 90;
    private int currentStatusBarInsetDp = 12;
    private int latestVisibilitySeq = -1;

    // Native Instagram-style ViewPager2 vertical feed architecture
    private ReelsPlayerPool sharedPlayerPool;
    private ReelsFeedRootContainer nativeFeedRoot;
    private ViewPager2 forYouPager;
    private ViewPager2 followingPager;
    private ReelsFeedAdapter forYouAdapter;
    private ReelsFeedAdapter followingAdapter;
    private String activeFeedTab = "foryou";
    private boolean nativeFeedModeEnabled = false;
    private boolean nativeFeedVisible = false;
    private boolean nativeFeedBehindWebView = false;
    private boolean suppressPageCallback = false;
    private boolean wasFeedShown = false;
    private String lastActivatedTab = "";
    private int pendingQualityMaxHeightPx = 720;
    private int pendingQualityMaxBitrateBps = 2_800_000;
    private String pendingQualityMode = "auto";
    private boolean pendingQualityForceLowest = false;

    // Native Inbox unread pill rendered above viewportClipContainer so it never gets clipped by the feed
    private InboxUnreadPillView inboxUnreadPillView;
    private boolean inboxPillRequestedVisible = false;
    private int inboxPillComments = 0;
    private int inboxPillLikes = 0;
    private int inboxPillFollows = 0;

    // Native launch skeleton shown immediately after flame splash until first video frame renders
    private InitialFeedSkeletonView initialFeedSkeletonView;
    private boolean initialSkeletonDismissed = false;
    private Runnable initialSkeletonTimeoutRunnable;

    // Native pull-to-refresh white circular badge rendered above viewportClipContainer (never hidden by feed)
    private PullToRefreshCircleView nativePullRefreshView;
    private String nativePullRefreshPhase = "idle";
    private float nativePullRefreshProgress = 0f;
    private int nativePullRefreshTopDp = 68;
    private boolean nativeDragPullActive = false;

    // Native floating toasts rendered above viewportClipContainer (never hidden by feed)
    private LinearLayout nativeSaveToastView;
    private FrameLayout nativeSaveToastThumbBox;
    private ImageView nativeSaveToastThumb;
    private TextView nativeSaveToastText;
    private ReelsFeedModels.SocialIconView nativeSaveToastAction;
    private boolean nativeSaveToastRequested = false;
    private String nativeSaveToastMode = "saved";
    private String nativeSaveToastThumbUrl = "";
    private String nativeSaveToastLastShownKey = "";
    private int nativeSaveToastBottomDp = 98;
    private LinearLayout nativeTopToastView;
    private TextView nativeTopToastText;
    private boolean nativeTopToastRequested = false;
    private String nativeTopToastMessage = "";
    private int nativeTopToastTopDp = 60;

    private int lastActivatedPos = -1;
    private String lastActivatedItemKey = "";
    private int lastSyncedForYouRefreshEpoch = 0;
    private int lastSyncedFollowingRefreshEpoch = 0;
    private String pendingDeferredTopActivationTab = "";

    private boolean isActivityUsable() {
        Activity activity = getActivity();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    private void runOnMainThread(Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            mainHandler.post(task);
        }
    }

    private float getDensity() {
        Context ctx = getActivity() != null ? getActivity() : getContext();
        if (ctx == null) return 1f;
        return ctx.getResources().getDisplayMetrics().density;
    }

    private int dp(float dpValue) {
        return Math.round(dpValue * getDensity());
    }

    private void ensureSdkInitialized(boolean testMode, Runnable onReady, Runnable onError) {
        runOnMainThread(() -> {
            try {
                if (!isActivityUsable()) {
                    onError.run();
                    return;
                }
                if (sdkInitialized && initializedTestMode != null && initializedTestMode == testMode) {
                    onReady.run();
                    return;
                }

                if (initializedTestMode == null || initializedTestMode != testMode) {
                    initializedTestMode = testMode;
                    RequestConfiguration.Builder configBuilder = new RequestConfiguration.Builder();
                    if (testMode) {
                        configBuilder.setTestDeviceIds(Collections.singletonList(AdRequest.DEVICE_ID_EMULATOR));
                    }
                    MobileAds.setRequestConfiguration(configBuilder.build());
                    if (sdkInitialized) {
                        onReady.run();
                        return;
                    }
                }

                pendingInitCallbacks.add(onReady);
                if (sdkInitInProgress) {
                    return;
                }
                sdkInitInProgress = true;

                Context appContext = getActivity().getApplicationContext();
                MobileAds.initialize(appContext, initializationStatus -> runOnMainThread(() -> {
                    sdkInitInProgress = false;
                    sdkInitialized = true;
                    List<Runnable> callbacks = new ArrayList<>(pendingInitCallbacks);
                    pendingInitCallbacks.clear();
                    for (Runnable cb : callbacks) {
                        try {
                            cb.run();
                        } catch (Throwable cbErr) {
                            Log.w(TAG, "Error running MobileAds init callback", cbErr);
                        }
                    }
                }));
            } catch (Throwable err) {
                sdkInitInProgress = false;
                pendingInitCallbacks.clear();
                Log.w(TAG, "MobileAds initialization failed", err);
                onError.run();
            }
        });
    }

    private void updateViewportClipBounds() {
        if (viewportClipContainer == null) return;
        int w = viewportClipContainer.getWidth();
        int h = viewportClipContainer.getHeight();
        if (w <= 0 || h <= 0) return;
        if (currentTopInsetDp <= 0) {
            viewportClipContainer.setClipBounds(null);
            return;
        }
        int clipTopPx = Math.min(h, dp(currentTopInsetDp));
        viewportClipContainer.setClipBounds(new Rect(0, clipTopPx, w, h));
    }

    private FrameLayout ensureViewportContainer(int topInsetDp, int bottomInsetDp) {
        if (!isActivityUsable()) return null;
        View webView = getBridge() != null ? getBridge().getWebView() : null;
        if (webView == null || !(webView.getParent() instanceof ViewGroup)) {
            return null;
        }
        ViewGroup parent = (ViewGroup) webView.getParent();
        currentTopInsetDp = Math.max(0, topInsetDp);
        currentBottomInsetDp = Math.max(0, bottomInsetDp);

        if (viewportClipContainer == null) {
            viewportClipContainer = new FrameLayout(getActivity());
            viewportClipContainer.setClipChildren(true);
            viewportClipContainer.setClipToPadding(true);
            viewportClipContainer.setVisibility(View.GONE);
            viewportClipContainer.setBackgroundColor(Color.TRANSPARENT);
            viewportClipContainer.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> updateViewportClipBounds()
            );
            // Let the parent ViewGroup (CoordinatorLayout in Capacitor) generate its own LayoutParams type
            // to avoid ClassCastException during CoordinatorLayout.onMeasure().
            parent.addView(
                viewportClipContainer,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            );
        }

        // Keep topMargin = 0 so viewportClipContainer shares the exact y=0 origin and height (feedItemHeight)
        // of the underlying WebView FlatList reel page — zero black gap during scroll transitions.
        int desiredBottomPx = dp(currentBottomInsetDp);
        ViewGroup.LayoutParams rawLp = viewportClipContainer.getLayoutParams();
        if (rawLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
            if (
                mlp.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                mlp.height != ViewGroup.LayoutParams.MATCH_PARENT ||
                mlp.topMargin != 0 ||
                mlp.bottomMargin != desiredBottomPx
            ) {
                mlp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                mlp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                mlp.topMargin = 0;
                mlp.bottomMargin = desiredBottomPx;
                viewportClipContainer.setLayoutParams(mlp);
            }
        }
        updateViewportClipBounds();
        if (!nativeFeedBehindWebView) {
            int childCount = parent.getChildCount();
            if (childCount > 0 && parent.getChildAt(childCount - 1) != viewportClipContainer) {
                viewportClipContainer.bringToFront();
            }
        }
        return viewportClipContainer;
    }

    private static String safeTrim(String value) {
        return value != null ? value.trim() : "";
    }

    private void resolveLoadFailure(PluginCall call, String slotKey, String errorMessage) {
        JSObject res = new JSObject();
        res.put("loaded", false);
        res.put("slotKey", slotKey);
        res.put("error", errorMessage != null ? errorMessage : "NativeAd failed");
        call.resolve(res);
    }

    @PluginMethod
    public void preloadSlot(final PluginCall call) {
        final String slotKey = safeTrim(call.getString("slotKey", ""));
        final String rawAdUnitId = safeTrim(call.getString("adUnitId", ""));
        final boolean requestedTestMode = Boolean.TRUE.equals(call.getBoolean("testMode", false));
        final boolean hasRealLiveUnit = !rawAdUnitId.isEmpty() && !rawAdUnitId.startsWith("ca-app-pub-3940256099942544");
        final boolean effectiveTestMode = hasRealLiveUnit ? false : requestedTestMode;
        final boolean allowTestFallback = Boolean.TRUE.equals(
            call.getBoolean("allowTestFallback", requestedTestMode)
        );

        final int adVariantIndex = call.getInt("adVariantIndex", 0);

        if (slotKey.isEmpty()) {
            call.reject("slotKey is required");
            return;
        }

        final String selectedTestUnit = (Math.abs(adVariantIndex) % 2 == 1)
            ? TEST_NATIVE_VIDEO_UNIT_ID
            : TEST_NATIVE_ADVANCED_UNIT_ID;
        final String primaryAdUnitId = !rawAdUnitId.isEmpty()
            ? rawAdUnitId
            : (effectiveTestMode ? selectedTestUnit : "");

        if (primaryAdUnitId.isEmpty()) {
            resolveLoadFailure(call, slotKey, "Missing nativeAdUnitId");
            return;
        }

        if (!isActivityUsable()) {
            resolveLoadFailure(call, slotKey, "Activity unavailable");
            return;
        }

        ensureSdkInitialized(
            effectiveTestMode,
            () -> loadNativeAdInternal(slotKey, primaryAdUnitId, effectiveTestMode, allowTestFallback, adVariantIndex, call),
            () -> resolveLoadFailure(call, slotKey, "MobileAds initialization failed")
        );
    }

    private void loadNativeAdInternal(
        final String slotKey,
        final String adUnitId,
        final boolean testMode,
        final boolean allowTestFallback,
        final int adVariantIndex,
        final PluginCall call
    ) {
        final Activity activity = getActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            resolveLoadFailure(call, slotKey, "Activity unavailable");
            return;
        }
        final boolean[] settled = new boolean[]{false};

        try {
            VideoOptions videoOptions = new VideoOptions.Builder()
                .setStartMuted(false)
                .setCustomControlsRequested(true)
                .build();

            NativeAdOptions adOptions = new NativeAdOptions.Builder()
                .setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT)
                .setMediaAspectRatio(NativeAdOptions.NATIVE_MEDIA_ASPECT_RATIO_ANY)
                .setVideoOptions(videoOptions)
                .build();

            AdLoader adLoader = new AdLoader.Builder(activity, adUnitId)
                .forNativeAd(nativeAd -> runOnMainThread(() -> {
                    if (settled[0] || !isActivityUsable()) {
                        try {
                            nativeAd.destroy();
                        } catch (Throwable ignored) {
                        }
                        if (!settled[0]) {
                            settled[0] = true;
                            resolveLoadFailure(call, slotKey, "Activity unavailable");
                        }
                        return;
                    }
                    settled[0] = true;

                    try {
                        destroySlotInternal(slotKey);
                        AdSlotEntry entry = new AdSlotEntry(slotKey, adUnitId, testMode);
                        entry.nativeAd = nativeAd;
                        loadedSlots.put(slotKey, entry);

                        MediaContent mediaContent = nativeAd.getMediaContent();
                        boolean hasVideo = mediaContent != null && mediaContent.hasVideoContent();
                        boolean hasMainImage = mediaContent != null && mediaContent.getMainImage() != null;
                        List<NativeAd.Image> images = nativeAd.getImages();
                        int imagesCount = images != null ? images.size() : 0;

                        JSObject payload = new JSObject();
                        payload.put("loaded", true);
                        payload.put("slotKey", slotKey);
                        payload.put("adUnitId", adUnitId);
                        payload.put("testMode", testMode);
                        payload.put("hasVideo", hasVideo);
                        payload.put("hasMainImage", hasMainImage);
                        payload.put("imagesCount", imagesCount);
                        payload.put("advertiser", nativeAd.getAdvertiser() != null ? nativeAd.getAdvertiser() : "");
                        payload.put("headline", nativeAd.getHeadline() != null ? nativeAd.getHeadline() : "");
                        payload.put("body", nativeAd.getBody() != null ? nativeAd.getBody() : "");
                        payload.put("callToAction", resolveAdMobCtaLabel(nativeAd));
                        payload.put("store", nativeAd.getStore() != null ? nativeAd.getStore() : "");
                        payload.put("price", nativeAd.getPrice() != null ? nativeAd.getPrice() : "");
                        payload.put("hasIcon", nativeAd.getIcon() != null);

                        notifyListeners("nativeAdLoaded", payload);
                        call.resolve(payload);
                    } catch (Throwable err) {
                        Log.w(TAG, "Error handling loaded NativeAd for " + slotKey, err);
                        try {
                            nativeAd.destroy();
                        } catch (Throwable ignored) {
                        }
                        resolveLoadFailure(call, slotKey, err.getMessage());
                    }
                }))
                .withNativeAdOptions(adOptions)
                .withAdListener(new AdListener() {
                    @Override
                    public void onAdFailedToLoad(LoadAdError loadAdError) {
                        runOnMainThread(() -> {
                            if (settled[0]) return;
                            if (allowTestFallback) {
                                final String preferredTestFallback = (Math.abs(adVariantIndex) % 2 == 1)
                                    ? TEST_NATIVE_VIDEO_UNIT_ID
                                    : TEST_NATIVE_ADVANCED_UNIT_ID;
                                if (!TEST_NATIVE_VIDEO_UNIT_ID.equals(adUnitId) && !TEST_NATIVE_ADVANCED_UNIT_ID.equals(adUnitId)) {
                                    Log.w(TAG, "Primary native ad unit " + adUnitId + " failed (" + loadAdError.getCode() + ": " + loadAdError.getMessage() + "), falling back to Google test native unit " + preferredTestFallback);
                                    ensureSdkInitialized(
                                        true,
                                        () -> loadNativeAdInternal(slotKey, preferredTestFallback, true, true, adVariantIndex, call),
                                        () -> {
                                            if (!settled[0]) {
                                                settled[0] = true;
                                                resolveLoadFailure(call, slotKey, loadAdError.getMessage());
                                            }
                                        }
                                    );
                                    return;
                                }
                                if (TEST_NATIVE_VIDEO_UNIT_ID.equals(adUnitId)) {
                                    Log.w(TAG, "Test video native ad failed (" + loadAdError.getMessage() + "), retrying with standard native test unit");
                                    loadNativeAdInternal(slotKey, TEST_NATIVE_ADVANCED_UNIT_ID, true, false, adVariantIndex, call);
                                    return;
                                }
                                if (TEST_NATIVE_ADVANCED_UNIT_ID.equals(adUnitId)) {
                                    Log.w(TAG, "Standard native test ad failed (" + loadAdError.getMessage() + "), retrying with video native test unit");
                                    loadNativeAdInternal(slotKey, TEST_NATIVE_VIDEO_UNIT_ID, true, false, adVariantIndex, call);
                                    return;
                                }
                            }
                            settled[0] = true;
                            Log.w(TAG, "NativeAd failed to load for " + slotKey + " (" + adUnitId + "): " + loadAdError.getCode() + " / " + loadAdError.getMessage());
                            JSObject errPayload = new JSObject();
                            errPayload.put("loaded", false);
                            errPayload.put("slotKey", slotKey);
                            errPayload.put("errorCode", loadAdError.getCode());
                            errPayload.put("error", loadAdError.getMessage());
                            notifyListeners("nativeAdFailed", errPayload);
                            call.resolve(errPayload);
                        });
                    }

                    @Override
                    public void onAdImpression() {
                        JSObject ev = new JSObject();
                        ev.put("slotKey", slotKey);
                        notifyListeners("nativeAdImpression", ev);
                    }

                    @Override
                    public void onAdClicked() {
                        JSObject ev = new JSObject();
                        ev.put("slotKey", slotKey);
                        notifyListeners("nativeAdClicked", ev);
                    }

                    @Override
                    public void onAdOpened() {
                        JSObject ev = new JSObject();
                        ev.put("slotKey", slotKey);
                        notifyListeners("nativeAdOpened", ev);
                    }
                })
                .build();

            adLoader.loadAd(new AdRequest.Builder().build());
        } catch (Throwable err) {
            if (!settled[0]) {
                settled[0] = true;
                Log.w(TAG, "AdLoader crashed while loading " + slotKey, err);
                resolveLoadFailure(call, slotKey, err.getMessage());
            }
        }
    }

    @PluginMethod
    public void showSlot(final PluginCall call) {
        final String slotKey = safeTrim(call.getString("slotKey", ""));
        final int topInsetDp = call.getInt("topInsetDp", 0);
        final int bottomInsetDp = call.getInt("bottomInsetDp", 90);
        final int statusBarInsetDp = Math.max(12, call.getInt("statusBarInsetDp", 12));
        final float translationYDp = call.getFloat("translationYDp", 0f);
        final JSObject socialState = call.getObject("socialState", new JSObject());
        final boolean requiresSkip = Boolean.TRUE.equals(call.getBoolean("requiresSkip", false));
        final int skipDelaySeconds = Math.max(1, call.getInt("skipDelaySeconds", 5));
        final String activeTab = safeTrim(call.getString("activeTab", "foryou"));
        final int seq = call.getInt("seq", -1);

        if (!isActivityUsable()) {
            JSObject res = new JSObject();
            res.put("shown", false);
            call.resolve(res);
            return;
        }

        runOnMainThread(() -> {
            try {
                if (!isActivityUsable()) {
                    JSObject res = new JSObject();
                    res.put("shown", false);
                    call.resolve(res);
                    return;
                }

                // Drop stale showSlot commands queued before a newer scroll/hide call
                if (seq >= 0 && seq < latestVisibilitySeq) {
                    JSObject res = new JSObject();
                    res.put("shown", false);
                    res.put("reason", "stale");
                    call.resolve(res);
                    return;
                }
                if (seq >= 0) {
                    latestVisibilitySeq = seq;
                }

                AdSlotEntry entry = loadedSlots.get(slotKey);
                if (entry == null || entry.nativeAd == null || entry.isDestroyed) {
                    hideAllInternal();
                    JSObject res = new JSObject();
                    res.put("shown", false);
                    res.put("reason", "missing");
                    call.resolve(res);
                    return;
                }

                currentStatusBarInsetDp = statusBarInsetDp;
                FrameLayout clip = ensureViewportContainer(topInsetDp, bottomInsetDp);
                if (clip == null) {
                    JSObject res = new JSObject();
                    res.put("shown", false);
                    call.resolve(res);
                    return;
                }

                if (entry.container == null) {
                    buildNativeAdView(entry);
                }
                if (entry.container == null) {
                    JSObject res = new JSObject();
                    res.put("shown", false);
                    call.resolve(res);
                    return;
                }

                for (AdSlotEntry other : loadedSlots.values()) {
                    if (other != entry) {
                        cancelSkipCountdown(other);
                        if (other.container != null) {
                            other.container.setVisibility(View.GONE);
                        }
                    }
                }

                boolean attachedNow = false;
                if (entry.container.getParent() != clip) {
                    if (entry.container.getParent() instanceof ViewGroup) {
                        ((ViewGroup) entry.container.getParent()).removeView(entry.container);
                    }
                    clip.addView(entry.container, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    ));
                    attachedNow = true;
                }

                boolean useTopClipOffset = currentTopInsetDp > 0;
                entry.container.setHeaderPassThroughPx(useTopClipOffset ? dp(currentTopInsetDp) : 0);
                if (entry.adChoicesView != null && entry.adChoicesView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams acLp = (FrameLayout.LayoutParams) entry.adChoicesView.getLayoutParams();
                    int desiredAcTop = useTopClipOffset ? dp(currentTopInsetDp + 8) : dp(48);
                    if (acLp.topMargin != desiredAcTop) {
                        acLp.topMargin = desiredAcTop;
                        entry.adChoicesView.setLayoutParams(acLp);
                    }
                }

                applySocialStateToHolder(entry.socialRail, socialState);
                if (entry.topRightControls != null) {
                    if (entry.topRightControls.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                        FrameLayout.LayoutParams ctrlLp = (FrameLayout.LayoutParams) entry.topRightControls.getLayoutParams();
                        int desiredControlsTopMargin = useTopClipOffset
                            ? dp(Math.max(currentTopInsetDp + 10, currentStatusBarInsetDp + 52))
                            : dp(Math.max(72, currentStatusBarInsetDp + 52));
                        if (ctrlLp.topMargin != desiredControlsTopMargin) {
                            ctrlLp.topMargin = desiredControlsTopMargin;
                            entry.topRightControls.setLayoutParams(ctrlLp);
                        }
                    }
                    entry.topRightControls.setVisibility(View.VISIBLE);
                    entry.topRightControls.bringToFront();
                }
                boolean wasHidden = entry.container.getVisibility() != View.VISIBLE;
                boolean isAlreadyActiveVisible = !wasHidden && slotKey.equals(activeSlotKey);
                // Avoid snapping an already-scrolling native ad back to a stale offset from showSlot
                float effectiveShowTranslationY = Math.abs(translationYDp) <= 1.5f ? 0f : translationYDp;
                if (!isAlreadyActiveVisible || effectiveShowTranslationY == 0f) {
                    entry.lastTranslationYDp = effectiveShowTranslationY;
                    entry.container.setTranslationY(effectiveShowTranslationY * getDensity());
                }
                if (Math.abs(effectiveShowTranslationY) > 2f) {
                    if (entry.pendingSwipeLockRunnable != null) {
                        mainHandler.removeCallbacks(entry.pendingSwipeLockRunnable);
                        entry.pendingSwipeLockRunnable = null;
                    }
                    entry.container.setSwipeLocked(false);
                }
                entry.container.setVisibility(View.VISIBLE);

                // When viewportClipContainer is clipped below WebView's real topMenuContainer (topInsetDp > 0),
                // let WebView render the authentic Following | For You | Search header directly so it never changes or jumps.
                if (useTopClipOffset) {
                    if (sharedHeaderHolder != null && sharedHeaderHolder.root != null) {
                        sharedHeaderHolder.root.setVisibility(View.GONE);
                    }
                } else {
                    HeaderHolder sharedHeader = ensureSharedHeader(clip);
                    if (sharedHeader != null) {
                        applyHeaderState(sharedHeader, "following".equalsIgnoreCase(activeTab));
                        sharedHeader.root.setTranslationY(0f);
                        sharedHeader.root.setVisibility(View.VISIBLE);
                        sharedHeader.root.bringToFront();
                    }
                }

                clip.setVisibility(View.VISIBLE);
                clip.bringToFront();
                activeSlotKey = slotKey;
                entry.skipTriggered = false;
                configureSkipStateForSlot(entry, requiresSkip, skipDelaySeconds);

                // Bind NativeAd AFTER container is attached, visible, and measured with non-zero size
                Runnable bindTask = () -> {
                    if (!entry.isDestroyed && slotKey.equals(activeSlotKey) && isActivityUsable()) {
                        bindOrRefreshNativeMedia(entry);
                    }
                };
                if (entry.container.getWidth() > 0 && entry.container.getHeight() > 0) {
                    if (attachedNow || wasHidden || !entry.nativeAdBound) {
                        entry.container.post(bindTask);
                    } else {
                        resumeSlotVideo(entry);
                    }
                } else if (!entry.layoutListenerAttached) {
                    entry.layoutListenerAttached = true;
                    entry.container.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                        @Override
                        public void onLayoutChange(
                            View v,
                            int left,
                            int top,
                            int right,
                            int bottom,
                            int oldLeft,
                            int oldTop,
                            int oldRight,
                            int oldBottom
                        ) {
                            if ((right - left) > 0 && (bottom - top) > 0) {
                                v.removeOnLayoutChangeListener(this);
                                entry.layoutListenerAttached = false;
                                v.post(bindTask);
                            }
                        }
                    });
                }

                JSObject res = new JSObject();
                res.put("shown", true);
                call.resolve(res);
            } catch (Throwable err) {
                Log.w(TAG, "showSlot failed for " + slotKey, err);
                JSObject res = new JSObject();
                res.put("shown", false);
                call.resolve(res);
            }
        });
    }

    @PluginMethod
    public void updateSlotPosition(final PluginCall call) {
        final String slotKey = safeTrim(call.getString("slotKey", ""));
        final float translationYDp = call.getFloat("translationYDp", 0f);
        final boolean visible = Boolean.TRUE.equals(call.getBoolean("visible", true));
        final int topInsetDp = call.getInt("topInsetDp", -1);
        final int bottomInsetDp = call.getInt("bottomInsetDp", -1);
        final int statusBarInsetDp = call.getInt("statusBarInsetDp", -1);
        final JSObject socialState = call.getObject("socialState", null);
        final int seq = call.getInt("seq", -1);

        if (!isActivityUsable()) {
            call.resolve();
            return;
        }

        runOnMainThread(() -> {
            try {
                if (seq >= 0 && seq < latestVisibilitySeq) {
                    call.resolve();
                    return;
                }
                if (seq >= 0) {
                    latestVisibilitySeq = seq;
                }
                AdSlotEntry entry = loadedSlots.get(slotKey);
                if (entry == null || entry.nativeAd == null || entry.isDestroyed) {
                    call.resolve();
                    return;
                }
                if (!visible) {
                    entry.lastTranslationYDp = translationYDp;
                    if (entry.container != null) {
                        entry.container.setSwipeLocked(false);
                        entry.container.setVisibility(View.GONE);
                    }
                    pauseSlotVideo(entry);
                    if (viewportClipContainer != null && (activeSlotKey == null || slotKey.equals(activeSlotKey))) {
                        boolean anyVisible = false;
                        for (AdSlotEntry other : loadedSlots.values()) {
                            if (other.container != null && other.container.getVisibility() == View.VISIBLE) {
                                anyVisible = true;
                                break;
                            }
                        }
                        if (!anyVisible) {
                            viewportClipContainer.setVisibility(View.GONE);
                        }
                    }
                    call.resolve();
                    return;
                }

                if (statusBarInsetDp >= 12) {
                    currentStatusBarInsetDp = statusBarInsetDp;
                }
                int effTop = topInsetDp >= 0 ? topInsetDp : currentTopInsetDp;
                int effBottom = bottomInsetDp >= 0 ? bottomInsetDp : currentBottomInsetDp;

                // Ultra-fast GPU scroll path when already attached, visible, and viewport insets unchanged
                if (
                    viewportClipContainer != null &&
                    viewportClipContainer.getVisibility() == View.VISIBLE &&
                    entry.container != null &&
                    entry.container.getParent() == viewportClipContainer &&
                    entry.container.getVisibility() == View.VISIBLE &&
                    slotKey.equals(activeSlotKey) &&
                    effTop == currentTopInsetDp &&
                    effBottom == currentBottomInsetDp
                ) {
                    if (socialState != null && entry.socialRail != null) {
                        applySocialStateToHolder(entry.socialRail, socialState);
                    }
                    float snappedTranslationY = Math.abs(translationYDp) <= 1.5f ? 0f : translationYDp;
                    entry.lastTranslationYDp = snappedTranslationY;
                    if (Math.abs(snappedTranslationY) > 2f) {
                        if (entry.pendingSwipeLockRunnable != null) {
                            mainHandler.removeCallbacks(entry.pendingSwipeLockRunnable);
                            entry.pendingSwipeLockRunnable = null;
                        }
                        entry.container.setSwipeLocked(false);
                    }
                    entry.container.setTranslationY(snappedTranslationY * getDensity());
                    call.resolve();
                    return;
                }

                FrameLayout clip = ensureViewportContainer(effTop, effBottom);
                if (clip == null) {
                    call.resolve();
                    return;
                }

                if (entry.container == null) {
                    buildNativeAdView(entry);
                }
                if (entry.container == null) {
                    call.resolve();
                    return;
                }

                for (AdSlotEntry other : loadedSlots.values()) {
                    if (other != entry) {
                        cancelSkipCountdown(other);
                        if (other.container != null && other.container.getVisibility() == View.VISIBLE) {
                            pauseSlotVideo(other);
                            other.container.setVisibility(View.GONE);
                        }
                    }
                }

                if (entry.container.getParent() != clip) {
                    if (entry.container.getParent() instanceof ViewGroup) {
                        ((ViewGroup) entry.container.getParent()).removeView(entry.container);
                    }
                    clip.addView(entry.container, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    ));
                }

                boolean useTopClipOffset = currentTopInsetDp > 0;
                entry.container.setHeaderPassThroughPx(useTopClipOffset ? dp(currentTopInsetDp) : 0);
                if (entry.adChoicesView != null && entry.adChoicesView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams acLp = (FrameLayout.LayoutParams) entry.adChoicesView.getLayoutParams();
                    int desiredAcTop = useTopClipOffset ? dp(currentTopInsetDp + 8) : dp(48);
                    if (acLp.topMargin != desiredAcTop) {
                        acLp.topMargin = desiredAcTop;
                        entry.adChoicesView.setLayoutParams(acLp);
                    }
                }
                if (entry.topRightControls != null && entry.topRightControls.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams ctrlLp = (FrameLayout.LayoutParams) entry.topRightControls.getLayoutParams();
                    int desiredCtrlTop = useTopClipOffset
                        ? dp(Math.max(currentTopInsetDp + 10, currentStatusBarInsetDp + 52))
                        : dp(Math.max(72, currentStatusBarInsetDp + 52));
                    if (ctrlLp.topMargin != desiredCtrlTop) {
                        ctrlLp.topMargin = desiredCtrlTop;
                        entry.topRightControls.setLayoutParams(ctrlLp);
                    }
                }
                if (socialState != null && entry.socialRail != null) {
                    applySocialStateToHolder(entry.socialRail, socialState);
                }

                boolean wasHidden = entry.container.getVisibility() != View.VISIBLE
                    || clip.getVisibility() != View.VISIBLE;
                float snappedTranslationY = Math.abs(translationYDp) <= 1.5f ? 0f : translationYDp;
                entry.lastTranslationYDp = snappedTranslationY;
                if (Math.abs(snappedTranslationY) > 2f) {
                    if (entry.pendingSwipeLockRunnable != null) {
                        mainHandler.removeCallbacks(entry.pendingSwipeLockRunnable);
                        entry.pendingSwipeLockRunnable = null;
                    }
                    entry.container.setSwipeLocked(false);
                }
                entry.container.setTranslationY(snappedTranslationY * getDensity());
                if (entry.container.getVisibility() != View.VISIBLE) {
                    entry.container.setVisibility(View.VISIBLE);
                }
                if (useTopClipOffset) {
                    if (sharedHeaderHolder != null && sharedHeaderHolder.root != null && sharedHeaderHolder.root.getVisibility() != View.GONE) {
                        sharedHeaderHolder.root.setVisibility(View.GONE);
                    }
                } else if (sharedHeaderHolder != null && sharedHeaderHolder.root != null) {
                    sharedHeaderHolder.root.setTranslationY(0f);
                    if (sharedHeaderHolder.root.getVisibility() != View.VISIBLE) {
                        sharedHeaderHolder.root.setVisibility(View.VISIBLE);
                        sharedHeaderHolder.root.bringToFront();
                    }
                }
                if (clip.getVisibility() != View.VISIBLE) {
                    clip.setVisibility(View.VISIBLE);
                }

                if (wasHidden) {
                    activeSlotKey = slotKey;
                    if (!entry.nativeAdBound) {
                        Runnable bindTask = () -> {
                            if (!entry.isDestroyed && slotKey.equals(activeSlotKey) && isActivityUsable()) {
                                bindOrRefreshNativeMedia(entry);
                            }
                        };
                        if (entry.container.getWidth() > 0 && entry.container.getHeight() > 0) {
                            entry.container.post(bindTask);
                        } else if (!entry.layoutListenerAttached) {
                            entry.layoutListenerAttached = true;
                            entry.container.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                                @Override
                                public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                                    if ((r - l) > 0 && (b - t) > 0) {
                                        v.removeOnLayoutChangeListener(this);
                                        entry.layoutListenerAttached = false;
                                        v.post(bindTask);
                                    }
                                }
                            });
                        }
                    } else {
                        resumeSlotVideo(entry);
                    }
                }
            } catch (Throwable err) {
                Log.w(TAG, "updateSlotPosition failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void updateSocialState(final PluginCall call) {
        final String slotKey = safeTrim(call.getString("slotKey", ""));
        final JSObject socialState = call.getObject("socialState", new JSObject());
        if (!isActivityUsable()) {
            call.resolve();
            return;
        }
        runOnMainThread(() -> {
            try {
                AdSlotEntry entry = loadedSlots.get(slotKey);
                if (entry != null && entry.socialRail != null) {
                    applySocialStateToHolder(entry.socialRail, socialState);
                }
            } catch (Throwable err) {
                Log.w(TAG, "updateSocialState failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void hideAll(final PluginCall call) {
        final int seq = call.getInt("seq", -1);
        if (!isActivityUsable()) {
            call.resolve();
            return;
        }
        runOnMainThread(() -> {
            try {
                if (seq >= 0 && seq < latestVisibilitySeq) {
                    call.resolve();
                    return;
                }
                if (seq >= 0) {
                    latestVisibilitySeq = seq;
                }
                hideAllInternal();
            } catch (Throwable err) {
                Log.w(TAG, "hideAll failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void destroySlot(final PluginCall call) {
        final String slotKey = safeTrim(call.getString("slotKey", ""));
        if (!isActivityUsable()) {
            call.resolve();
            return;
        }
        runOnMainThread(() -> {
            try {
                destroySlotInternal(slotKey);
            } catch (Throwable err) {
                Log.w(TAG, "destroySlot failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void destroyAll(final PluginCall call) {
        if (!isActivityUsable()) {
            call.resolve();
            return;
        }
        runOnMainThread(() -> {
            try {
                destroyAllInternal();
            } catch (Throwable err) {
                Log.w(TAG, "destroyAll failed", err);
            }
            call.resolve();
        });
    }

    private void cancelSkipCountdown(AdSlotEntry entry) {
        if (entry == null) return;
        if (entry.skipCountdownRunnable != null) {
            mainHandler.removeCallbacks(entry.skipCountdownRunnable);
            entry.skipCountdownRunnable = null;
        }
        if (entry.pendingSwipeLockRunnable != null) {
            mainHandler.removeCallbacks(entry.pendingSwipeLockRunnable);
            entry.pendingSwipeLockRunnable = null;
        }
        if (entry.container != null) {
            entry.container.setSwipeLocked(false);
        }
        updatePagerUserInputEnabled();
    }

    private void updateSkipButtonAppearance(AdSlotEntry entry) {
        if (entry == null || entry.skipAdButton == null) return;
        if (!entry.requiresSkip || (!entry.adPlaybackStarted && !entry.skipUnlocked)) {
            entry.skipAdButton.setVisibility(View.GONE);
            return;
        }
        entry.skipAdButton.setVisibility(View.VISIBLE);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        if (entry.skipUnlocked) {
            entry.skipAdButton.setText("Skip Ad ›|");
            entry.skipAdButton.setTextColor(Color.WHITE);
            entry.skipAdButton.setClickable(true);
            bg.setColor(Color.argb(185, 0, 0, 0));
            bg.setStroke(dp(1), Color.argb(210, 255, 255, 255));
        } else {
            int displaySec = Math.max(1, entry.skipRemainingSeconds);
            entry.skipAdButton.setText("Ad · " + displaySec + "s");
            entry.skipAdButton.setTextColor(Color.argb(245, 255, 255, 255));
            entry.skipAdButton.setClickable(false);
            bg.setColor(Color.argb(150, 0, 0, 0));
            bg.setStroke(dp(1), Color.argb(120, 255, 255, 255));
        }
        entry.skipAdButton.setBackground(bg);
    }

    private void ensureSkipCountdownTicking(final AdSlotEntry entry) {
        if (entry == null || entry.isDestroyed || !entry.requiresSkip || entry.skipUnlocked || !entry.adPlaybackStarted) {
            return;
        }
        if (entry.skipCountdownRunnable != null) {
            // Already ticking cleanly — never reset or restart on re-renders!
            updateSkipButtonAppearance(entry);
            updatePagerUserInputEnabled();
            return;
        }
        if (!entry.countdownStarted || entry.countdownStartedAtMs <= 0L) {
            entry.countdownStarted = true;
            entry.countdownStartedAtMs = android.os.SystemClock.elapsedRealtime();
            entry.skipRemainingSeconds = Math.max(1, entry.skipTotalSeconds);
        } else {
            long elapsedMs = Math.max(0L, android.os.SystemClock.elapsedRealtime() - entry.countdownStartedAtMs);
            int remaining = (int) Math.ceil((entry.skipTotalSeconds * 1000L - elapsedMs) / 1000.0);
            if (remaining <= 0) {
                entry.skipRemainingSeconds = 0;
                entry.skipUnlocked = true;
                if (entry.container != null) {
                    entry.container.setSwipeLocked(false);
                }
                updatePagerUserInputEnabled();
                updateSkipButtonAppearance(entry);
                emitSkipUnlocked(entry.slotKey);
                return;
            }
            entry.skipRemainingSeconds = remaining;
        }

        if (entry.container != null && Math.abs(entry.lastTranslationYDp) <= 3f) {
            entry.container.setSwipeLocked(true);
        }
        updatePagerUserInputEnabled();
        if (entry.topRightControls != null) {
            entry.topRightControls.setVisibility(View.VISIBLE);
            entry.topRightControls.bringToFront();
        }
        updateSkipButtonAppearance(entry);

        entry.skipCountdownRunnable = new Runnable() {
            @Override
            public void run() {
                if (entry.isDestroyed || !entry.slotKey.equals(activeSlotKey)) {
                    entry.skipCountdownRunnable = null;
                    updatePagerUserInputEnabled();
                    return;
                }
                long elapsedMs = Math.max(0L, android.os.SystemClock.elapsedRealtime() - entry.countdownStartedAtMs);
                int remaining = (int) Math.ceil((entry.skipTotalSeconds * 1000L - elapsedMs) / 1000.0);
                if (remaining <= 0) {
                    entry.skipRemainingSeconds = 0;
                    entry.skipUnlocked = true;
                    entry.skipCountdownRunnable = null;
                    if (entry.container != null) {
                        entry.container.setSwipeLocked(false);
                    }
                    updatePagerUserInputEnabled();
                    updateSkipButtonAppearance(entry);
                    emitSkipUnlocked(entry.slotKey);
                    return;
                }
                entry.skipRemainingSeconds = remaining;
                updateSkipButtonAppearance(entry);
                long nextTickDelay = 1000L - (elapsedMs % 1000L);
                mainHandler.postDelayed(this, Math.max(250L, Math.min(1000L, nextTickDelay)));
            }
        };
        long elapsedMs = Math.max(0L, android.os.SystemClock.elapsedRealtime() - entry.countdownStartedAtMs);
        long firstTickDelay = 1000L - (elapsedMs % 1000L);
        mainHandler.postDelayed(entry.skipCountdownRunnable, Math.max(250L, Math.min(1000L, firstTickDelay)));
    }

    private void notifyAdPlaybackStarted(final AdSlotEntry entry) {
        if (entry == null || entry.isDestroyed || !isActivityUsable()) return;
        if (entry.mediaStartFallbackRunnable != null) {
            mainHandler.removeCallbacks(entry.mediaStartFallbackRunnable);
            entry.mediaStartFallbackRunnable = null;
        }
        if (!entry.adPlaybackStarted) {
            entry.adPlaybackStarted = true;
        }
        if (!entry.slotKey.equals(activeSlotKey)) {
            return;
        }
        if (!entry.playbackStartedEventEmitted) {
            entry.playbackStartedEventEmitted = true;
            emitPlaybackStarted(entry.slotKey);
        }
        if (entry.requiresSkip && !entry.skipUnlocked) {
            ensureSkipCountdownTicking(entry);
        } else {
            if (entry.container != null) {
                entry.container.setSwipeLocked(false);
            }
            updatePagerUserInputEnabled();
            updateSkipButtonAppearance(entry);
        }
    }

    private void configureSkipStateForSlot(final AdSlotEntry entry, boolean requiresSkip, int skipDelaySeconds) {
        if (entry == null) return;

        if (!requiresSkip) {
            cancelSkipCountdown(entry);
            entry.requiresSkip = false;
            entry.skipUnlocked = true;
            entry.skipRemainingSeconds = 0;
            if (entry.container != null) {
                entry.container.setSwipeLocked(false);
            }
            updateSkipButtonAppearance(entry);
            return;
        }

        if (!entry.requiresSkip) {
            entry.requiresSkip = true;
            entry.skipUnlocked = false;
            entry.skipTotalSeconds = Math.max(1, skipDelaySeconds);
            entry.skipRemainingSeconds = entry.skipTotalSeconds;
        } else {
            entry.skipTotalSeconds = Math.max(1, skipDelaySeconds);
        }

        if (entry.skipUnlocked) {
            if (entry.container != null) {
                entry.container.setSwipeLocked(false);
            }
            updateSkipButtonAppearance(entry);
            return;
        }

        if (entry.topRightControls != null) {
            entry.topRightControls.setVisibility(View.VISIBLE);
            entry.topRightControls.bringToFront();
        }

        if (!entry.adPlaybackStarted) {
            // Never lock scrolling or start the 5s countdown while the ad creative is still loading
            if (entry.container != null) {
                entry.container.setSwipeLocked(false);
            }
            updateSkipButtonAppearance(entry);
            return;
        }

        if (!entry.playbackStartedEventEmitted) {
            entry.playbackStartedEventEmitted = true;
            emitPlaybackStarted(entry.slotKey);
        }
        ensureSkipCountdownTicking(entry);
    }

    private void cancelPendingPlayCallbacks(AdSlotEntry entry) {
        if (entry == null) return;
        for (Runnable r : entry.pendingPlayCallbacks) {
            mainHandler.removeCallbacks(r);
        }
        entry.pendingPlayCallbacks.clear();
        if (entry.mediaStartFallbackRunnable != null) {
            mainHandler.removeCallbacks(entry.mediaStartFallbackRunnable);
            entry.mediaStartFallbackRunnable = null;
        }
    }

    private void pauseSlotVideo(AdSlotEntry entry) {
        if (entry == null) return;
        cancelPendingPlayCallbacks(entry);
        try {
            MediaContent mc = entry.nativeAd != null ? entry.nativeAd.getMediaContent() : null;
            if (mc != null && mc.hasVideoContent() && mc.getVideoController() != null) {
                mc.getVideoController().pause();
            }
        } catch (Throwable ignored) {
        }
    }

    private void resumeSlotVideo(AdSlotEntry entry) {
        if (entry == null || entry.isDestroyed || entry.nativeAd == null) return;
        try {
            MediaContent mc = entry.nativeAd.getMediaContent();
            if (mc != null && mc.hasVideoContent() && mc.getVideoController() != null) {
                VideoController vc = mc.getVideoController();
                vc.mute(entry.isMuted);
                vc.play();
            }
        } catch (Throwable ignored) {
        }
    }

    private void hideAllInternal() {
        boolean keepNativeFeedRunning = nativeFeedModeEnabled && nativeFeedVisible;
        if (!keepNativeFeedRunning) {
            activeSlotKey = null;
        }
        for (AdSlotEntry entry : loadedSlots.values()) {
            if (keepNativeFeedRunning && entry.slotKey.equals(activeSlotKey)) {
                continue;
            }
            cancelSkipCountdown(entry);
            pauseSlotVideo(entry);
            if (!nativeFeedModeEnabled && entry.container != null) {
                entry.container.setVisibility(View.GONE);
            }
        }
        if (sharedPlayerPool != null && !keepNativeFeedRunning) {
            sharedPlayerPool.pauseAll();
        }
        if (!nativeFeedModeEnabled && viewportClipContainer != null) {
            viewportClipContainer.setVisibility(View.GONE);
        }
        updatePagerUserInputEnabled();
    }

    private void destroySlotInternal(String slotKey) {
        AdSlotEntry removed = loadedSlots.remove(slotKey);
        if (removed == null) return;
        removed.isDestroyed = true;
        cancelSkipCountdown(removed);
        cancelPendingPlayCallbacks(removed);
        if (slotKey.equals(activeSlotKey)) {
            activeSlotKey = null;
            if (!nativeFeedModeEnabled && viewportClipContainer != null) {
                viewportClipContainer.setVisibility(View.GONE);
            }
        }
        try {
            if (removed.ambientBackdropView != null) {
                removed.ambientBackdropView.setImageDrawable(null);
            }
            if (removed.fallbackImageView != null) {
                removed.fallbackImageView.setImageDrawable(null);
            }
            if (removed.container != null && removed.container.getParent() instanceof ViewGroup) {
                ((ViewGroup) removed.container.getParent()).removeView(removed.container);
            }
            if (removed.nativeAdView != null) {
                removed.nativeAdView.destroy();
            }
            if (removed.nativeAd != null) {
                removed.nativeAd.destroy();
            }
        } catch (Throwable err) {
            Log.w(TAG, "Error destroying slot " + slotKey, err);
        }
        updatePagerUserInputEnabled();
    }

    private void destroyAllInternal() {
        activeSlotKey = null;
        for (String key : new ArrayList<>(loadedSlots.keySet())) {
            destroySlotInternal(key);
        }
        if (sharedHeaderHolder != null && sharedHeaderHolder.root != null) {
            if (sharedHeaderHolder.root.getParent() instanceof ViewGroup) {
                ((ViewGroup) sharedHeaderHolder.root.getParent()).removeView(sharedHeaderHolder.root);
            }
            sharedHeaderHolder = null;
        }
        if (inboxUnreadPillView != null) {
            if (inboxUnreadPillView.getParent() instanceof ViewGroup) {
                ((ViewGroup) inboxUnreadPillView.getParent()).removeView(inboxUnreadPillView);
            }
            inboxUnreadPillView = null;
        }
        if (initialSkeletonTimeoutRunnable != null) {
            mainHandler.removeCallbacks(initialSkeletonTimeoutRunnable);
            initialSkeletonTimeoutRunnable = null;
        }
        if (initialFeedSkeletonView != null) {
            if (initialFeedSkeletonView.getParent() instanceof ViewGroup) {
                ((ViewGroup) initialFeedSkeletonView.getParent()).removeView(initialFeedSkeletonView);
            }
            initialFeedSkeletonView = null;
        }
        if (nativePullRefreshView != null) {
            if (nativePullRefreshView.getParent() instanceof ViewGroup) {
                ((ViewGroup) nativePullRefreshView.getParent()).removeView(nativePullRefreshView);
            }
            nativePullRefreshView = null;
        }
        if (nativeSaveToastView != null) {
            if (nativeSaveToastView.getParent() instanceof ViewGroup) {
                ((ViewGroup) nativeSaveToastView.getParent()).removeView(nativeSaveToastView);
            }
            nativeSaveToastView = null;
            nativeSaveToastThumbBox = null;
            nativeSaveToastThumb = null;
            nativeSaveToastText = null;
            nativeSaveToastAction = null;
        }
        if (nativeTopToastView != null) {
            if (nativeTopToastView.getParent() instanceof ViewGroup) {
                ((ViewGroup) nativeTopToastView.getParent()).removeView(nativeTopToastView);
            }
            nativeTopToastView = null;
            nativeTopToastText = null;
        }
        if (!nativeFeedModeEnabled && viewportClipContainer != null) {
            viewportClipContainer.setVisibility(View.GONE);
        }
    }

    private static Drawable cloneDrawable(Context context, Drawable source) {
        if (source == null) return null;
        try {
            Drawable.ConstantState state = source.getConstantState();
            if (state != null) {
                return state.newDrawable(context != null ? context.getResources() : null).mutate();
            }
        } catch (Throwable ignored) {
        }
        return source;
    }

    private static Drawable extractRealAdImageDrawable(NativeAd nativeAd) {
        if (nativeAd == null) return null;
        MediaContent mc = nativeAd.getMediaContent();
        if (mc != null && mc.getMainImage() != null) {
            return mc.getMainImage();
        }
        List<NativeAd.Image> images = nativeAd.getImages();
        if (images != null) {
            for (NativeAd.Image img : images) {
                if (img != null && img.getDrawable() != null) {
                    return img.getDrawable();
                }
            }
        }
        return null;
    }

    private float resolveCreativeAspectRatio(MediaContent mc, Drawable fallback) {
        try {
            if (mc != null && mc.getAspectRatio() > 0.1f) {
                return mc.getAspectRatio();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (fallback != null && fallback.getIntrinsicWidth() > 0 && fallback.getIntrinsicHeight() > 0) {
                return fallback.getIntrinsicWidth() / (float) fallback.getIntrinsicHeight();
            }
        } catch (Throwable ignored) {
        }
        return 0f;
    }

    private static Bitmap drawableToTinyBitmap(Drawable drawable, int targetW, int targetH) {
        if (drawable == null || targetW <= 0 || targetH <= 0) return null;
        try {
            Bitmap bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            drawable.setBounds(0, 0, targetW, targetH);
            drawable.draw(canvas);
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap fastBoxBlurBitmap(Bitmap source, int radius) {
        if (source == null || radius < 1) return source;
        try {
            int w = source.getWidth();
            int h = source.getHeight();
            if (w <= 1 || h <= 1) return source;
            int[] pix = new int[w * h];
            int[] tmp = new int[w * h];
            source.getPixels(pix, 0, w, 0, 0, w, h);

            for (int pass = 0; pass < 2; pass++) {
                // Horizontal pass
                for (int y = 0; y < h; y++) {
                    int rowOffset = y * w;
                    for (int x = 0; x < w; x++) {
                        int rSum = 0, gSum = 0, bSum = 0, count = 0;
                        int start = Math.max(0, x - radius);
                        int end = Math.min(w - 1, x + radius);
                        for (int kx = start; kx <= end; kx++) {
                            int c = pix[rowOffset + kx];
                            rSum += (c >> 16) & 0xFF;
                            gSum += (c >> 8) & 0xFF;
                            bSum += c & 0xFF;
                            count++;
                        }
                        tmp[rowOffset + x] = (0xFF << 24) | ((rSum / count) << 16) | ((gSum / count) << 8) | (bSum / count);
                    }
                }
                // Vertical pass
                for (int x = 0; x < w; x++) {
                    for (int y = 0; y < h; y++) {
                        int rSum = 0, gSum = 0, bSum = 0, count = 0;
                        int start = Math.max(0, y - radius);
                        int end = Math.min(h - 1, y + radius);
                        for (int ky = start; ky <= end; ky++) {
                            int c = tmp[ky * w + x];
                            rSum += (c >> 16) & 0xFF;
                            gSum += (c >> 8) & 0xFF;
                            bSum += c & 0xFF;
                            count++;
                        }
                        pix[y * w + x] = (0xFF << 24) | ((rSum / count) << 16) | ((gSum / count) << 8) | (bSum / count);
                    }
                }
            }

            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            out.setPixels(pix, 0, w, 0, 0, w, h);
            return out;
        } catch (Throwable ignored) {
            return source;
        }
    }

    private void updateAmbientBackdropFromBitmap(AdSlotEntry entry, Bitmap rawBitmap, boolean isRealVideoOrMedia) {
        if (entry == null || entry.ambientBackdropView == null || rawBitmap == null || !isActivityUsable()) {
            return;
        }
        try {
            Bitmap scaled = Bitmap.createScaledBitmap(rawBitmap, 48, 48, true);
            Bitmap blurred = fastBoxBlurBitmap(scaled, 4);
            entry.ambientBackdropView.setImageDrawable(new BitmapDrawable(getActivity().getResources(), blurred));
            entry.ambientBackdropView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            entry.ambientBackdropView.setAlpha(0.92f);
            if (isRealVideoOrMedia) {
                entry.ambientBackdropPopulated = true;
            }
        } catch (Throwable ignored) {
        }
    }

    private void updateAmbientBackdropFromDrawable(AdSlotEntry entry, Drawable source, boolean isRealVideoOrMedia) {
        if (entry == null || entry.ambientBackdropView == null || source == null) return;
        Bitmap bmp = drawableToTinyBitmap(source, 48, 48);
        if (bmp != null) {
            updateAmbientBackdropFromBitmap(entry, bmp, isRealVideoOrMedia);
        }
    }

    private TextureView findFirstAvailableTextureView(ViewGroup root) {
        if (root == null) return null;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child instanceof TextureView) {
                TextureView tv = (TextureView) child;
                if (tv.isAvailable() && tv.getWidth() > 0 && tv.getHeight() > 0) {
                    return tv;
                }
            } else if (child instanceof ViewGroup) {
                TextureView nested = findFirstAvailableTextureView((ViewGroup) child);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private void tryCaptureTextureAmbientBackdrop(AdSlotEntry entry) {
        if (entry == null || entry.isDestroyed || entry.ambientBackdropPopulated || entry.mediaView == null) {
            return;
        }
        try {
            TextureView tv = findFirstAvailableTextureView(entry.mediaView);
            if (tv != null) {
                Bitmap snap = tv.getBitmap(48, 27);
                if (snap != null) {
                    updateAmbientBackdropFromBitmap(entry, snap, true);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isLandscapeCreativeAspect(float aspectRatio) {
        return aspectRatio >= 1.15f;
    }

    private void layoutMediaCenterBox(AdSlotEntry entry, float aspectRatio) {
        if (entry == null || entry.mediaStage == null || entry.mediaCenterBox == null) return;
        if (aspectRatio > 0.1f) {
            entry.creativeAspectRatio = aspectRatio;
        }
        final int stageW = entry.mediaStage.getWidth();
        final int stageH = entry.mediaStage.getHeight();
        final float effectiveAspect = entry.creativeAspectRatio;
        final boolean isLandscape = isLandscapeCreativeAspect(effectiveAspect);

        entry.mediaStage.setClipChildren(true);
        entry.mediaStage.setClipToPadding(true);

        if (isLandscape && stageW > 0 && stageH > 0) {
            // 16:9 / wide creative: fit full width without cutting left/right edges,
            // and automatically cover top/bottom with blurred ambient creative backdrop.
            int targetW = stageW;
            int targetH = Math.min(stageH, Math.max(dp(180), Math.round(stageW / effectiveAspect)));
            entry.mediaCenterBox.setBackgroundColor(Color.TRANSPARENT);
            entry.mediaCenterBox.setClipChildren(true);
            entry.mediaCenterBox.setClipToPadding(true);
            entry.mediaCenterBox.setLayoutParams(new FrameLayout.LayoutParams(
                targetW,
                targetH,
                Gravity.CENTER
            ));
            if (entry.ambientBackdropView != null) {
                entry.ambientBackdropView.setVisibility(View.VISIBLE);
            }
            if (entry.ambientDimmer != null) {
                entry.ambientDimmer.setBackgroundColor(Color.argb(118, 8, 10, 16));
                entry.ambientDimmer.setVisibility(View.VISIBLE);
            }
        } else {
            // 9:16 / portrait creative: full-screen edge-to-edge cover matching main Reels feed.
            entry.mediaCenterBox.setBackgroundColor(Color.BLACK);
            entry.mediaCenterBox.setClipChildren(false);
            entry.mediaCenterBox.setClipToPadding(false);
            entry.mediaCenterBox.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            ));
            if (entry.ambientBackdropView != null) {
                entry.ambientBackdropView.setVisibility(View.GONE);
            }
            if (entry.ambientDimmer != null) {
                entry.ambientDimmer.setVisibility(View.GONE);
            }
        }

        entry.mediaCenterBox.requestLayout();
        if (entry.mediaView != null) {
            entry.mediaView.setClipChildren(isLandscape);
            entry.mediaView.setClipToPadding(isLandscape);
            entry.mediaView.requestLayout();
            applyCoverFitToMediaView(entry);
        }
    }

    private void attachMediaHierarchyWatchers(final AdSlotEntry entry, ViewGroup group) {
        if (entry == null || group == null || entry.isDestroyed) return;
        boolean isLandscape = isLandscapeCreativeAspect(entry.creativeAspectRatio);
        group.setClipChildren(isLandscape);
        group.setClipToPadding(isLandscape);
        group.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {
                if (entry.isDestroyed) return;
                if (child instanceof ViewGroup) {
                    attachMediaHierarchyWatchers(entry, (ViewGroup) child);
                }
                if (entry.mediaView != null) {
                    entry.mediaView.post(() -> applyCoverFitToMediaView(entry));
                    entry.mediaView.postDelayed(() -> applyCoverFitToMediaView(entry), 120L);
                }
            }

            @Override
            public void onChildViewRemoved(View parent, View child) {
                // No-op
            }
        });
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof ViewGroup) {
                attachMediaHierarchyWatchers(entry, (ViewGroup) child);
            }
        }
    }

    private float detectChildAspectRatio(ViewGroup root, int stageW, int stageH) {
        if (root == null) return 0f;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            int cw = child.getWidth();
            int ch = child.getHeight();
            if ((child instanceof TextureView || child instanceof SurfaceView || child instanceof WebView || child instanceof ImageView)
                && cw > 0 && ch > 0) {
                boolean isSmallOverlay = (child instanceof ImageView) && (cw < stageW * 0.35f && ch < stageH * 0.2f);
                if (!isSmallOverlay && (cw < stageW * 0.96f || ch < stageH * 0.96f)) {
                    return cw / (float) ch;
                }
            }
            if (child instanceof ViewGroup) {
                float nested = detectChildAspectRatio((ViewGroup) child, stageW, stageH);
                if (nested > 0.1f) return nested;
            }
        }
        return 0f;
    }

    private void applyCoverFitToMediaView(final AdSlotEntry entry) {
        if (entry == null || entry.isDestroyed || entry.mediaStage == null || entry.mediaView == null) {
            return;
        }
        final int stageW = entry.mediaStage.getWidth();
        final int stageH = entry.mediaStage.getHeight();
        if (stageW <= 0 || stageH <= 0) {
            entry.mediaStage.post(() -> applyCoverFitToMediaView(entry));
            return;
        }

        if (entry.creativeAspectRatio <= 0.1f) {
            float detected = detectChildAspectRatio(entry.mediaView, stageW, stageH);
            if (detected > 0.1f) {
                entry.creativeAspectRatio = detected;
                if (isLandscapeCreativeAspect(detected)) {
                    layoutMediaCenterBox(entry, detected);
                    return;
                }
            }
        }

        final float creativeAspect = entry.creativeAspectRatio;
        final boolean isLandscape = isLandscapeCreativeAspect(creativeAspect);

        entry.mediaStage.setClipChildren(true);
        entry.mediaStage.setClipToPadding(true);
        if (entry.mediaCenterBox != null) {
            entry.mediaCenterBox.setClipChildren(isLandscape);
            entry.mediaCenterBox.setClipToPadding(isLandscape);
        }
        entry.mediaView.setClipChildren(isLandscape);
        entry.mediaView.setClipToPadding(isLandscape);

        if (isLandscape) {
            resetScaleRecursive(entry.mediaView);
            tryCaptureTextureAmbientBackdrop(entry);
            return;
        }

        final float stageAspect = stageW / (float) stageH;
        final boolean[] scaledAnySurface = new boolean[]{false};
        applyCoverScaleRecursive(entry.mediaView, stageW, stageH, stageAspect, creativeAspect, scaledAnySurface);

        if (!scaledAnySurface[0] && entry.mediaView.getChildCount() > 0) {
            View firstChild = entry.mediaView.getChildAt(0);
            if (firstChild != null && firstChild.getVisibility() == View.VISIBLE) {
                int cw = firstChild.getWidth();
                int ch = firstChild.getHeight();
                if (cw > 0 && ch > 0 && (cw < stageW * 0.96f || ch < stageH * 0.96f)) {
                    float scale = Math.min(4.5f, Math.max(stageW / (float) cw, stageH / (float) ch));
                    firstChild.setPivotX(cw / 2f);
                    firstChild.setPivotY(ch / 2f);
                    firstChild.setScaleX(scale);
                    firstChild.setScaleY(scale);
                }
            }
        }
    }

    private void resetScaleRecursive(ViewGroup parent) {
        if (parent == null) return;
        parent.setClipChildren(true);
        parent.setClipToPadding(true);
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child == null) continue;
            child.setScaleX(1f);
            child.setScaleY(1f);
            if (child instanceof ImageView) {
                ((ImageView) child).setScaleType(ImageView.ScaleType.FIT_CENTER);
            } else if (child instanceof ViewGroup) {
                resetScaleRecursive((ViewGroup) child);
            }
        }
    }

    private void applyCoverScaleRecursive(
        ViewGroup parent,
        int stageW,
        int stageH,
        float stageAspect,
        float creativeAspect,
        boolean[] scaledAnySurface
    ) {
        if (parent == null) return;
        parent.setClipChildren(false);
        parent.setClipToPadding(false);

        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;

            int cw = child.getWidth();
            int ch = child.getHeight();

            if (child instanceof TextureView || child instanceof SurfaceView) {
                if (cw > 0 && ch > 0) {
                    float scale = 1f;
                    if (cw < stageW * 0.96f || ch < stageH * 0.96f) {
                        scale = Math.max(stageW / (float) cw, stageH / (float) ch);
                    } else if (child instanceof TextureView) {
                        Matrix m = new Matrix();
                        ((TextureView) child).getTransform(m);
                        float[] vals = new float[9];
                        m.getValues(vals);
                        float mx = (float) Math.hypot(vals[Matrix.MSCALE_X], vals[Matrix.MSKEW_Y]);
                        float my = (float) Math.hypot(vals[Matrix.MSCALE_Y], vals[Matrix.MSKEW_X]);
                        if (mx > 0.05f && my > 0.05f && Math.min(mx, my) < 0.94f) {
                            scale = Math.max(1f / mx, 1f / my);
                        }
                    } else if (creativeAspect > 0.1f && Math.abs((cw / (float) ch) - creativeAspect) > 0.15f) {
                        scale = creativeAspect > stageAspect
                            ? (creativeAspect / stageAspect)
                            : (stageAspect / creativeAspect);
                    }
                    float clamped = Math.min(Math.max(1f, scale), 4.5f);
                    child.setPivotX(cw / 2f);
                    child.setPivotY(ch / 2f);
                    child.setScaleX(clamped);
                    child.setScaleY(clamped);
                    scaledAnySurface[0] = true;
                }
                continue;
            }

            if (child instanceof WebView) {
                if (cw > 0 && ch > 0) {
                    float scale = 1f;
                    if (cw < stageW * 0.96f || ch < stageH * 0.96f) {
                        scale = Math.max(stageW / (float) cw, stageH / (float) ch);
                    } else if (creativeAspect > 0.1f) {
                        float aspectRatio = creativeAspect > stageAspect
                            ? (creativeAspect / stageAspect)
                            : (stageAspect / creativeAspect);
                        if (aspectRatio > 1.15f) {
                            scale = aspectRatio;
                        }
                    }
                    float clamped = Math.min(Math.max(1f, scale), 4.5f);
                    child.setPivotX(cw / 2f);
                    child.setPivotY(ch / 2f);
                    child.setScaleX(clamped);
                    child.setScaleY(clamped);
                    scaledAnySurface[0] = true;
                }
                continue;
            }

            if (child instanceof ImageView) {
                ImageView iv = (ImageView) child;
                // Keep small AdChoices/Mute overlay icons inside MediaView untouched
                boolean isLikelyMainMediaImage = (cw >= stageW * 0.35f || ch >= stageH * 0.2f);
                if (isLikelyMainMediaImage && cw > 0 && ch > 0) {
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    if (cw < stageW * 0.96f || ch < stageH * 0.96f) {
                        float scale = Math.min(4.5f, Math.max(stageW / (float) cw, stageH / (float) ch));
                        iv.setPivotX(cw / 2f);
                        iv.setPivotY(ch / 2f);
                        iv.setScaleX(scale);
                        iv.setScaleY(scale);
                    } else {
                        iv.setScaleX(1f);
                        iv.setScaleY(1f);
                    }
                    scaledAnySurface[0] = true;
                }
                continue;
            }

            if (child instanceof ViewGroup) {
                applyCoverScaleRecursive((ViewGroup) child, stageW, stageH, stageAspect, creativeAspect, scaledAnySurface);
            }
        }
    }

    private void scheduleVideoPlayAttempt(final AdSlotEntry entry, final VideoController vc, long delayMs) {
        if (entry == null || vc == null) return;
        Runnable task = () -> {
            if (entry.isDestroyed || !isActivityUsable() || !entry.slotKey.equals(activeSlotKey)) return;
            try {
                vc.mute(entry.isMuted);
                if (!entry.videoStarted) {
                    vc.play();
                }
            } catch (Throwable ignored) {
            }
        };
        entry.pendingPlayCallbacks.add(task);
        mainHandler.postDelayed(task, delayMs);
    }

    private void bindOrRefreshNativeMedia(final AdSlotEntry entry) {
        if (entry == null || entry.isDestroyed || entry.nativeAd == null || entry.nativeAdView == null || !isActivityUsable()) {
            return;
        }
        try {
            final Context context = getActivity();
            final NativeAd nativeAd = entry.nativeAd;
            final NativeAdView adView = entry.nativeAdView;
            final MediaView mediaView = entry.mediaView;
            final MediaContent mediaContent = nativeAd.getMediaContent();
            final Drawable rawFallbackDrawable = extractRealAdImageDrawable(nativeAd);
            final Drawable realFallbackDrawable = cloneDrawable(context, rawFallbackDrawable);
            final Drawable iconBackdropDrawable = nativeAd.getIcon() != null ? cloneDrawable(context, nativeAd.getIcon().getDrawable()) : null;
            final boolean hasVideo = mediaContent != null && mediaContent.hasVideoContent();
            final boolean hasMainImage = mediaContent != null && mediaContent.getMainImage() != null;
            final float aspectRatio = resolveCreativeAspectRatio(mediaContent, realFallbackDrawable);

            if (!entry.ambientBackdropPopulated) {
                if (realFallbackDrawable != null) {
                    updateAmbientBackdropFromDrawable(entry, realFallbackDrawable, true);
                } else if (iconBackdropDrawable != null) {
                    updateAmbientBackdropFromDrawable(entry, iconBackdropDrawable, false);
                }
            }

            if (entry.mediaStage != null) {
                if (entry.mediaStage.getWidth() > 0 && entry.mediaStage.getHeight() > 0) {
                    layoutMediaCenterBox(entry, aspectRatio);
                } else {
                    entry.mediaStage.post(() -> layoutMediaCenterBox(entry, aspectRatio));
                }
            }

            if (!entry.mediaListenersAttached && mediaView != null) {
                entry.mediaListenersAttached = true;
                attachMediaHierarchyWatchers(entry, mediaView);
                mediaView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    if (!entry.isDestroyed && (right - left) > 0 && (bottom - top) > 0) {
                        v.post(() -> applyCoverFitToMediaView(entry));
                    }
                });
            }

            if (!entry.nativeAdBound) {
                entry.nativeAdBound = true;
                entry.videoStarted = false;

                if (mediaContent != null && (hasVideo || hasMainImage)) {
                    adView.setMediaView(mediaView);
                    if (entry.fallbackImageView != null) {
                        entry.fallbackImageView.setVisibility(View.GONE);
                    }
                    mediaView.setVisibility(View.VISIBLE);
                    if (entry.noMediaFallbackCard != null) {
                        entry.noMediaFallbackCard.setVisibility(View.GONE);
                    }
                    if (entry.loadingOverlay != null) {
                        entry.loadingOverlay.setVisibility(hasVideo ? View.VISIBLE : View.GONE);
                    }
                } else if (realFallbackDrawable != null && entry.fallbackImageView != null) {
                    // Ad has no MediaContent, render its crisp real image asset
                    mediaView.setVisibility(View.GONE);
                    entry.fallbackImageView.setScaleType(
                        isLandscapeCreativeAspect(aspectRatio)
                            ? ImageView.ScaleType.FIT_CENTER
                            : ImageView.ScaleType.CENTER_CROP
                    );
                    entry.fallbackImageView.setImageDrawable(realFallbackDrawable);
                    entry.fallbackImageView.setVisibility(View.VISIBLE);
                    adView.setImageView(entry.fallbackImageView);
                    if (entry.loadingOverlay != null) {
                        entry.loadingOverlay.setVisibility(View.GONE);
                    }
                    if (entry.noMediaFallbackCard != null) {
                        entry.noMediaFallbackCard.setVisibility(View.GONE);
                    }
                    entry.fallbackImageView.post(() -> notifyAdPlaybackStarted(entry));
                } else {
                    // Ad has neither MediaContent nor Images: show graceful branded card instead of empty area
                    mediaView.setVisibility(View.GONE);
                    if (entry.fallbackImageView != null) {
                        entry.fallbackImageView.setVisibility(View.GONE);
                    }
                    if (entry.loadingOverlay != null) {
                        entry.loadingOverlay.setVisibility(View.GONE);
                    }
                    if (entry.noMediaFallbackCard != null) {
                        entry.noMediaFallbackCard.setVisibility(View.VISIBLE);
                        entry.noMediaFallbackCard.post(() -> notifyAdPlaybackStarted(entry));
                    }
                }

                // Official NativeAdView binding AFTER view is attached to window
                adView.setNativeAd(nativeAd);
                if (mediaContent != null && (hasVideo || hasMainImage) && mediaView.getMediaContent() == null) {
                    mediaView.setMediaContent(mediaContent);
                }

                if (mediaContent != null && (hasVideo || hasMainImage)) {
                    mediaView.requestLayout();
                    adView.requestLayout();
                    mediaView.post(() -> applyCoverFitToMediaView(entry));
                    mediaView.postDelayed(() -> applyCoverFitToMediaView(entry), 150L);
                    mediaView.postDelayed(() -> applyCoverFitToMediaView(entry), 500L);
                    mediaView.postDelayed(() -> applyCoverFitToMediaView(entry), 1100L);

                    if (hasVideo) {
                        VideoController vc = mediaContent.getVideoController();
                        if (vc != null) {
                            try {
                                vc.mute(entry.isMuted);
                                if (entry.muteToggleButton != null) {
                                    entry.muteToggleButton.setVisibility(View.VISIBLE);
                                    entry.muteToggleButton.setText(entry.isMuted ? "Muted" : "Sound On");
                                }
                                vc.setVideoLifecycleCallbacks(new VideoController.VideoLifecycleCallbacks() {
                                    @Override
                                    public void onVideoStart() {
                                        entry.videoStarted = true;
                                        if (entry.loadingOverlay != null) {
                                            entry.loadingOverlay.setVisibility(View.GONE);
                                        }
                                        if (entry.fallbackImageView != null) {
                                            entry.fallbackImageView.setVisibility(View.GONE);
                                        }
                                        if (entry.noMediaFallbackCard != null) {
                                            entry.noMediaFallbackCard.setVisibility(View.GONE);
                                        }
                                        applyCoverFitToMediaView(entry);
                                        mediaView.postDelayed(() -> {
                                            applyCoverFitToMediaView(entry);
                                            if (isLandscapeCreativeAspect(entry.creativeAspectRatio)) {
                                                tryCaptureTextureAmbientBackdrop(entry);
                                            }
                                        }, 180L);
                                        try {
                                            vc.mute(entry.isMuted);
                                        } catch (Throwable ignored) {
                                        }
                                        notifyAdPlaybackStarted(entry);
                                    }

                                    @Override
                                    public void onVideoPlay() {
                                        entry.videoStarted = true;
                                        if (entry.loadingOverlay != null) {
                                            entry.loadingOverlay.setVisibility(View.GONE);
                                        }
                                        if (entry.fallbackImageView != null) {
                                            entry.fallbackImageView.setVisibility(View.GONE);
                                        }
                                        applyCoverFitToMediaView(entry);
                                        try {
                                            vc.mute(entry.isMuted);
                                        } catch (Throwable ignored) {
                                        }
                                        notifyAdPlaybackStarted(entry);
                                    }

                                    @Override
                                    public void onVideoMute(boolean muted) {
                                        if (!entry.userToggledMute && muted && !entry.isMuted) {
                                            mainHandler.post(() -> {
                                                if (!entry.isDestroyed && !entry.userToggledMute && !entry.isMuted) {
                                                    try {
                                                        vc.mute(false);
                                                    } catch (Throwable ignored) {
                                                    }
                                                }
                                            });
                                        }
                                    }

                                    @Override
                                    public void onVideoEnd() {
                                        if (entry.loadingOverlay != null) {
                                            entry.loadingOverlay.setVisibility(View.GONE);
                                        }
                                        if (!entry.isDestroyed && entry.slotKey.equals(activeSlotKey)) {
                                            mainHandler.postDelayed(() -> {
                                                if (!entry.isDestroyed && entry.slotKey.equals(activeSlotKey)) {
                                                    try {
                                                        vc.mute(entry.isMuted);
                                                        vc.play();
                                                    } catch (Throwable ignored) {
                                                    }
                                                }
                                            }, 180L);
                                        }
                                    }
                                });
                                cancelPendingPlayCallbacks(entry);
                                scheduleVideoPlayAttempt(entry, vc, 0L);
                                scheduleVideoPlayAttempt(entry, vc, 220L);
                                scheduleVideoPlayAttempt(entry, vc, 650L);
                                scheduleVideoPlayAttempt(entry, vc, 1300L);
                            } catch (Throwable ignored) {
                            }
                        }
                        if (entry.mediaStartFallbackRunnable != null) {
                            mainHandler.removeCallbacks(entry.mediaStartFallbackRunnable);
                        }
                        entry.mediaStartFallbackRunnable = () -> {
                            entry.mediaStartFallbackRunnable = null;
                            if (entry.isDestroyed || !isActivityUsable() || !entry.slotKey.equals(activeSlotKey)) return;
                            if (entry.videoStarted || mediaView.getChildCount() > 0) {
                                if (entry.loadingOverlay != null) {
                                    entry.loadingOverlay.setVisibility(View.GONE);
                                }
                                notifyAdPlaybackStarted(entry);
                            }
                        };
                        mainHandler.postDelayed(entry.mediaStartFallbackRunnable, 1200L);

                        // Safety check: only fall back after generous buffer window if video never started & MediaView has zero children
                        mediaView.postDelayed(() -> {
                            try {
                                if (entry.isDestroyed || !isActivityUsable()) return;
                                if (entry.loadingOverlay != null) {
                                    entry.loadingOverlay.setVisibility(View.GONE);
                                }
                                if (!entry.videoStarted && mediaView.getChildCount() == 0) {
                                    if (realFallbackDrawable != null && entry.fallbackImageView != null) {
                                        mediaView.setVisibility(View.GONE);
                                        entry.fallbackImageView.setImageDrawable(realFallbackDrawable);
                                        entry.fallbackImageView.setVisibility(View.VISIBLE);
                                    } else if (entry.noMediaFallbackCard != null) {
                                        mediaView.setVisibility(View.GONE);
                                        entry.noMediaFallbackCard.setVisibility(View.VISIBLE);
                                    }
                                    notifyAdPlaybackStarted(entry);
                                }
                            } catch (Throwable ignored) {
                            }
                        }, 5000);
                    } else {
                        // Static image ad via MediaView
                        if (entry.loadingOverlay != null) {
                            entry.loadingOverlay.setVisibility(View.GONE);
                        }
                        mediaView.post(() -> notifyAdPlaybackStarted(entry));
                        mediaView.postDelayed(() -> {
                            try {
                                if (entry.isDestroyed || !isActivityUsable()) return;
                                if (mediaView.getChildCount() == 0) {
                                    if (realFallbackDrawable != null && entry.fallbackImageView != null) {
                                        mediaView.setVisibility(View.GONE);
                                        entry.fallbackImageView.setImageDrawable(realFallbackDrawable);
                                        entry.fallbackImageView.setVisibility(View.VISIBLE);
                                    } else if (entry.noMediaFallbackCard != null) {
                                        mediaView.setVisibility(View.GONE);
                                        entry.noMediaFallbackCard.setVisibility(View.VISIBLE);
                                    }
                                }
                                notifyAdPlaybackStarted(entry);
                            } catch (Throwable ignored) {
                            }
                        }, 600);
                    }
                }
            } else {
                // Re-attaching or re-displaying an already-bound slot after View.GONE or ViewHolder recycle
                layoutMediaCenterBox(entry, aspectRatio);
                mediaView.requestLayout();
                adView.requestLayout();
                if (hasVideo && mediaContent != null) {
                    VideoController vc = mediaContent.getVideoController();
                    if (vc != null) {
                        try {
                            vc.mute(entry.isMuted);
                            vc.play();
                        } catch (Throwable ignored) {
                        }
                    }
                    if (entry.loadingOverlay != null) {
                        entry.loadingOverlay.setVisibility(entry.videoStarted || entry.adPlaybackStarted ? View.GONE : View.VISIBLE);
                    }
                    if (entry.videoStarted || entry.adPlaybackStarted) {
                        notifyAdPlaybackStarted(entry);
                    }
                } else {
                    if (entry.loadingOverlay != null) {
                        entry.loadingOverlay.setVisibility(View.GONE);
                    }
                    notifyAdPlaybackStarted(entry);
                }
            }
        } catch (Throwable err) {
            Log.w(TAG, "bindOrRefreshNativeMedia failed for " + entry.slotKey, err);
        }
    }

    private void buildNativeAdView(final AdSlotEntry entry) {
        if (!isActivityUsable() || entry == null || entry.nativeAd == null) {
            return;
        }
        Context context = getActivity();
        NativeAd nativeAd = entry.nativeAd;
        WebView webView = getBridge() != null ? getBridge().getWebView() : null;

        SwipePassthroughContainer container = new SwipePassthroughContainer(context, webView);
        container.setBackgroundColor(Color.BLACK);

        NativeAdView adView = new NativeAdView(context);
        adView.setClipChildren(true);
        adView.setClipToPadding(true);
        adView.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        adView.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.parseColor("#11131D"), Color.parseColor("#090A0F"), Color.parseColor("#10121B")}
        ));

        // 1. Full-Screen Media Stage (Full-height CENTER_CROP / cover matching Feed Reels 1:1)
        FrameLayout mediaStage = new FrameLayout(context);
        mediaStage.setClipChildren(true);
        mediaStage.setClipToPadding(true);
        mediaStage.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        ImageView ambientBackdropView = new ImageView(context);
        ambientBackdropView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ambientBackdropView.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.parseColor("#1C2538"), Color.parseColor("#0D101B"), Color.parseColor("#182032")}
        ));
        ambientBackdropView.setAlpha(0.92f);
        ambientBackdropView.setVisibility(View.GONE);
        mediaStage.addView(ambientBackdropView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        View ambientDimmer = new View(context);
        ambientDimmer.setBackgroundColor(Color.argb(118, 8, 10, 16));
        ambientDimmer.setVisibility(View.GONE);
        mediaStage.addView(ambientDimmer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        FrameLayout mediaCenterBox = new FrameLayout(context);
        mediaCenterBox.setBackgroundColor(Color.BLACK);
        mediaCenterBox.setClipChildren(false);
        mediaCenterBox.setClipToPadding(false);

        ImageView fallbackImageView = new ImageView(context);
        fallbackImageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        fallbackImageView.setVisibility(View.GONE);
        mediaCenterBox.addView(fallbackImageView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        MediaView mediaView = new MediaView(context);
        mediaView.setClipChildren(false);
        mediaView.setClipToPadding(false);
        mediaView.setImageScaleType(ImageView.ScaleType.CENTER_CROP);
        mediaCenterBox.addView(mediaView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        ));

        mediaStage.addView(mediaCenterBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        ));

        // Loading Indicator while ad video buffers (hidden automatically once started)
        LinearLayout loadingOverlay = new LinearLayout(context);
        loadingOverlay.setOrientation(LinearLayout.VERTICAL);
        loadingOverlay.setGravity(Gravity.CENTER);
        GradientDrawable loadingBg = new GradientDrawable();
        loadingBg.setColor(Color.argb(170, 16, 18, 28));
        loadingBg.setCornerRadius(dp(14));
        loadingOverlay.setBackground(loadingBg);
        loadingOverlay.setPadding(dp(18), dp(14), dp(18), dp(14));
        loadingOverlay.setVisibility(View.GONE);

        ProgressBar progressBar = new ProgressBar(context);
        progressBar.setIndeterminate(true);
        progressBar.setIndeterminateTintList(ColorStateList.valueOf(Color.WHITE));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        loadingOverlay.addView(progressBar, pbLp);

        TextView loadingText = new TextView(context);
        loadingText.setText("Loading ad media...");
        loadingText.setTextColor(Color.argb(220, 255, 255, 255));
        loadingText.setTextSize(12f);
        LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        ltLp.topMargin = dp(8);
        loadingOverlay.addView(loadingText, ltLp);

        FrameLayout.LayoutParams loadingLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        );
        mediaStage.addView(loadingOverlay, loadingLp);

        // Graceful Branded Fallback Card (only shown if ad has zero media/images or media fails)
        LinearLayout noMediaFallbackCard = new LinearLayout(context);
        noMediaFallbackCard.setOrientation(LinearLayout.VERTICAL);
        noMediaFallbackCard.setGravity(Gravity.CENTER);
        GradientDrawable cardBg = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.parseColor("#1A1F33"), Color.parseColor("#111422")}
        );
        cardBg.setCornerRadius(dp(18));
        cardBg.setStroke(dp(1), Color.argb(45, 255, 255, 255));
        noMediaFallbackCard.setBackground(cardBg);
        noMediaFallbackCard.setPadding(dp(22), dp(24), dp(22), dp(24));
        noMediaFallbackCard.setVisibility(View.GONE);

        Drawable rawIconDrawable = nativeAd.getIcon() != null ? nativeAd.getIcon().getDrawable() : null;
        if (rawIconDrawable != null) {
            ImageView centerIcon = new ImageView(context);
            centerIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable centerIconBg = new GradientDrawable();
            centerIconBg.setCornerRadius(dp(18));
            centerIcon.setBackground(centerIconBg);
            centerIcon.setClipToOutline(true);
            centerIcon.setImageDrawable(cloneDrawable(context, rawIconDrawable));
            LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(dp(72), dp(72));
            ciLp.bottomMargin = dp(14);
            noMediaFallbackCard.addView(centerIcon, ciLp);
        }

        String cardBrand = !TextUtils.isEmpty(nativeAd.getAdvertiser())
            ? nativeAd.getAdvertiser()
            : (!TextUtils.isEmpty(nativeAd.getHeadline()) ? nativeAd.getHeadline() : "Sponsored");
        TextView cardTitle = new TextView(context);
        cardTitle.setText(cardBrand);
        cardTitle.setTextColor(Color.WHITE);
        cardTitle.setTextSize(18f);
        cardTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cardTitle.setGravity(Gravity.CENTER);
        noMediaFallbackCard.addView(cardTitle);

        if (!TextUtils.isEmpty(nativeAd.getHeadline()) && !nativeAd.getHeadline().equals(cardBrand)) {
            TextView cardHeadline = new TextView(context);
            cardHeadline.setText(nativeAd.getHeadline());
            cardHeadline.setTextColor(Color.argb(230, 255, 255, 255));
            cardHeadline.setTextSize(14f);
            cardHeadline.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );
            chLp.topMargin = dp(6);
            noMediaFallbackCard.addView(cardHeadline, chLp);
        }

        if (nativeAd.getStarRating() != null) {
            TextView ratingTv = new TextView(context);
            ratingTv.setText("Rating " + nativeAd.getStarRating() + " / 5" +
                (!TextUtils.isEmpty(nativeAd.getStore()) ? " · " + nativeAd.getStore() : ""));
            ratingTv.setTextColor(Color.parseColor("#FACC15"));
            ratingTv.setTextSize(12.5f);
            ratingTv.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );
            rtLp.topMargin = dp(8);
            noMediaFallbackCard.addView(ratingTv, rtLp);
        }

        FrameLayout.LayoutParams fallbackCardLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        );
        fallbackCardLp.setMargins(dp(24), dp(80), dp(84), dp(140));
        mediaStage.addView(noMediaFallbackCard, fallbackCardLp);

        adView.addView(mediaStage);

        // Subtle top and bottom dark scrims blending smoothly with the #000000 header bar and bottomNav
        View topScrim = new View(context);
        topScrim.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.argb(180, 0, 0, 0), Color.argb(72, 0, 0, 0), Color.TRANSPARENT}
        ));
        adView.addView(topScrim, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(54),
            Gravity.TOP
        ));

        View bottomScrim = new View(context);
        bottomScrim.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            new int[]{Color.argb(215, 0, 0, 0), Color.argb(110, 0, 0, 0), Color.TRANSPARENT}
        ));
        adView.addView(bottomScrim, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(190),
            Gravity.BOTTOM
        ));

        String brandText = !TextUtils.isEmpty(nativeAd.getAdvertiser())
            ? nativeAd.getAdvertiser()
            : (!TextUtils.isEmpty(nativeAd.getHeadline()) ? nativeAd.getHeadline() : "Sponsored");

        // 2. Bottom-Left Brand DP + Name + Verified Badge + Sponsored + Headline + Body (above full-width CTA)
        LinearLayout bottomLeft = new LinearLayout(context);
        bottomLeft.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams bottomLeftLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.START
        );
        bottomLeftLp.setMargins(dp(14), 0, dp(76), dp(66));

        LinearLayout bottomBrandRow = new LinearLayout(context);
        bottomBrandRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomBrandRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bottomBrandRowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bottomBrandRowLp.bottomMargin = dp(6);

        ImageView bottomIconView = new ImageView(context);
        FrameLayout bottomAvatarWrap = createBrandAvatarContainer(
            context,
            cloneDrawable(context, rawIconDrawable),
            brandText,
            36,
            bottomIconView
        );
        LinearLayout.LayoutParams bottomIconLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        bottomIconLp.setMarginEnd(dp(8));
        bottomBrandRow.addView(bottomAvatarWrap, bottomIconLp);
        adView.setIconView(bottomIconView);

        LinearLayout bottomBrandMeta = new LinearLayout(context);
        bottomBrandMeta.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bottomBrandNameRow = new LinearLayout(context);
        bottomBrandNameRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomBrandNameRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView bottomBrandName = new TextView(context);
        bottomBrandName.setText(brandText);
        bottomBrandName.setTextColor(Color.WHITE);
        bottomBrandName.setTextSize(15f);
        bottomBrandName.setTypeface(Typeface.DEFAULT_BOLD);
        bottomBrandName.setMaxLines(1);
        bottomBrandName.setMaxWidth(dp(190));
        bottomBrandName.setEllipsize(TextUtils.TruncateAt.END);
        bottomBrandName.setShadowLayer(4f, 0f, 1f, Color.BLACK);
        bottomBrandNameRow.addView(bottomBrandName, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        adView.setAdvertiserView(bottomBrandName);

        VerifiedBadgeView bottomVerifiedBadge = new VerifiedBadgeView(context);
        LinearLayout.LayoutParams bottomBadgeLp = new LinearLayout.LayoutParams(dp(15), dp(15));
        bottomBadgeLp.setMarginStart(dp(5));
        bottomBrandNameRow.addView(bottomVerifiedBadge, bottomBadgeLp);

        bottomBrandMeta.addView(bottomBrandNameRow);

        TextView sponsoredLabel = new TextView(context);
        sponsoredLabel.setText("Sponsored");
        sponsoredLabel.setTextColor(Color.argb(215, 255, 255, 255));
        sponsoredLabel.setTextSize(11f);
        sponsoredLabel.setShadowLayer(3f, 0f, 1f, Color.BLACK);
        bottomBrandMeta.addView(sponsoredLabel);

        bottomBrandRow.addView(bottomBrandMeta, new LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f
        ));

        bottomLeft.addView(bottomBrandRow, bottomBrandRowLp);

        TextView headlineView = new TextView(context);
        headlineView.setText(nativeAd.getHeadline() != null ? nativeAd.getHeadline() : "");
        headlineView.setTextColor(Color.WHITE);
        headlineView.setTextSize(14.5f);
        headlineView.setTypeface(Typeface.DEFAULT_BOLD);
        headlineView.setMaxLines(2);
        headlineView.setEllipsize(TextUtils.TruncateAt.END);
        headlineView.setShadowLayer(4f, 0f, 1f, Color.BLACK);
        headlineView.setVisibility(TextUtils.isEmpty(nativeAd.getHeadline()) ? View.GONE : View.VISIBLE);
        bottomLeft.addView(headlineView);
        adView.setHeadlineView(headlineView);

        TextView bodyView = new TextView(context);
        bodyView.setText(nativeAd.getBody() != null ? nativeAd.getBody() : "");
        bodyView.setTextColor(Color.argb(235, 255, 255, 255));
        bodyView.setTextSize(12f);
        bodyView.setMaxLines(2);
        bodyView.setEllipsize(TextUtils.TruncateAt.END);
        bodyView.setShadowLayer(4f, 0f, 1f, Color.BLACK);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bodyLp.topMargin = dp(3);
        bodyView.setVisibility(TextUtils.isEmpty(nativeAd.getBody()) ? View.GONE : View.VISIBLE);
        bottomLeft.addView(bodyView, bodyLp);
        adView.setBodyView(bodyView);

        adView.addView(bottomLeft, bottomLeftLp);

        // 5. Compact Sleek Blue CTA Button (40dp height, inset left/right)
        String rawCtaText = resolveAdMobCtaLabel(nativeAd);
        Button ctaButton = new Button(context);
        ctaButton.setText(rawCtaText + "  ›");
        ctaButton.setAllCaps(false);
        ctaButton.setTextColor(Color.WHITE);
        ctaButton.setTextSize(14.5f);
        ctaButton.setTypeface(Typeface.DEFAULT_BOLD);
        ctaButton.setGravity(Gravity.CENTER);
        ctaButton.setSingleLine(true);
        ctaButton.setEllipsize(TextUtils.TruncateAt.END);
        ctaButton.setIncludeFontPadding(false);
        ctaButton.setMinHeight(dp(40));
        ctaButton.setMinimumHeight(dp(40));
        ctaButton.setMinWidth(0);
        ctaButton.setMinimumWidth(0);
        GradientDrawable ctaBg = new GradientDrawable();
        ctaBg.setColor(Color.parseColor("#1684FA"));
        ctaBg.setCornerRadius(dp(20));
        ctaButton.setBackground(ctaBg);
        ctaButton.setPadding(dp(14), 0, dp(14), 0);
        ctaButton.setElevation(dp(4));
        FrameLayout.LayoutParams ctaLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(40),
            Gravity.BOTTOM
        );
        ctaLp.setMargins(dp(36), 0, dp(36), dp(12));
        adView.addView(ctaButton, ctaLp);
        adView.setCallToActionView(ctaButton);

        AdChoicesView adChoicesView = new AdChoicesView(context);
        FrameLayout.LayoutParams adChoicesLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        adChoicesLp.setMargins(0, currentTopInsetDp > 0 ? dp(8) : dp(48), dp(14), 0);
        adView.addView(adChoicesView, adChoicesLp);
        adView.setAdChoicesView(adChoicesView);
        entry.adChoicesView = adChoicesView;

        container.addView(adView);

        // Optional Mute/Unmute + 8-video Skip Ad Controls (placed cleanly below AdChoices)
        LinearLayout topRightControls = new LinearLayout(context);
        topRightControls.setOrientation(LinearLayout.HORIZONTAL);
        topRightControls.setGravity(Gravity.CENTER_VERTICAL);
        topRightControls.setElevation(dp(8));

        TextView muteBtn = new TextView(context);
        muteBtn.setText(entry.isMuted ? "Muted" : "Sound On");
        muteBtn.setTextColor(Color.WHITE);
        muteBtn.setTextSize(10f);
        muteBtn.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable muteBg = new GradientDrawable();
        muteBg.setColor(Color.argb(150, 0, 0, 0));
        muteBg.setCornerRadius(dp(12));
        muteBg.setStroke(dp(1), Color.argb(75, 255, 255, 255));
        muteBtn.setBackground(muteBg);
        muteBtn.setPadding(dp(9), dp(3.5f), dp(9), dp(3.5f));
        muteBtn.setVisibility(View.GONE);
        muteBtn.setOnClickListener(v -> {
            entry.userToggledMute = true;
            entry.isMuted = !entry.isMuted;
            muteBtn.setText(entry.isMuted ? "Muted" : "Sound On");
            MediaContent mc = entry.nativeAd != null ? entry.nativeAd.getMediaContent() : null;
            if (mc != null && mc.hasVideoContent() && mc.getVideoController() != null) {
                try {
                    mc.getVideoController().mute(entry.isMuted);
                } catch (Throwable ignored) {
                }
            }
        });
        topRightControls.addView(muteBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        TextView skipAdBtn = new TextView(context);
        skipAdBtn.setText("Ad · 5s");
        skipAdBtn.setTextColor(Color.WHITE);
        skipAdBtn.setTextSize(11.5f);
        skipAdBtn.setTypeface(Typeface.DEFAULT_BOLD);
        skipAdBtn.setMinHeight(dp(28));
        skipAdBtn.setGravity(Gravity.CENTER);
        skipAdBtn.setClickable(true);
        skipAdBtn.setPadding(dp(12), dp(5.5f), dp(12), dp(5.5f));
        skipAdBtn.setVisibility(View.GONE);
        skipAdBtn.setOnClickListener(v -> {
            if (entry.requiresSkip && entry.skipUnlocked && !entry.skipTriggered) {
                entry.skipTriggered = true;
                if (nativeFeedModeEnabled) {
                    advanceActivePagerPastSlot(entry.slotKey);
                } else {
                    hideAllInternal();
                }
                emitSkipRequested(entry.slotKey);
            }
        });
        LinearLayout.LayoutParams skipBtnLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        skipBtnLp.setMarginStart(dp(6));
        topRightControls.addView(skipAdBtn, skipBtnLp);

        FrameLayout.LayoutParams controlsLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        controlsLp.setMargins(0, currentTopInsetDp > 0 ? dp(34) : dp(76), dp(12), 0);
        container.addView(topRightControls, controlsLp);

        // 4. Right-Side Masti Video Like / Comment / Save / Share Rail (OUTSIDE NativeAdView, above full-width CTA)
        SocialRailHolder rail = createSocialRail(context, entry.slotKey);
        FrameLayout.LayoutParams railLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.END
        );
        railLp.setMargins(0, 0, dp(10), dp(66));
        container.addView(rail.root, railLp);

        entry.container = container;
        entry.nativeAdView = adView;
        entry.mediaStage = mediaStage;
        entry.mediaCenterBox = mediaCenterBox;
        entry.ambientBackdropView = ambientBackdropView;
        entry.ambientDimmer = ambientDimmer;
        entry.mediaView = mediaView;
        entry.fallbackImageView = fallbackImageView;
        entry.loadingOverlay = loadingOverlay;
        entry.noMediaFallbackCard = noMediaFallbackCard;
        entry.topRightControls = topRightControls;
        entry.muteToggleButton = muteBtn;
        entry.skipAdButton = skipAdBtn;
        entry.socialRail = rail;
    }

    private HeaderHolder ensureSharedHeader(FrameLayout clip) {
        if (clip == null || !isActivityUsable()) return null;
        if (sharedHeaderHolder == null || sharedHeaderHolder.root == null) {
            sharedHeaderHolder = createFeedHeaderOverlay(getActivity());
        }
        View root = sharedHeaderHolder.root;
        FrameLayout.LayoutParams hdrLp;
        if (root.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            hdrLp = (FrameLayout.LayoutParams) root.getLayoutParams();
        } else {
            hdrLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            );
        }
        hdrLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        hdrLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        hdrLp.gravity = Gravity.TOP;
        int desiredTopMargin = dp(Math.max(12, currentStatusBarInsetDp));
        hdrLp.topMargin = desiredTopMargin;
        if (root instanceof ViewGroup) {
            ((ViewGroup) root).setClipChildren(false);
        }
        if (root.getParent() != clip) {
            if (root.getParent() instanceof ViewGroup) {
                ((ViewGroup) root.getParent()).removeView(root);
            }
            clip.addView(root, hdrLp);
        } else {
            root.setLayoutParams(hdrLp);
        }
        root.setElevation(dp(14));
        root.setTranslationY(0f);
        return sharedHeaderHolder;
    }

    private HeaderHolder createFeedHeaderOverlay(Context context) {
        HeaderHolder holder = new HeaderHolder();
        FrameLayout root = new FrameLayout(context);
        holder.root = root;

        // Matches HEADER_WIDTH = 248, TAB_WIDTH = 124, TAB_DIVIDER_GAP = 12, LINE_WIDTH = 38 in src/app/index.tsx
        FrameLayout centerWrap = new FrameLayout(context);
        FrameLayout.LayoutParams centerWrapLp = new FrameLayout.LayoutParams(
            dp(248),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL
        );
        root.addView(centerWrap, centerWrapLp);

        LinearLayout tabsRow = new LinearLayout(context);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setGravity(Gravity.CENTER_VERTICAL);
        tabsRow.setPadding(0, 0, 0, dp(7));

        TextView followingTab = new TextView(context);
        followingTab.setText("Following");
        followingTab.setTextSize(17f);
        followingTab.setSingleLine(true);
        followingTab.setMaxLines(1);
        followingTab.setIncludeFontPadding(false);
        followingTab.setEllipsize(TextUtils.TruncateAt.END);
        followingTab.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        followingTab.setPadding(0, dp(4), dp(12), dp(4));
        followingTab.setShadowLayer(3f, 0f, 1f, Color.argb(115, 0, 0, 0));
        followingTab.setOnClickListener(v -> {
            applyHeaderState(holder, true);
            emitHeaderAction(activeSlotKey != null ? activeSlotKey : "", "following");
        });
        tabsRow.addView(followingTab, new LinearLayout.LayoutParams(dp(124), ViewGroup.LayoutParams.WRAP_CONTENT));
        holder.followingTab = followingTab;

        TextView forYouTab = new TextView(context);
        forYouTab.setText("For You");
        forYouTab.setTextSize(17f);
        forYouTab.setSingleLine(true);
        forYouTab.setMaxLines(1);
        forYouTab.setIncludeFontPadding(false);
        forYouTab.setEllipsize(TextUtils.TruncateAt.END);
        forYouTab.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        forYouTab.setPadding(dp(12), dp(4), 0, dp(4));
        forYouTab.setShadowLayer(4f, 0f, 1f, Color.argb(140, 0, 0, 0));
        forYouTab.setOnClickListener(v -> {
            applyHeaderState(holder, false);
            emitHeaderAction(activeSlotKey != null ? activeSlotKey : "", "foryou");
        });
        tabsRow.addView(forYouTab, new LinearLayout.LayoutParams(dp(124), ViewGroup.LayoutParams.WRAP_CONTENT));
        holder.forYouTab = forYouTab;

        centerWrap.addView(tabsRow, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Vertical divider bar matching styles.separatorBar (1.2dp x 16dp, radius 1dp, rgba(255,255,255,0.48))
        View sepBar = new View(context);
        GradientDrawable sepBg = new GradientDrawable();
        sepBg.setColor(Color.argb(122, 255, 255, 255));
        sepBg.setCornerRadius(dp(1));
        sepBar.setBackground(sepBg);
        FrameLayout.LayoutParams sepLp = new FrameLayout.LayoutParams(
            Math.max(1, Math.round(1.2f * getDensity())),
            dp(16),
            Gravity.CENTER
        );
        sepLp.bottomMargin = Math.round(3.5f * getDensity());
        centerWrap.addView(sepBar, sepLp);

        // Active tab underline matching styles.activeLine (38dp x 3.5dp, radius 2dp)
        // LINE_FOLLOWING_OFFSET = 56, LINE_FORYOU_OFFSET = 147.5
        View activeLine = new View(context);
        GradientDrawable lineBg = new GradientDrawable();
        lineBg.setColor(Color.WHITE);
        lineBg.setCornerRadius(dp(2));
        activeLine.setBackground(lineBg);
        FrameLayout.LayoutParams lineLp = new FrameLayout.LayoutParams(
            dp(38),
            Math.max(1, Math.round(3.5f * getDensity())),
            Gravity.BOTTOM | Gravity.START
        );
        lineLp.leftMargin = Math.round(147.5f * getDensity());
        centerWrap.addView(activeLine, lineLp);
        holder.activeLine = activeLine;

        // Search button matching styles.searchIcon (size 24dp, right 20dp, vertically centered)
        FrameLayout searchBtn = new FrameLayout(context);
        searchBtn.setPadding(dp(6), dp(6), dp(6), dp(6));
        searchBtn.setOnClickListener(v -> emitHeaderAction(activeSlotKey != null ? activeSlotKey : "", "search"));
        SocialIconView searchIcon = new SocialIconView(context, SocialIconView.TYPE_SEARCH, false);
        searchBtn.addView(searchIcon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        FrameLayout.LayoutParams searchLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.END | Gravity.CENTER_VERTICAL
        );
        searchLp.rightMargin = dp(14);
        root.addView(searchBtn, searchLp);

        applyHeaderState(holder, false);
        return holder;
    }

    private void applyHeaderState(HeaderHolder holder, boolean isFollowing) {
        if (holder == null) return;
        if (holder.followingTab != null) {
            holder.followingTab.setTextColor(isFollowing ? Color.WHITE : Color.argb(199, 255, 255, 255));
            holder.followingTab.setTypeface(isFollowing ? Typeface.DEFAULT_BOLD : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        if (holder.forYouTab != null) {
            holder.forYouTab.setTextColor(!isFollowing ? Color.WHITE : Color.argb(199, 255, 255, 255));
            holder.forYouTab.setTypeface(!isFollowing ? Typeface.DEFAULT_BOLD : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        if (holder.activeLine != null && holder.activeLine.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) holder.activeLine.getLayoutParams();
            lp.leftMargin = Math.round((isFollowing ? 56f : 147.5f) * getDensity());
            holder.activeLine.setLayoutParams(lp);
        }
    }

    private FrameLayout createBrandAvatarContainer(
        Context context,
        Drawable avatarDrawable,
        String brandName,
        int sizeDp,
        ImageView outImageView
    ) {
        FrameLayout wrapper = new FrameLayout(context);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E293B"));
        bg.setCornerRadius(dp(sizeDp / 2f));
        bg.setStroke(dp(1.2f), Color.argb(220, 255, 255, 255));
        wrapper.setBackground(bg);
        wrapper.setClipToOutline(true);

        String initial = !TextUtils.isEmpty(brandName)
            ? brandName.trim().substring(0, 1).toUpperCase()
            : "A";
        TextView initialTv = new TextView(context);
        initialTv.setText(initial);
        initialTv.setTextColor(Color.WHITE);
        initialTv.setTextSize(sizeDp >= 38 ? 15f : 14f);
        initialTv.setTypeface(Typeface.DEFAULT_BOLD);
        initialTv.setGravity(Gravity.CENTER);
        wrapper.addView(initialTv, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        outImageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (avatarDrawable != null) {
            outImageView.setImageDrawable(avatarDrawable);
            outImageView.setVisibility(View.VISIBLE);
        } else {
            outImageView.setVisibility(View.GONE);
        }
        wrapper.addView(outImageView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        return wrapper;
    }

    private SocialRailHolder createSocialRail(Context context, final String slotKey) {
        SocialRailHolder holder = new SocialRailHolder();

        LinearLayout rail = new LinearLayout(context);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        holder.root = rail;

        // Like (Heart size 33 matching Feed)
        SocialIconView likeIcon = new SocialIconView(context, SocialIconView.TYPE_HEART, false);
        TextView likeCount = createActionCountText(context, "0", 13f, true);
        rail.addView(wrapSocialButton(context, likeIcon, 33, likeCount, 3, 15, () -> emitSocialAction(slotKey, "like")));
        holder.likeIcon = likeIcon;
        holder.likeCount = likeCount;

        // Comment (MessageCircleMore size 31 matching Feed)
        SocialIconView commentIcon = new SocialIconView(context, SocialIconView.TYPE_COMMENT, false);
        TextView commentCount = createActionCountText(context, "0", 13f, true);
        rail.addView(wrapSocialButton(context, commentIcon, 31, commentCount, 3, 15, () -> emitSocialAction(slotKey, "comment")));
        holder.commentCount = commentCount;

        // Save (Bookmark size 31 matching Feed)
        SocialIconView saveIcon = new SocialIconView(context, SocialIconView.TYPE_BOOKMARK, false);
        TextView saveCount = createActionCountText(context, "0", 13f, true);
        rail.addView(wrapSocialButton(context, saveIcon, 31, saveCount, 3, 15, () -> emitSocialAction(slotKey, "save")));
        holder.saveIcon = saveIcon;
        holder.saveCount = saveCount;

        // Share (Send size 30 matching Feed)
        SocialIconView shareIcon = new SocialIconView(context, SocialIconView.TYPE_SHARE, false);
        TextView shareCount = createActionCountText(context, "0", 12f, false);
        rail.addView(wrapSocialButton(context, shareIcon, 30, shareCount, 2, 0, () -> emitSocialAction(slotKey, "share")));
        holder.shareCount = shareCount;

        return holder;
    }

    private LinearLayout wrapSocialButton(
        Context context,
        View iconView,
        int iconSizeDp,
        TextView countView,
        int textTopMarginDp,
        int bottomMarginDp,
        Runnable onClick
    ) {
        LinearLayout btn = new LinearLayout(context);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            dp(54),
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(bottomMarginDp);
        btn.setLayoutParams(lp);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setOnClickListener(v -> onClick.run());

        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(iconSizeDp), dp(iconSizeDp));
        btn.addView(iconView, iconLp);

        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        textLp.topMargin = dp(textTopMarginDp);
        btn.addView(countView, textLp);
        return btn;
    }

    private TextView createActionCountText(Context context, String initialText, float textSizeSp, boolean bold) {
        TextView tv = new TextView(context);
        tv.setText(initialText);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(textSizeSp);
        tv.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tv.setShadowLayer(4f, 0f, 1f, Color.argb(220, 0, 0, 0));
        return tv;
    }

    private void applySocialStateToHolder(SocialRailHolder holder, JSObject state) {
        if (holder == null || state == null) return;
        boolean liked = state.optBoolean("liked", false);
        boolean saved = state.optBoolean("saved", false);
        int likes = state.optInt("likesCount", 0);
        int comments = state.optInt("commentsCount", 0);
        int saves = state.optInt("savesCount", 0);
        int shares = state.optInt("sharesCount", 0);

        holder.likeIcon.setActive(liked);
        holder.likeCount.setText(String.valueOf(Math.max(0, likes)));
        holder.commentCount.setText(String.valueOf(Math.max(0, comments)));
        holder.saveIcon.setActive(saved);
        holder.saveCount.setText(String.valueOf(Math.max(0, saves)));
        holder.shareCount.setText(String.valueOf(Math.max(0, shares)));
    }

    private void emitSocialAction(String slotKey, String action) {
        JSObject payload = new JSObject();
        payload.put("slotKey", slotKey);
        payload.put("action", action);
        notifyListeners("adSocialAction", payload);
    }

    private void emitHeaderAction(String slotKey, String action) {
        JSObject payload = new JSObject();
        payload.put("slotKey", slotKey);
        payload.put("action", action);
        notifyListeners("adHeaderAction", payload);
    }

    private void emitSkipRequested(String slotKey) {
        JSObject payload = new JSObject();
        payload.put("slotKey", slotKey);
        notifyListeners("adSkipRequested", payload);
    }

    private void emitSkipUnlocked(String slotKey) {
        JSObject payload = new JSObject();
        payload.put("slotKey", slotKey);
        notifyListeners("adSkipUnlocked", payload);
    }

    private void emitPlaybackStarted(String slotKey) {
        JSObject payload = new JSObject();
        payload.put("slotKey", slotKey);
        notifyListeners("adPlaybackStarted", payload);
    }

    @Override
    protected void handleOnPause() {
        super.handleOnPause();
        if (sharedPlayerPool != null) {
            sharedPlayerPool.pauseAll();
        }
        if (activeSlotKey != null) {
            AdSlotEntry activeAd = loadedSlots.get(activeSlotKey);
            if (activeAd != null) {
                pauseSlotVideo(activeAd);
                cancelSkipCountdown(activeAd);
            }
        }
    }

    @Override
    protected void handleOnResume() {
        super.handleOnResume();
        if (nativeFeedModeEnabled && nativeFeedVisible) {
            runOnMainThread(() -> {
                if (sharedPlayerPool != null && !nativeFeedBehindWebView) {
                    sharedPlayerPool.resumeActiveIfNotUserPaused();
                }
                activateCurrentPageForActiveTab();
            });
        }
    }

    @Override
    protected void handleOnDestroy() {
        if (sharedPlayerPool != null) {
            sharedPlayerPool.releaseAll();
            sharedPlayerPool = null;
        }
        nativeFeedModeEnabled = false;
        nativeFeedVisible = false;
        destroyAllInternal();
        super.handleOnDestroy();
    }

    // ─── Instagram-Style Native ViewPager2 Feed Orchestration ───────────────────

    @PluginMethod
    public void syncFeedItems(final PluginCall call) {
        final String tab = "following".equalsIgnoreCase(safeTrim(call.getString("tab", "foryou")))
            ? "following"
            : "foryou";
        final String reqActiveTab = "following".equalsIgnoreCase(safeTrim(call.getString("activeTab", tab)))
            ? "following"
            : "foryou";
        final String itemsJson = call.getString("itemsJson", null);
        final JSArray itemsArray = call.getArray("items", null);
        final int selectedIndex = call.getInt("selectedIndex", -1);
        final int refreshEpoch = call.getInt("refreshEpoch", 0);
        final boolean visible = Boolean.TRUE.equals(call.getBoolean("visible", true));
        final boolean behindWebView = Boolean.TRUE.equals(call.getBoolean("behindWebView", false));
        final int topInsetDp = call.getInt("topInsetDp", currentTopInsetDp);
        final int bottomInsetDp = call.getInt("bottomInsetDp", currentBottomInsetDp);
        final int statusBarInsetDp = Math.max(12, call.getInt("statusBarInsetDp", currentStatusBarInsetDp));

        if (!isActivityUsable()) {
            call.resolve();
            return;
        }

        runOnMainThread(() -> {
            try {
                if (!isActivityUsable()) {
                    call.resolve();
                    return;
                }
                nativeFeedModeEnabled = true;
                activeFeedTab = reqActiveTab;
                nativeFeedVisible = visible;
                nativeFeedBehindWebView = visible && behindWebView;
                currentStatusBarInsetDp = statusBarInsetDp;

                if (!ensureNativeFeedScaffold(topInsetDp, bottomInsetDp)) {
                    call.resolve();
                    return;
                }

                JSONArray parsedArray = null;
                if (!TextUtils.isEmpty(itemsJson)) {
                    parsedArray = new JSONArray(itemsJson);
                } else if (itemsArray != null) {
                    parsedArray = itemsArray;
                }

                if (parsedArray != null) {
                    List<ReelsFeedModels.FeedPageItem> nextItems = ReelsFeedModels.FeedPageItem.parseList(parsedArray);
                    ViewPager2 targetPager = "following".equals(tab) ? followingPager : forYouPager;
                    ReelsFeedAdapter targetAdapter = "following".equals(tab) ? followingAdapter : forYouAdapter;

                    if (targetAdapter != null && targetPager != null) {
                        String oldTopKey = targetAdapter.getTopStableKey();
                        String newTopKey = nextItems.isEmpty() ? "" : nextItems.get(0).stableKey;
                        int prevEpoch = "following".equals(tab)
                            ? lastSyncedFollowingRefreshEpoch
                            : lastSyncedForYouRefreshEpoch;
                        boolean epochChanged = refreshEpoch > 0 && refreshEpoch != prevEpoch;
                        if ("following".equals(tab)) {
                            lastSyncedFollowingRefreshEpoch = refreshEpoch;
                        } else {
                            lastSyncedForYouRefreshEpoch = refreshEpoch;
                        }
                        boolean topChangedAtZero =
                            selectedIndex == 0 && !TextUtils.isEmpty(oldTopKey) && !oldTopKey.equals(newTopKey);
                        boolean forceTopReset = (selectedIndex == 0 && epochChanged) || topChangedAtZero;

                        boolean isActiveVisibleFeed =
                            nativeFeedVisible && wasFeedShown && tab.equals(activeFeedTab) && !TextUtils.isEmpty(oldTopKey);
                        targetAdapter.setFeedVisible(visible && tab.equals(activeFeedTab));
                        targetAdapter.submitList(nextItems, forceTopReset);
                        if (selectedIndex >= 0 && selectedIndex < nextItems.size()) {
                            if (forceTopReset || (!isActiveVisibleFeed && targetPager.getCurrentItem() != selectedIndex)) {
                                suppressPageCallback = true;
                                targetPager.setCurrentItem(selectedIndex, false);
                                suppressPageCallback = false;
                            }
                        }
                        if (forceTopReset && tab.equals(activeFeedTab)) {
                            lastActivatedPos = -1;
                            lastActivatedItemKey = "";
                            pendingDeferredTopActivationTab = tab;
                        }
                    }
                }

                updateActiveFeedVisibilityAndPlayback();
            } catch (Throwable err) {
                Log.w(TAG, "syncFeedItems failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void setFeedVisible(final PluginCall call) {
        final boolean visible = Boolean.TRUE.equals(call.getBoolean("visible", true));
        final boolean behindWebView = Boolean.TRUE.equals(call.getBoolean("behindWebView", false));
        final String reqActiveTab = "following".equalsIgnoreCase(safeTrim(call.getString("activeTab", activeFeedTab)))
            ? "following"
            : "foryou";
        final int topInsetDp = call.getInt("topInsetDp", currentTopInsetDp);
        final int bottomInsetDp = call.getInt("bottomInsetDp", currentBottomInsetDp);
        final int statusBarInsetDp = Math.max(12, call.getInt("statusBarInsetDp", currentStatusBarInsetDp));

        if (!isActivityUsable()) {
            call.resolve();
            return;
        }

        runOnMainThread(() -> {
            try {
                if (!isActivityUsable()) {
                    call.resolve();
                    return;
                }
                nativeFeedModeEnabled = true;
                activeFeedTab = reqActiveTab;
                nativeFeedVisible = visible;
                nativeFeedBehindWebView = visible && behindWebView;
                currentStatusBarInsetDp = statusBarInsetDp;
                if (!ensureNativeFeedScaffold(topInsetDp, bottomInsetDp)) {
                    call.resolve();
                    return;
                }
                updateActiveFeedVisibilityAndPlayback();
            } catch (Throwable err) {
                Log.w(TAG, "setFeedVisible failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void setVideoQualityPolicy(final PluginCall call) {
        final int maxHeightPx = call.getInt("maxHeightPx", 720);
        final int maxBitrateBps = call.getInt("maxBitrateBps", 2_800_000);
        final String mode = safeTrim(call.getString("mode", "auto"));
        final boolean forceLowest = Boolean.TRUE.equals(call.getBoolean("forceLowest", false));
        runOnMainThread(() -> {
            try {
                pendingQualityMaxHeightPx = maxHeightPx;
                pendingQualityMaxBitrateBps = maxBitrateBps;
                pendingQualityMode = mode.isEmpty() ? "auto" : mode;
                pendingQualityForceLowest = forceLowest;
                if (sharedPlayerPool != null) {
                    sharedPlayerPool.applyVideoQualityPolicy(
                        pendingQualityMaxHeightPx,
                        pendingQualityMaxBitrateBps,
                        pendingQualityMode,
                        pendingQualityForceLowest
                    );
                }
            } catch (Throwable err) {
                Log.w(TAG, "setVideoQualityPolicy failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void scrollToIndex(final PluginCall call) {
        final String tab = "following".equalsIgnoreCase(safeTrim(call.getString("tab", activeFeedTab)))
            ? "following"
            : "foryou";
        final int index = Math.max(0, call.getInt("index", 0));
        final boolean animated = Boolean.TRUE.equals(call.getBoolean("animated", true));

        if (!isActivityUsable()) {
            call.resolve();
            return;
        }

        runOnMainThread(() -> {
            try {
                ViewPager2 targetPager = "following".equals(tab) ? followingPager : forYouPager;
                ReelsFeedAdapter targetAdapter = "following".equals(tab) ? followingAdapter : forYouAdapter;
                if (targetPager != null && targetAdapter != null && targetAdapter.getItemCount() > 0) {
                    int clamped = Math.max(0, Math.min(targetAdapter.getItemCount() - 1, index));
                    targetPager.setUserInputEnabled(true);
                    boolean moved = targetPager.getCurrentItem() != clamped;
                    if (moved) {
                        targetPager.setCurrentItem(clamped, animated);
                    }
                    if (tab.equals(activeFeedTab) && nativeFeedVisible) {
                        ReelsFeedModels.FeedPageItem targetItem = targetAdapter.getItemAt(clamped);
                        String targetKey = targetItem != null ? targetItem.stableKey : "";
                        if (moved || !tab.equals(lastActivatedTab) || clamped != lastActivatedPos || !targetKey.equals(lastActivatedItemKey)) {
                            targetPager.post(() -> activatePagerAt(targetPager, targetAdapter, clamped, tab));
                        }
                    }
                }
            } catch (Throwable err) {
                Log.w(TAG, "scrollToIndex failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void setInboxUnreadPill(final PluginCall call) {
        final boolean visible = Boolean.TRUE.equals(call.getBoolean("visible", false));
        final int comments = Math.max(0, call.getInt("comments", 0));
        final int likes = Math.max(0, call.getInt("likes", 0));
        final int follows = Math.max(0, call.getInt("follows", 0));
        final int bottomInsetDp = Math.max(0, call.getInt("bottomInsetDp", currentBottomInsetDp));

        if (!isActivityUsable()) {
            call.resolve();
            return;
        }

        runOnMainThread(() -> {
            try {
                inboxPillRequestedVisible = visible && (comments + likes + follows > 0);
                inboxPillComments = comments;
                inboxPillLikes = likes;
                inboxPillFollows = follows;
                if (bottomInsetDp > 0) {
                    currentBottomInsetDp = bottomInsetDp;
                }
                updateInboxUnreadPillOverlay();
            } catch (Throwable err) {
                Log.w(TAG, "setInboxUnreadPill failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void setPullToRefreshState(final PluginCall call) {
        final String phase = call.getString("phase", "idle");
        final float progress = call.getFloat("progress", 0f);
        final int topInsetDp = Math.max(44, call.getInt("topInsetDp", nativePullRefreshTopDp));
        if (!isActivityUsable()) {
            call.resolve();
            return;
        }
        runOnMainThread(() -> {
            try {
                nativePullRefreshPhase = phase != null ? phase : "idle";
                nativePullRefreshProgress = Math.max(0f, Math.min(1.25f, progress));
                nativePullRefreshTopDp = topInsetDp;
                if ("idle".equals(nativePullRefreshPhase)) {
                    nativeDragPullActive = false;
                }
                updatePullToRefreshOverlay();
            } catch (Throwable err) {
                Log.w(TAG, "setPullToRefreshState failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void setSaveFeedbackToast(final PluginCall call) {
        final boolean visible = Boolean.TRUE.equals(call.getBoolean("visible", false));
        final String mode = call.getString("mode", "saved");
        final String thumbUrl = call.getString("thumbUrl", "");
        final int bottomInsetDp = Math.max(40, call.getInt("bottomInsetDp", nativeSaveToastBottomDp));
        if (!isActivityUsable()) {
            call.resolve();
            return;
        }
        runOnMainThread(() -> {
            try {
                nativeSaveToastRequested = visible;
                nativeSaveToastMode = "removed".equals(mode) ? "removed" : "saved";
                nativeSaveToastThumbUrl = thumbUrl != null ? thumbUrl.trim() : "";
                nativeSaveToastBottomDp = bottomInsetDp;
                updateSaveFeedbackToastOverlay();
            } catch (Throwable err) {
                Log.w(TAG, "setSaveFeedbackToast failed", err);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void setTopToast(final PluginCall call) {
        final boolean visible = Boolean.TRUE.equals(call.getBoolean("visible", false));
        final String message = call.getString("message", "");
        final int topInsetDp = Math.max(24, call.getInt("topInsetDp", nativeTopToastTopDp));
        if (!isActivityUsable()) {
            call.resolve();
            return;
        }
        runOnMainThread(() -> {
            try {
                nativeTopToastRequested = visible && message != null && !message.trim().isEmpty();
                nativeTopToastMessage = message != null ? message.trim() : "";
                nativeTopToastTopDp = topInsetDp;
                updateTopToastOverlay();
            } catch (Throwable err) {
                Log.w(TAG, "setTopToast failed", err);
            }
            call.resolve();
        });
    }

    private void updatePullToRefreshOverlay() {
        if (!isActivityUsable()) return;
        View webView = getBridge() != null ? getBridge().getWebView() : null;
        if (webView == null || !(webView.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) webView.getParent();
        boolean feedShowing = nativeFeedVisible && !nativeFeedBehindWebView && viewportClipContainer != null && viewportClipContainer.getVisibility() == View.VISIBLE;
        boolean shouldShow = feedShowing && !"idle".equals(nativePullRefreshPhase);

        if (!shouldShow) {
            if (nativePullRefreshView != null) {
                nativePullRefreshView.setPhaseAndProgress("idle", 0f);
                nativePullRefreshView.animate().cancel();
                if (!feedShowing) {
                    nativePullRefreshView.setAlpha(0f);
                    nativePullRefreshView.setVisibility(View.GONE);
                } else {
                    nativePullRefreshView.animate()
                        .alpha(0f)
                        .scaleX(0.72f)
                        .scaleY(0.72f)
                        .translationY(-dp(44))
                        .setDuration(200)
                        .withEndAction(() -> {
                            if (nativePullRefreshView != null && (!nativeFeedVisible || "idle".equals(nativePullRefreshPhase))) {
                                nativePullRefreshView.setVisibility(View.GONE);
                            }
                        })
                        .start();
                }
            }
            return;
        }

        if (nativePullRefreshView == null) {
            for (int i = parent.getChildCount() - 1; i >= 0; i--) {
                View existing = parent.getChildAt(i);
                if (existing instanceof PullToRefreshCircleView) {
                    parent.removeViewAt(i);
                }
            }
            nativePullRefreshView = new PullToRefreshCircleView(getActivity());
            nativePullRefreshView.setClickable(false);
            nativePullRefreshView.setFocusable(false);
            nativePullRefreshView.setElevation(dp(26));
            nativePullRefreshView.setAlpha(0f);
            nativePullRefreshView.setVisibility(View.GONE);
            parent.addView(nativePullRefreshView);
        } else if (nativePullRefreshView.getParent() != parent) {
            if (nativePullRefreshView.getParent() instanceof ViewGroup) {
                ((ViewGroup) nativePullRefreshView.getParent()).removeView(nativePullRefreshView);
            }
            parent.addView(nativePullRefreshView);
        }

        int sizePx = dp(54);
        int topMargin = dp(Math.max(52, Math.max(nativePullRefreshTopDp, currentStatusBarInsetDp + 44)));
        ViewGroup.LayoutParams rawLp = nativePullRefreshView.getLayoutParams();
        if (rawLp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) rawLp;
            flp.width = sizePx;
            flp.height = sizePx;
            flp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            flp.setMargins(0, topMargin, 0, 0);
            nativePullRefreshView.setLayoutParams(flp);
        } else if (rawLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
            mlp.width = sizePx;
            mlp.height = sizePx;
            mlp.setMargins(0, topMargin, 0, 0);
            try {
                java.lang.reflect.Field gravField = rawLp.getClass().getField("gravity");
                gravField.setInt(rawLp, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            } catch (Throwable ignored) {}
            nativePullRefreshView.setLayoutParams(mlp);
        }

        nativePullRefreshView.setVisibility(View.VISIBLE);
        nativePullRefreshView.bringToFront();
        nativePullRefreshView.setPhaseAndProgress(nativePullRefreshPhase, nativePullRefreshProgress);
        nativePullRefreshView.animate().cancel();
        if ("refreshing".equals(nativePullRefreshPhase)) {
            nativePullRefreshView.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(160)
                .start();
        } else {
            float baseP = Math.min(1f, Math.max(0f, nativePullRefreshProgress));
            float overshoot = Math.max(0f, nativePullRefreshProgress - 1f);
            float ty = -dp(44) + baseP * dp(44) + overshoot * dp(26);
            nativePullRefreshView.setAlpha(Math.min(1f, nativePullRefreshProgress * 1.6f));
            nativePullRefreshView.setScaleX(0.75f + baseP * 0.25f);
            nativePullRefreshView.setScaleY(0.75f + baseP * 0.25f);
            nativePullRefreshView.setTranslationY(ty);
        }
    }

    private void updateSaveFeedbackToastOverlay() {
        if (!isActivityUsable()) return;
        View webView = getBridge() != null ? getBridge().getWebView() : null;
        if (webView == null || !(webView.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) webView.getParent();
        boolean feedShowing = nativeFeedVisible && !nativeFeedBehindWebView && viewportClipContainer != null && viewportClipContainer.getVisibility() == View.VISIBLE;
        boolean shouldShow = feedShowing && nativeSaveToastRequested && !"removed".equals(nativeSaveToastMode);

        if (!shouldShow) {
            nativeSaveToastLastShownKey = "";
            if (nativeSaveToastView != null && nativeSaveToastView.getVisibility() == View.VISIBLE) {
                nativeSaveToastView.animate().cancel();
                nativeSaveToastView.animate()
                    .alpha(0f)
                    .setDuration(150)
                    .withEndAction(() -> {
                        if (nativeSaveToastView != null && (!nativeFeedVisible || !nativeSaveToastRequested)) {
                            nativeSaveToastView.setVisibility(View.GONE);
                        }
                    })
                    .start();
            }
            return;
        }

        if (nativeSaveToastView == null) {
            nativeSaveToastView = new LinearLayout(getActivity());
            nativeSaveToastView.setOrientation(LinearLayout.HORIZONTAL);
            nativeSaveToastView.setGravity(Gravity.CENTER_VERTICAL);
            nativeSaveToastView.setClickable(false);
            nativeSaveToastView.setFocusable(false);
            nativeSaveToastView.setElevation(dp(25));

            nativeSaveToastThumbBox = new FrameLayout(getActivity());
            GradientDrawable thumbBg = new GradientDrawable();
            thumbBg.setColor(Color.parseColor("#2A2A2E"));
            thumbBg.setCornerRadius(dp(5));
            nativeSaveToastThumbBox.setBackground(thumbBg);
            nativeSaveToastThumbBox.setClipToOutline(true);
            nativeSaveToastThumb = new ImageView(getActivity());
            nativeSaveToastThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            nativeSaveToastThumbBox.addView(nativeSaveToastThumb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(dp(24), dp(24));
            tLp.rightMargin = dp(9);
            nativeSaveToastView.addView(nativeSaveToastThumbBox, tLp);

            nativeSaveToastText = new TextView(getActivity());
            nativeSaveToastText.setTextColor(Color.WHITE);
            nativeSaveToastText.setTextSize(12f);
            nativeSaveToastText.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            );
            nativeSaveToastView.addView(nativeSaveToastText, txtLp);

            nativeSaveToastAction = new ReelsFeedModels.SocialIconView(
                getActivity(), ReelsFeedModels.SocialIconView.TYPE_BOOKMARK, true
            );
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(dp(16), dp(16));
            aLp.leftMargin = dp(10);
            nativeSaveToastView.addView(nativeSaveToastAction, aLp);

            nativeSaveToastView.setAlpha(0f);
            nativeSaveToastView.setVisibility(View.GONE);
            parent.addView(nativeSaveToastView);
        } else if (nativeSaveToastView.getParent() != parent) {
            if (nativeSaveToastView.getParent() instanceof ViewGroup) {
                ((ViewGroup) nativeSaveToastView.getParent()).removeView(nativeSaveToastView);
            }
            parent.addView(nativeSaveToastView);
        }

        boolean isRemoved = "removed".equals(nativeSaveToastMode);
        String currentShownKey = nativeSaveToastMode + "::" + nativeSaveToastThumbUrl;
        boolean alreadyShowingSame = nativeSaveToastView.getVisibility() == View.VISIBLE
            && currentShownKey.equals(nativeSaveToastLastShownKey);
        nativeSaveToastLastShownKey = currentShownKey;

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1A1A1F"));
        bg.setCornerRadius(dp(isRemoved ? 9 : 10));
        bg.setStroke(dp(1), Color.argb(30, 255, 255, 255));
        nativeSaveToastView.setBackground(bg);

        if (isRemoved) {
            nativeSaveToastView.setPadding(dp(14), dp(8), dp(14), dp(8));
            if (nativeSaveToastThumbBox != null) nativeSaveToastThumbBox.setVisibility(View.GONE);
            if (nativeSaveToastAction != null) nativeSaveToastAction.setVisibility(View.GONE);
            if (nativeSaveToastText != null) {
                LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                nativeSaveToastText.setLayoutParams(txtLp);
                nativeSaveToastText.setTextSize(12.5f);
                nativeSaveToastText.setText("Removed from saved");
            }
        } else {
            nativeSaveToastView.setPadding(dp(10), dp(6), dp(12), dp(6));
            if (nativeSaveToastThumbBox != null) {
                nativeSaveToastThumbBox.setVisibility(View.VISIBLE);
                if (nativeSaveToastThumb != null) {
                    if (!TextUtils.isEmpty(nativeSaveToastThumbUrl)) {
                        ReelsMediaCache.loadBitmapAsync(
                            nativeSaveToastThumb,
                            nativeSaveToastThumbUrl,
                            "savethumb:" + nativeSaveToastThumbUrl
                        );
                    } else {
                        nativeSaveToastThumb.setImageDrawable(null);
                    }
                }
            }
            if (nativeSaveToastAction != null) nativeSaveToastAction.setVisibility(View.VISIBLE);
            if (nativeSaveToastText != null) {
                LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                );
                nativeSaveToastText.setLayoutParams(txtLp);
                nativeSaveToastText.setTextSize(12f);
                nativeSaveToastText.setText("Saved to All Posts");
            }
        }

        int bottomMargin = dp(Math.max(88, nativeSaveToastBottomDp));
        ViewGroup.LayoutParams rawLp = nativeSaveToastView.getLayoutParams();
        if (rawLp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) rawLp;
            flp.width = isRemoved ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
            flp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            flp.gravity = isRemoved ? Gravity.CENTER : (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            flp.setMargins(dp(isRemoved ? 24 : 14), 0, dp(isRemoved ? 24 : 14), isRemoved ? 0 : bottomMargin);
            nativeSaveToastView.setLayoutParams(flp);
        } else if (rawLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
            mlp.width = isRemoved ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
            mlp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            mlp.setMargins(dp(isRemoved ? 24 : 14), 0, dp(isRemoved ? 24 : 14), isRemoved ? 0 : bottomMargin);
            try {
                java.lang.reflect.Field gravField = rawLp.getClass().getField("gravity");
                gravField.setInt(rawLp, isRemoved ? Gravity.CENTER : (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            } catch (Throwable ignored) {}
            nativeSaveToastView.setLayoutParams(mlp);
        }
        nativeSaveToastView.setVisibility(View.VISIBLE);
        nativeSaveToastView.bringToFront();
        nativeSaveToastView.setTranslationY(0f);
        nativeSaveToastView.setScaleX(1f);
        nativeSaveToastView.setScaleY(1f);
        if (!alreadyShowingSame) {
            nativeSaveToastView.animate().cancel();
            nativeSaveToastView.animate().alpha(1f).setDuration(140).start();
        } else {
            nativeSaveToastView.setAlpha(1f);
        }
    }

    private void updateTopToastOverlay() {
        if (!isActivityUsable()) return;
        View webView = getBridge() != null ? getBridge().getWebView() : null;
        if (webView == null || !(webView.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) webView.getParent();
        boolean feedShowing = nativeFeedVisible && viewportClipContainer != null && viewportClipContainer.getVisibility() == View.VISIBLE;
        boolean shouldShow = feedShowing && nativeTopToastRequested && !nativeTopToastMessage.isEmpty();

        if (!shouldShow) {
            if (nativeTopToastView != null) {
                nativeTopToastView.animate().cancel();
                nativeTopToastView.animate()
                    .alpha(0f)
                    .setDuration(180)
                    .withEndAction(() -> {
                        if (nativeTopToastView != null && (!nativeFeedVisible || !nativeTopToastRequested)) {
                            nativeTopToastView.setVisibility(View.GONE);
                        }
                    })
                    .start();
            }
            return;
        }

        if (nativeTopToastView == null) {
            nativeTopToastView = new LinearLayout(getActivity());
            nativeTopToastView.setOrientation(LinearLayout.HORIZONTAL);
            nativeTopToastView.setGravity(Gravity.CENTER_VERTICAL);
            nativeTopToastView.setClickable(false);
            nativeTopToastView.setFocusable(false);
            nativeTopToastView.setElevation(dp(25));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.argb(242, 24, 24, 27));
            bg.setCornerRadius(dp(24));
            bg.setStroke(dp(1), Color.parseColor("#3F3F46"));
            nativeTopToastView.setBackground(bg);
            nativeTopToastView.setPadding(dp(16), dp(11), dp(16), dp(11));

            TextView check = new TextView(getActivity());
            check.setText("✓");
            check.setTextColor(Color.parseColor("#22C55E"));
            check.setTextSize(15f);
            check.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            cLp.rightMargin = dp(8);
            nativeTopToastView.addView(check, cLp);

            nativeTopToastText = new TextView(getActivity());
            nativeTopToastText.setTextColor(Color.WHITE);
            nativeTopToastText.setTextSize(13.5f);
            nativeTopToastText.setTypeface(Typeface.DEFAULT_BOLD);
            nativeTopToastText.setMaxLines(2);
            nativeTopToastText.setEllipsize(TextUtils.TruncateAt.END);
            nativeTopToastView.addView(nativeTopToastText);
            nativeTopToastView.setAlpha(0f);
            nativeTopToastView.setVisibility(View.GONE);
            parent.addView(nativeTopToastView);
        } else if (nativeTopToastView.getParent() != parent) {
            if (nativeTopToastView.getParent() instanceof ViewGroup) {
                ((ViewGroup) nativeTopToastView.getParent()).removeView(nativeTopToastView);
            }
            parent.addView(nativeTopToastView);
        }

        if (nativeTopToastText != null) {
            nativeTopToastText.setText(nativeTopToastMessage);
        }
        int topMargin = dp(Math.max(nativeTopToastTopDp, currentStatusBarInsetDp + 44));
        ViewGroup.LayoutParams rawLp = nativeTopToastView.getLayoutParams();
        if (rawLp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) rawLp;
            flp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            flp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            flp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            flp.setMargins(dp(20), topMargin, dp(20), 0);
            nativeTopToastView.setLayoutParams(flp);
        } else if (rawLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
            mlp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            mlp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            mlp.setMargins(dp(20), topMargin, dp(20), 0);
            try {
                java.lang.reflect.Field gravField = rawLp.getClass().getField("gravity");
                gravField.setInt(rawLp, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            } catch (Throwable ignored) {}
            nativeTopToastView.setLayoutParams(mlp);
        }
        nativeTopToastView.setVisibility(View.VISIBLE);
        nativeTopToastView.bringToFront();
        nativeTopToastView.animate().cancel();
        nativeTopToastView.animate().alpha(1f).setDuration(180).start();
    }

    /**
     * White circular pull-to-refresh badge with rotating RotateCw arrow matching PullToRefreshIndicator.tsx.
     */
    private static final class PullToRefreshCircleView extends View {
        private final float density;
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arrowFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrowHead = new Path();
        private final RectF arcRect = new RectF();
        private String phase = "idle";
        private float progress = 0f;
        private boolean attached = false;
        private long spinStartMs = 0L;

        PullToRefreshCircleView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            shadowPaint.setColor(Color.argb(60, 0, 0, 0));
            shadowPaint.setStyle(Paint.Style.FILL);
            circlePaint.setColor(Color.WHITE);
            circlePaint.setStyle(Paint.Style.FILL);
            arcPaint.setColor(Color.parseColor("#111111"));
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(2.6f * density);
            arcPaint.setStrokeCap(Paint.Cap.BUTT);
            arrowFillPaint.setColor(Color.parseColor("#111111"));
            arrowFillPaint.setStyle(Paint.Style.FILL);
            setWillNotDraw(false);
        }

        void setPhaseAndProgress(String nextPhase, float nextProgress) {
            boolean wasRefreshing = "refreshing".equals(this.phase);
            this.phase = nextPhase != null ? nextPhase : "idle";
            this.progress = nextProgress;
            if ("refreshing".equals(this.phase) && !wasRefreshing) {
                spinStartMs = android.os.SystemClock.uptimeMillis();
            }
            invalidate();
            if ("refreshing".equals(this.phase) && attached && getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            if ("refreshing".equals(phase) && getVisibility() == VISIBLE) {
                spinStartMs = android.os.SystemClock.uptimeMillis();
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            attached = false;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = 20.5f * density;

            // Soft shadow + crisp white circular badge
            canvas.drawCircle(cx, cy + 2f * density, r + 1f * density, shadowPaint);
            canvas.drawCircle(cx, cy, r, circlePaint);

            boolean refreshing = "refreshing".equals(phase);
            int iconColor = refreshing ? Color.parseColor("#3A3A3C") : Color.parseColor("#111111");
            arcPaint.setColor(iconColor);
            arrowFillPaint.setColor(iconColor);

            float sweepDeg;
            float rotDeg;
            if (refreshing) {
                long elapsed = Math.max(0L, android.os.SystemClock.uptimeMillis() - spinStartMs);
                rotDeg = ((elapsed % 850L) / 850f) * 360f;
                sweepDeg = 268f;
            } else {
                float p = Math.max(0f, Math.min(1.15f, progress));
                rotDeg = p * 220f;
                sweepDeg = Math.max(24f, Math.min(268f, p * 268f));
            }

            float ar = 7.6f * density;
            float startDeg = -140f;
            float endDeg = startDeg + sweepDeg;
            arcRect.set(cx - ar, cy - ar, cx + ar, cy + ar);

            canvas.save();
            canvas.rotate(rotDeg, cx, cy);
            canvas.drawArc(arcRect, startDeg, sweepDeg, false, arcPaint);

            // Solid filled triangle arrowhead pointing strictly clockwise at the arc's leading tip
            double rad = Math.toRadians(endDeg);
            float nx = (float) Math.cos(rad);
            float ny = (float) Math.sin(rad);
            float tx = -ny;
            float ty = nx;
            float bx = cx + ar * nx;
            float by = cy + ar * ny;
            arrowHead.reset();
            arrowHead.moveTo(bx + tx * 5.2f * density, by + ty * 5.2f * density);
            arrowHead.lineTo(bx - tx * 0.5f * density + nx * 3.8f * density, by - ty * 0.5f * density + ny * 3.8f * density);
            arrowHead.lineTo(bx - tx * 0.5f * density - nx * 3.8f * density, by - ty * 0.5f * density - ny * 3.8f * density);
            arrowHead.close();
            canvas.drawPath(arrowHead, arrowFillPaint);
            canvas.restore();

            if (refreshing && attached && getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }
    }

    private void updateInboxUnreadPillOverlay() {
        if (!isActivityUsable()) return;
        View webView = getBridge() != null ? getBridge().getWebView() : null;
        if (webView == null || !(webView.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup parent = (ViewGroup) webView.getParent();
        boolean shouldShow = nativeFeedVisible && !nativeFeedBehindWebView && inboxPillRequestedVisible &&
            viewportClipContainer != null && viewportClipContainer.getVisibility() == View.VISIBLE;

        if (!shouldShow) {
            if (inboxUnreadPillView != null) {
                inboxUnreadPillView.animate().cancel();
                inboxUnreadPillView.animate()
                    .alpha(0f)
                    .scaleX(0.84f)
                    .scaleY(0.84f)
                    .translationY(dp(6))
                    .setDuration(150)
                    .withEndAction(() -> {
                        if (inboxUnreadPillView != null && (!nativeFeedVisible || !inboxPillRequestedVisible)) {
                            inboxUnreadPillView.setVisibility(View.GONE);
                        }
                    })
                    .start();
            }
            return;
        }

        if (inboxUnreadPillView == null) {
            inboxUnreadPillView = new InboxUnreadPillView(getActivity());
            inboxUnreadPillView.setClickable(false);
            inboxUnreadPillView.setFocusable(false);
            inboxUnreadPillView.setElevation(dp(24));
            inboxUnreadPillView.setAlpha(0f);
            inboxUnreadPillView.setVisibility(View.GONE);
            parent.addView(inboxUnreadPillView);
        } else if (inboxUnreadPillView.getParent() != parent) {
            if (inboxUnreadPillView.getParent() instanceof ViewGroup) {
                ((ViewGroup) inboxUnreadPillView.getParent()).removeView(inboxUnreadPillView);
            }
            parent.addView(inboxUnreadPillView);
        }

        inboxUnreadPillView.setCounts(inboxPillComments, inboxPillLikes, inboxPillFollows);
        int pillW = inboxUnreadPillView.getDesiredWidthPx();
        int pillH = inboxUnreadPillView.getDesiredHeightPx();
        int parentW = parent.getWidth();
        if (parentW <= 0) {
            parentW = getActivity().getResources().getDisplayMetrics().widthPixels;
        }
        // BottomNav has 5 equal tabs: Home(0.1), Friends(0.3), +(0.5), Inbox(0.7), Profile(0.9)
        int inboxCenterX = Math.round(parentW * 0.70f);
        int shiftLeftPx = dp(18);
        int leftMargin = Math.max(dp(8), Math.min(parentW - pillW - dp(8), inboxCenterX - (pillW / 2) - shiftLeftPx));
        int pointerTipX = Math.max(dp(20), Math.min(pillW - dp(20), inboxCenterX - leftMargin));
        inboxUnreadPillView.setPointerTipX(pointerTipX);

        // Position pointer tip right above the Inbox icon along the top edge of BottomNav
        // (view height includes 12dp glowPadPx below the pointer tip).
        int bottomMargin = dp(Math.max(0, currentBottomInsetDp - 18));

        ViewGroup.LayoutParams rawLp = inboxUnreadPillView.getLayoutParams();
        if (rawLp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) rawLp;
            flp.width = pillW;
            flp.height = pillH;
            flp.gravity = Gravity.BOTTOM | Gravity.START;
            flp.setMargins(leftMargin, 0, 0, bottomMargin);
            inboxUnreadPillView.setLayoutParams(flp);
        } else if (rawLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
            mlp.width = pillW;
            mlp.height = pillH;
            mlp.setMargins(leftMargin, 0, 0, bottomMargin);
            try {
                java.lang.reflect.Field gravField = rawLp.getClass().getField("gravity");
                gravField.setInt(rawLp, Gravity.BOTTOM | Gravity.START);
            } catch (Throwable ignored) {}
            inboxUnreadPillView.setLayoutParams(mlp);
        }

        boolean wasHidden = inboxUnreadPillView.getVisibility() != View.VISIBLE;
        inboxUnreadPillView.setVisibility(View.VISIBLE);
        inboxUnreadPillView.bringToFront();
        inboxUnreadPillView.invalidate();
        if (wasHidden) {
            inboxUnreadPillView.animate().cancel();
            inboxUnreadPillView.setAlpha(0.25f);
            inboxUnreadPillView.setScaleX(0.84f);
            inboxUnreadPillView.setScaleY(0.84f);
            inboxUnreadPillView.setTranslationY(dp(8));
            inboxUnreadPillView.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(180)
                .start();
        }
    }

    /**
     * Glowing pink speech-bubble notification pill matching BottomNav's Inbox pill in src/app/index.tsx.
     */
    private static final class InboxUnreadPillView extends View {
        private final float density;
        private final float scaledDensity;
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bubblePath = new Path();
        private final Path iconPath = new Path();
        private final float glowPadPx;
        private final float bodyHeightPx;
        private final float pointerHeightPx;
        private final float pointerHalfWPx;
        private final float cornerRadiusPx;

        private int comments = 0;
        private int likes = 0;
        private int follows = 0;
        private float pointerTipLocalX = 0f;

        InboxUnreadPillView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            this.scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
            this.glowPadPx = 12f * density;
            this.bodyHeightPx = 34f * density;
            this.pointerHeightPx = 7f * density;
            this.pointerHalfWPx = 7f * density;
            this.cornerRadiusPx = 11f * density;

            setLayerType(LAYER_TYPE_SOFTWARE, null);
            glowPaint.setColor(Color.argb(180, 255, 35, 105));
            glowPaint.setShadowLayer(10f * density, 0f, 1.5f * density, Color.argb(215, 255, 30, 105));

            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(1.35f * density);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);

            iconPaint.setStyle(Paint.Style.FILL);
            iconPaint.setColor(Color.WHITE);
            dotPaint.setStyle(Paint.Style.FILL);
            dotPaint.setColor(Color.parseColor("#FE2557"));

            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(14f * scaledDensity);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        }

        private String fmt(int count) {
            return count > 99 ? "99+" : String.valueOf(count);
        }

        void setCounts(int comments, int likes, int follows) {
            this.comments = comments;
            this.likes = likes;
            this.follows = follows;
            invalidate();
        }

        void setPointerTipX(int tipXInsideView) {
            this.pointerTipLocalX = tipXInsideView;
            invalidate();
        }

        int getDesiredWidthPx() {
            float iconW = 15.5f * density;
            float iconGap = 5f * density;
            float segGap = 12f * density;
            float padX = 14f * density;
            float contentW =
                iconW + iconGap + textPaint.measureText(fmt(comments)) + segGap +
                iconW + iconGap + textPaint.measureText(fmt(likes)) + segGap +
                iconW + iconGap + textPaint.measureText(fmt(follows));
            int bodyW = Math.max(Math.round(126f * density), Math.round(contentW + padX * 2f));
            return bodyW + Math.round(glowPadPx * 2f);
        }

        int getDesiredHeightPx() {
            return Math.round(bodyHeightPx + pointerHeightPx + glowPadPx * 2f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float left = glowPadPx;
            float top = glowPadPx;
            float right = w - glowPadPx;
            float bottom = top + bodyHeightPx;
            float tipX = pointerTipLocalX > 0f
                ? Math.max(left + 18f * density, Math.min(right - 18f * density, pointerTipLocalX))
                : (left + right) * 0.5f;
            float r = cornerRadiusPx;

            bubblePath.reset();
            bubblePath.moveTo(left + r, top);
            bubblePath.lineTo(right - r, top);
            bubblePath.quadTo(right, top, right, top + r);
            bubblePath.lineTo(right, bottom - r);
            bubblePath.quadTo(right, bottom, right - r, bottom);
            bubblePath.lineTo(tipX + pointerHalfWPx, bottom);
            bubblePath.lineTo(tipX, bottom + pointerHeightPx);
            bubblePath.lineTo(tipX - pointerHalfWPx, bottom);
            bubblePath.lineTo(left + r, bottom);
            bubblePath.quadTo(left, bottom, left, bottom - r);
            bubblePath.lineTo(left, top + r);
            bubblePath.quadTo(left, top, left + r, top);
            bubblePath.close();

            fillPaint.setShader(new LinearGradient(
                left, top, right, bottom,
                new int[]{Color.parseColor("#FF3D7F"), Color.parseColor("#FE2557"), Color.parseColor("#E6144C")},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP
            ));
            strokePaint.setShader(new LinearGradient(
                left, top, right, bottom,
                new int[]{Color.parseColor("#FFD6E7"), Color.parseColor("#FF82B3"), Color.parseColor("#FFC0D9")},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP
            ));

            canvas.drawPath(bubblePath, glowPaint);
            canvas.drawPath(bubblePath, fillPaint);
            canvas.drawPath(bubblePath, strokePaint);

            String cTxt = fmt(comments);
            String lTxt = fmt(likes);
            String fTxt = fmt(follows);
            float iconW = 15.5f * density;
            float iconGap = 5f * density;
            float segGap = 12f * density;
            float cW = iconW + iconGap + textPaint.measureText(cTxt);
            float lW = iconW + iconGap + textPaint.measureText(lTxt);
            float fW = iconW + iconGap + textPaint.measureText(fTxt);
            float totalContentW = cW + segGap + lW + segGap + fW;

            float x = left + ((right - left) - totalContentW) * 0.5f;
            float centerY = (top + bottom) * 0.5f;
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float textBaseline = centerY - (fm.ascent + fm.descent) * 0.5f;

            // 1. Comment bubble icon + count
            drawCommentIcon(canvas, x, centerY - iconW * 0.5f, iconW);
            x += iconW + iconGap;
            canvas.drawText(cTxt, x, textBaseline, textPaint);
            x += textPaint.measureText(cTxt) + segGap;

            // 2. Heart icon + count
            drawHeartIcon(canvas, x, centerY - iconW * 0.5f, iconW);
            x += iconW + iconGap;
            canvas.drawText(lTxt, x, textBaseline, textPaint);
            x += textPaint.measureText(lTxt) + segGap;

            // 3. User icon + count
            drawUserIcon(canvas, x, centerY - iconW * 0.5f, iconW);
            x += iconW + iconGap;
            canvas.drawText(fTxt, x, textBaseline, textPaint);
        }

        private void drawCommentIcon(Canvas canvas, float ox, float oy, float s) {
            float k = s / 24f;
            RectF oval = new RectF(ox + 2.6f * k, oy + 3.2f * k, ox + 21.4f * k, oy + 19.0f * k);
            canvas.drawOval(oval, iconPaint);
            iconPath.reset();
            iconPath.moveTo(ox + 5.9f * k, oy + 16.5f * k);
            iconPath.lineTo(ox + 4.8f * k, oy + 20.6f * k);
            iconPath.lineTo(ox + 9.2f * k, oy + 18.4f * k);
            iconPath.close();
            canvas.drawPath(iconPath, iconPaint);
            float dotR = 1.3f * k;
            canvas.drawCircle(ox + 8.2f * k, oy + 11.1f * k, dotR, dotPaint);
            canvas.drawCircle(ox + 12.0f * k, oy + 11.1f * k, dotR, dotPaint);
            canvas.drawCircle(ox + 15.8f * k, oy + 11.1f * k, dotR, dotPaint);
        }

        private void drawHeartIcon(Canvas canvas, float ox, float oy, float s) {
            float k = s / 24f;
            iconPath.reset();
            iconPath.moveTo(ox + 12f * k, oy + 20.6f * k);
            iconPath.cubicTo(ox + 5.2f * k, oy + 15.5f * k, ox + 2.4f * k, oy + 11.6f * k, ox + 2.4f * k, oy + 8.3f * k);
            iconPath.cubicTo(ox + 2.4f * k, oy + 5.1f * k, ox + 5.0f * k, oy + 3.2f * k, ox + 7.9f * k, oy + 3.2f * k);
            iconPath.cubicTo(ox + 9.8f * k, oy + 3.2f * k, ox + 11.3f * k, oy + 4.4f * k, ox + 12f * k, oy + 5.8f * k);
            iconPath.cubicTo(ox + 12.7f * k, oy + 4.4f * k, ox + 14.2f * k, oy + 3.2f * k, ox + 16.1f * k, oy + 3.2f * k);
            iconPath.cubicTo(ox + 19.0f * k, oy + 3.2f * k, ox + 21.6f * k, oy + 5.1f * k, ox + 21.6f * k, oy + 8.3f * k);
            iconPath.cubicTo(ox + 21.6f * k, oy + 11.6f * k, ox + 18.8f * k, oy + 15.5f * k, ox + 12f * k, oy + 20.6f * k);
            iconPath.close();
            canvas.drawPath(iconPath, iconPaint);
        }

        private void drawUserIcon(Canvas canvas, float ox, float oy, float s) {
            float k = s / 24f;
            canvas.drawCircle(ox + 12f * k, oy + 7.6f * k, 3.8f * k, iconPaint);
            RectF body = new RectF(ox + 4.5f * k, oy + 13.6f * k, ox + 19.5f * k, oy + 22.8f * k);
            canvas.drawArc(body, 180f, 180f, true, iconPaint);
        }
    }

    private boolean ensureNativeFeedScaffold(int topInsetDp, int bottomInsetDp) {
        FrameLayout clip = ensureViewportContainer(topInsetDp, bottomInsetDp);
        if (clip == null || !isActivityUsable()) return false;
        Activity activity = getActivity();
        WebView webView = getBridge() != null ? getBridge().getWebView() : null;

        if (sharedPlayerPool == null) {
            sharedPlayerPool = new ReelsPlayerPool(activity.getApplicationContext());
            sharedPlayerPool.applyVideoQualityPolicy(
                pendingQualityMaxHeightPx,
                pendingQualityMaxBitrateBps,
                pendingQualityMode,
                pendingQualityForceLowest
            );
        }

        if (nativeFeedRoot == null) {
            nativeFeedRoot = new ReelsFeedRootContainer(activity, webView);
            clip.addView(nativeFeedRoot, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));

            ReelsFeedAdapter.FeedHostCallbacks hostCallbacks = new ReelsFeedAdapter.FeedHostCallbacks() {
                @Override
                public void onOrganicAction(ReelsFeedModels.FeedPageItem item, String action) {
                    emitFeedVideoAction(item.id, action, activeFeedTab);
                }

                @Override
                public void bindAdSlotToHolder(ReelsFeedAdapter.NativeAdViewHolder holder, ReelsFeedModels.FeedPageItem item) {
                    bindAdSlotToNativeHolder(holder, item);
                }

                @Override
                public void unbindAdSlotFromHolder(ReelsFeedAdapter.NativeAdViewHolder holder) {
                    unbindAdSlotFromNativeHolder(holder);
                }

                @Override
                public boolean isSwipeLockedForAd() {
                    return isSwipeLockedForActivePage();
                }

                @Override
                public void onPullRefreshRequested() {
                    emitFeedPullToRefresh();
                }

                @Override
                public void onFirstFrameRendered(String videoId) {
                    dismissInitialFeedSkeleton();
                }

                @Override
                public void onPlaybackError(String videoId) {
                    dismissInitialFeedSkeleton();
                }

                @Override
                public void onStallSkeletonShown(String videoId) {
                    dismissInitialFeedSkeleton();
                }

                @Override
                public boolean isInitialLaunchSkeletonActive() {
                    return !initialSkeletonDismissed && initialFeedSkeletonView != null && initialFeedSkeletonView.getVisibility() == View.VISIBLE;
                }
            };

            forYouAdapter = new ReelsFeedAdapter(hostCallbacks);
            forYouAdapter.attachPlayerPool(sharedPlayerPool);
            followingAdapter = new ReelsFeedAdapter(hostCallbacks);
            followingAdapter.attachPlayerPool(sharedPlayerPool);

            forYouPager = createConfiguredPager(activity, forYouAdapter, "foryou");
            followingPager = createConfiguredPager(activity, followingAdapter, "following");

            nativeFeedRoot.addView(forYouPager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            nativeFeedRoot.addView(followingPager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
        }

        nativeFeedRoot.setHeaderPassThroughPx(currentTopInsetDp > 0 ? dp(currentTopInsetDp) : 0);
        return true;
    }

    private ViewPager2 createConfiguredPager(Context context, ReelsFeedAdapter adapter, final String tabKey) {
        ViewPager2 pager = new ViewPager2(context);
        pager.setOrientation(ViewPager2.ORIENTATION_VERTICAL);
        pager.setOffscreenPageLimit(1);
        pager.setAdapter(adapter);
        View child0 = pager.getChildAt(0);
        if (child0 instanceof RecyclerView) {
            RecyclerView rv = (RecyclerView) child0;
            rv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            rv.setItemViewCacheSize(2);
        }
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                super.onPageSelected(position);
                if (suppressPageCallback) return;
                if (!tabKey.equals(activeFeedTab) || !nativeFeedVisible) return;
                if (position > 0) {
                    dismissInitialFeedSkeleton();
                }
                activatePagerAt(pager, adapter, position, tabKey);
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                super.onPageScrollStateChanged(state);
                if (state != ViewPager2.SCROLL_STATE_IDLE || suppressPageCallback) return;
                if (!tabKey.equals(activeFeedTab) || !nativeFeedVisible) return;
                int pos = pager.getCurrentItem();
                ReelsFeedModels.FeedPageItem curItem = adapter.getItemAt(pos);
                if (curItem == null) return;
                if (!tabKey.equals(lastActivatedTab) || pos != lastActivatedPos || !curItem.stableKey.equals(lastActivatedItemKey)) {
                    activatePagerAt(pager, adapter, pos, tabKey);
                } else if (curItem.viewType == ReelsFeedModels.VIEW_TYPE_ORGANIC_VIDEO && sharedPlayerPool != null) {
                    sharedPlayerPool.ensurePlayingIfBound(curItem.id);
                }
            }
        });
        return pager;
    }

    private void showInitialFeedSkeletonIfNeeded() {
        if (initialSkeletonDismissed || viewportClipContainer == null || !isActivityUsable()) return;
        if (initialFeedSkeletonView == null) {
            initialFeedSkeletonView = new InitialFeedSkeletonView(getActivity());
            initialFeedSkeletonView.setElevation(dp(22));
            initialFeedSkeletonView.setClickable(false);
            initialFeedSkeletonView.setFocusable(false);
        }
        if (initialFeedSkeletonView.getParent() != viewportClipContainer) {
            if (initialFeedSkeletonView.getParent() instanceof ViewGroup) {
                ((ViewGroup) initialFeedSkeletonView.getParent()).removeView(initialFeedSkeletonView);
            }
            viewportClipContainer.addView(
                initialFeedSkeletonView,
                new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            );
        }
        initialFeedSkeletonView.setStatusBarTopInsetDp(currentStatusBarInsetDp);
        initialFeedSkeletonView.setAlpha(1f);
        initialFeedSkeletonView.setVisibility(View.VISIBLE);
        initialFeedSkeletonView.bringToFront();
        // Do NOT auto-dismiss on a timer: keep Photo 1 visible strictly until first video frame renders,
        // user scrolls past item 0, or an error/offline loader needs to take over.
        if (initialSkeletonTimeoutRunnable != null) {
            mainHandler.removeCallbacks(initialSkeletonTimeoutRunnable);
            initialSkeletonTimeoutRunnable = null;
        }
    }

    private void dismissInitialFeedSkeleton() {
        if (initialSkeletonDismissed) return;
        initialSkeletonDismissed = true;
        if (initialSkeletonTimeoutRunnable != null) {
            mainHandler.removeCallbacks(initialSkeletonTimeoutRunnable);
            initialSkeletonTimeoutRunnable = null;
        }
        if (initialFeedSkeletonView != null) {
            final View skel = initialFeedSkeletonView;
            skel.animate().cancel();
            skel.animate()
                .alpha(0f)
                .setDuration(200)
                .withEndAction(() -> {
                    skel.setVisibility(View.GONE);
                    if (skel.getParent() instanceof ViewGroup) {
                        ((ViewGroup) skel.getParent()).removeView(skel);
                    }
                    if (initialFeedSkeletonView == skel) {
                        initialFeedSkeletonView = null;
                    }
                })
                .start();
        }
    }

    /**
     * Dark Reels launch skeleton matching FeedLoadingPlaceholder in src/app/index.tsx.
     */
    private static final class InitialFeedSkeletonView extends View {
        private final float density;
        private final float scaledDensity;
        private final Paint bgPaint = new Paint();
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint boxFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path iconPath = new Path();
        private final RectF rect = new RectF();
        private int topInsetDp = 12;
        private long animStartMs = 0L;
        private boolean attached = false;

        InitialFeedSkeletonView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            this.scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
            bgPaint.setColor(Color.parseColor("#0A0A0C"));
            barPaint.setColor(Color.parseColor("#555559"));
            barPaint.setStyle(Paint.Style.FILL);
            strokePaint.setColor(Color.parseColor("#555559"));
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(2f * density);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            boxFillPaint.setColor(Color.parseColor("#141417"));
            boxFillPaint.setStyle(Paint.Style.FILL);
            textPaint.setColor(Color.parseColor("#5E5E63"));
            textPaint.setTextSize(12f * scaledDensity);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
            setWillNotDraw(false);
        }

        void setStatusBarTopInsetDp(int insetDp) {
            this.topInsetDp = Math.max(12, insetDp);
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            animStartMs = android.os.SystemClock.uptimeMillis();
            postInvalidateOnAnimation();
        }

        @Override
        protected void onDetachedFromWindow() {
            attached = false;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            canvas.drawRect(0f, 0f, w, h, bgPaint);

            long elapsed = Math.max(0L, android.os.SystemClock.uptimeMillis() - animStartMs);
            float phase = (float) Math.sin((elapsed / 1560.0) * Math.PI * 2.0) * 0.5f + 0.5f;
            int pulseAlpha = Math.round((0.86f + 0.14f * phase) * 255f);
            barPaint.setAlpha(pulseAlpha);
            strokePaint.setAlpha(pulseAlpha);
            textPaint.setAlpha(pulseAlpha);

            // Top 3 skeleton pills
            float topY = (topInsetDp + 10f) * density;
            float pillH = 15f * density;
            float pillR = pillH * 0.5f;
            float leftX = 24f * density;
            float rightPad = 18f * density;
            float usableW = w - leftX - rightPad;
            float p1W = usableW * 0.27f;
            float p2W = usableW * 0.27f;
            float p3W = usableW * 0.16f;
            rect.set(leftX, topY, leftX + p1W, topY + pillH);
            canvas.drawRoundRect(rect, pillR, pillR, barPaint);
            float p2X = leftX + (usableW - p2W) * 0.5f;
            rect.set(p2X, topY, p2X + p2W, topY + pillH);
            canvas.drawRoundRect(rect, pillR, pillR, barPaint);
            float p3X = w - rightPad - p3W;
            rect.set(p3X, topY, p3X + p3W, topY + pillH);
            canvas.drawRoundRect(rect, pillR, pillR, barPaint);

            // Right rail skeleton (bottom-aligned above bottomNav)
            float cx = w - 34f * density;
            float discSize = 44f * density;
            float discTop = h - 14f * density - discSize;
            rect.set(cx - discSize * 0.5f, discTop, cx + discSize * 0.5f, discTop + discSize);
            canvas.drawRoundRect(rect, 10f * density, 10f * density, boxFillPaint);
            int prevStrokeColor = strokePaint.getColor();
            float prevStrokeW = strokePaint.getStrokeWidth();
            strokePaint.setColor(Color.parseColor("#3E3E44"));
            strokePaint.setStrokeWidth(1.5f * density);
            strokePaint.setAlpha(pulseAlpha);
            canvas.drawRoundRect(rect, 10f * density, 10f * density, strokePaint);
            strokePaint.setColor(prevStrokeColor);
            strokePaint.setStrokeWidth(prevStrokeW);
            strokePaint.setAlpha(pulseAlpha);
            // Simple music note inside box
            float nCx = cx;
            float nCy = discTop + discSize * 0.5f;
            canvas.drawCircle(nCx - 3.5f * density, nCy + 5f * density, 3.2f * density, strokePaint);
            canvas.drawCircle(nCx + 5.5f * density, nCy + 3.5f * density, 3.2f * density, strokePaint);
            canvas.drawLine(nCx - 0.5f * density, nCy + 5f * density, nCx - 0.5f * density, nCy - 7f * density, strokePaint);
            canvas.drawLine(nCx + 8.5f * density, nCy + 3.5f * density, nCx + 8.5f * density, nCy - 8.5f * density, strokePaint);
            canvas.drawLine(nCx - 0.5f * density, nCy - 7f * density, nCx + 8.5f * density, nCy - 8.5f * density, strokePaint);

            float stepY = 56f * density;
            float shareY = discTop - 26f * density - 12f * density;
            // Share (paper plane outline)
            drawPlaneIcon(canvas, cx, shareY, 22f * density);
            canvas.drawText("0", cx, shareY + 26f * density, textPaint);

            // Bookmark (filled)
            float saveY = shareY - stepY;
            drawBookmarkIcon(canvas, cx, saveY, 20f * density);
            canvas.drawText("0", cx, saveY + 26f * density, textPaint);

            // Comment bubble (outline with dots)
            float commentY = saveY - stepY;
            drawCommentOutlineIcon(canvas, cx, commentY, 24f * density);
            canvas.drawText("0", cx, commentY + 26f * density, textPaint);

            // Heart (filled)
            float heartY = commentY - stepY;
            drawHeartIcon(canvas, cx, heartY, 24f * density);
            canvas.drawText("0", cx, heartY + 26f * density, textPaint);

            // Avatar circle above heart
            float avR = 23f * density;
            float avCy = heartY - 46f * density;
            canvas.drawCircle(cx, avCy, avR, barPaint);

            // Bottom-left caption bars + dot & song bar
            float blX = 16f * density;
            float barH = 11f * density;
            float barR = barH * 0.5f;
            float row3Cy = h - 22f * density;
            float dotR = 10f * density;
            canvas.drawCircle(blX + dotR, row3Cy, dotR, barPaint);
            rect.set(blX + dotR * 2f + 8f * density, row3Cy - barH * 0.5f, blX + dotR * 2f + 8f * density + 108f * density, row3Cy + barH * 0.5f);
            canvas.drawRoundRect(rect, barR, barR, barPaint);

            float row2Bottom = row3Cy - dotR - 10f * density;
            rect.set(blX, row2Bottom - barH, blX + 210f * density, row2Bottom);
            canvas.drawRoundRect(rect, barR, barR, barPaint);

            float row1Bottom = row2Bottom - barH - 10f * density;
            rect.set(blX, row1Bottom - barH, blX + 120f * density, row1Bottom);
            canvas.drawRoundRect(rect, barR, barR, barPaint);

            if (attached && getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }

        private void drawHeartIcon(Canvas canvas, float cx, float cy, float s) {
            float k = s / 24f;
            float ox = cx - s * 0.5f;
            float oy = cy - s * 0.5f;
            iconPath.reset();
            iconPath.moveTo(ox + 12f * k, oy + 20.6f * k);
            iconPath.cubicTo(ox + 5.2f * k, oy + 15.5f * k, ox + 2.4f * k, oy + 11.6f * k, ox + 2.4f * k, oy + 8.3f * k);
            iconPath.cubicTo(ox + 2.4f * k, oy + 5.1f * k, ox + 5.0f * k, oy + 3.2f * k, ox + 7.9f * k, oy + 3.2f * k);
            iconPath.cubicTo(ox + 9.8f * k, oy + 3.2f * k, ox + 11.3f * k, oy + 4.4f * k, ox + 12f * k, oy + 5.8f * k);
            iconPath.cubicTo(ox + 12.7f * k, oy + 4.4f * k, ox + 14.2f * k, oy + 3.2f * k, ox + 16.1f * k, oy + 3.2f * k);
            iconPath.cubicTo(ox + 19.0f * k, oy + 3.2f * k, ox + 21.6f * k, oy + 5.1f * k, ox + 21.6f * k, oy + 8.3f * k);
            iconPath.cubicTo(ox + 21.6f * k, oy + 11.6f * k, ox + 18.8f * k, oy + 15.5f * k, ox + 12f * k, oy + 20.6f * k);
            iconPath.close();
            canvas.drawPath(iconPath, barPaint);
        }

        private void drawCommentOutlineIcon(Canvas canvas, float cx, float cy, float s) {
            float k = s / 24f;
            float ox = cx - s * 0.5f;
            float oy = cy - s * 0.5f;
            iconPath.reset();
            iconPath.moveTo(ox + 3.0f * k, oy + 16.3f * k);
            iconPath.cubicTo(ox + 3.1f * k, oy + 16.7f * k, ox + 3.2f * k, oy + 17.1f * k, ox + 3.1f * k, oy + 17.5f * k);
            iconPath.lineTo(ox + 2.1f * k, oy + 20.8f * k);
            iconPath.cubicTo(ox + 1.9f * k, oy + 21.4f * k, ox + 2.5f * k, oy + 22.0f * k, ox + 3.2f * k, oy + 21.9f * k);
            iconPath.lineTo(ox + 6.7f * k, oy + 20.9f * k);
            iconPath.cubicTo(ox + 7.1f * k, oy + 20.8f * k, ox + 7.5f * k, oy + 20.9f * k, ox + 7.8f * k, oy + 21.0f * k);
            iconPath.cubicTo(ox + 12.2f * k, oy + 23.0f * k, ox + 17.4f * k, oy + 21.6f * k, ox + 20.2f * k, oy + 17.7f * k);
            iconPath.cubicTo(ox + 23.0f * k, oy + 13.7f * k, ox + 22.5f * k, oy + 8.3f * k, ox + 19.0f * k, oy + 4.9f * k);
            iconPath.cubicTo(ox + 15.6f * k, oy + 1.5f * k, ox + 10.1f * k, oy + 1.0f * k, ox + 6.2f * k, oy + 3.9f * k);
            iconPath.cubicTo(ox + 2.2f * k, oy + 6.7f * k, ox + 0.9f * k, oy + 12.0f * k, ox + 3.0f * k, oy + 16.3f * k);
            iconPath.close();
            canvas.drawPath(iconPath, strokePaint);
            canvas.drawCircle(ox + 8.0f * k, oy + 12f * k, 1.15f * k, barPaint);
            canvas.drawCircle(ox + 12.0f * k, oy + 12f * k, 1.15f * k, barPaint);
            canvas.drawCircle(ox + 16.0f * k, oy + 12f * k, 1.15f * k, barPaint);
        }

        private void drawBookmarkIcon(Canvas canvas, float cx, float cy, float s) {
            float hw = s * 0.44f;
            float hh = s * 0.55f;
            iconPath.reset();
            iconPath.moveTo(cx - hw, cy - hh);
            iconPath.lineTo(cx + hw, cy - hh);
            iconPath.lineTo(cx + hw, cy + hh);
            iconPath.lineTo(cx, cy + hh * 0.35f);
            iconPath.lineTo(cx - hw, cy + hh);
            iconPath.close();
            canvas.drawPath(iconPath, barPaint);
        }

        private void drawPlaneIcon(Canvas canvas, float cx, float cy, float s) {
            float k = s / 24f;
            float ox = cx - s * 0.5f;
            float oy = cy - s * 0.5f;
            iconPath.reset();
            iconPath.moveTo(ox + 21f * k, oy + 3f * k);
            iconPath.lineTo(ox + 3f * k, oy + 10.5f * k);
            iconPath.lineTo(ox + 10.5f * k, oy + 13.5f * k);
            iconPath.lineTo(ox + 13.5f * k, oy + 21f * k);
            iconPath.close();
            canvas.drawPath(iconPath, strokePaint);
            canvas.drawLine(ox + 21f * k, oy + 3f * k, ox + 10.5f * k, oy + 13.5f * k, strokePaint);
        }
    }

    private void updateActiveFeedVisibilityAndPlayback() {
        if (viewportClipContainer == null || nativeFeedRoot == null) return;
        boolean showFollowing = "following".equals(activeFeedTab);
        ReelsFeedAdapter activeAdapter = showFollowing ? followingAdapter : forYouAdapter;
        ViewPager2 activePager = showFollowing ? followingPager : forYouPager;
        boolean hasItems = activeAdapter != null && activeAdapter.getItemCount() > 0;
        boolean shouldShow = nativeFeedVisible && hasItems;

        if (forYouPager != null) {
            forYouPager.setVisibility(!showFollowing ? View.VISIBLE : View.GONE);
        }
        if (followingPager != null) {
            followingPager.setVisibility(showFollowing ? View.VISIBLE : View.GONE);
        }
        if (forYouAdapter != null) {
            forYouAdapter.setFeedVisible(shouldShow && !showFollowing);
        }
        if (followingAdapter != null) {
            followingAdapter.setFeedVisible(shouldShow && showFollowing);
        }

        View webView = getBridge() != null ? getBridge().getWebView() : null;
        if (!shouldShow) {
            wasFeedShown = false;
            if (activeSlotKey != null) {
                AdSlotEntry activeAd = loadedSlots.get(activeSlotKey);
                if (activeAd != null) {
                    pauseSlotVideo(activeAd);
                    cancelSkipCountdown(activeAd);
                }
            }
            if (sharedPlayerPool != null) {
                sharedPlayerPool.pauseAll();
            }
            if (sharedHeaderHolder != null && sharedHeaderHolder.root != null) {
                sharedHeaderHolder.root.setVisibility(View.GONE);
            }
            viewportClipContainer.setElevation(0f);
            viewportClipContainer.setVisibility(View.GONE);
            if (webView != null) {
                webView.setElevation(0f);
                webView.setBackgroundColor(Color.TRANSPARENT);
                webView.bringToFront();
            }
            updateInboxUnreadPillOverlay();
            updatePullToRefreshOverlay();
            updateSaveFeedbackToastOverlay();
            updateTopToastOverlay();
            updatePagerUserInputEnabled();
            return;
        }

        if (currentTopInsetDp > 0) {
            if (sharedHeaderHolder != null && sharedHeaderHolder.root != null) {
                sharedHeaderHolder.root.setVisibility(View.GONE);
            }
        } else {
            HeaderHolder sharedHeader = ensureSharedHeader(viewportClipContainer);
            if (sharedHeader != null) {
                applyHeaderState(sharedHeader, showFollowing);
                sharedHeader.root.setVisibility(View.VISIBLE);
                sharedHeader.root.bringToFront();
            }
        }
        viewportClipContainer.setVisibility(View.VISIBLE);
        if (nativeFeedBehindWebView && webView != null) {
            // Keep the live video rendering right behind the translucent WebView bottom sheet / modal
            viewportClipContainer.setElevation(0f);
            webView.setBackgroundColor(Color.TRANSPARENT);
            webView.setElevation(dp(4));
            webView.bringToFront();
            webView.invalidate();
        } else {
            if (webView != null) {
                webView.setElevation(0f);
                webView.setBackgroundColor(Color.TRANSPARENT);
            }
            viewportClipContainer.setElevation(0f);
            viewportClipContainer.bringToFront();
        }
        ReelsFeedModels.FeedPageItem initialActiveItem = null;
        if (activePager != null && activeAdapter != null && activeAdapter.getItemCount() > 0) {
            int initPos = Math.max(0, Math.min(activeAdapter.getItemCount() - 1, activePager.getCurrentItem()));
            initialActiveItem = activeAdapter.getItemAt(initPos);
        }
        if (initialActiveItem != null && (initialActiveItem.viewType == ReelsFeedModels.VIEW_TYPE_NATIVE_AD || initialActiveItem.viewType == ReelsFeedModels.VIEW_TYPE_OFFLINE_END)) {
            dismissInitialFeedSkeleton();
        } else if (!nativeFeedBehindWebView) {
            showInitialFeedSkeletonIfNeeded();
        }
        updateInboxUnreadPillOverlay();
        updatePullToRefreshOverlay();
        updateSaveFeedbackToastOverlay();
        updateTopToastOverlay();
        if (activePager != null && activeAdapter != null && activeAdapter.getItemCount() > 0) {
            boolean deferUntilLayout = activeFeedTab.equals(pendingDeferredTopActivationTab);
            if (deferUntilLayout) {
                pendingDeferredTopActivationTab = "";
            }
            int curPos = Math.max(0, Math.min(activeAdapter.getItemCount() - 1, activePager.getCurrentItem()));
            ReelsFeedModels.FeedPageItem curItem = activeAdapter.getItemAt(curPos);
            String curKey = curItem != null ? curItem.stableKey : "";
            boolean sameVisiblePage =
                !deferUntilLayout &&
                wasFeedShown &&
                activeFeedTab.equals(lastActivatedTab) &&
                curPos == lastActivatedPos &&
                curKey.equals(lastActivatedItemKey);
            wasFeedShown = true;
            if (!sameVisiblePage) {
                activatePagerAt(activePager, activeAdapter, curPos, activeFeedTab, deferUntilLayout);
            } else if (
                sharedPlayerPool != null &&
                curItem != null &&
                curItem.viewType == ReelsFeedModels.VIEW_TYPE_ORGANIC_VIDEO
            ) {
                sharedPlayerPool.ensurePlayingIfBound(curItem.id);
            }
        }
    }

    private void activateCurrentPageForActiveTab() {
        if (!nativeFeedModeEnabled || !nativeFeedVisible) return;
        boolean showFollowing = "following".equals(activeFeedTab);
        ViewPager2 pager = showFollowing ? followingPager : forYouPager;
        ReelsFeedAdapter adapter = showFollowing ? followingAdapter : forYouAdapter;
        if (pager != null && adapter != null && adapter.getItemCount() > 0) {
            activatePagerAt(pager, adapter, pager.getCurrentItem(), activeFeedTab, false);
        }
    }

    private void activatePagerAt(ViewPager2 pager, ReelsFeedAdapter adapter, int position, String tabKey) {
        activatePagerAt(pager, adapter, position, tabKey, false);
    }

    private void activatePagerAt(
        ViewPager2 pager,
        ReelsFeedAdapter adapter,
        int position,
        String tabKey,
        boolean deferUntilLayout
    ) {
        if (pager == null || adapter == null || position < 0 || position >= adapter.getItemCount()) {
            return;
        }
        ReelsFeedModels.FeedPageItem item = adapter.getItemAt(position);
        if (item == null) return;
        lastActivatedTab = tabKey;
        lastActivatedPos = position;
        lastActivatedItemKey = item.stableKey;

        // Pause outgoing ad video/countdown if switching away from that ad slot
        if (activeSlotKey != null && (item.viewType != ReelsFeedModels.VIEW_TYPE_NATIVE_AD || !activeSlotKey.equals(item.adSlotKey))) {
            AdSlotEntry outgoing = loadedSlots.get(activeSlotKey);
            if (outgoing != null) {
                pauseSlotVideo(outgoing);
                cancelSkipCountdown(outgoing);
            }
            activeSlotKey = null;
        }

        // Organic videos are NEVER scroll-locked
        if (item.viewType != ReelsFeedModels.VIEW_TYPE_NATIVE_AD) {
            pager.setUserInputEnabled(true);
        }

        View child0 = pager.getChildAt(0);
        RecyclerView.ViewHolder vh = (!deferUntilLayout && (child0 instanceof RecyclerView))
            ? ((RecyclerView) child0).findViewHolderForAdapterPosition(position)
            : null;
        if (vh != null) {
            adapter.activateHolderAt(vh, position);
        } else {
            pager.post(() -> {
                if (!isActivityUsable() || !nativeFeedVisible || !tabKey.equals(activeFeedTab)) return;
                if (pager.getCurrentItem() != position) return;
                View rvView = pager.getChildAt(0);
                RecyclerView.ViewHolder delayedVh = (rvView instanceof RecyclerView)
                    ? ((RecyclerView) rvView).findViewHolderForAdapterPosition(position)
                    : null;
                if (delayedVh != null) {
                    adapter.activateHolderAt(delayedVh, position);
                } else {
                    pager.postDelayed(() -> {
                        if (!isActivityUsable() || !nativeFeedVisible || !tabKey.equals(activeFeedTab)) return;
                        if (pager.getCurrentItem() != position) return;
                        View rv2 = pager.getChildAt(0);
                        RecyclerView.ViewHolder retryVh = (rv2 instanceof RecyclerView)
                            ? ((RecyclerView) rv2).findViewHolderForAdapterPosition(position)
                            : null;
                        if (retryVh != null) {
                            adapter.activateHolderAt(retryVh, position);
                        }
                    }, 48L);
                }
            });
        }

        updatePagerUserInputEnabled();
        emitFeedPageChanged(
            tabKey,
            position,
            item.id,
            item.viewType == ReelsFeedModels.VIEW_TYPE_NATIVE_AD,
            item.adSlotKey
        );
    }

    private void bindAdSlotToNativeHolder(ReelsFeedAdapter.NativeAdViewHolder holder, ReelsFeedModels.FeedPageItem item) {
        if (holder == null || item == null || !isActivityUsable()) return;
        AdSlotEntry entry = loadedSlots.get(item.adSlotKey);
        if (entry == null || entry.nativeAd == null || entry.isDestroyed) {
            JSObject failPayload = new JSObject();
            failPayload.put("loaded", false);
            failPayload.put("slotKey", item.adSlotKey);
            failPayload.put("error", "missing");
            notifyListeners("nativeAdFailed", failPayload);
            return;
        }
        if (entry.container == null) {
            buildNativeAdView(entry);
        }
        if (entry.container == null) return;

        // Fast-path social count refresh when this ad is already hosted in this holder
        boolean alreadyHostedHere =
            entry.slotKey.equals(activeSlotKey) &&
            entry.container.getParent() == holder.adHostContainer &&
            entry.nativeAdBound;

        for (AdSlotEntry other : loadedSlots.values()) {
            if (other != entry) {
                cancelSkipCountdown(other);
                pauseSlotVideo(other);
            }
        }

        // Single-parent guarantee: detach from any prior holder or overlay before attaching here
        if (entry.container.getParent() != holder.adHostContainer) {
            if (entry.container.getParent() instanceof ViewGroup) {
                ((ViewGroup) entry.container.getParent()).removeView(entry.container);
            }
            holder.adHostContainer.removeAllViews();
            holder.adHostContainer.addView(entry.container, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));
        }

        entry.lastTranslationYDp = 0f;
        entry.container.setTranslationY(0f);
        entry.container.setVisibility(View.VISIBLE);
        entry.container.setHeaderPassThroughPx(0);
        entry.container.setPassthroughToNativeParent(true);

        boolean useTopClipOffset = currentTopInsetDp > 0;
        if (entry.adChoicesView != null && entry.adChoicesView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams acLp = (FrameLayout.LayoutParams) entry.adChoicesView.getLayoutParams();
            int desiredAcTop = useTopClipOffset
                ? dp(currentTopInsetDp + 8)
                : dp(Math.max(48, currentStatusBarInsetDp + 44));
            if (acLp.topMargin != desiredAcTop) {
                acLp.topMargin = desiredAcTop;
                entry.adChoicesView.setLayoutParams(acLp);
            }
        }
        if (entry.topRightControls != null) {
            if (entry.topRightControls.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams ctrlLp = (FrameLayout.LayoutParams) entry.topRightControls.getLayoutParams();
                int desiredCtrlTop = useTopClipOffset
                    ? dp(Math.max(currentTopInsetDp + 10, currentStatusBarInsetDp + 52))
                    : dp(Math.max(72, currentStatusBarInsetDp + 52));
                if (ctrlLp.topMargin != desiredCtrlTop) {
                    ctrlLp.topMargin = desiredCtrlTop;
                    entry.topRightControls.setLayoutParams(ctrlLp);
                }
            }
            entry.topRightControls.setVisibility(View.VISIBLE);
            entry.topRightControls.bringToFront();
        }

        JSObject social = new JSObject();
        social.put("liked", item.liked);
        social.put("likesCount", item.likesCount);
        social.put("commentsCount", item.commentsCount);
        social.put("saved", item.saved);
        social.put("savesCount", item.savesCount);
        social.put("sharesCount", item.sharesCount);
        applySocialStateToHolder(entry.socialRail, social);

        if (alreadyHostedHere) {
            configureSkipStateForSlot(entry, item.requiresSkip, item.skipDelaySeconds);
            resumeSlotVideo(entry);
            updatePagerUserInputEnabled();
            return;
        }

        activeSlotKey = item.adSlotKey;
        entry.skipTriggered = false;
        configureSkipStateForSlot(entry, item.requiresSkip, item.skipDelaySeconds);
        bindOrRefreshNativeMedia(entry);
        updatePagerUserInputEnabled();
    }

    private void unbindAdSlotFromNativeHolder(ReelsFeedAdapter.NativeAdViewHolder holder) {
        if (holder == null) return;
        String slotKey = holder.boundSlotKey;
        if (!TextUtils.isEmpty(slotKey)) {
            AdSlotEntry entry = loadedSlots.get(slotKey);
            if (entry != null) {
                cancelSkipCountdown(entry);
                pauseSlotVideo(entry);
                if (entry.container != null && entry.container.getParent() == holder.adHostContainer) {
                    holder.adHostContainer.removeView(entry.container);
                }
            }
            if (slotKey.equals(activeSlotKey)) {
                activeSlotKey = null;
            }
        }
        updatePagerUserInputEnabled();
    }

    private boolean isSwipeLockedForActivePage() {
        if (!nativeFeedVisible || TextUtils.isEmpty(activeSlotKey)) return false;
        AdSlotEntry entry = loadedSlots.get(activeSlotKey);
        if (entry == null || entry.isDestroyed) return false;
        return entry.requiresSkip && entry.adPlaybackStarted && !entry.skipUnlocked;
    }

    private void updatePagerUserInputEnabled() {
        boolean locked = isSwipeLockedForActivePage();
        if (forYouPager != null) {
            boolean lockForYou = locked && "foryou".equals(activeFeedTab);
            forYouPager.setUserInputEnabled(!lockForYou);
        }
        if (followingPager != null) {
            boolean lockFollowing = locked && "following".equals(activeFeedTab);
            followingPager.setUserInputEnabled(!lockFollowing);
        }
    }

    private void advanceActivePagerPastSlot(String slotKey) {
        boolean showFollowing = "following".equals(activeFeedTab);
        ViewPager2 pager = showFollowing ? followingPager : forYouPager;
        ReelsFeedAdapter adapter = showFollowing ? followingAdapter : forYouAdapter;
        if (pager == null || adapter == null) return;
        int cur = pager.getCurrentItem();
        int nextIdx = cur + 1;
        while (nextIdx < adapter.getItemCount()) {
            ReelsFeedModels.FeedPageItem cand = adapter.getItemAt(nextIdx);
            if (cand != null && cand.viewType != ReelsFeedModels.VIEW_TYPE_NATIVE_AD) {
                break;
            }
            nextIdx += 1;
        }
        if (nextIdx < adapter.getItemCount()) {
            pager.setUserInputEnabled(true);
            pager.setCurrentItem(nextIdx, true);
        }
    }

    private void emitFeedPageChanged(String tab, int index, String itemId, boolean isSponsoredAd, String slotKey) {
        JSObject payload = new JSObject();
        payload.put("tab", tab);
        payload.put("index", index);
        payload.put("itemId", itemId != null ? itemId : "");
        payload.put("isSponsoredAd", isSponsoredAd);
        payload.put("slotKey", slotKey != null ? slotKey : "");
        notifyListeners("feedPageChanged", payload);
    }

    private void emitFeedVideoAction(String videoId, String action, String tab) {
        JSObject payload = new JSObject();
        payload.put("videoId", videoId);
        payload.put("action", action);
        payload.put("tab", tab);
        notifyListeners("feedVideoAction", payload);
    }

    private void emitFeedHorizontalTabSwipe(String toTab) {
        JSObject payload = new JSObject();
        payload.put("toTab", toTab);
        notifyListeners("feedHorizontalTabSwipe", payload);
    }

    private void emitFeedPullToRefresh() {
        notifyListeners("feedPullToRefresh", new JSObject());
    }

    /**
     * Root wrapper for native ViewPager2 pagers:
     * - Passes header touches (y < headerPassThroughPx) straight to WebView (Following | For You | Search)
     * - Detects clean horizontal swipes (switch Following <-> For You) and pull-to-refresh at index 0
     */
    private class ReelsFeedRootContainer extends FrameLayout {
        private final WebView webView;
        private final float touchSlop;
        private volatile int headerPassThroughPx = 0;
        private float downX;
        private float downY;
        private boolean gestureHandled = false;

        ReelsFeedRootContainer(Context context, WebView webView) {
            super(context);
            this.webView = webView;
            this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        void setHeaderPassThroughPx(int px) {
            this.headerPassThroughPx = Math.max(0, px);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (headerPassThroughPx > 0 && webView != null) {
                    int[] webLoc = new int[2];
                    webView.getLocationOnScreen(webLoc);
                    if ((ev.getRawY() - webLoc[1]) < headerPassThroughPx) {
                        return false;
                    }
                }
                downX = ev.getRawX();
                downY = ev.getRawY();
                gestureHandled = false;
            } else if (action == MotionEvent.ACTION_MOVE && !gestureHandled && !isSwipeLockedForActivePage()) {
                float dx = ev.getRawX() - downX;
                float dy = ev.getRawY() - downY;
                if (Math.abs(dx) > touchSlop * 2.4f && Math.abs(dx) > Math.abs(dy) * 1.75f) {
                    gestureHandled = true;
                    String targetTab = dx > 0 ? "following" : "foryou";
                    if (!targetTab.equals(activeFeedTab)) {
                        emitFeedHorizontalTabSwipe(targetTab);
                    }
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    return true;
                }
                ViewPager2 activePager = "following".equals(activeFeedTab) ? followingPager : forYouPager;
                if (activePager != null && activePager.getCurrentItem() == 0 && dy > dp(12) && dy > Math.abs(dx) * 1.4f) {
                    float pullProgress = Math.min(1.15f, dy / Math.max(1f, dp(82)));
                    nativeDragPullActive = true;
                    nativePullRefreshProgress = pullProgress;
                    if (!"refreshing".equals(nativePullRefreshPhase)) {
                        nativePullRefreshPhase = pullProgress >= 1f ? "release" : "pulling";
                    }
                    updatePullToRefreshOverlay();
                    if (dy > dp(82) && dy > Math.abs(dx) * 1.8f) {
                        gestureHandled = true;
                        nativeDragPullActive = false;
                        nativePullRefreshPhase = "refreshing";
                        nativePullRefreshProgress = 1f;
                        updatePullToRefreshOverlay();
                        emitFeedPullToRefresh();
                    }
                }
            } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && nativeDragPullActive) {
                nativeDragPullActive = false;
                if (!"refreshing".equals(nativePullRefreshPhase)) {
                    nativePullRefreshPhase = "idle";
                    nativePullRefreshProgress = 0f;
                    updatePullToRefreshOverlay();
                }
            }
            return super.dispatchTouchEvent(ev);
        }
    }

    /**
     * Forwards vertical/horizontal swipe drags directly to the underlying Capacitor WebView FlatList
     * while preserving genuine taps on NativeAdView CTA, AdChoicesView, MediaView, and the Social Rail.
     * When swipeLocked is true (during the 5-second countdown on 8-video Skip Ads), swipes are blocked.
     */
    private static class SwipePassthroughContainer extends FrameLayout {
        private final WebView webView;
        private final float touchSlop;
        private final float verticalHandoffSlop;
        private float downX;
        private float downY;
        private boolean forwardingToWebView = false;
        private boolean gestureLockedAtDown = false;
        private boolean swallowDragClickWhileLocked = false;
        private volatile boolean swipeLocked = false;
        private volatile boolean passthroughToNativeParent = false;
        private volatile int headerPassThroughPx = 0;
        private MotionEvent savedDownEvent = null;

        SwipePassthroughContainer(Context context, WebView webView) {
            super(context);
            this.webView = webView;
            this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            float density = context.getResources().getDisplayMetrics().density;
            this.verticalHandoffSlop = Math.max(2f, Math.min(this.touchSlop * 0.35f, density * 5f));
        }

        void setPassthroughToNativeParent(boolean enabled) {
            this.passthroughToNativeParent = enabled;
        }

        void setHeaderPassThroughPx(int px) {
            this.headerPassThroughPx = Math.max(0, px);
        }

        void setSwipeLocked(boolean locked) {
            boolean wasForwarding = forwardingToWebView;
            this.swipeLocked = locked;
            if (locked) {
                if (wasForwarding && webView != null && savedDownEvent != null) {
                    MotionEvent cancel = MotionEvent.obtain(savedDownEvent);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    forwardEventToWebViewUnchecked(cancel);
                    cancel.recycle();
                } else if (wasForwarding && webView != null) {
                    int[] webLoc = new int[2];
                    webView.getLocationOnScreen(webLoc);
                    long now = android.os.SystemClock.uptimeMillis();
                    MotionEvent cancel = MotionEvent.obtain(
                        now,
                        now,
                        MotionEvent.ACTION_CANCEL,
                        downX - webLoc[0],
                        downY - webLoc[1],
                        0
                    );
                    webView.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                forwardingToWebView = false;
                if (savedDownEvent != null) {
                    savedDownEvent.recycle();
                    savedDownEvent = null;
                }
            }
        }

        private void forwardEventToWebViewUnchecked(MotionEvent source) {
            if (webView == null) return;
            int[] webLoc = new int[2];
            webView.getLocationOnScreen(webLoc);

            MotionEvent copy = MotionEvent.obtain(source);
            float dx = (source.getRawX() - webLoc[0]) - source.getX();
            float dy = (source.getRawY() - webLoc[1]) - source.getY();
            copy.offsetLocation(dx, dy);
            webView.dispatchTouchEvent(copy);
            copy.recycle();
        }

        private void forwardEventToWebView(MotionEvent source) {
            if (webView == null || swipeLocked) return;
            forwardEventToWebViewUnchecked(source);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (passthroughToNativeParent) {
                // Hosted directly inside ViewPager2's AdPageTouchWrapper:
                // AdPageTouchWrapper already handles countdown drag cancellation & ViewPager2 handles smooth vertical swipe!
                return super.dispatchTouchEvent(ev);
            }
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (headerPassThroughPx > 0 && webView != null) {
                    int[] webLoc = new int[2];
                    webView.getLocationOnScreen(webLoc);
                    if ((ev.getRawY() - webLoc[1]) < headerPassThroughPx) {
                        // Let taps on the real WebView header (Following | For You | Search) pass right through.
                        return false;
                    }
                }
                downX = ev.getRawX();
                downY = ev.getRawY();
                forwardingToWebView = false;
                swallowDragClickWhileLocked = false;
                gestureLockedAtDown = swipeLocked;
                if (savedDownEvent != null) {
                    savedDownEvent.recycle();
                }
                savedDownEvent = gestureLockedAtDown ? null : MotionEvent.obtain(ev);
                super.dispatchTouchEvent(ev);
                return true;
            }

            if (action == MotionEvent.ACTION_MOVE) {
                if (swipeLocked) {
                    float dx = Math.abs(ev.getRawX() - downX);
                    float dy = Math.abs(ev.getRawY() - downY);
                    if (!swallowDragClickWhileLocked && (dy > verticalHandoffSlop || dx > touchSlop)) {
                        swallowDragClickWhileLocked = true;
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    }
                    return true;
                }
                if (gestureLockedAtDown) {
                    gestureLockedAtDown = false;
                    swallowDragClickWhileLocked = false;
                    downX = ev.getRawX();
                    downY = ev.getRawY();
                    if (savedDownEvent != null) {
                        savedDownEvent.recycle();
                    }
                    MotionEvent syntheticDown = MotionEvent.obtain(ev);
                    syntheticDown.setAction(MotionEvent.ACTION_DOWN);
                    savedDownEvent = syntheticDown;
                }
                if (!forwardingToWebView) {
                    float dx = Math.abs(ev.getRawX() - downX);
                    float dy = Math.abs(ev.getRawY() - downY);
                    boolean isQuickVerticalDrag = dy >= verticalHandoffSlop && dy >= dx * 0.65f;
                    if (isQuickVerticalDrag || dx > touchSlop || dy > touchSlop) {
                        forwardingToWebView = true;
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();

                        if (savedDownEvent != null) {
                            forwardEventToWebView(savedDownEvent);
                            savedDownEvent.recycle();
                            savedDownEvent = null;
                        }
                        forwardEventToWebView(ev);
                        return true;
                    }
                    return super.dispatchTouchEvent(ev);
                } else {
                    forwardEventToWebView(ev);
                    return true;
                }
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (savedDownEvent != null) {
                    savedDownEvent.recycle();
                    savedDownEvent = null;
                }
                gestureLockedAtDown = false;
                if (swallowDragClickWhileLocked) {
                    swallowDragClickWhileLocked = false;
                    forwardingToWebView = false;
                    return true;
                }
                if (forwardingToWebView) {
                    forwardEventToWebView(ev);
                    forwardingToWebView = false;
                    return true;
                }
                return super.dispatchTouchEvent(ev);
            }

            return super.dispatchTouchEvent(ev);
        }
    }

    /** Crisp Lucide vector Canvas icons matching Masti Video's Feed Like / Comment / Save / Share rail 1:1 */
    private static class SocialIconView extends View {
        static final int TYPE_HEART = 1;
        static final int TYPE_COMMENT = 2;
        static final int TYPE_BOOKMARK = 3;
        static final int TYPE_SHARE = 4;
        static final int TYPE_SEARCH = 5;

        private final int type;
        private boolean active;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        SocialIconView(Context context, int type, boolean active) {
            super(context);
            this.type = type;
            this.active = active;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        void setActive(boolean active) {
            if (this.active != active) {
                this.active = active;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float s = Math.min(w, h) / 24f;
            float strokeW = 2.0f * s;

            path.reset();
            paint.reset();
            paint.setAntiAlias(true);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setShadowLayer(4f, 0f, 1.5f, Color.argb(185, 0, 0, 0));

            if (type == TYPE_HEART) {
                // Exact Lucide Heart (24x24 viewBox)
                path.moveTo(2f * s, 9.5f * s);
                path.cubicTo(2.0000f * s, 7.2219f * s, 3.4044f * s, 5.1797f * s, 5.5316f * s, 4.3644f * s);
                path.cubicTo(7.6588f * s, 3.5491f * s, 10.0684f * s, 4.1295f * s, 11.5910f * s, 5.8240f * s);
                path.cubicTo(11.6969f * s, 5.9372f * s, 11.8450f * s, 6.0015f * s, 12.0000f * s, 6.0015f * s);
                path.cubicTo(12.1550f * s, 6.0015f * s, 12.3031f * s, 5.9372f * s, 12.4090f * s, 5.8240f * s);
                path.cubicTo(13.9271f * s, 4.1182f * s, 16.3426f * s, 3.5302f * s, 18.4749f * s, 4.3475f * s);
                path.cubicTo(20.6071f * s, 5.1647f * s, 22.0109f * s, 7.2165f * s, 22.0000f * s, 9.5000f * s);
                path.cubicTo(22.0000f * s, 11.7900f * s, 20.5000f * s, 13.5000f * s, 19.0000f * s, 15.0000f * s);
                path.lineTo(13.5080f * s, 20.3130f * s);
                path.cubicTo(13.1311f * s, 20.7459f * s, 12.5863f * s, 20.9960f * s, 12.0123f * s, 20.9996f * s);
                path.cubicTo(11.4383f * s, 21.0033f * s, 10.8904f * s, 20.7601f * s, 10.5080f * s, 20.3320f * s);
                path.lineTo(5.0000f * s, 15.0000f * s);
                path.cubicTo(3.5000f * s, 13.5000f * s, 2.0000f * s, 11.8000f * s, 2.0000f * s, 9.5000f * s);
                path.close();

                if (active) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.parseColor("#FE2C55"));
                    canvas.drawPath(path, paint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(strokeW);
                    paint.setColor(Color.WHITE);
                    canvas.drawPath(path, paint);
                }
            } else if (type == TYPE_COMMENT) {
                // Exact Lucide MessageCircleMore (outline bubble + 3 dots)
                path.moveTo(2.992f * s, 16.342f * s);
                path.cubicTo(3.1390f * s, 16.7129f * s, 3.1718f * s, 17.1193f * s, 3.0860f * s, 17.5090f * s);
                path.lineTo(2.0210f * s, 20.7990f * s);
                path.cubicTo(1.9512f * s, 21.1382f * s, 2.0619f * s, 21.4894f * s, 2.3137f * s, 21.7273f * s);
                path.cubicTo(2.5654f * s, 21.9651f * s, 2.9223f * s, 22.0558f * s, 3.2570f * s, 21.9670f * s);
                path.lineTo(6.6700f * s, 20.9690f * s);
                path.cubicTo(7.0377f * s, 20.8961f * s, 7.4185f * s, 20.9279f * s, 7.7690f * s, 21.0610f * s);
                path.cubicTo(12.1775f * s, 23.1198f * s, 17.4280f * s, 21.7067f * s, 20.2077f * s, 17.7134f * s);
                path.cubicTo(22.9874f * s, 13.7200f * s, 22.4895f * s, 8.3056f * s, 19.0281f * s, 4.8862f * s);
                path.cubicTo(15.5667f * s, 1.4668f * s, 10.1465f * s, 1.0351f * s, 6.1874f * s, 3.8633f * s);
                path.cubicTo(2.2284f * s, 6.6916f * s, 0.8795f * s, 11.9590f * s, 2.9920f * s, 16.3420f * s);
                path.close();

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeW);
                paint.setColor(Color.WHITE);
                canvas.drawPath(path, paint);

                // 3 horizontal dots inside bubble
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                float dotR = 1.15f * s;
                canvas.drawCircle(8f * s, 12f * s, dotR, paint);
                canvas.drawCircle(12f * s, 12f * s, dotR, paint);
                canvas.drawCircle(16f * s, 12f * s, dotR, paint);
            } else if (type == TYPE_BOOKMARK) {
                path.moveTo(19.2f * s, 20.5f * s);
                path.lineTo(12.0f * s, 15.3f * s);
                path.lineTo(4.8f * s, 20.5f * s);
                path.lineTo(4.8f * s, 5.2f * s);
                path.cubicTo(4.8f * s, 4.2f * s, 5.6f * s, 3.4f * s, 6.6f * s, 3.4f * s);
                path.lineTo(17.4f * s, 3.4f * s);
                path.cubicTo(18.4f * s, 3.4f * s, 19.2f * s, 4.2f * s, 19.2f * s, 5.2f * s);
                path.close();

                if (active) {
                    paint.setStyle(Paint.Style.FILL_AND_STROKE);
                    paint.setStrokeWidth(2.2f * s);
                    paint.setColor(Color.WHITE);
                    canvas.drawPath(path, paint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.2f * s);
                    paint.setColor(Color.WHITE);
                    canvas.drawPath(path, paint);
                }
            } else if (type == TYPE_SHARE) {
                // Exact Lucide Send (outline tilted paper-plane + inner fold line)
                path.moveTo(14.536f * s, 21.686f * s);
                path.cubicTo(14.6138f * s, 21.8799f * s, 14.8040f * s, 22.0050f * s, 15.0128f * s, 21.9996f * s);
                path.cubicTo(15.2217f * s, 21.9943f * s, 15.4052f * s, 21.8596f * s, 15.4730f * s, 21.6620f * s);
                path.lineTo(21.9730f * s, 2.6620f * s);
                path.cubicTo(22.0383f * s, 2.4811f * s, 21.9932f * s, 2.2788f * s, 21.8572f * s, 2.1428f * s);
                path.cubicTo(21.7212f * s, 2.0068f * s, 21.5189f * s, 1.9617f * s, 21.3380f * s, 2.0270f * s);
                path.lineTo(2.3380f * s, 8.5270f * s);
                path.cubicTo(2.1404f * s, 8.5948f * s, 2.0057f * s, 8.7783f * s, 2.0004f * s, 8.9872f * s);
                path.cubicTo(1.9950f * s, 9.1960f * s, 2.1201f * s, 9.3862f * s, 2.3140f * s, 9.4640f * s);
                path.lineTo(10.2440f * s, 12.6440f * s);
                path.cubicTo(10.7506f * s, 12.8468f * s, 11.1523f * s, 13.2478f * s, 11.3560f * s, 13.7540f * s);
                path.close();

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeW);
                paint.setColor(Color.WHITE);
                canvas.drawPath(path, paint);

                // Inner fold line
                canvas.drawLine(21.854f * s, 2.147f * s, 10.914f * s, 13.086f * s, paint);
            } else if (type == TYPE_SEARCH) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.2f * s);
                paint.setColor(Color.WHITE);
                canvas.drawCircle(11f * s, 11f * s, 7.5f * s, paint);
                canvas.drawLine(16.5f * s, 16.5f * s, 21f * s, 21f * s, paint);
            }
        }
    }

    /** Crisp scalloped Verified Badge matching VerifiedBadge.tsx */
    private static class VerifiedBadgeView extends View {
        private final Paint sealPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path sealPath = new Path();
        private final Path checkPath = new Path();

        VerifiedBadgeView(Context context) {
            super(context);
            sealPaint.setStyle(Paint.Style.FILL);
            sealPaint.setColor(Color.parseColor("#0095F6"));
            checkPaint.setStyle(Paint.Style.STROKE);
            checkPaint.setColor(Color.WHITE);
            checkPaint.setStrokeCap(Paint.Cap.ROUND);
            checkPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h) / 24f;

            sealPath.reset();
            sealPath.moveTo(20.82f * s, 8.35f * s);
            sealPath.quadTo(25.10f * s, 12.00f * s, 20.82f * s, 15.65f * s);
            sealPath.quadTo(21.26f * s, 21.26f * s, 15.65f * s, 20.82f * s);
            sealPath.quadTo(12.00f * s, 25.10f * s, 8.35f * s, 20.82f * s);
            sealPath.quadTo(2.74f * s, 21.26f * s, 3.18f * s, 15.65f * s);
            sealPath.quadTo(-1.10f * s, 12.00f * s, 3.18f * s, 8.35f * s);
            sealPath.quadTo(2.74f * s, 2.74f * s, 8.35f * s, 3.18f * s);
            sealPath.quadTo(12.00f * s, -1.10f * s, 15.65f * s, 3.18f * s);
            sealPath.quadTo(21.26f * s, 2.74f * s, 20.82f * s, 8.35f * s);
            sealPath.close();
            canvas.drawPath(sealPath, sealPaint);

            checkPaint.setStrokeWidth(2.35f * s);
            checkPath.reset();
            checkPath.moveTo(8.15f * s, 12.25f * s);
            checkPath.lineTo(10.75f * s, 14.85f * s);
            checkPath.lineTo(16.10f * s, 9.35f * s);
            canvas.drawPath(checkPath, checkPaint);
        }
    }

    private String resolveAdMobCtaLabel(NativeAd nativeAd) {
        if (nativeAd == null) return "Install Now";
        String rawCta = nativeAd.getCallToAction() != null ? nativeAd.getCallToAction().trim() : "";
        String lowerCta = rawCta.toLowerCase(Locale.US);
        String store = nativeAd.getStore() != null ? nativeAd.getStore().trim() : "";
        String price = nativeAd.getPrice() != null ? nativeAd.getPrice().trim() : "";
        String headline = nativeAd.getHeadline() != null ? nativeAd.getHeadline().trim() : "";
        String body = nativeAd.getBody() != null ? nativeAd.getBody().trim() : "";
        String advertiser = nativeAd.getAdvertiser() != null ? nativeAd.getAdvertiser().trim() : "";
        String contextText = (headline + " " + body + " " + advertiser).toLowerCase(Locale.US);

        boolean hasShopKeyword =
            lowerCta.contains("shop") ||
            lowerCta.contains("buy") ||
            lowerCta.contains("order") ||
            lowerCta.contains("cart") ||
            lowerCta.contains("purchase") ||
            !TextUtils.isEmpty(price) ||
            contextText.matches(".*\\b(shop|shopping|buy|order|sale|deal|discount|offer|product|store|price|amazon|flipkart|meesho|myntra|ajio|shopsy|nykaa)\\b.*") ||
            contextText.contains("₹") ||
            contextText.contains("rs.") ||
            contextText.contains("mrp");

        boolean hasAppKeyword =
            lowerCta.contains("install") ||
            lowerCta.contains("download") ||
            lowerCta.contains("get app") ||
            "get".equals(lowerCta) ||
            "play".equals(lowerCta) ||
            !TextUtils.isEmpty(store) ||
            contextText.matches(".*\\b(install|download app|play store|app store|android app|mobile app|game|apk)\\b.*");

        if (lowerCta.contains("shop") || lowerCta.contains("buy") || lowerCta.contains("order")) {
            return "Shop Now";
        }
        if (lowerCta.contains("install") || lowerCta.contains("download") || "get".equals(lowerCta)) {
            return "Install Now";
        }
        if (hasShopKeyword && !hasAppKeyword) {
            return "Shop Now";
        }
        if (hasAppKeyword && !hasShopKeyword) {
            return "Install Now";
        }
        if (hasShopKeyword) {
            return "Shop Now";
        }
        if (!TextUtils.isEmpty(rawCta)) {
            return rawCta;
        }
        return "Install Now";
    }
}
