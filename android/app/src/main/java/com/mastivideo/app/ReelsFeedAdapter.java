package com.mastivideo.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.ScaleAnimation;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.media3.common.PlaybackException;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;

@SuppressWarnings("UnsafeOptInUsageError")
public final class ReelsFeedAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public static final String PAYLOAD_SOCIAL = "payload_social";
    public static final String PAYLOAD_QUALITY = "payload_quality";

    public interface FeedHostCallbacks {
        void onOrganicAction(ReelsFeedModels.FeedPageItem item, String action);
        void bindAdSlotToHolder(NativeAdViewHolder holder, ReelsFeedModels.FeedPageItem item);
        void unbindAdSlotFromHolder(NativeAdViewHolder holder);
        boolean isSwipeLockedForAd();
        void onPullRefreshRequested();
        default void onFirstFrameRendered(String videoId) {}
        default void onPlaybackError(String videoId) {}
        default void onStallSkeletonShown(String videoId) {}
        default boolean isInitialLaunchSkeletonActive() { return false; }
    }

    private final List<ReelsFeedModels.FeedPageItem> items = new ArrayList<>();
    private final FeedHostCallbacks callbacks;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int activeAdapterPosition = RecyclerView.NO_POSITION;
    private OrganicVideoViewHolder activeOrganicHolder;
    private ReelsPlayerPool playerPool;
    private boolean feedVisible = true;

    public ReelsFeedAdapter(FeedHostCallbacks callbacks) {
        this.callbacks = callbacks;
        setHasStableIds(false);
    }

    public void attachPlayerPool(ReelsPlayerPool pool) {
        this.playerPool = pool;
    }

    public void setFeedVisible(boolean visible) {
        this.feedVisible = visible;
        if (activeOrganicHolder != null) {
            activeOrganicHolder.setPageActive(visible);
        }
    }

    public List<ReelsFeedModels.FeedPageItem> getItems() {
        return items;
    }

    public ReelsFeedModels.FeedPageItem getItemAt(int pos) {
        if (pos < 0 || pos >= items.size()) return null;
        return items.get(pos);
    }

    public int getActivePosition() {
        return activeAdapterPosition;
    }

    public void setActivePosition(int pos) {
        this.activeAdapterPosition = pos;
    }

    public String getTopStableKey() {
        return items.isEmpty() ? "" : items.get(0).stableKey;
    }

    public void submitList(List<ReelsFeedModels.FeedPageItem> nextItems) {
        submitList(nextItems, false);
    }

    public void submitList(List<ReelsFeedModels.FeedPageItem> nextItems, boolean forceTopReset) {
        final List<ReelsFeedModels.FeedPageItem> oldList = new ArrayList<>(this.items);
        final List<ReelsFeedModels.FeedPageItem> newList = nextItems != null
            ? new ArrayList<>(nextItems)
            : new ArrayList<>();

        if (forceTopReset) {
            if (activeOrganicHolder != null) {
                activeOrganicHolder.setPageActive(false);
                if (playerPool != null) {
                    playerPool.detachTextureView(activeOrganicHolder.textureView);
                }
                activeOrganicHolder = null;
            }
            this.activeAdapterPosition = 0;
            this.items.clear();
            this.items.addAll(newList);
            notifyDataSetChanged();
            return;
        }

        DiffUtil.DiffResult diffResult = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return oldList.size();
            }

            @Override
            public int getNewListSize() {
                return newList.size();
            }

            @Override
            public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
                return oldList.get(oldItemPosition).stableKey.equals(newList.get(newItemPosition).stableKey);
            }

            @Override
            public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
                return oldList.get(oldItemPosition).sameContentAs(newList.get(newItemPosition));
            }

            @Override
            public Object getChangePayload(int oldItemPosition, int newItemPosition) {
                ReelsFeedModels.FeedPageItem oldItem = oldList.get(oldItemPosition);
                ReelsFeedModels.FeedPageItem newItem = newList.get(newItemPosition);
                if (oldItem.onlyQualityUrlChanged(newItem)) {
                    return PAYLOAD_QUALITY;
                }
                if (oldItem.onlySocialChanged(newItem)) {
                    return PAYLOAD_SOCIAL;
                }
                return null;
            }
        }, false);

        this.items.clear();
        this.items.addAll(newList);
        diffResult.dispatchUpdatesTo(this);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).viewType;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context context = parent.getContext();
        if (viewType == ReelsFeedModels.VIEW_TYPE_NATIVE_AD) {
            return new NativeAdViewHolder(context, callbacks);
        }
        if (viewType == ReelsFeedModels.VIEW_TYPE_OFFLINE_END) {
            return new OfflineEndViewHolder(context, callbacks);
        }
        return new OrganicVideoViewHolder(context, callbacks);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ReelsFeedModels.FeedPageItem item = items.get(position);
        boolean isActive = position == activeAdapterPosition && feedVisible;
        if (holder instanceof OrganicVideoViewHolder) {
            ((OrganicVideoViewHolder) holder).bind(item, isActive);
        } else if (holder instanceof NativeAdViewHolder) {
            ((NativeAdViewHolder) holder).bind(item, isActive);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_QUALITY)) {
            ReelsFeedModels.FeedPageItem item = items.get(position);
            boolean isActive = position == activeAdapterPosition && feedVisible;
            if (holder instanceof OrganicVideoViewHolder) {
                OrganicVideoViewHolder vh = (OrganicVideoViewHolder) holder;
                vh.boundItem = item;
                vh.bindSocialAndMetadataOnly(item);
                if (isActive && playerPool != null) {
                    playerPool.switchActiveVideoUrlSeamlessly(item.id, item.videoUrl);
                }
                return;
            }
        }
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_SOCIAL)) {
            ReelsFeedModels.FeedPageItem item = items.get(position);
            boolean isActive = position == activeAdapterPosition && feedVisible;
            if (holder instanceof OrganicVideoViewHolder) {
                ((OrganicVideoViewHolder) holder).bindSocialAndMetadataOnly(item);
                return;
            } else if (holder instanceof NativeAdViewHolder) {
                ((NativeAdViewHolder) holder).bind(item, isActive);
                return;
            }
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    @Override
    public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
        super.onViewRecycled(holder);
        if (holder instanceof OrganicVideoViewHolder) {
            OrganicVideoViewHolder vh = (OrganicVideoViewHolder) holder;
            if (activeOrganicHolder == vh) {
                activeOrganicHolder = null;
            }
            if (playerPool != null) {
                playerPool.detachTextureView(vh.textureView);
            }
            vh.resetTransientState();
        } else if (holder instanceof NativeAdViewHolder) {
            callbacks.unbindAdSlotFromHolder((NativeAdViewHolder) holder);
        }
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull RecyclerView.ViewHolder holder) {
        super.onViewDetachedFromWindow(holder);
        if (holder instanceof OrganicVideoViewHolder) {
            OrganicVideoViewHolder vh = (OrganicVideoViewHolder) holder;
            vh.setPageActive(false);
            if (activeOrganicHolder == vh) {
                activeOrganicHolder = null;
            }
            if (playerPool != null) {
                playerPool.detachTextureView(vh.textureView);
            }
        } else if (holder instanceof NativeAdViewHolder) {
            callbacks.unbindAdSlotFromHolder((NativeAdViewHolder) holder);
        }
    }

    public void activateHolderAt(RecyclerView.ViewHolder holder, int position) {
        if (position < 0 || position >= items.size()) return;
        ReelsFeedModels.FeedPageItem item = items.get(position);
        this.activeAdapterPosition = position;

        if (activeOrganicHolder != null && activeOrganicHolder != holder) {
            activeOrganicHolder.setPageActive(false);
            activeOrganicHolder = null;
        }

        if (item.viewType == ReelsFeedModels.VIEW_TYPE_ORGANIC_VIDEO && holder instanceof OrganicVideoViewHolder) {
            final OrganicVideoViewHolder vh = (OrganicVideoViewHolder) holder;
            activeOrganicHolder = vh;
            vh.onPageActivated();
            if (playerPool != null) {
                playerPool.bindAndPlay(
                    item.id,
                    item.videoUrl,
                    item.songAudioUrl,
                    item.songStartMs,
                    item.songEndMs,
                    item.originalSoundVol,
                    vh.textureView,
                    new ReelsPlayerPool.Listener() {
                        @Override
                        public void onFirstFrameRendered(String videoId) {
                            if (vh.boundItem != null && videoId.equals(vh.boundItem.id)) {
                                vh.showFirstFrameReady();
                            }
                        }

                        @Override
                        public void onBufferingStateChanged(String videoId, boolean buffering) {
                            if (vh.boundItem != null && videoId.equals(vh.boundItem.id)) {
                                vh.setBuffering(buffering);
                            }
                        }

                        @Override
                        public void onVideoSizeChanged(String videoId, int width, int height) {
                            if (vh.boundItem != null && videoId.equals(vh.boundItem.id)) {
                                vh.updateVideoAspect(width, height);
                            }
                        }

                        @Override
                        public void onPlaybackError(String videoId, PlaybackException error) {
                            if (vh.boundItem != null && videoId.equals(vh.boundItem.id)) {
                                vh.showErrorState(true);
                                callbacks.onPlaybackError(videoId);
                            }
                        }

                        @Override
                        public void onPlaybackProgress(String videoId, long positionMs, long durationMs, boolean playing) {
                            if (vh.boundItem != null && videoId.equals(vh.boundItem.id)) {
                                if (playing && positionMs > 30L) {
                                    vh.showFirstFrameReady();
                                }
                                vh.updateProgressBar(positionMs, durationMs, playing);
                            }
                        }
                    }
                );
                // Pre-warm next organic video immediately for 0ms cutover
                for (int i = position + 1; i < Math.min(items.size(), position + 4); i++) {
                    ReelsFeedModels.FeedPageItem next = items.get(i);
                    if (next.viewType == ReelsFeedModels.VIEW_TYPE_ORGANIC_VIDEO && !TextUtils.isEmpty(next.videoUrl)) {
                        playerPool.prewarmNext(next.videoUrl);
                        break;
                    }
                }
            }
            // Prefetch next 5 organic videos on disk cache
            List<String> ahead = new ArrayList<>();
            for (int i = position + 1; i < items.size() && ahead.size() < 5; i++) {
                ReelsFeedModels.FeedPageItem cand = items.get(i);
                if (cand.viewType == ReelsFeedModels.VIEW_TYPE_ORGANIC_VIDEO && !TextUtils.isEmpty(cand.videoUrl)) {
                    ahead.add(cand.videoUrl);
                }
            }
            ReelsMediaCache.prefetchAhead(vh.itemView.getContext(), ahead);
        } else if (item.viewType == ReelsFeedModels.VIEW_TYPE_NATIVE_AD && holder instanceof NativeAdViewHolder) {
            if (playerPool != null) {
                playerPool.pauseAll();
            }
            callbacks.bindAdSlotToHolder((NativeAdViewHolder) holder, item);
        } else {
            if (playerPool != null) {
                playerPool.pauseAll();
            }
        }
    }

    private static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    private static String formatCount(int count) {
        int safe = Math.max(0, count);
        if (safe >= 1_000_000) {
            return String.format(java.util.Locale.US, "%.1fM", safe / 1_000_000f);
        }
        if (safe >= 10_000) {
            return String.format(java.util.Locale.US, "%.1fK", safe / 1_000f);
        }
        return String.valueOf(safe);
    }

    /** Full-screen AdMob NativeAdView holder inside ViewPager2 (always MATCH_PARENT x MATCH_PARENT) */
    public static final class NativeAdViewHolder extends RecyclerView.ViewHolder {
        public final AdPageTouchWrapper adHostContainer;
        public String boundSlotKey = "";

        NativeAdViewHolder(Context context, FeedHostCallbacks callbacks) {
            super(createRoot(context, callbacks));
            this.adHostContainer = (AdPageTouchWrapper) itemView;
        }

        private static AdPageTouchWrapper createRoot(Context context, FeedHostCallbacks callbacks) {
            AdPageTouchWrapper root = new AdPageTouchWrapper(context, callbacks);
            root.setBackgroundColor(Color.BLACK);
            root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));
            return root;
        }

        void bind(ReelsFeedModels.FeedPageItem item, boolean isActive) {
            this.boundSlotKey = item.adSlotKey;
            adHostContainer.setSwipeLockEvaluator(adHostContainer.callbacks);
            if (isActive && adHostContainer.getChildCount() > 0 && adHostContainer.callbacks != null) {
                adHostContainer.callbacks.bindAdSlotToHolder(this, item);
            }
        }
    }

    /** Prevents AdMob MediaView from blocking ViewPager2 vertical swipes when unlocked, and cancels drag clicks when locked */
    public static final class AdPageTouchWrapper extends FrameLayout {
        final FeedHostCallbacks callbacks;
        private float downX;
        private float downY;
        private boolean swallowDragClick = false;
        private final float touchSlop;

        AdPageTouchWrapper(Context context, FeedHostCallbacks callbacks) {
            super(context);
            this.callbacks = callbacks;
            this.touchSlop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();
        }

        void setSwipeLockEvaluator(FeedHostCallbacks cb) {
            // Kept for clarity
        }

        @Override
        public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            boolean locked = callbacks != null && callbacks.isSwipeLockedForAd();
            if (!locked) {
                // Never allow AdMob MediaView to block ViewPager2 vertical swipe gestures!
                super.requestDisallowInterceptTouchEvent(false);
            } else {
                super.requestDisallowInterceptTouchEvent(disallowIntercept);
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            boolean locked = callbacks != null && callbacks.isSwipeLockedForAd();
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = ev.getRawX();
                downY = ev.getRawY();
                swallowDragClick = false;
                return super.dispatchTouchEvent(ev);
            }
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = Math.abs(ev.getRawX() - downX);
                float dy = Math.abs(ev.getRawY() - downY);
                if (locked) {
                    if (!swallowDragClick && (dy > touchSlop * 0.6f || dx > touchSlop)) {
                        swallowDragClick = true;
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    }
                    return true;
                }
                if (dy > touchSlop * 0.4f && dy >= dx && getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
            }
            if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && swallowDragClick) {
                swallowDragClick = false;
                return true;
            }
            return super.dispatchTouchEvent(ev);
        }
    }

    /** Full-screen Offline / Empty End page matching Masti Video UI */
    public static final class OfflineEndViewHolder extends RecyclerView.ViewHolder {
        OfflineEndViewHolder(Context context, FeedHostCallbacks callbacks) {
            super(buildRoot(context, callbacks));
        }

        private static View buildRoot(Context context, FeedHostCallbacks callbacks) {
            FrameLayout root = new FrameLayout(context);
            root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));
            OfflineSpinnerSkeletonView loader = new OfflineSpinnerSkeletonView(context);
            loader.setSolidBackdrop(true);
            loader.setOnClickListener(v -> callbacks.onPullRefreshRequested());
            root.addView(loader, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));
            return root;
        }
    }

    /** Full-screen Instagram Reels Organic Video ViewHolder inside ViewPager2 */
    public final class OrganicVideoViewHolder extends RecyclerView.ViewHolder {
        final TextureView textureView;
        final ImageView thumbnailView;
        final View filterTintView;
        final OfflineSpinnerSkeletonView spinnerView;
        final FrameLayout pauseOverlay;
        final ReelsFeedModels.SocialIconView bigHeartView;
        int bigHeartTapCounter = 0;
        final OfflineSpinnerSkeletonView errorCard;
        final View progressTrackFill;

        // Bottom-left metadata & creator chrome
        final TextView badgePill;
        final FrameLayout avatarOuterWrap;
        final StoryRingView storyRingView;
        final FrameLayout avatarFrame;
        final ImageView avatarImage;
        final TextView avatarInitial;
        final TextView handleText;
        final ReelsFeedModels.VerifiedBadgeView verifiedBadge;
        final TextView followBtn;
        final TextView captionText;
        final LinearLayout expandedMetaBox;
        final TextView expandedStatsText;
        final LinearLayout sponsoredLinkBtn;
        final TextView sponsoredLinkText;
        final LinearLayout soundPillRow;
        final SeamlessMarqueeTextView soundTitleText;

        // Right-side social rail
        final ReelsFeedModels.SocialIconView likeIcon;
        final TextView likeCountText;
        final TextView commentCountText;
        final ReelsFeedModels.SocialIconView saveIcon;
        final TextView saveCountText;
        final TextView shareCountText;
        final FrameLayout musicDiscFrame;
        final ImageView musicDiscImage;
        final View musicDiscDimView;

        ReelsFeedModels.FeedPageItem boundItem;
        private int videoWidth = 0;
        private int videoHeight = 0;
        private boolean firstFrameRendered = false;
        private boolean captionExpanded = false;
        private long progressPosMs = 0L;
        private long progressDurMs = 0L;
        private long progressAnchorUptimeMs = 0L;
        private boolean progressIsPlaying = false;
        private boolean progressLoopActive = false;
        private final Runnable progressFrameRunnable = new Runnable() {
            @Override
            public void run() {
                if (!progressLoopActive || !progressIsPlaying || progressDurMs <= 0L || !feedVisible || boundItem == null) {
                    progressLoopActive = false;
                    return;
                }
                long now = SystemClock.uptimeMillis();
                long estPos = Math.min(progressDurMs, Math.max(0L, progressPosMs + (now - progressAnchorUptimeMs)));
                applyProgressRatio((float) estPos / (float) progressDurMs);
                progressTrackFill.postOnAnimation(this);
            }
        };
        private final Runnable showSpinnerDelayedRunnable = new Runnable() {
            @Override
            public void run() {
                if (errorCard.getVisibility() != View.VISIBLE) {
                    spinnerView.setSolidBackdrop(false);
                    spinnerView.setVisibility(View.VISIBLE);
                    spinnerView.bringToFront();
                }
            }
        };
        private final Runnable showStallSkeletonRunnable = new Runnable() {
            @Override
            public void run() {
                if (callbacks.isInitialLaunchSkeletonActive()) {
                    // Keep the dark 3-pill app-open skeleton visible strictly on initial app launch
                    return;
                }
                if (!firstFrameRendered && errorCard.getVisibility() != View.VISIBLE) {
                    spinnerView.setVisibility(View.GONE);
                    errorCard.setSolidBackdrop(true);
                    errorCard.setVisibility(View.VISIBLE);
                    errorCard.bringToFront();
                    if (boundItem != null) {
                        callbacks.onStallSkeletonShown(boundItem.id);
                    }
                }
            }
        };

        OrganicVideoViewHolder(Context context, FeedHostCallbacks callbacks) {
            super(new FrameLayout(context));
            FrameLayout root = (FrameLayout) itemView;
            root.setBackgroundColor(Color.BLACK);
            root.setClipChildren(true);
            root.setClipToPadding(true);
            root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));

            textureView = new TextureView(context);
            textureView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (videoWidth > 0 && videoHeight > 0 && (r - l) > 0 && (b - t) > 0) {
                    ReelsPlayerPool.applyVideoCoverTransform(textureView, videoWidth, videoHeight);
                }
            });
            textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                    if (boundItem != null && activeOrganicHolder == OrganicVideoViewHolder.this && playerPool != null) {
                        playerPool.rebindTextureViewIfActive(boundItem.id, textureView);
                    }
                    if (videoWidth > 0 && videoHeight > 0 && width > 0 && height > 0) {
                        ReelsPlayerPool.applyVideoCoverTransform(textureView, videoWidth, videoHeight);
                    }
                }

                @Override
                public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                    if (videoWidth > 0 && videoHeight > 0 && width > 0 && height > 0) {
                        ReelsPlayerPool.applyVideoCoverTransform(textureView, videoWidth, videoHeight);
                    }
                }

                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                    if (playerPool != null) {
                        playerPool.detachTextureView(textureView);
                    }
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
                }
            });
            root.addView(textureView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            thumbnailView = new ImageView(context);
            thumbnailView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbnailView.setBackgroundColor(Color.parseColor("#0B0C10"));
            root.addView(thumbnailView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            filterTintView = new View(context);
            filterTintView.setVisibility(View.GONE);
            root.addView(filterTintView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            View topGradient = new View(context);
            topGradient.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(128, 0, 0, 0), Color.argb(42, 0, 0, 0), Color.TRANSPARENT}
            ));
            FrameLayout.LayoutParams topGradLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 112), Gravity.TOP
            );
            root.addView(topGradient, topGradLp);

            View bottomGradient = new View(context);
            bottomGradient.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.argb(215, 0, 0, 0), Color.argb(105, 0, 0, 0), Color.TRANSPARENT}
            ));
            FrameLayout.LayoutParams gradLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 240), Gravity.BOTTOM
            );
            root.addView(bottomGradient, gradLp);

            // Buffering / loading smooth-arc-into-dots white spinner (transparent over video)
            spinnerView = new OfflineSpinnerSkeletonView(context);
            spinnerView.setSolidBackdrop(false);
            spinnerView.setClickable(false);
            spinnerView.setFocusable(false);
            spinnerView.setElevation(dp(context, 10));
            spinnerView.setVisibility(View.GONE);
            root.addView(spinnerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            // Pause badge
            pauseOverlay = new FrameLayout(context);
            GradientDrawable pauseBg = new GradientDrawable();
            pauseBg.setShape(GradientDrawable.OVAL);
            pauseBg.setColor(Color.argb(125, 0, 0, 0));
            pauseOverlay.setBackground(pauseBg);
            pauseOverlay.setVisibility(View.GONE);
            ReelsFeedModels.SocialIconView pauseIcon = new ReelsFeedModels.SocialIconView(
                context, ReelsFeedModels.SocialIconView.TYPE_PAUSE, true
            );
            int pPad = dp(context, 20);
            pauseOverlay.setPadding(pPad, pPad, pPad, pPad);
            pauseOverlay.addView(pauseIcon, new FrameLayout.LayoutParams(
                dp(context, 34), dp(context, 34), Gravity.CENTER
            ));
            root.addView(pauseOverlay, new FrameLayout.LayoutParams(
                dp(context, 78), dp(context, 78), Gravity.CENTER
            ));

            // Double-tap Big Heart
            bigHeartView = new ReelsFeedModels.SocialIconView(
                context, ReelsFeedModels.SocialIconView.TYPE_HEART, true
            );
            bigHeartView.setVisibility(View.GONE);
            root.addView(bigHeartView, new FrameLayout.LayoutParams(
                dp(context, 108), dp(context, 108), Gravity.CENTER
            ));

            // Offline / no-response / error full-screen gray loader with bottom-left skeleton (tap to retry)
            errorCard = new OfflineSpinnerSkeletonView(context);
            errorCard.setSolidBackdrop(true);
            errorCard.setElevation(dp(context, 12));
            errorCard.setVisibility(View.GONE);
            errorCard.setOnClickListener(v -> {
                errorCard.setVisibility(View.GONE);
                spinnerView.setSolidBackdrop(false);
                spinnerView.setVisibility(View.VISIBLE);
                spinnerView.bringToFront();
                if (playerPool != null) {
                    playerPool.retryCurrent();
                } else {
                    callbacks.onPullRefreshRequested();
                }
                mainHandler.removeCallbacks(showStallSkeletonRunnable);
                mainHandler.postDelayed(showStallSkeletonRunnable, 2200L);
            });
            root.addView(errorCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            // Touch gestures (single-tap pause/play, double-tap heart, long-press menu)
            final GestureDetector gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onSingleTapConfirmed(MotionEvent e) {
                    if (playerPool != null) {
                        boolean pausedNow = playerPool.toggleUserPause();
                        pauseOverlay.setVisibility(pausedNow ? View.VISIBLE : View.GONE);
                        setProgressPlaying(!pausedNow);
                    }
                    return true;
                }

                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    animateBigHeart(e.getX(), e.getY());
                    popRailIcon(likeIcon, true);
                    if (boundItem != null) {
                        callbacks.onOrganicAction(boundItem, "like_only");
                    }
                    return true;
                }

                @Override
                public void onLongPress(MotionEvent e) {
                    if (boundItem != null) {
                        callbacks.onOrganicAction(boundItem, "longPress");
                    }
                }
            });
            View gestureLayer = new View(context);
            gestureLayer.setOnTouchListener((v, ev) -> {
                gestureDetector.onTouchEvent(ev);
                return true;
            });
            root.addView(gestureLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            // ── Right Action Rail ──────────────────────────────────────────────────────
            LinearLayout rightRail = new LinearLayout(context);
            rightRail.setOrientation(LinearLayout.VERTICAL);
            rightRail.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout.LayoutParams rrLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END
            );
            rrLp.setMargins(0, 0, dp(context, 10), dp(context, 14));
            root.addView(rightRail, rrLp);

            likeIcon = new ReelsFeedModels.SocialIconView(context, ReelsFeedModels.SocialIconView.TYPE_HEART, false);
            likeCountText = makeRailCount(context);
            rightRail.addView(wrapRailItem(context, likeIcon, 33, likeCountText, 15, () -> {
                if (boundItem != null) {
                    popRailIcon(likeIcon, !boundItem.liked);
                    callbacks.onOrganicAction(boundItem, "like");
                }
            }));

            ReelsFeedModels.SocialIconView commentIcon = new ReelsFeedModels.SocialIconView(
                context, ReelsFeedModels.SocialIconView.TYPE_COMMENT, false
            );
            commentCountText = makeRailCount(context);
            rightRail.addView(wrapRailItem(context, commentIcon, 31, commentCountText, 15, () -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "comment");
            }));

            saveIcon = new ReelsFeedModels.SocialIconView(context, ReelsFeedModels.SocialIconView.TYPE_BOOKMARK, false);
            saveCountText = makeRailCount(context);
            rightRail.addView(wrapRailItem(context, saveIcon, 31, saveCountText, 15, () -> {
                if (boundItem != null) {
                    popRailIcon(saveIcon, !boundItem.saved);
                    callbacks.onOrganicAction(boundItem, "save");
                }
            }));

            ReelsFeedModels.SocialIconView shareIcon = new ReelsFeedModels.SocialIconView(
                context, ReelsFeedModels.SocialIconView.TYPE_SHARE, false
            );
            shareCountText = makeRailCount(context);
            rightRail.addView(wrapRailItem(context, shareIcon, 30, shareCountText, 16, () -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "share");
            }));

            musicDiscFrame = new FrameLayout(context);
            GradientDrawable discBg = new GradientDrawable();
            discBg.setColor(Color.parseColor("#1C1C1E"));
            discBg.setCornerRadius(dp(context, 10));
            discBg.setStroke(dp(context, 1.5f), Color.argb(120, 255, 255, 255));
            musicDiscFrame.setBackground(discBg);
            musicDiscFrame.setClipToOutline(true);
            musicDiscImage = new ImageView(context);
            musicDiscImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
            musicDiscFrame.addView(musicDiscImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            musicDiscDimView = new View(context);
            musicDiscDimView.setBackgroundColor(Color.argb(56, 0, 0, 0));
            musicDiscDimView.setVisibility(View.GONE);
            musicDiscFrame.addView(musicDiscDimView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            ReelsFeedModels.SocialIconView noteGlyph = new ReelsFeedModels.SocialIconView(
                context, ReelsFeedModels.SocialIconView.TYPE_MUSIC, true
            );
            musicDiscFrame.addView(noteGlyph, new FrameLayout.LayoutParams(
                dp(context, 20), dp(context, 20), Gravity.CENTER
            ));
            musicDiscFrame.setOnClickListener(v -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "sound");
            });
            rightRail.addView(musicDiscFrame, new LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)));

            // ── Bottom-Left Creator & Caption Stack ────────────────────────────────────
            LinearLayout bottomLeft = new LinearLayout(context);
            bottomLeft.setOrientation(LinearLayout.VERTICAL);
            FrameLayout.LayoutParams blLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START
            );
            blLp.setMargins(dp(context, 14), 0, dp(context, 78), dp(context, 14));
            root.addView(bottomLeft, blLp);

            badgePill = new TextView(context);
            badgePill.setTextColor(Color.parseColor("#DDDDDD"));
            badgePill.setTextSize(11f);
            badgePill.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable bpBg = new GradientDrawable();
            bpBg.setColor(Color.argb(150, 0, 0, 0));
            bpBg.setCornerRadius(dp(context, 5));
            badgePill.setBackground(bpBg);
            badgePill.setPadding(dp(context, 7), dp(context, 3), dp(context, 7), dp(context, 3));
            badgePill.setVisibility(View.GONE);
            LinearLayout.LayoutParams bpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            bpLp.bottomMargin = dp(context, 6);
            bottomLeft.addView(badgePill, bpLp);

            avatarOuterWrap = new FrameLayout(context);
            avatarOuterWrap.setClipChildren(false);
            avatarOuterWrap.setOnClickListener(v -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "profile");
            });

            storyRingView = new StoryRingView(context);
            storyRingView.setVisibility(View.GONE);
            avatarOuterWrap.addView(storyRingView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));

            avatarFrame = new FrameLayout(context);
            GradientDrawable avBg = new GradientDrawable();
            avBg.setShape(GradientDrawable.OVAL);
            avBg.setColor(Color.parseColor("#333333"));
            avBg.setStroke(dp(context, 1.2f), Color.WHITE);
            avatarFrame.setBackground(avBg);
            avatarFrame.setClipToOutline(true);
            avatarInitial = new TextView(context);
            avatarInitial.setTextColor(Color.WHITE);
            avatarInitial.setTextSize(14f);
            avatarInitial.setTypeface(Typeface.DEFAULT_BOLD);
            avatarInitial.setGravity(Gravity.CENTER);
            avatarFrame.addView(avatarInitial, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            avatarImage = new ImageView(context);
            avatarImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatarFrame.addView(avatarImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            avatarFrame.setOnClickListener(v -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "profile");
            });
            avatarOuterWrap.addView(avatarFrame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
            ));

            handleText = new TextView(context);
            handleText.setTextColor(Color.WHITE);
            handleText.setTextSize(13.5f);
            handleText.setTypeface(Typeface.DEFAULT_BOLD);
            handleText.setSingleLine(true);
            handleText.setMaxLines(1);
            handleText.setIncludeFontPadding(false);
            handleText.setEllipsize(TextUtils.TruncateAt.END);
            handleText.setShadowLayer(4f, 0f, 1f, Color.argb(220, 0, 0, 0));
            handleText.setOnClickListener(v -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "profile");
            });

            verifiedBadge = new ReelsFeedModels.VerifiedBadgeView(context);

            followBtn = new TextView(context);
            followBtn.setTextColor(Color.WHITE);
            followBtn.setTextSize(12f);
            followBtn.setTypeface(Typeface.DEFAULT_BOLD);
            followBtn.setSingleLine(true);
            followBtn.setMaxLines(1);
            followBtn.setIncludeFontPadding(false);
            followBtn.setGravity(Gravity.CENTER);
            followBtn.setPadding(dp(context, 10.5f), dp(context, 4.5f), dp(context, 10.5f), dp(context, 4.5f));
            followBtn.setOnClickListener(v -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "follow");
            });

            // Measure avatar, verified badge, and Follow/Following pill first so handleText ellipsizes
            // cleanly and "Following" never wraps onto two lines on narrow screens.
            LinearLayout creatorRow = new LinearLayout(context) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    int maxWidth = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                        ? Integer.MAX_VALUE
                        : MeasureSpec.getSize(widthMeasureSpec);
                    int fixedUsed = 0;
                    int maxHeight = 0;

                    View[] fixedChildren = new View[]{avatarOuterWrap, verifiedBadge, followBtn};
                    for (View child : fixedChildren) {
                        if (child.getVisibility() == View.GONE) continue;
                        MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
                        measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0);
                        fixedUsed += child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
                        maxHeight = Math.max(maxHeight, child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
                    }

                    MarginLayoutParams hLp = (MarginLayoutParams) handleText.getLayoutParams();
                    int availableForHandle = maxWidth == Integer.MAX_VALUE
                        ? Integer.MAX_VALUE
                        : Math.max(0, maxWidth - fixedUsed - hLp.leftMargin - hLp.rightMargin);
                    int hWidthSpec = availableForHandle == Integer.MAX_VALUE
                        ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                        : MeasureSpec.makeMeasureSpec(availableForHandle, MeasureSpec.AT_MOST);
                    handleText.measure(hWidthSpec, getChildMeasureSpec(heightMeasureSpec, hLp.topMargin + hLp.bottomMargin, hLp.height));
                    maxHeight = Math.max(maxHeight, handleText.getMeasuredHeight() + hLp.topMargin + hLp.bottomMargin);

                    int totalW = fixedUsed + handleText.getMeasuredWidth() + hLp.leftMargin + hLp.rightMargin;
                    setMeasuredDimension(
                        resolveSize(totalW, widthMeasureSpec),
                        resolveSize(maxHeight, heightMeasureSpec)
                    );
                }
            };
            creatorRow.setOrientation(LinearLayout.HORIZONTAL);
            creatorRow.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(context, 36), dp(context, 36));
            avLp.rightMargin = dp(context, 8);
            creatorRow.addView(avatarOuterWrap, avLp);

            creatorRow.addView(handleText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            LinearLayout.LayoutParams vbLp = new LinearLayout.LayoutParams(dp(context, 14), dp(context, 14));
            vbLp.leftMargin = dp(context, 4);
            creatorRow.addView(verifiedBadge, vbLp);

            LinearLayout.LayoutParams flLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            flLp.leftMargin = dp(context, 8);
            creatorRow.addView(followBtn, flLp);

            LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            crLp.bottomMargin = dp(context, 5);
            bottomLeft.addView(creatorRow, crLp);

            captionText = new TextView(context);
            captionText.setTextColor(Color.WHITE);
            captionText.setTextSize(13.5f);
            captionText.setMaxLines(2);
            captionText.setEllipsize(TextUtils.TruncateAt.END);
            captionText.setShadowLayer(4f, 0f, 1f, Color.argb(220, 0, 0, 0));
            LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            capLp.bottomMargin = dp(context, 5);
            bottomLeft.addView(captionText, capLp);

            expandedMetaBox = new LinearLayout(context);
            expandedMetaBox.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable embBg = new GradientDrawable();
            embBg.setColor(Color.argb(145, 0, 0, 0));
            embBg.setCornerRadius(dp(context, 8));
            expandedMetaBox.setBackground(embBg);
            expandedMetaBox.setPadding(dp(context, 9), dp(context, 7), dp(context, 9), dp(context, 7));
            expandedMetaBox.setVisibility(View.GONE);
            expandedStatsText = new TextView(context);
            expandedStatsText.setTextColor(Color.argb(225, 255, 255, 255));
            expandedStatsText.setTextSize(12f);
            expandedMetaBox.addView(expandedStatsText);
            LinearLayout.LayoutParams embLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            embLp.bottomMargin = dp(context, 6);
            bottomLeft.addView(expandedMetaBox, embLp);

            captionText.setOnClickListener(v -> {
                captionExpanded = !captionExpanded;
                captionText.setMaxLines(captionExpanded ? 6 : 2);
                expandedMetaBox.setVisibility(captionExpanded ? View.VISIBLE : View.GONE);
            });

            // Optional Sponsored Link CTA pill
            sponsoredLinkBtn = new LinearLayout(context);
            sponsoredLinkBtn.setOrientation(LinearLayout.HORIZONTAL);
            sponsoredLinkBtn.setGravity(Gravity.CENTER);
            GradientDrawable slBg = new GradientDrawable();
            slBg.setColor(Color.parseColor("#1684FA"));
            slBg.setCornerRadius(dp(context, 18));
            sponsoredLinkBtn.setBackground(slBg);
            sponsoredLinkBtn.setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8));
            sponsoredLinkBtn.setVisibility(View.GONE);
            sponsoredLinkText = new TextView(context);
            sponsoredLinkText.setTextColor(Color.WHITE);
            sponsoredLinkText.setTextSize(13.5f);
            sponsoredLinkText.setTypeface(Typeface.DEFAULT_BOLD);
            sponsoredLinkBtn.addView(sponsoredLinkText);
            sponsoredLinkBtn.setOnClickListener(v -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "openLink");
            });
            LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            slLp.bottomMargin = dp(context, 7);
            bottomLeft.addView(sponsoredLinkBtn, slLp);

            // Audio row
            soundPillRow = new LinearLayout(context);
            soundPillRow.setOrientation(LinearLayout.HORIZONTAL);
            soundPillRow.setGravity(Gravity.CENTER_VERTICAL);
            ReelsFeedModels.SocialIconView smallNote = new ReelsFeedModels.SocialIconView(
                context, ReelsFeedModels.SocialIconView.TYPE_MUSIC, true
            );
            LinearLayout.LayoutParams snLp = new LinearLayout.LayoutParams(dp(context, 13), dp(context, 13));
            snLp.rightMargin = dp(context, 6);
            soundPillRow.addView(smallNote, snLp);
            soundTitleText = new SeamlessMarqueeTextView(context);
            soundTitleText.setTextColor(Color.argb(240, 255, 255, 255));
            soundTitleText.setTextSizeSp(12.5f);
            soundTitleText.setShadowLayer(4f, 0f, 1f, Color.argb(220, 0, 0, 0));
            soundPillRow.addView(soundTitleText, new LinearLayout.LayoutParams(
                0, dp(context, 22), 1f
            ));
            soundPillRow.setOnClickListener(v -> {
                if (boundItem != null) callbacks.onOrganicAction(boundItem, "sound");
            });
            bottomLeft.addView(soundPillRow);

            // Thin playback progress bar at very bottom (GPU scaleX, zero layout passes)
            FrameLayout progressTrack = new FrameLayout(context);
            progressTrack.setBackgroundColor(Color.argb(55, 255, 255, 255));
            progressTrackFill = new View(context);
            progressTrackFill.setBackgroundColor(Color.argb(230, 255, 255, 255));
            progressTrackFill.setPivotX(0f);
            progressTrackFill.setScaleX(0f);
            progressTrackFill.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                v.setPivotX(0f);
            });
            progressTrack.addView(progressTrackFill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ));
            FrameLayout.LayoutParams ptLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 2f), Gravity.BOTTOM
            );
            root.addView(progressTrack, ptLp);
        }

        private TextView makeRailCount(Context context) {
            TextView tv = new TextView(context);
            tv.setText("0");
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(12.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setShadowLayer(4f, 0f, 1f, Color.argb(220, 0, 0, 0));
            return tv;
        }

        private LinearLayout wrapRailItem(
            Context context,
            View icon,
            int iconDp,
            TextView countText,
            int bottomMarginDp,
            Runnable onClick
        ) {
            LinearLayout col = new LinearLayout(context);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                dp(context, 52), ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = dp(context, bottomMarginDp);
            col.setLayoutParams(lp);
            col.setClickable(true);
            col.setOnClickListener(v -> onClick.run());
            col.addView(icon, new LinearLayout.LayoutParams(dp(context, iconDp), dp(context, iconDp)));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            cLp.topMargin = dp(context, 3);
            col.addView(countText, cLp);
            return col;
        }

        void bind(ReelsFeedModels.FeedPageItem item, boolean isActive) {
            boolean isDifferentVideo = boundItem == null || !boundItem.id.equals(item.id);
            this.boundItem = item;
            if (isDifferentVideo) {
                resetTransientState();
                ReelsMediaCache.loadBitmapAsync(thumbnailView, item.thumbnailUrl, "thumb:" + item.id);
                thumbnailView.setVisibility(View.VISIBLE);
            }
            if (item.filterTintArgb != Color.TRANSPARENT) {
                filterTintView.setBackgroundColor(item.filterTintArgb);
                filterTintView.setVisibility(View.VISIBLE);
            } else {
                filterTintView.setVisibility(View.GONE);
            }
            bindSocialAndMetadataOnly(item);
            soundTitleText.setActive(isActive);
            storyRingView.setActive(isActive && item.hasStory);
            if (!isActive) {
                mainHandler.removeCallbacks(showSpinnerDelayedRunnable);
                mainHandler.removeCallbacks(showStallSkeletonRunnable);
                pauseOverlay.setVisibility(View.GONE);
                spinnerView.setVisibility(View.GONE);
                errorCard.setVisibility(View.GONE);
                stopProgressLoop();
            }
        }

        void bindSocialAndMetadataOnly(ReelsFeedModels.FeedPageItem item) {
            this.boundItem = item;
            handleText.setText(TextUtils.isEmpty(item.handle) ? "@creator" : item.handle);
            verifiedBadge.setVisibility(item.isVerified ? View.VISIBLE : View.GONE);

            if (item.isOwnVideo) {
                followBtn.setVisibility(View.GONE);
            } else {
                followBtn.setVisibility(View.VISIBLE);
                followBtn.setText(item.isFollowing ? "Following" : "Follow");
                GradientDrawable fBg = new GradientDrawable();
                fBg.setCornerRadius(dp(followBtn.getContext(), 7));
                fBg.setStroke(dp(followBtn.getContext(), 1.2f), Color.WHITE);
                fBg.setColor(item.isFollowing ? Color.argb(150, 0, 0, 0) : Color.TRANSPARENT);
                followBtn.setBackground(fBg);
            }

            if (item.isSponsoredBadge) {
                badgePill.setText("Sponsored");
                badgePill.setVisibility(View.VISIBLE);
            } else if (item.isOwnVideo && !TextUtils.isEmpty(item.privacy) && !"public".equalsIgnoreCase(item.privacy)) {
                badgePill.setText("private".equalsIgnoreCase(item.privacy) ? "Only Me" : "Friends");
                badgePill.setVisibility(View.VISIBLE);
            } else {
                badgePill.setVisibility(View.GONE);
            }

            String displayCaption = !TextUtils.isEmpty(item.title) ? item.title : item.caption;
            captionText.setText(TextUtils.isEmpty(displayCaption) ? "Video" : displayCaption);
            expandedStatsText.setText(
                (TextUtils.isEmpty(item.uploadDateLabel) ? "" : item.uploadDateLabel + " · ") +
                item.viewsCount + " views · " + item.likesCount + " likes"
            );

            if (item.isSponsoredLink && !TextUtils.isEmpty(item.linkCtaUrl)) {
                sponsoredLinkText.setText(TextUtils.isEmpty(item.linkCtaLabel) ? "Learn More" : item.linkCtaLabel);
                sponsoredLinkBtn.setVisibility(View.VISIBLE);
            } else {
                sponsoredLinkBtn.setVisibility(View.GONE);
            }

            soundTitleText.setText(TextUtils.isEmpty(item.songTitle) ? "Original Audio" : item.songTitle);

            boolean showStoryRing = item.hasStory;
            storyRingView.setVisibility(showStoryRing ? View.VISIBLE : View.GONE);
            storyRingView.setActive(showStoryRing && feedVisible && getBindingAdapterPosition() == activeAdapterPosition);
            FrameLayout.LayoutParams innerAvLp = (FrameLayout.LayoutParams) avatarFrame.getLayoutParams();
            int insetPx = showStoryRing ? dp(avatarFrame.getContext(), 3.5f) : 0;
            if (innerAvLp != null && (innerAvLp.leftMargin != insetPx || innerAvLp.topMargin != insetPx)) {
                innerAvLp.setMargins(insetPx, insetPx, insetPx, insetPx);
                avatarFrame.setLayoutParams(innerAvLp);
            }
            GradientDrawable avRingBg = new GradientDrawable();
            avRingBg.setShape(GradientDrawable.OVAL);
            avRingBg.setColor(Color.parseColor("#333333"));
            if (showStoryRing) {
                avRingBg.setStroke(dp(avatarFrame.getContext(), 1.5f), Color.BLACK);
            } else {
                avRingBg.setStroke(dp(avatarFrame.getContext(), 1.2f), Color.WHITE);
            }
            avatarFrame.setBackground(avRingBg);

            String cleanHandle = !TextUtils.isEmpty(item.handle) ? item.handle.replace("@", "").trim() : "";
            String avatarInit = !cleanHandle.isEmpty()
                ? cleanHandle.substring(0, 1).toUpperCase(java.util.Locale.US)
                : "M";
            avatarInitial.setText(avatarInit);
            if (!TextUtils.isEmpty(item.avatarUrl)) {
                ReelsMediaCache.loadBitmapAsync(
                    avatarImage,
                    item.avatarUrl,
                    "av:" + item.id,
                    true,
                    loaded -> avatarInitial.setVisibility(loaded ? View.GONE : View.VISIBLE)
                );
            } else {
                avatarImage.setTag("av:" + item.id);
                avatarImage.setImageDrawable(null);
                avatarInitial.setVisibility(View.VISIBLE);
            }

            String discUrl = !TextUtils.isEmpty(item.songCoverUrl) ? item.songCoverUrl : item.avatarUrl;
            ReelsMediaCache.loadBitmapAsync(
                musicDiscImage,
                discUrl,
                "disc:" + item.id,
                true,
                loaded -> musicDiscDimView.setVisibility(loaded ? View.VISIBLE : View.GONE)
            );

            likeIcon.setActive(item.liked);
            likeCountText.setVisibility((item.hideLikes && !item.isOwnVideo) ? View.GONE : View.VISIBLE);
            likeCountText.setText(formatCount(item.likesCount));

            commentCountText.setVisibility((item.hideComments && !item.isOwnVideo) ? View.GONE : View.VISIBLE);
            commentCountText.setText(formatCount(item.commentsCount));

            saveIcon.setActive(item.saved);
            saveCountText.setVisibility((item.hideSaves && !item.isOwnVideo) ? View.GONE : View.VISIBLE);
            saveCountText.setText(formatCount(item.savesCount));

            shareCountText.setVisibility((item.hideShares && !item.isOwnVideo) ? View.GONE : View.VISIBLE);
            shareCountText.setText(formatCount(item.sharesCount));
        }

        void resetTransientState() {
            mainHandler.removeCallbacks(showSpinnerDelayedRunnable);
            mainHandler.removeCallbacks(showStallSkeletonRunnable);
            firstFrameRendered = false;
            videoWidth = 0;
            videoHeight = 0;
            captionExpanded = false;
            captionText.setMaxLines(2);
            expandedMetaBox.setVisibility(View.GONE);
            pauseOverlay.setVisibility(View.GONE);
            spinnerView.setVisibility(View.GONE);
            errorCard.setVisibility(View.GONE);
            soundTitleText.setActive(false);
            soundTitleText.resetScroll();
            storyRingView.setActive(false);
            updateProgressBar(0L, 0L, false);
        }

        void setPageActive(boolean active) {
            soundTitleText.setActive(active);
            storyRingView.setActive(active && boundItem != null && boundItem.hasStory);
            if (!active) {
                stopProgressLoop();
            } else if (progressIsPlaying && progressDurMs > 0L) {
                startProgressLoop();
            }
        }

        void onPageActivated() {
            errorCard.setVisibility(View.GONE);
            pauseOverlay.setVisibility(View.GONE);
            soundTitleText.setActive(feedVisible);
            storyRingView.setActive(feedVisible && boundItem != null && boundItem.hasStory);
            if (!firstFrameRendered) {
                mainHandler.removeCallbacks(showSpinnerDelayedRunnable);
                mainHandler.removeCallbacks(showStallSkeletonRunnable);
                if (!callbacks.isInitialLaunchSkeletonActive()) {
                    mainHandler.postDelayed(showStallSkeletonRunnable, 1800L);
                }
            }
        }

        void showFirstFrameReady() {
            if (!firstFrameRendered) {
                firstFrameRendered = true;
                mainHandler.removeCallbacks(showSpinnerDelayedRunnable);
                mainHandler.removeCallbacks(showStallSkeletonRunnable);
                spinnerView.setVisibility(View.GONE);
                errorCard.setVisibility(View.GONE);
                thumbnailView.setVisibility(View.GONE);
                if (boundItem != null) {
                    callbacks.onFirstFrameRendered(boundItem.id);
                }
            }
        }

        void setBuffering(boolean buffering) {
            if (buffering && errorCard.getVisibility() != View.VISIBLE) {
                mainHandler.removeCallbacks(showSpinnerDelayedRunnable);
                if (!callbacks.isInitialLaunchSkeletonActive()) {
                    if (!firstFrameRendered) {
                        mainHandler.removeCallbacks(showStallSkeletonRunnable);
                        mainHandler.postDelayed(showStallSkeletonRunnable, 1800L);
                    } else {
                        mainHandler.postDelayed(showSpinnerDelayedRunnable, 450L);
                    }
                }
            } else if (!buffering) {
                mainHandler.removeCallbacks(showSpinnerDelayedRunnable);
                mainHandler.removeCallbacks(showStallSkeletonRunnable);
                spinnerView.setVisibility(View.GONE);
                if (firstFrameRendered) {
                    errorCard.setVisibility(View.GONE);
                }
            }
        }

        void updateVideoAspect(int w, int h) {
            this.videoWidth = w;
            this.videoHeight = h;
            ReelsPlayerPool.applyVideoCoverTransform(textureView, w, h);
        }

        void showErrorState(boolean show) {
            mainHandler.removeCallbacks(showSpinnerDelayedRunnable);
            mainHandler.removeCallbacks(showStallSkeletonRunnable);
            spinnerView.setVisibility(View.GONE);
            if (show) {
                stopProgressLoop();
                errorCard.setSolidBackdrop(true);
                errorCard.setVisibility(View.VISIBLE);
                errorCard.bringToFront();
            } else {
                errorCard.setVisibility(View.GONE);
            }
        }

        private void applyProgressRatio(float ratio) {
            float clamped = Math.max(0f, Math.min(1f, ratio));
            progressTrackFill.setPivotX(0f);
            progressTrackFill.setScaleX(clamped);
        }

        private void startProgressLoop() {
            if (progressLoopActive) return;
            if (!progressIsPlaying || progressDurMs <= 0L || !feedVisible || boundItem == null) return;
            progressLoopActive = true;
            progressTrackFill.removeCallbacks(progressFrameRunnable);
            progressTrackFill.postOnAnimation(progressFrameRunnable);
        }

        private void stopProgressLoop() {
            progressLoopActive = false;
            progressTrackFill.removeCallbacks(progressFrameRunnable);
        }

        private void setProgressPlaying(boolean playing) {
            long now = SystemClock.uptimeMillis();
            if (progressIsPlaying && progressDurMs > 0L) {
                progressPosMs = Math.min(progressDurMs, Math.max(0L, progressPosMs + (now - progressAnchorUptimeMs)));
            }
            progressAnchorUptimeMs = now;
            progressIsPlaying = playing;
            if (progressDurMs > 0L) {
                applyProgressRatio((float) progressPosMs / (float) progressDurMs);
            }
            if (playing && feedVisible && boundItem != null && progressDurMs > 0L) {
                startProgressLoop();
            } else {
                stopProgressLoop();
            }
        }

        void updateProgressBar(long posMs, long durMs) {
            updateProgressBar(posMs, durMs, false);
        }

        void updateProgressBar(long posMs, long durMs, boolean playing) {
            if (durMs <= 0L) {
                stopProgressLoop();
                progressPosMs = 0L;
                progressDurMs = 0L;
                progressAnchorUptimeMs = SystemClock.uptimeMillis();
                progressIsPlaying = false;
                applyProgressRatio(0f);
                return;
            }
            long now = SystemClock.uptimeMillis();
            long clampedPos = Math.max(0L, Math.min(durMs, posMs));
            boolean isSameDuration = Math.abs(durMs - progressDurMs) < 100L;
            if (progressLoopActive && progressIsPlaying && isSameDuration && playing) {
                long estPos = Math.min(durMs, Math.max(0L, progressPosMs + (now - progressAnchorUptimeMs)));
                // Snap on loop wrap or real seek; otherwise gently slew to stay monotonic & silky smooth
                if (clampedPos < estPos - 350L || clampedPos > estPos + 280L) {
                    progressPosMs = clampedPos;
                } else {
                    long blended = Math.round(estPos * 0.65d + clampedPos * 0.35d);
                    progressPosMs = Math.max(estPos - 8L, Math.min(durMs, blended));
                }
            } else {
                progressPosMs = clampedPos;
            }
            progressDurMs = durMs;
            progressAnchorUptimeMs = now;
            progressIsPlaying = playing;
            applyProgressRatio((float) progressPosMs / (float) durMs);
            if (playing && feedVisible && boundItem != null) {
                startProgressLoop();
            } else {
                stopProgressLoop();
            }
        }

        private void popRailIcon(final View iconView, final boolean activating) {
            if (iconView == null) return;
            iconView.animate().cancel();
            float startScale = activating ? 0.72f : 0.84f;
            float peakScale = activating ? 1.32f : 1.12f;
            iconView.setScaleX(startScale);
            iconView.setScaleY(startScale);
            iconView.animate()
                .scaleX(peakScale)
                .scaleY(peakScale)
                .setDuration(activating ? 110L : 90L)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> iconView.animate()
                    .scaleX(activating ? 0.94f : 1f)
                    .scaleY(activating ? 0.94f : 1f)
                    .setDuration(activating ? 75L : 80L)
                    .withEndAction(() -> {
                        if (activating) {
                            iconView.animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(60L)
                                .start();
                        }
                    })
                    .start())
                .start();
        }

        private void animateBigHeart(float tapX, float tapY) {
            final int tapIndex = bigHeartTapCounter++;
            final int paletteIndex = tapIndex % 4;
            final float tiltDir = (tapIndex % 2 == 0) ? -1f : 1f;
            final FrameLayout root = (FrameLayout) itemView;
            final Context ctx = root.getContext();
            final int heartSize = dp(ctx, 118);

            // Spawn a fresh overlapping gradient heart so rapid double-taps show pink then orange just like Instagram Reels
            final ReelsFeedModels.SocialIconView heart = new ReelsFeedModels.SocialIconView(
                ctx, ReelsFeedModels.SocialIconView.TYPE_HEART, true
            );
            heart.setHeartPaletteIndex(paletteIndex);
            FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(heartSize, heartSize);
            int rootW = root.getWidth();
            int rootH = root.getHeight();
            if (rootW > heartSize && rootH > heartSize && tapX > 0f && tapY > 0f) {
                int left = Math.round(Math.max(dp(ctx, 20), Math.min(rootW - heartSize - dp(ctx, 20), tapX - heartSize / 2f)));
                int top = Math.round(Math.max(dp(ctx, 64), Math.min(rootH - heartSize - dp(ctx, 96), tapY - heartSize / 2f)));
                hLp.gravity = Gravity.TOP | Gravity.START;
                hLp.leftMargin = left;
                hLp.topMargin = top;
            } else {
                hLp.gravity = Gravity.CENTER;
            }
            heart.setScaleX(0.32f);
            heart.setScaleY(0.32f);
            heart.setAlpha(0f);
            heart.setRotation(tiltDir * 14f);
            heart.setTranslationY(dp(ctx, 10));
            heart.setElevation(dp(ctx, 18));
            root.addView(heart, hLp);

            heart.animate()
                .scaleX(1.22f)
                .scaleY(1.22f)
                .alpha(1f)
                .rotation(tiltDir * -4f)
                .translationY(0f)
                .setDuration(155L)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> heart.animate()
                    .scaleX(0.98f)
                    .scaleY(0.98f)
                    .rotation(0f)
                    .setDuration(90L)
                    .withEndAction(() -> heart.animate()
                        .scaleX(0.86f)
                        .scaleY(0.86f)
                        .translationY(-dp(ctx, 28))
                        .alpha(0f)
                        .setStartDelay(120L)
                        .setDuration(190L)
                        .setInterpolator(new android.view.animation.AccelerateInterpolator())
                        .withEndAction(() -> root.removeView(heart))
                        .start())
                    .start())
                .start();
        }
    }

    /**
     * Smooth, continuous VSync-driven horizontal marquee text view with soft left/right
     * edge fades matching Instagram Reels and Masti Video's MarqueeSongTitle component.
     */
    public static final class SeamlessMarqueeTextView extends View {
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private final float speedPxPerSec;
        private final float gapPx;
        private final float leftFadeWidthPx;
        private final float rightFadeWidthPx;

        private String text = "";
        private float textWidth = 0f;
        private float offsetPx = 0f;
        private long lastFrameUptimeMs = 0L;
        private boolean active = false;
        private boolean attached = false;
        private int lastShaderWidth = -1;
        private LinearGradient fadeRightShader;
        private LinearGradient fadeBothShader;

        SeamlessMarqueeTextView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            this.speedPxPerSec = 32f * density;
            this.gapPx = 28f * density;
            this.leftFadeWidthPx = 6f * density;
            this.rightFadeWidthPx = 10f * density;

            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(12.5f * context.getResources().getDisplayMetrics().scaledDensity);
            textPaint.setTypeface(Typeface.DEFAULT);

            fadePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            setWillNotDraw(false);
        }

        void setTextColor(int color) {
            textPaint.setColor(color);
            invalidate();
        }

        void setTextSizeSp(float sp) {
            textPaint.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
            remeasure();
        }

        void setShadowLayer(float radius, float dx, float dy, int shadowColor) {
            textPaint.setShadowLayer(radius, dx, dy, shadowColor);
            invalidate();
        }

        void setText(String nextText) {
            String safe = nextText != null ? nextText : "";
            if (!safe.equals(this.text)) {
                this.text = safe;
                this.offsetPx = 0f;
                this.lastFrameUptimeMs = 0L;
                remeasure();
                if (active && attached && getVisibility() == VISIBLE && !safe.isEmpty()) {
                    postInvalidateOnAnimation();
                }
            }
        }

        void resetScroll() {
            this.offsetPx = 0f;
            this.lastFrameUptimeMs = 0L;
            invalidate();
        }

        void setActive(boolean active) {
            if (this.active == active) return;
            this.active = active;
            this.lastFrameUptimeMs = 0L;
            if (active && attached && getVisibility() == VISIBLE && !text.isEmpty()) {
                postInvalidateOnAnimation();
            }
        }

        private void remeasure() {
            this.textWidth = text.isEmpty() ? 0f : textPaint.measureText(text);
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            lastFrameUptimeMs = 0L;
            if (active && getVisibility() == VISIBLE && !text.isEmpty()) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            attached = false;
            lastFrameUptimeMs = 0L;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            lastFrameUptimeMs = 0L;
            if (visibility == VISIBLE && active && attached && !text.isEmpty()) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            updateFadeShader(w);
        }

        private void updateFadeShader(int w) {
            if (w <= 0 || w == lastShaderWidth) return;
            lastShaderWidth = w;
            float leftStop = Math.min(0.08f, leftFadeWidthPx / (float) w);
            float rightStop = Math.max(leftStop, 1f - Math.min(0.12f, rightFadeWidthPx / (float) w));
            fadeBothShader = new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT},
                new float[]{0f, leftStop, rightStop, 1f},
                Shader.TileMode.CLAMP
            );
            fadeRightShader = new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{Color.BLACK, Color.BLACK, Color.TRANSPARENT},
                new float[]{0f, rightStop, 1f},
                Shader.TileMode.CLAMP
            );
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (text.isEmpty()) return;
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (textWidth <= 0f) {
                textWidth = textPaint.measureText(text);
            }
            if (lastShaderWidth != w) {
                updateFadeShader(w);
            }

            // Tight, uniform gap matching Instagram Reels — continuous loop with no large blank void.
            float cycleWidth = textWidth + gapPx;

            boolean shouldTick = active && attached && getVisibility() == VISIBLE && cycleWidth > 0f;
            if (shouldTick) {
                long now = SystemClock.uptimeMillis();
                if (lastFrameUptimeMs > 0L) {
                    float dtSec = Math.min(0.1f, Math.max(0f, (now - lastFrameUptimeMs) / 1000f));
                    offsetPx = (offsetPx + dtSec * speedPxPerSec) % cycleWidth;
                }
                lastFrameUptimeMs = now;
            }

            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baselineY = (h - (fm.ascent + fm.descent)) * 0.5f;

            // Keep left edge crisp at t=0; apply subtle feathered fade on both edges while scrolling.
            int saveCount = canvas.saveLayer(0f, 0f, w, h, null);
            if (cycleWidth > 0f) {
                float x = -offsetPx;
                while (x < w) {
                    if (x + textWidth >= -leftFadeWidthPx) {
                        canvas.drawText(text, x, baselineY, textPaint);
                    }
                    x += cycleWidth;
                }
            }
            fadePaint.setShader(offsetPx > 1f ? fadeBothShader : fadeRightShader);
            canvas.drawRect(0f, 0f, w, h, fadePaint);
            canvas.restoreToCount(saveCount);

            if (shouldTick) {
                postInvalidateOnAnimation();
            }
        }
    }

    /**
     * Rotating pink-orange gradient story ring matching STORY_RING_COLORS in src/app/index.tsx.
     */
    public static final class StoryRingView extends View {
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float strokePx;
        private boolean active = false;
        private boolean attached = false;
        private float angleDeg = 0f;
        private long lastUptimeMs = 0L;
        private int lastShaderSize = -1;

        StoryRingView(Context context) {
            super(context);
            float density = context.getResources().getDisplayMetrics().density;
            this.strokePx = 2.1f * density;
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(strokePx);
            setWillNotDraw(false);
        }

        void setActive(boolean nextActive) {
            if (this.active == nextActive) return;
            this.active = nextActive;
            this.lastUptimeMs = 0L;
            if (nextActive && attached && getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            lastUptimeMs = 0L;
            if (active && getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            attached = false;
            lastUptimeMs = 0L;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            lastUptimeMs = 0L;
            if (visibility == VISIBLE && active && attached) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            int size = Math.min(w, h);
            if (size <= 0) return;

            if (size != lastShaderSize) {
                lastShaderSize = size;
                ringPaint.setShader(new LinearGradient(
                    0f, size, size, 0f,
                    new int[]{
                        Color.parseColor("#FF2E7A"),
                        Color.parseColor("#FF5E3A"),
                        Color.parseColor("#FF9F1C"),
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP
                ));
            }

            boolean shouldTick = active && attached && getVisibility() == VISIBLE;
            if (shouldTick) {
                long now = SystemClock.uptimeMillis();
                if (lastUptimeMs > 0L) {
                    float dtSec = Math.min(0.1f, Math.max(0f, (now - lastUptimeMs) / 1000f));
                    angleDeg = (angleDeg + dtSec * 150f) % 360f;
                }
                lastUptimeMs = now;
            }

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = (size - strokePx) * 0.5f;

            canvas.save();
            canvas.rotate(angleDeg, cx, cy);
            canvas.drawCircle(cx, cy, r, ringPaint);
            canvas.restore();

            if (shouldTick) {
                postInvalidateOnAnimation();
            }
        }
    }

    /**
     * Exact offline / slow / no-response Reels loader:
     * warm-dark gray backdrop (#4A4A48), rotating tapered white dash ring,
     * and bottom-left pulsing avatar circle + 3 rounded horizontal bars.
     */
    private static final class OfflineSpinnerSkeletonView extends View {
        private final float density;
        private final Paint bgPaint = new Paint();
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint skelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private boolean solidBackdrop = true;
        private boolean attached = false;
        private long animStartMs = 0L;

        OfflineSpinnerSkeletonView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            bgPaint.setColor(Color.parseColor("#4A4A48"));
            arcPaint.setColor(Color.WHITE);
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(2.25f * density);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            dotPaint.setColor(Color.WHITE);
            dotPaint.setStyle(Paint.Style.FILL);
            skelPaint.setColor(Color.argb(56, 255, 255, 255));
            skelPaint.setStyle(Paint.Style.FILL);
            setWillNotDraw(false);
        }

        void setSolidBackdrop(boolean solid) {
            if (this.solidBackdrop != solid) {
                this.solidBackdrop = solid;
                invalidate();
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            animStartMs = SystemClock.uptimeMillis();
            if (getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            attached = false;
            super.onDetachedFromWindow();
        }

        @Override
        public void setVisibility(int visibility) {
            super.setVisibility(visibility);
            if (visibility == VISIBLE && attached) {
                animStartMs = SystemClock.uptimeMillis();
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (solidBackdrop) {
                canvas.drawRect(0f, 0f, w, h, bgPaint);
            } else {
                canvas.drawColor(Color.argb(64, 0, 0, 0));
            }

            long elapsed = Math.max(0L, SystemClock.uptimeMillis() - animStartMs);
            float spinDeg = ((elapsed % 1120L) / 1120f) * 360f;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float radius = 30.5f * density;
            oval.set(cx - radius, cy - radius, cx + radius, cy + radius);

            canvas.save();
            canvas.rotate(spinDeg, cx, cy);
            final int segCount = 34;
            final float slotDeg = 360f / segCount;
            for (int i = 0; i < segCount; i++) {
                float t = i / (float) (segCount - 1);
                float startDeg = i * slotDeg - 90f;
                float sweepDeg = 1.1f + (float) Math.pow(t, 2.3) * 6.4f;
                float strokeW = (1.1f + (float) Math.pow(t, 1.9) * 1.95f) * density;
                int alpha = Math.round((0.22f + (float) Math.pow(t, 1.35) * 0.78f) * 255f);
                arcPaint.setStrokeWidth(strokeW);
                arcPaint.setAlpha(alpha);
                canvas.drawArc(oval, startDeg, sweepDeg, false, arcPaint);
            }
            canvas.restore();

            if (solidBackdrop) {
                float pulse = (float) Math.sin((elapsed / 1900.0) * Math.PI * 2.0) * 0.5f + 0.5f;
                skelPaint.setAlpha(Math.round((0.78f + 0.22f * pulse) * 56f));

                float blX = 16f * density;
                float barH = 11f * density;
                float barR = barH * 0.5f;

                // Row 3 (bottom long bar)
                float row3Bottom = h - 20f * density;
                oval.set(blX, row3Bottom - barH, blX + Math.min(w - 52f * density, 264f * density), row3Bottom);
                canvas.drawRoundRect(oval, barR, barR, skelPaint);

                // Row 2 (shorter middle bar)
                float row2Bottom = row3Bottom - barH - 10f * density;
                oval.set(blX, row2Bottom - barH, blX + 132f * density, row2Bottom);
                canvas.drawRoundRect(oval, barR, barR, skelPaint);

                // Row 1 (avatar circle + username bar)
                float row1Bottom = row2Bottom - barH - 11f * density;
                float avR = 16f * density;
                float avCy = row1Bottom - avR;
                canvas.drawCircle(blX + avR, avCy, avR, skelPaint);
                float nameBarH = 12f * density;
                oval.set(blX + avR * 2f + 10f * density, avCy - nameBarH * 0.5f,
                    blX + avR * 2f + 10f * density + 174f * density, avCy + nameBarH * 0.5f);
                canvas.drawRoundRect(oval, nameBarH * 0.5f, nameBarH * 0.5f, skelPaint);
            }

            if (attached && getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }
    }
}
