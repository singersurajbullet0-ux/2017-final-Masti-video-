package com.mastivideo.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.text.TextUtils;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class ReelsFeedModels {
    public static final int VIEW_TYPE_ORGANIC_VIDEO = 0;
    public static final int VIEW_TYPE_NATIVE_AD = 1;
    public static final int VIEW_TYPE_OFFLINE_END = 2;

    private ReelsFeedModels() {
    }

    public static final class FeedPageItem {
        public final int viewType;
        public final String stableKey;
        public final String id;

        // Organic video properties
        public final String videoUrl;
        public final String thumbnailUrl;
        public final String authorName;
        public final String handle;
        public final String avatarUrl;
        public final boolean isVerified;
        public final boolean isFollowing;
        public final String title;
        public final String caption;
        public final String uploadDateLabel;
        public final long viewsCount;
        public final boolean liked;
        public final int likesCount;
        public final int commentsCount;
        public final boolean saved;
        public final int savesCount;
        public final int sharesCount;
        public final boolean hideLikes;
        public final boolean hideComments;
        public final boolean hideSaves;
        public final boolean hideShares;
        public final boolean isOwnVideo;
        public final String privacy;
        public final boolean isSponsoredBadge;
        public final boolean isSponsoredLink;
        public final String linkCtaLabel;
        public final String linkCtaUrl;
        public final String songTitle;
        public final String songAudioUrl;
        public final String songCoverUrl;
        public final long songStartMs;
        public final long songEndMs;
        public final int originalSoundVol;
        public final int filterTintArgb;
        public final boolean hasStory;

        // Native Ad properties
        public final String adSlotKey;
        public final boolean requiresSkip;
        public final int skipDelaySeconds;

        private FeedPageItem(
            int viewType,
            String stableKey,
            String id,
            String videoUrl,
            String thumbnailUrl,
            String authorName,
            String handle,
            String avatarUrl,
            boolean isVerified,
            boolean isFollowing,
            String title,
            String caption,
            String uploadDateLabel,
            long viewsCount,
            boolean liked,
            int likesCount,
            int commentsCount,
            boolean saved,
            int savesCount,
            int sharesCount,
            boolean hideLikes,
            boolean hideComments,
            boolean hideSaves,
            boolean hideShares,
            boolean isOwnVideo,
            String privacy,
            boolean isSponsoredBadge,
            boolean isSponsoredLink,
            String linkCtaLabel,
            String linkCtaUrl,
            String songTitle,
            String songAudioUrl,
            String songCoverUrl,
            long songStartMs,
            long songEndMs,
            int originalSoundVol,
            int filterTintArgb,
            boolean hasStory,
            String adSlotKey,
            boolean requiresSkip,
            int skipDelaySeconds
        ) {
            this.viewType = viewType;
            this.stableKey = stableKey;
            this.id = id;
            this.videoUrl = videoUrl;
            this.thumbnailUrl = thumbnailUrl;
            this.authorName = authorName;
            this.handle = handle;
            this.avatarUrl = avatarUrl;
            this.isVerified = isVerified;
            this.isFollowing = isFollowing;
            this.title = title;
            this.caption = caption;
            this.uploadDateLabel = uploadDateLabel;
            this.viewsCount = viewsCount;
            this.liked = liked;
            this.likesCount = likesCount;
            this.commentsCount = commentsCount;
            this.saved = saved;
            this.savesCount = savesCount;
            this.sharesCount = sharesCount;
            this.hideLikes = hideLikes;
            this.hideComments = hideComments;
            this.hideSaves = hideSaves;
            this.hideShares = hideShares;
            this.isOwnVideo = isOwnVideo;
            this.privacy = privacy;
            this.isSponsoredBadge = isSponsoredBadge;
            this.isSponsoredLink = isSponsoredLink;
            this.linkCtaLabel = linkCtaLabel;
            this.linkCtaUrl = linkCtaUrl;
            this.songTitle = songTitle;
            this.songAudioUrl = songAudioUrl;
            this.songCoverUrl = songCoverUrl;
            this.songStartMs = songStartMs;
            this.songEndMs = songEndMs;
            this.originalSoundVol = originalSoundVol;
            this.filterTintArgb = filterTintArgb;
            this.hasStory = hasStory;
            this.adSlotKey = adSlotKey;
            this.requiresSkip = requiresSkip;
            this.skipDelaySeconds = skipDelaySeconds;
        }

        public static List<FeedPageItem> parseList(JSONArray array) {
            List<FeedPageItem> out = new ArrayList<>();
            if (array == null) return out;
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                String id = obj.optString("id", "");
                if (obj.optBoolean("isOfflineEndLoader", false)) {
                    out.add(new FeedPageItem(
                        VIEW_TYPE_OFFLINE_END,
                        "offline_end",
                        TextUtils.isEmpty(id) ? "__offline_end_loader__" : id,
                        "", "", "", "", "", false, false, "", "", "", 0L,
                        false, 0, 0, false, 0, 0,
                        false, false, false, false, false, "public", false,
                        false, "", "", "", "", "", 0L, 0L, 100, Color.TRANSPARENT, false,
                        "", false, 0
                    ));
                    continue;
                }
                if (obj.optBoolean("isSponsoredAd", false)) {
                    String slotKey = obj.optString("adSlotKey", id);
                    if (TextUtils.isEmpty(slotKey)) continue;
                    out.add(new FeedPageItem(
                        VIEW_TYPE_NATIVE_AD,
                        "ad:" + slotKey,
                        TextUtils.isEmpty(id) ? slotKey : id,
                        "", "", "", "", "", false, false, "", "", "", 0L,
                        obj.optBoolean("liked", false),
                        Math.max(0, obj.optInt("likesCount", 0)),
                        Math.max(0, obj.optInt("commentsCount", 0)),
                        obj.optBoolean("saved", false),
                        Math.max(0, obj.optInt("savesCount", 0)),
                        Math.max(0, obj.optInt("sharesCount", 0)),
                        false, false, false, false, false, "public", true,
                        false, "", "", "", "", "", 0L, 0L, 100, Color.TRANSPARENT, false,
                        slotKey,
                        obj.optBoolean("requiresSkip", true),
                        Math.max(1, obj.optInt("skipDelaySeconds", 5))
                    ));
                    continue;
                }
                if (TextUtils.isEmpty(id)) continue;
                int tintArgb = Color.TRANSPARENT;
                String tintStr = obj.optString("filterTintColor", "");
                if (!TextUtils.isEmpty(tintStr) && !"transparent".equalsIgnoreCase(tintStr)) {
                    try {
                        tintArgb = Color.parseColor(tintStr);
                    } catch (Throwable ignored) {
                    }
                }
                out.add(new FeedPageItem(
                    VIEW_TYPE_ORGANIC_VIDEO,
                    "video:" + id,
                    id,
                    obj.optString("videoUrl", ""),
                    obj.optString("thumbnailUrl", ""),
                    obj.optString("authorName", ""),
                    obj.optString("handle", "@creator"),
                    obj.optString("avatarUrl", ""),
                    obj.optBoolean("isVerified", false),
                    obj.optBoolean("isFollowing", false),
                    obj.optString("title", "Video"),
                    obj.optString("caption", ""),
                    obj.optString("uploadDateLabel", ""),
                    Math.max(0L, obj.optLong("viewsCount", 0L)),
                    obj.optBoolean("liked", false),
                    Math.max(0, obj.optInt("likesCount", 0)),
                    Math.max(0, obj.optInt("commentsCount", 0)),
                    obj.optBoolean("saved", false),
                    Math.max(0, obj.optInt("savesCount", 0)),
                    Math.max(0, obj.optInt("sharesCount", 0)),
                    obj.optBoolean("hideLikes", false),
                    obj.optBoolean("hideComments", false),
                    obj.optBoolean("hideSaves", false),
                    obj.optBoolean("hideShares", false),
                    obj.optBoolean("isOwnVideo", false),
                    obj.optString("privacy", "public"),
                    obj.optBoolean("isSponsoredBadge", false),
                    obj.optBoolean("isSponsoredLink", false),
                    obj.optString("linkCtaLabel", ""),
                    obj.optString("linkCtaUrl", ""),
                    obj.optString("songTitle", "Original Audio"),
                    obj.optString("songAudioUrl", ""),
                    obj.optString("songCoverUrl", ""),
                    Math.max(0L, obj.optLong("songStartMs", 0L)),
                    Math.max(0L, obj.optLong("songEndMs", 0L)),
                    obj.optInt("originalSoundVol", 100),
                    tintArgb,
                    obj.optBoolean("hasStory", false),
                    "",
                    false,
                    0
                ));
            }
            return out;
        }

        public boolean sameContentAs(FeedPageItem o) {
            if (o == null || viewType != o.viewType || !Objects.equals(stableKey, o.stableKey)) {
                return false;
            }
            if (viewType == VIEW_TYPE_NATIVE_AD) {
                return requiresSkip == o.requiresSkip
                    && skipDelaySeconds == o.skipDelaySeconds
                    && liked == o.liked
                    && likesCount == o.likesCount
                    && commentsCount == o.commentsCount
                    && saved == o.saved
                    && savesCount == o.savesCount
                    && sharesCount == o.sharesCount;
            }
            if (viewType == VIEW_TYPE_OFFLINE_END) {
                return true;
            }
            return Objects.equals(
                    ReelsPlayerPool.stripAdaptiveQueryParams(videoUrl),
                    ReelsPlayerPool.stripAdaptiveQueryParams(o.videoUrl)
                )
                && Objects.equals(thumbnailUrl, o.thumbnailUrl)
                && Objects.equals(handle, o.handle)
                && Objects.equals(avatarUrl, o.avatarUrl)
                && isVerified == o.isVerified
                && isFollowing == o.isFollowing
                && Objects.equals(title, o.title)
                && Objects.equals(caption, o.caption)
                && liked == o.liked
                && likesCount == o.likesCount
                && commentsCount == o.commentsCount
                && saved == o.saved
                && savesCount == o.savesCount
                && sharesCount == o.sharesCount
                && viewsCount == o.viewsCount
                && Objects.equals(linkCtaUrl, o.linkCtaUrl)
                && Objects.equals(songTitle, o.songTitle)
                && Objects.equals(songAudioUrl, o.songAudioUrl)
                && Objects.equals(songCoverUrl, o.songCoverUrl)
                && hasStory == o.hasStory;
        }

        public boolean onlyQualityUrlChanged(FeedPageItem o) {
            if (o == null || viewType != VIEW_TYPE_ORGANIC_VIDEO || o.viewType != VIEW_TYPE_ORGANIC_VIDEO) {
                return false;
            }
            if (!Objects.equals(stableKey, o.stableKey)) {
                return false;
            }
            String a = ReelsPlayerPool.stripAdaptiveQueryParams(videoUrl);
            String b = ReelsPlayerPool.stripAdaptiveQueryParams(o.videoUrl);
            return !Objects.equals(a, b)
                && Objects.equals(songAudioUrl, o.songAudioUrl)
                && Objects.equals(title, o.title)
                && Objects.equals(caption, o.caption)
                && Objects.equals(linkCtaUrl, o.linkCtaUrl);
        }

        public boolean onlySocialChanged(FeedPageItem o) {
            if (o == null || viewType != o.viewType || !Objects.equals(stableKey, o.stableKey)) {
                return false;
            }
            if (viewType == VIEW_TYPE_NATIVE_AD) {
                return requiresSkip == o.requiresSkip && skipDelaySeconds == o.skipDelaySeconds;
            }
            if (viewType == VIEW_TYPE_ORGANIC_VIDEO) {
                return Objects.equals(
                        ReelsPlayerPool.stripAdaptiveQueryParams(videoUrl),
                        ReelsPlayerPool.stripAdaptiveQueryParams(o.videoUrl)
                    )
                    && Objects.equals(songAudioUrl, o.songAudioUrl)
                    && Objects.equals(title, o.title)
                    && Objects.equals(caption, o.caption)
                    && Objects.equals(linkCtaUrl, o.linkCtaUrl);
            }
            return true;
        }
    }

    /** Crisp Lucide vector Canvas icons matching Masti Video's Feed Like / Comment / Save / Share rail 1:1 */
    public static final class SocialIconView extends View {
        public static final int TYPE_HEART = 1;
        public static final int TYPE_COMMENT = 2;
        public static final int TYPE_BOOKMARK = 3;
        public static final int TYPE_SHARE = 4;
        public static final int TYPE_PAUSE = 5;
        public static final int TYPE_MUSIC = 6;

        private static final int[][] HEART_GRADIENT_PALETTES = new int[][]{
            new int[]{ Color.parseColor("#FF4AB8"), Color.parseColor("#FF1A7A"), Color.parseColor("#F50068") },
            new int[]{ Color.parseColor("#FFC400"), Color.parseColor("#FF7A00"), Color.parseColor("#FF3D00") },
            new int[]{ Color.parseColor("#FF5E62"), Color.parseColor("#FF2E63"), Color.parseColor("#E11D48") },
            new int[]{ Color.parseColor("#C84BFF"), Color.parseColor("#FF2EA6"), Color.parseColor("#FF1744") },
        };

        private final int type;
        private boolean active;
        private int heartPaletteIndex = -1;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        public SocialIconView(Context context, int type, boolean active) {
            super(context);
            this.type = type;
            this.active = active;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        public void setActive(boolean active) {
            if (this.active != active) {
                this.active = active;
                invalidate();
            }
        }

        public void setHeartPaletteIndex(int index) {
            if (this.heartPaletteIndex != index) {
                this.heartPaletteIndex = index;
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
                    if (heartPaletteIndex >= 0) {
                        int[] colors = HEART_GRADIENT_PALETTES[heartPaletteIndex % HEART_GRADIENT_PALETTES.length];
                        paint.setShadowLayer(12f, 0f, 6f, Color.argb(115, Color.red(colors[1]), Color.green(colors[1]), Color.blue(colors[1])));
                        paint.setShader(new LinearGradient(
                            w * 0.25f, h * 0.08f, w * 0.75f, h * 0.95f,
                            colors,
                            new float[]{ 0f, 0.52f, 1f },
                            Shader.TileMode.CLAMP
                        ));
                    } else {
                        paint.setColor(Color.parseColor("#FF3040"));
                    }
                    canvas.drawPath(path, paint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(strokeW);
                    paint.setColor(Color.WHITE);
                    canvas.drawPath(path, paint);
                }
            } else if (type == TYPE_COMMENT) {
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
                canvas.drawLine(21.854f * s, 2.147f * s, 10.914f * s, 13.086f * s, paint);
            } else if (type == TYPE_PAUSE) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(235, 255, 255, 255));
                canvas.drawRoundRect(5f * s, 4f * s, 10f * s, 20f * s, 1.5f * s, 1.5f * s, paint);
                canvas.drawRoundRect(14f * s, 4f * s, 19f * s, 20f * s, 1.5f * s, 1.5f * s, paint);
            } else if (type == TYPE_MUSIC) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                canvas.drawCircle(7f * s, 18f * s, 3f * s, paint);
                canvas.drawCircle(17f * s, 16f * s, 3f * s, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.1f * s);
                canvas.drawLine(10f * s, 18f * s, 10f * s, 5f * s, paint);
                canvas.drawLine(20f * s, 16f * s, 20f * s, 3.5f * s, paint);
                canvas.drawLine(10f * s, 5f * s, 20f * s, 3.5f * s, paint);
            }
        }
    }

    public static final class VerifiedBadgeView extends View {
        private final Paint sealPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path sealPath = new Path();
        private final Path checkPath = new Path();

        public VerifiedBadgeView(Context context) {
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
}
