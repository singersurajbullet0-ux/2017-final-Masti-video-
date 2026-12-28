package com.mastivideo.app;

import android.content.Context;
import android.graphics.Matrix;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.TextureView;
import androidx.annotation.NonNull;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.util.HashMap;
import java.util.Map;

@SuppressWarnings("UnsafeOptInUsageError")
public final class ReelsPlayerPool {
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

    private String activeVideoId = "";
    private String activeUrl = "";
    private String standbyUrl = "";
    private String activeSongUrl = "";
    private long activeSongStartMs = 0L;
    private long activeSongEndMs = 0L;
    private float activeOriginalVolume = 1f;
    private TextureView boundTextureView;
    private Listener activeListener;
    private boolean userPaused = false;
    private int lastVideoWidth = 0;
    private int lastVideoHeight = 0;

    private final Runnable progressTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (activePlayer != null && activeListener != null && !TextUtils.isEmpty(activeVideoId)) {
                long pos = Math.max(0L, activePlayer.getCurrentPosition());
                long dur = Math.max(0L, activePlayer.getDuration());
                savedPositionsMs.put(activeVideoId, pos);
                activeListener.onPlaybackProgress(activeVideoId, pos, dur, activePlayer.isPlaying());
                syncSeparateSongPlayer(pos, activePlayer.isPlaying());
            }
            mainHandler.postDelayed(this, 100L);
        }
    };

    private final Player.Listener sharedPlayerListener = new Player.Listener() {
        @Override
        public void onRenderedFirstFrame() {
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

    private ExoPlayer createVideoPlayer() {
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 15000, 350, 850)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build();
        ExoPlayer player = new ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build();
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
            activePlayer = createVideoPlayer();
            activePlayer.addListener(sharedPlayerListener);
        }
        if (standbyPlayer == null) {
            standbyPlayer = createVideoPlayer();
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

        if (activePlayer != null && !TextUtils.isEmpty(activeVideoId)) {
            savedPositionsMs.put(activeVideoId, Math.max(0L, activePlayer.getCurrentPosition()));
        }

        boolean sameActiveStream =
            videoId.equals(activeVideoId) &&
            normalizedUrl.equals(activeUrl) &&
            activePlayer != null;

        this.activeListener = listener;
        this.activeVideoId = videoId;
        this.activeUrl = normalizedUrl;
        this.userPaused = false;

        if (!sameActiveStream) {
            // Check if standbyPlayer already pre-warmed this exact URL (Instagram Reels instant cutover!)
            if (standbyPlayer != null && normalizedUrl.equals(standbyUrl)) {
                if (activePlayer != null) {
                    activePlayer.removeListener(sharedPlayerListener);
                    activePlayer.setVideoTextureView(null);
                    activePlayer.pause();
                }
                ExoPlayer oldActive = activePlayer;
                activePlayer = standbyPlayer;
                standbyPlayer = oldActive;
                standbyUrl = "";
                activePlayer.addListener(sharedPlayerListener);
                VideoSize vs = activePlayer.getVideoSize();
                lastVideoWidth = vs.width;
                lastVideoHeight = vs.height;
            } else {
                if (activePlayer != null) {
                    activePlayer.setVideoTextureView(null);
                }
                activePlayer.stop();
                activePlayer.clearMediaItems();
                activePlayer.setMediaItem(MediaItem.fromUri(normalizedUrl));
                long resumePos = savedPositionsMs.containsKey(videoId) ? savedPositionsMs.get(videoId) : 0L;
                if (resumePos > 500L) {
                    activePlayer.seekTo(resumePos);
                }
                activePlayer.prepare();
                lastVideoWidth = 0;
                lastVideoHeight = 0;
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
        activePlayer.setVideoTextureView(textureView);
        if (lastVideoWidth > 0 && lastVideoHeight > 0) {
            applyVideoCoverTransform(textureView, lastVideoWidth, lastVideoHeight);
        }
        activePlayer.setPlayWhenReady(true);
        activePlayer.play();

        configureSeparateSongAudio(songAudioUrl, songStartMs, songEndMs);
        mainHandler.postDelayed(progressTickRunnable, 50L);
    }

    public void prewarmNext(String rawNextUrl) {
        String normalized = ReelsMediaCache.normalizePlayableUrl(rawNextUrl);
        if (
            TextUtils.isEmpty(normalized) ||
            normalized.equals(activeUrl) ||
            normalized.equals(standbyUrl) ||
            normalized.startsWith("blob:")
        ) {
            return;
        }
        ensurePlayers();
        if (standbyPlayer == null) return;
        standbyUrl = normalized;
        standbyPlayer.stop();
        standbyPlayer.clearMediaItems();
        standbyPlayer.setVolume(0f);
        standbyPlayer.setPlayWhenReady(false);
        standbyPlayer.setMediaItem(MediaItem.fromUri(normalized));
        standbyPlayer.prepare();
    }

    public void retryCurrent() {
        if (activePlayer == null || TextUtils.isEmpty(activeUrl)) return;
        savedPositionsMs.remove(activeVideoId);
        activePlayer.stop();
        activePlayer.clearMediaItems();
        activePlayer.setMediaItem(MediaItem.fromUri(activeUrl));
        activePlayer.prepare();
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
        if (activePlayer != null) {
            if (!TextUtils.isEmpty(activeVideoId)) {
                savedPositionsMs.put(activeVideoId, Math.max(0L, activePlayer.getCurrentPosition()));
            }
            activePlayer.pause();
        }
        if (songAudioPlayer != null) {
            songAudioPlayer.pause();
        }
    }

    public void resumeActiveIfNotUserPaused() {
        if (activePlayer == null || TextUtils.isEmpty(activeUrl) || userPaused) return;
        if (boundTextureView != null) {
            activePlayer.setVideoTextureView(boundTextureView);
        }
        activePlayer.setPlayWhenReady(true);
        activePlayer.play();
        mainHandler.removeCallbacks(progressTickRunnable);
        mainHandler.postDelayed(progressTickRunnable, 50L);
    }

    public void ensurePlayingIfBound(String videoId) {
        if (activePlayer == null || userPaused || TextUtils.isEmpty(videoId) || !videoId.equals(activeVideoId)) {
            return;
        }
        if (!activePlayer.getPlayWhenReady() || !activePlayer.isPlaying()) {
            if (boundTextureView != null) {
                activePlayer.setVideoTextureView(boundTextureView);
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
        activeListener = null;
        boundTextureView = null;
        activeVideoId = "";
        activeUrl = "";
        standbyUrl = "";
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
