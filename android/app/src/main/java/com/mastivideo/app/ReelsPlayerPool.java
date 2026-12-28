package com.mastivideo.app;

import android.content.Context;
import android.graphics.Matrix;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.TextureView;
import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@SuppressWarnings("UnsafeOptInUsageError")
public final class ReelsPlayerPool {
    private static final String TAG = "ReelsPlayerPool";
    private static final int MAX_AUTO_ERROR_RETRIES = 2;

    public interface Listener {
        void onFirstFrameRendered(String videoId);
        void onBufferingStateChanged(String videoId, boolean buffering);
        void onVideoSizeChanged(String videoId, int width, int height);
        void onPlaybackError(String videoId, PlaybackException error);
        void onPlaybackProgress(String videoId, long positionMs, long durationMs, boolean playing);
    }

    private final Context appContext;
    private final DataSource.Factory dataSourceFactory;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, Long> savedPositionsMs = new HashMap<>();

    private ExoPlayer activePlayer;
    private ExoPlayer standbyPlayer;
    private ExoPlayer songAudioPlayer;
    private DefaultTrackSelector activeTrackSelector;
    private DefaultTrackSelector standbyTrackSelector;

    private String activeVideoId = "";
    private String activeUrl = "";
    private String activeBaseUrl = "";
    private String standbyUrl = "";
    private String standbyBaseUrl = "";
    private String activeSongUrl = "";
    private long activeSongStartMs = 0L;
    private long activeSongEndMs = 0L;
    private float activeOriginalVolume = 1f;
    private TextureView boundTextureView;
    private Listener activeListener;
    private boolean userPaused = false;
    private int lastVideoWidth = 0;
    private int lastVideoHeight = 0;
    private int errorRetryCount = 0;
    private boolean retryScheduled = false;

    // Live 4G/5G/Data-Saver adaptive video quality policy (pushed from JS & telephony monitor)
    private int policyMaxHeightPx = 720;
    private int policyMaxBitrateBps = 2_800_000;
    private String policyQualityMode = "auto";
    private boolean policyForceLowest = false;

    private final Runnable progressTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (activePlayer != null && activeListener != null && !TextUtils.isEmpty(activeVideoId)) {
                long pos = Math.max(0L, activePlayer.getCurrentPosition());
                long dur = Math.max(0L, activePlayer.getDuration());
                if (pos > 0L) {
                    savedPositionsMs.put(activeVideoId, pos);
                }
                activeListener.onPlaybackProgress(activeVideoId, pos, dur, activePlayer.isPlaying());
                syncSeparateSongPlayer(pos, activePlayer.isPlaying());
            }
            mainHandler.postDelayed(this, 100L);
        }
    };

    private final Runnable errorRecoveryRunnable = new Runnable() {
        @Override
        public void run() {
            retryScheduled = false;
            if (activePlayer == null || TextUtils.isEmpty(activeUrl) || TextUtils.isEmpty(activeVideoId)) {
                return;
            }
            try {
                long resumePos = Math.max(
                    0L,
                    savedPositionsMs.containsKey(activeVideoId)
                        ? savedPositionsMs.get(activeVideoId)
                        : activePlayer.getCurrentPosition()
                );
                if (boundTextureView != null && boundTextureView.isAvailable()) {
                    activePlayer.setVideoTextureView(boundTextureView);
                }
                activePlayer.setMediaItem(MediaItem.fromUri(activeUrl), resumePos);
                activePlayer.prepare();
                activePlayer.setVolume(activeOriginalVolume);
                activePlayer.setPlayWhenReady(!userPaused);
                if (!userPaused) {
                    activePlayer.play();
                }
                mainHandler.removeCallbacks(progressTickRunnable);
                mainHandler.postDelayed(progressTickRunnable, 120L);
            } catch (Throwable err) {
                Log.w(TAG, "Auto error recovery failed for " + activeVideoId, err);
            }
        }
    };

    private final Player.Listener sharedPlayerListener = new Player.Listener() {
        @Override
        public void onRenderedFirstFrame() {
            errorRetryCount = 0;
            retryScheduled = false;
            mainHandler.removeCallbacks(errorRecoveryRunnable);
            if (activeListener != null && !TextUtils.isEmpty(activeVideoId)) {
                activeListener.onFirstFrameRendered(activeVideoId);
                activeListener.onBufferingStateChanged(activeVideoId, false);
            }
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (activeListener != null && !TextUtils.isEmpty(activeVideoId)) {
                boolean buffering = playbackState == Player.STATE_BUFFERING;
                activeListener.onBufferingStateChanged(activeVideoId, buffering);
                if (playbackState == Player.STATE_READY && activePlayer != null) {
                    errorRetryCount = 0;
                    activeListener.onPlaybackProgress(
                        activeVideoId,
                        Math.max(0L, activePlayer.getCurrentPosition()),
                        Math.max(0L, activePlayer.getDuration()),
                        activePlayer.isPlaying()
                    );
                }
            }
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            if (activeListener != null && !TextUtils.isEmpty(activeVideoId) && activePlayer != null) {
                activeListener.onPlaybackProgress(
                    activeVideoId,
                    Math.max(0L, activePlayer.getCurrentPosition()),
                    Math.max(0L, activePlayer.getDuration()),
                    isPlaying
                );
                syncSeparateSongPlayer(Math.max(0L, activePlayer.getCurrentPosition()), isPlaying);
            }
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                lastVideoWidth = videoSize.width;
                lastVideoHeight = videoSize.height;
                if (boundTextureView != null) {
                    applyVideoCoverTransform(boundTextureView, lastVideoWidth, lastVideoHeight);
                }
                if (activeListener != null && !TextUtils.isEmpty(activeVideoId)) {
                    activeListener.onVideoSizeChanged(activeVideoId, videoSize.width, videoSize.height);
                }
            }
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            Log.w(TAG, "ExoPlayer error on " + activeVideoId + " (code=" + error.errorCode + ", retry=" + errorRetryCount + "): " + error.getMessage());

            if (activePlayer != null && !TextUtils.isEmpty(activeVideoId)) {
                long curPos = Math.max(0L, activePlayer.getCurrentPosition());
                if (curPos > 0L) {
                    savedPositionsMs.put(activeVideoId, curPos);
                }
            }

            // Behind-live-window recovery
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && activePlayer != null) {
                activePlayer.seekToDefaultPosition();
                activePlayer.prepare();
                if (!userPaused) {
                    activePlayer.play();
                }
                return;
            }

            // Seamless auto-recovery on transient 4G/5G handoff, chunk timeout, or codec hiccup
            if (!retryScheduled && errorRetryCount < MAX_AUTO_ERROR_RETRIES && !TextUtils.isEmpty(activeUrl)) {
                retryScheduled = true;
                long delayMs = errorRetryCount == 0 ? 350L : 1100L;
                errorRetryCount += 1;
                if (activeListener != null && !TextUtils.isEmpty(activeVideoId)) {
                    activeListener.onBufferingStateChanged(activeVideoId, true);
                }
                mainHandler.removeCallbacks(errorRecoveryRunnable);
                mainHandler.postDelayed(errorRecoveryRunnable, delayMs);
                return;
            }

            if (activeListener != null && !TextUtils.isEmpty(activeVideoId)) {
                activeListener.onBufferingStateChanged(activeVideoId, false);
                activeListener.onPlaybackError(activeVideoId, error);
            }
            if (songAudioPlayer != null) {
                songAudioPlayer.pause();
            }
        }
    };

    public ReelsPlayerPool(Context context) {
        this.appContext = context.getApplicationContext();
        this.dataSourceFactory = ReelsMediaCache.buildCacheDataSourceFactory(this.appContext);
    }

    /**
     * Strips ONLY volatile adaptive query params (networkType, downlinkMbps, dataSaver)
     * so signed tokens (?st=...) and media identity are preserved verbatim.
     */
    public static String stripAdaptiveQueryParams(String rawUrl) {
        if (TextUtils.isEmpty(rawUrl)) return "";
        int qIdx = rawUrl.indexOf('?');
        if (qIdx < 0) return rawUrl;
        int hashIdx = rawUrl.indexOf('#', qIdx);
        String base = rawUrl.substring(0, qIdx);
        String query = hashIdx >= 0 ? rawUrl.substring(qIdx + 1, hashIdx) : rawUrl.substring(qIdx + 1);
        String hash = hashIdx >= 0 ? rawUrl.substring(hashIdx) : "";
        if (query.isEmpty()) return base + hash;

        String[] parts = query.split("&");
        StringBuilder kept = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            int eqIdx = part.indexOf('=');
            String key = (eqIdx >= 0 ? part.substring(0, eqIdx) : part).toLowerCase(Locale.US);
            if ("networktype".equals(key) || "downlinkmbps".equals(key) || "datasaver".equals(key)) {
                continue;
            }
            if (kept.length() > 0) kept.append('&');
            kept.append(part);
        }
        return kept.length() > 0 ? base + "?" + kept + hash : base + hash;
    }

    public static boolean isHlsUrl(String rawUrl) {
        if (TextUtils.isEmpty(rawUrl)) return false;
        String lower = rawUrl.toLowerCase(Locale.US);
        return lower.contains(".m3u8") || lower.contains("mpegurl");
    }

    private DefaultTrackSelector createTrackSelector() {
        DefaultTrackSelector selector = new DefaultTrackSelector(appContext);
        applyPolicyToTrackSelector(selector);
        return selector;
    }

    private void applyPolicyToTrackSelector(DefaultTrackSelector selector) {
        if (selector == null) return;
        try {
            int safeH = Math.max(144, policyMaxHeightPx > 0 ? policyMaxHeightPx : 720);
            // Allow both portrait (9:16) and landscape (16:9) renditions at the target quality tier:
            // e.g. 260p -> 462, 360p -> 640, 480p -> 854, 720p -> 1280, 1080p -> 1920.
            int maxDim = Math.max(safeH, Math.round(safeH * 16f / 9f));
            TrackSelectionParameters.Builder builder = selector.buildUponParameters()
                .clearOverrides()
                .clearVideoSizeConstraints()
                .setMaxVideoSize(maxDim, maxDim)
                .setForceLowestBitrate(policyForceLowest);
            if (policyMaxBitrateBps > 0) {
                builder.setMaxVideoBitrate(policyMaxBitrateBps);
            } else {
                builder.setMaxVideoBitrate(Integer.MAX_VALUE);
            }
            selector.setParameters(builder.build());
        } catch (Throwable err) {
            Log.w(TAG, "Failed to apply TrackSelectionParameters", err);
        }
    }

    public void applyVideoQualityPolicy(int maxHeightPx, int maxBitrateBps, String mode, boolean forceLowest) {
        int clampedH = maxHeightPx > 0 ? Math.max(144, Math.min(2160, maxHeightPx)) : 720;
        int safeBitrate = maxBitrateBps > 0 ? maxBitrateBps : Integer.MAX_VALUE;
        String safeMode = !TextUtils.isEmpty(mode) ? mode.trim().toLowerCase(Locale.US) : "auto";
        boolean changed =
            clampedH != policyMaxHeightPx ||
            safeBitrate != policyMaxBitrateBps ||
            forceLowest != policyForceLowest ||
            !safeMode.equals(policyQualityMode);

        policyMaxHeightPx = clampedH;
        policyMaxBitrateBps = safeBitrate;
        policyQualityMode = safeMode;
        policyForceLowest = forceLowest;

        if (changed) {
            Log.d(TAG, "Quality policy updated -> maxH=" + policyMaxHeightPx + "p, maxBps=" + policyMaxBitrateBps + ", mode=" + policyQualityMode + ", forceLowest=" + policyForceLowest);
        }

        // Apply immediately on both players WITHOUT touching TextureView or calling stop()/clearMediaItems()
        applyPolicyToTrackSelector(activeTrackSelector);
        applyPolicyToTrackSelector(standbyTrackSelector);
    }

    private ExoPlayer createVideoPlayer(DefaultTrackSelector trackSelector) {
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(appContext)
            .setEnableDecoderFallback(true);
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
            .setBufferDurationsMs(4000, 25000, 600, 1500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build();
        ExoPlayer player = new ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build();
        player.setWakeMode(C.WAKE_MODE_NETWORK);
        player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
        player.setRepeatMode(Player.REPEAT_MODE_ONE);
        return player;
    }

    private ExoPlayer createAudioPlayer() {
        ExoPlayer player = new ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSourceFactory))
            .build();
        player.setRepeatMode(Player.REPEAT_MODE_ONE);
        return player;
    }

    private void ensurePlayers() {
        if (activePlayer == null) {
            activeTrackSelector = createTrackSelector();
            activePlayer = createVideoPlayer(activeTrackSelector);
            activePlayer.addListener(sharedPlayerListener);
        }
        if (standbyPlayer == null) {
            standbyTrackSelector = createTrackSelector();
            standbyPlayer = createVideoPlayer(standbyTrackSelector);
        }
    }

    public void bindAndPlay(
        String videoId,
        String rawUrl,
        String songAudioUrl,
        long songStartMs,
        long songEndMs,
        int originalSoundVolPercent,
        TextureView textureView,
        Listener listener
    ) {
        String normalizedUrl = ReelsMediaCache.normalizePlayableUrl(rawUrl);
        if (TextUtils.isEmpty(normalizedUrl) || textureView == null) {
            pauseAll();
            return;
        }
        ensurePlayers();
        mainHandler.removeCallbacks(progressTickRunnable);
        mainHandler.removeCallbacks(errorRecoveryRunnable);
        retryScheduled = false;

        if (activePlayer != null && !TextUtils.isEmpty(activeVideoId)) {
            long curPos = Math.max(0L, activePlayer.getCurrentPosition());
            if (curPos > 0L) {
                savedPositionsMs.put(activeVideoId, curPos);
            }
        }

        String normalizedBase = stripAdaptiveQueryParams(normalizedUrl);
        boolean sameVideoId = videoId.equals(activeVideoId) && activePlayer != null;
        boolean sameStreamBase = sameVideoId && !TextUtils.isEmpty(normalizedBase) && normalizedBase.equals(activeBaseUrl);
        boolean sameExactStream = sameVideoId && normalizedUrl.equals(activeUrl);

        this.activeListener = listener;
        this.activeVideoId = videoId;
        this.activeUrl = normalizedUrl;
        this.activeBaseUrl = normalizedBase;
        this.userPaused = false;

        if (sameVideoId) {
            // Re-apply current 4G/5G TrackSelectionParameters immediately
            applyPolicyToTrackSelector(activeTrackSelector);
        }

        if (!sameExactStream && !sameStreamBase) {
            errorRetryCount = 0;
            // Check if standbyPlayer already pre-warmed this exact URL or base HLS playlist
            boolean standbyHit = standbyPlayer != null && (
                normalizedUrl.equals(standbyUrl) ||
                (!TextUtils.isEmpty(normalizedBase) && normalizedBase.equals(standbyBaseUrl))
            );
            if (standbyHit) {
                if (activePlayer != null) {
                    activePlayer.removeListener(sharedPlayerListener);
                    activePlayer.pause();
                }
                ExoPlayer oldActive = activePlayer;
                DefaultTrackSelector oldSelector = activeTrackSelector;
                activePlayer = standbyPlayer;
                activeTrackSelector = standbyTrackSelector;
                standbyPlayer = oldActive;
                standbyTrackSelector = oldSelector;
                standbyUrl = "";
                standbyBaseUrl = "";
                applyPolicyToTrackSelector(activeTrackSelector);
                activePlayer.addListener(sharedPlayerListener);
                VideoSize vs = activePlayer.getVideoSize();
                lastVideoWidth = vs.width;
                lastVideoHeight = vs.height;
                if (oldActive != null) {
                    oldActive.clearVideoTextureView(textureView);
                }
            } else {
                long resumePos = savedPositionsMs.containsKey(videoId) ? savedPositionsMs.get(videoId) : 0L;
                // Keep TextureView bound (do NOT call setVideoTextureView(null)) to avoid flashing black
                if (sameVideoId) {
                    // Quality rendition switch on the SAME video (e.g., MP4 360p <-> 720p):
                    // preserve playback position and video dimensions smoothly!
                    activePlayer.setMediaItem(MediaItem.fromUri(normalizedUrl), Math.max(0L, resumePos));
                    activePlayer.prepare();
                } else {
                    activePlayer.stop();
                    activePlayer.clearMediaItems();
                    activePlayer.setMediaItem(MediaItem.fromUri(normalizedUrl), resumePos > 500L ? resumePos : 0L);
                    activePlayer.prepare();
                    lastVideoWidth = 0;
                    lastVideoHeight = 0;
                }
            }
        }

        if (boundTextureView != textureView) {
            if (boundTextureView != null && activePlayer != null) {
                activePlayer.clearVideoTextureView(boundTextureView);
            }
            boundTextureView = textureView;
        }

        activeOriginalVolume = TextUtils.isEmpty(songAudioUrl)
            ? 1f
            : Math.max(0f, Math.min(1f, originalSoundVolPercent / 100f));
        activePlayer.setVolume(activeOriginalVolume);
        if (textureView.isAvailable()) {
            activePlayer.setVideoTextureView(textureView);
        }
        if (lastVideoWidth > 0 && lastVideoHeight > 0) {
            applyVideoCoverTransform(textureView, lastVideoWidth, lastVideoHeight);
        }
        activePlayer.setPlayWhenReady(true);
        activePlayer.play();

        configureSeparateSongAudio(songAudioUrl, songStartMs, songEndMs);
        mainHandler.postDelayed(progressTickRunnable, 50L);
    }

    /**
     * Seamlessly updates the currently playing video URL when 4G/5G/Data-Saver switches.
     * - If only adaptive query params changed on the same HLS master playlist, keeps ExoPlayer
     *   running untouched with ZERO black flash and lets TrackSelector adapt renditions smoothly.
     * - If the base URL genuinely changed (e.g., MP4 360p <-> 720p), swaps MediaItem in-place
     *   at the exact current playback position WITHOUT detaching TextureView.
     */
    public void switchActiveVideoUrlSeamlessly(String videoId, String rawNewUrl) {
        if (TextUtils.isEmpty(videoId) || !videoId.equals(activeVideoId) || activePlayer == null) {
            return;
        }
        String normalizedNew = ReelsMediaCache.normalizePlayableUrl(rawNewUrl);
        if (TextUtils.isEmpty(normalizedNew) || normalizedNew.startsWith("blob:")) {
            return;
        }
        String newBase = stripAdaptiveQueryParams(normalizedNew);
        activeUrl = normalizedNew;
        applyPolicyToTrackSelector(activeTrackSelector);

        // Same HLS playlist / same base URL -> zero restart, zero black screen!
        if (!TextUtils.isEmpty(newBase) && newBase.equals(activeBaseUrl)) {
            return;
        }

        activeBaseUrl = newBase;
        errorRetryCount = 0;
        long resumePos = Math.max(0L, activePlayer.getCurrentPosition());
        if (resumePos > 0L) {
            savedPositionsMs.put(activeVideoId, resumePos);
        }
        boolean shouldKeepPlaying = !userPaused;
        activePlayer.setMediaItem(MediaItem.fromUri(normalizedNew), resumePos);
        activePlayer.prepare();
        activePlayer.setVolume(activeOriginalVolume);
        if (boundTextureView != null && boundTextureView.isAvailable()) {
            activePlayer.setVideoTextureView(boundTextureView);
        }
        activePlayer.setPlayWhenReady(shouldKeepPlaying);
        if (shouldKeepPlaying) {
            activePlayer.play();
        }
    }

    public void rebindTextureViewIfActive(String videoId, TextureView tv) {
        if (activePlayer == null || tv == null || TextUtils.isEmpty(videoId) || !videoId.equals(activeVideoId)) {
            return;
        }
        boundTextureView = tv;
        if (tv.isAvailable()) {
            activePlayer.setVideoTextureView(tv);
        }
        if (lastVideoWidth > 0 && lastVideoHeight > 0) {
            applyVideoCoverTransform(tv, lastVideoWidth, lastVideoHeight);
        }
        if (!userPaused && activePlayer.getPlayWhenReady() && !activePlayer.isPlaying()) {
            activePlayer.play();
        }
    }

    public void prewarmNext(String rawNextUrl) {
        String normalized = ReelsMediaCache.normalizePlayableUrl(rawNextUrl);
        String nextBase = stripAdaptiveQueryParams(normalized);
        if (
            TextUtils.isEmpty(normalized) ||
            normalized.equals(activeUrl) ||
            (!TextUtils.isEmpty(nextBase) && nextBase.equals(activeBaseUrl)) ||
            normalized.equals(standbyUrl) ||
            (!TextUtils.isEmpty(nextBase) && nextBase.equals(standbyBaseUrl)) ||
            normalized.startsWith("blob:")
        ) {
            return;
        }
        ensurePlayers();
        if (standbyPlayer == null) return;
        standbyUrl = normalized;
        standbyBaseUrl = nextBase;
        applyPolicyToTrackSelector(standbyTrackSelector);
        standbyPlayer.stop();
        standbyPlayer.clearMediaItems();
        standbyPlayer.setVolume(0f);
        standbyPlayer.setPlayWhenReady(false);
        standbyPlayer.setMediaItem(MediaItem.fromUri(normalized));
        standbyPlayer.prepare();
    }

    public void retryCurrent() {
        if (activePlayer == null || TextUtils.isEmpty(activeUrl)) return;
        errorRetryCount = 0;
        retryScheduled = false;
        mainHandler.removeCallbacks(errorRecoveryRunnable);
        long resumePos = Math.max(
            0L,
            savedPositionsMs.containsKey(activeVideoId) ? savedPositionsMs.get(activeVideoId) : 0L
        );
        if (boundTextureView != null && boundTextureView.isAvailable()) {
            activePlayer.setVideoTextureView(boundTextureView);
        }
        activePlayer.setMediaItem(MediaItem.fromUri(activeUrl), resumePos);
        activePlayer.prepare();
        activePlayer.setVolume(activeOriginalVolume);
        activePlayer.setPlayWhenReady(!userPaused);
        if (!userPaused) {
            activePlayer.play();
        }
    }

    public boolean toggleUserPause() {
        if (activePlayer == null) return false;
        userPaused = !userPaused;
        if (userPaused) {
            activePlayer.pause();
            if (songAudioPlayer != null) songAudioPlayer.pause();
        } else {
            activePlayer.setPlayWhenReady(true);
            activePlayer.play();
            syncSeparateSongPlayer(Math.max(0L, activePlayer.getCurrentPosition()), true);
        }
        return userPaused;
    }

    public boolean isUserPaused() {
        return userPaused;
    }

    public void pauseAll() {
        mainHandler.removeCallbacks(progressTickRunnable);
        mainHandler.removeCallbacks(errorRecoveryRunnable);
        retryScheduled = false;
        if (activePlayer != null) {
            if (!TextUtils.isEmpty(activeVideoId)) {
                long curPos = Math.max(0L, activePlayer.getCurrentPosition());
                if (curPos > 0L) {
                    savedPositionsMs.put(activeVideoId, curPos);
                }
            }
            activePlayer.pause();
        }
        if (songAudioPlayer != null) {
            songAudioPlayer.pause();
        }
    }

    public void resumeActiveIfNotUserPaused() {
        if (activePlayer == null || TextUtils.isEmpty(activeUrl) || userPaused) return;
        applyPolicyToTrackSelector(activeTrackSelector);
        if (boundTextureView != null && boundTextureView.isAvailable()) {
            activePlayer.setVideoTextureView(boundTextureView);
        }
        if (activePlayer.getPlaybackState() == Player.STATE_IDLE) {
            long resumePos = savedPositionsMs.containsKey(activeVideoId) ? savedPositionsMs.get(activeVideoId) : 0L;
            activePlayer.setMediaItem(MediaItem.fromUri(activeUrl), resumePos);
            activePlayer.prepare();
        }
        activePlayer.setVolume(activeOriginalVolume);
        activePlayer.setPlayWhenReady(true);
        activePlayer.play();
        mainHandler.removeCallbacks(progressTickRunnable);
        mainHandler.postDelayed(progressTickRunnable, 50L);
    }

    public void ensurePlayingIfBound(String videoId) {
        if (activePlayer == null || userPaused || TextUtils.isEmpty(videoId) || !videoId.equals(activeVideoId)) {
            return;
        }
        applyPolicyToTrackSelector(activeTrackSelector);
        if (!activePlayer.getPlayWhenReady() || !activePlayer.isPlaying() || activePlayer.getPlaybackState() == Player.STATE_IDLE) {
            if (boundTextureView != null && boundTextureView.isAvailable()) {
                activePlayer.setVideoTextureView(boundTextureView);
            }
            if (activePlayer.getPlaybackState() == Player.STATE_IDLE && !TextUtils.isEmpty(activeUrl)) {
                long resumePos = savedPositionsMs.containsKey(activeVideoId) ? savedPositionsMs.get(activeVideoId) : 0L;
                activePlayer.setMediaItem(MediaItem.fromUri(activeUrl), resumePos);
                activePlayer.prepare();
            }
            activePlayer.setVolume(activeOriginalVolume);
            activePlayer.setPlayWhenReady(true);
            activePlayer.play();
            mainHandler.removeCallbacks(progressTickRunnable);
            mainHandler.postDelayed(progressTickRunnable, 50L);
        }
    }

    public void detachTextureView(TextureView tv) {
        if (tv != null && tv == boundTextureView) {
            if (activePlayer != null) {
                activePlayer.clearVideoTextureView(tv);
            }
            boundTextureView = null;
        }
    }

    public void releaseAll() {
        mainHandler.removeCallbacks(progressTickRunnable);
        mainHandler.removeCallbacks(errorRecoveryRunnable);
        retryScheduled = false;
        activeListener = null;
        boundTextureView = null;
        activeVideoId = "";
        activeUrl = "";
        activeBaseUrl = "";
        standbyUrl = "";
        standbyBaseUrl = "";
        activeSongUrl = "";
        if (activePlayer != null) {
            activePlayer.removeListener(sharedPlayerListener);
            activePlayer.release();
            activePlayer = null;
        }
        if (standbyPlayer != null) {
            standbyPlayer.release();
            standbyPlayer = null;
        }
        if (songAudioPlayer != null) {
            songAudioPlayer.release();
            songAudioPlayer = null;
        }
        activeTrackSelector = null;
        standbyTrackSelector = null;
    }

    private void configureSeparateSongAudio(String rawSongUrl, long startMs, long endMs) {
        String normalizedSong = ReelsMediaCache.normalizePlayableUrl(rawSongUrl);
        if (TextUtils.isEmpty(normalizedSong)) {
            activeSongUrl = "";
            if (songAudioPlayer != null) {
                songAudioPlayer.pause();
                songAudioPlayer.clearMediaItems();
            }
            return;
        }
        if (songAudioPlayer == null) {
            songAudioPlayer = createAudioPlayer();
        }
        if (!normalizedSong.equals(activeSongUrl)) {
            activeSongUrl = normalizedSong;
            activeSongStartMs = Math.max(0L, startMs);
            activeSongEndMs = Math.max(0L, endMs);
            songAudioPlayer.stop();
            songAudioPlayer.clearMediaItems();
            songAudioPlayer.setMediaItem(MediaItem.fromUri(normalizedSong));
            songAudioPlayer.seekTo(activeSongStartMs);
            songAudioPlayer.prepare();
        } else {
            activeSongStartMs = Math.max(0L, startMs);
            activeSongEndMs = Math.max(0L, endMs);
        }
        songAudioPlayer.setVolume(1f);
        songAudioPlayer.setPlayWhenReady(!userPaused);
        if (!userPaused) {
            songAudioPlayer.play();
        }
    }

    private void syncSeparateSongPlayer(long videoPosMs, boolean videoPlaying) {
        if (songAudioPlayer == null || TextUtils.isEmpty(activeSongUrl)) return;
        if (!videoPlaying || userPaused) {
            songAudioPlayer.pause();
            return;
        }
        long span = activeSongEndMs > activeSongStartMs ? (activeSongEndMs - activeSongStartMs) : 0L;
        long expectedMs = span > 0L ? activeSongStartMs + (videoPosMs % span) : activeSongStartMs + videoPosMs;
        long songPos = Math.max(0L, songAudioPlayer.getCurrentPosition());
        if (Math.abs(songPos - expectedMs) > 450L) {
            songAudioPlayer.seekTo(expectedMs);
        }
        if (!songAudioPlayer.isPlaying()) {
            songAudioPlayer.play();
        }
    }

    public static void applyVideoCoverTransform(TextureView textureView, int videoWidth, int videoHeight) {
        if (textureView == null || videoWidth <= 0 || videoHeight <= 0) return;
        int viewWidth = textureView.getWidth();
        int viewHeight = textureView.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) return;

        float scaleX = (float) viewWidth / (float) videoWidth;
        float scaleY = (float) viewHeight / (float) videoHeight;
        float maxScale = Math.max(scaleX, scaleY);

        float scaledWidth = videoWidth * maxScale;
        float scaledHeight = videoHeight * maxScale;

        Matrix matrix = new Matrix();
        matrix.setScale(scaledWidth / viewWidth, scaledHeight / viewHeight, viewWidth / 2f, viewHeight / 2f);
        textureView.setTransform(matrix);
    }
}
