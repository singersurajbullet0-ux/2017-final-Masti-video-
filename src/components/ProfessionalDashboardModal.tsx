import React, { useCallback, useEffect, useState } from 'react';
import {
  ActivityIndicator,
  Image,
  Modal,
  Platform,
  RefreshControl,
  ScrollView,
  TouchableOpacity,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Ionicons } from '@expo/vector-icons';
import { LinearGradient } from 'expo-linear-gradient';
import * as VideoThumbnails from 'expo-video-thumbnails';
import { LocalizedText as Text } from '../lib/i18n';
import { mastiEndpoints, mastiFetch, unwrapMastiResponse } from '../services/mastiApi';
import { Video } from './ExpoMediaCompat';
import { getCachedMediaUrlSync } from '../lib/videoCache';
import { getMastiBashQualityStreamUrl } from '../lib/videoDelivery';
import VerifiedBadge from './VerifiedBadge';
import ProfessionalDashboardIcon from './ProfessionalDashboardIcon';

type DashboardDays = 7 | 30 | 90;

interface ProfessionalDashboardModalProps {
  visible: boolean;
  onClose: () => void;
  userId?: string;
  userEmail?: string;
  fallbackName?: string;
  fallbackHandle?: string;
  fallbackAvatar?: string;
  fallbackVerified?: boolean;
  hasActiveStory?: boolean;
  hasUnviewedStory?: boolean;
  onOpenStory?: () => void;
  onCreateStory?: () => void;
  onOpenUpload?: () => void;
  fallbackReels?: any[];
  allVideos?: any[];
  onOpenReel?: (reel: any) => void;
  renderReelThumbnail?: (item: any) => React.ReactNode;
}

const normalizeUrlForCompare = (uri: any): string =>
  typeof uri === 'string' ? uri.trim().replace(/[?#].*$/, '').toLowerCase() : '';

const isRenderableDashboardImage = (uri: any, videoUri?: string): boolean => {
  if (typeof uri !== 'string' || !uri.trim()) return false;
  const trimmed = uri.trim();
  if (/^data:video\//i.test(trimmed)) return false;
  const path = trimmed.split(/[?#]/)[0].toLowerCase();
  if (/\.(mp4|mov|m4v|webm|avi|mkv|m3u8)(?:$|\/)/.test(path)) return false;
  if (videoUri && path && path === normalizeUrlForCompare(videoUri)) return false;
  return true;
};

const buildDashboardVideoSource = (uri: string, videoId?: string) => {
  const rawClean = String(uri || '').trim();
  if (!rawClean) return undefined;
  const clean = getCachedMediaUrlSync(rawClean, videoId, false) || rawClean;
  const path = clean.split(/[?#]/)[0];
  return /\.(mp4|mov|m4v|webm|avi|mkv|m3u8)(?:$|\/)/i.test(path)
    ? { uri: clean }
    : { uri: clean, overrideFileExtension: 'mp4' as const };
};

const DashboardReelCard = React.memo(({
  reel,
  matchedReel,
  onPress,
  renderThumbnail,
}: {
  reel: any;
  matchedReel?: any;
  onPress?: () => void;
  renderThumbnail?: (item: any) => React.ReactNode;
}) => {
  const adaptiveVideoUri =
    getMastiBashQualityStreamUrl(matchedReel || reel, 'auto') ||
    getMastiBashQualityStreamUrl(reel || matchedReel, 'auto') ||
    '';
  const videoUri =
    [
      adaptiveVideoUri,
      matchedReel?.hlsMasterUrl,
      reel?.hlsMasterUrl,
      matchedReel?.url,
      matchedReel?.videoUrl,
      reel?.videoUrl,
      reel?.fileUrl,
      reel?.url,
      matchedReel?.qualityUrls?.['360p'],
      matchedReel?.qualityUrls?.['480p'],
      matchedReel?.qualityUrls?.['720p'],
      matchedReel?.qualityUrls?.['1080p'],
      reel?.qualityUrls?.['360p'],
      reel?.qualityUrls?.['480p'],
      reel?.qualityUrls?.['720p'],
      reel?.qualityUrls?.['1080p'],
    ].find((u) => typeof u === 'string' && u.trim() && !/^data:image\//i.test(u.trim())) || '';

  const imageUri =
    [
      matchedReel?.thumbnail,
      matchedReel?.coverUri,
      matchedReel?.posterUrl,
      matchedReel?.thumbnailUrl,
      reel?.coverUri,
      reel?.coverUrl,
      reel?.posterUrl,
      reel?.thumbnail,
      reel?.thumbnailUrl,
    ].find((u) => isRenderableDashboardImage(u, videoUri)) || '';

  const coverPositionSec = Number(
    matchedReel?.coverFramePosition ?? reel?.coverFramePosition ?? 0,
  ) || 0;
  const coverPositionMs = Math.max(0, Math.round(coverPositionSec * 1000));

  const mergedReel = matchedReel
    ? {
        ...reel,
        ...matchedReel,
        thumbnail: imageUri || matchedReel.thumbnail || null,
        coverFramePosition: coverPositionSec,
        url: matchedReel.url || videoUri,
        videoUrl: matchedReel.videoUrl || videoUri,
      }
    : {
        ...reel,
        thumbnail: imageUri || null,
        coverFramePosition: coverPositionSec,
        url: reel?.url || videoUri,
        videoUrl: reel?.videoUrl || videoUri,
      };

  const [imgFailed, setImgFailed] = useState(false);
  const [extractedThumb, setExtractedThumb] = useState('');
  const videoRef = React.useRef<any>(null);

  useEffect(() => {
    setImgFailed(false);
  }, [imageUri]);

  useEffect(() => {
    setExtractedThumb('');
    if ((imageUri && !imgFailed) || !videoUri) return;
    if (/\.m3u8($|\?)/i.test(videoUri)) return;
    let active = true;
    const seekMs = Math.max(20, coverPositionMs);
    const extractSrc = getCachedMediaUrlSync(videoUri, mergedReel?.id, false) || videoUri;
    VideoThumbnails.getThumbnailAsync(extractSrc, { time: seekMs, quality: 0.78 })
      .then((res: any) => {
        if (!active) return;
        const out = String(res?.uri || '').trim();
        if (out && out !== extractSrc && isRenderableDashboardImage(out, videoUri)) {
          setExtractedThumb(out);
        }
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [imageUri, imgFailed, videoUri, coverPositionMs, mergedReel?.id]);

  const finalImg = (!imgFailed && imageUri) || extractedThumb;
  const viewsCount = Number(reel?.views ?? matchedReel?.views ?? matchedReel?.viewCount ?? 0);

  const seekToCover = useCallback(() => {
    const ref = videoRef.current;
    if (!ref) return;
    try {
      const s = ref.setPositionAsync?.(coverPositionMs);
      if (s && typeof s.then === 'function') {
        s.then(() => ref.pauseAsync?.()).catch(() => {});
      } else {
        ref.pauseAsync?.();
      }
    } catch {}
  }, [coverPositionMs]);

  return (
    <TouchableOpacity
      activeOpacity={0.85}
      onPress={onPress}
      disabled={!onPress}
      style={{
        width: 108,
        height: 156,
        borderRadius: 12,
        overflow: 'hidden',
        backgroundColor: '#171A1F',
        borderWidth: 1,
        borderColor: 'rgba(255,255,255,0.12)',
        position: 'relative',
      }}
    >
      {renderThumbnail ? (
        renderThumbnail(mergedReel)
      ) : finalImg ? (
        <Image
          source={{ uri: finalImg }}
          style={{ width: '100%', height: '100%', backgroundColor: '#171A1F' }}
          resizeMode="cover"
          onError={() => {
            if (!extractedThumb && imageUri && !imgFailed) {
              setImgFailed(true);
            }
          }}
        />
      ) : videoUri ? (
        <Video
          ref={videoRef}
          videoId={mergedReel?.id}
          source={buildDashboardVideoSource(videoUri, mergedReel?.id)}
          preload="metadata"
          style={{ width: '100%', height: '100%', backgroundColor: '#171A1F' }}
          resizeMode="cover"
          shouldPlay={false}
          isLooping={false}
          isMuted
          onLoad={seekToCover}
          onReadyForDisplay={seekToCover}
          useNativeControls={false}
        />
      ) : (
        <View style={{ flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor: '#171A1F' }}>
          <Ionicons name="film-outline" size={26} color="#52525B" />
        </View>
      )}
      <LinearGradient
        colors={['rgba(0,0,0,0)', 'rgba(0,0,0,0.78)']}
        style={{
          position: 'absolute',
          left: 0,
          right: 0,
          bottom: 0,
          height: 44,
          justifyContent: 'flex-end',
          padding: 7,
          zIndex: 4,
        }}
      >
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}>
          <Ionicons name="play" size={12} color="#FFFFFF" />
          <Text style={{ color: '#FFFFFF', fontSize: 12, fontWeight: '700' }}>
            {fmtCompact(viewsCount)}
          </Text>
        </View>
      </LinearGradient>
    </TouchableOpacity>
  );
});

const fmtCompact = (n: number): string => {
  const num = Number(n) || 0;
  if (num >= 1_000_000) return `${(num / 1_000_000).toFixed(1).replace(/\.0$/, '')}M`;
  if (num >= 1_000) return `${(num / 1_000).toFixed(1).replace(/\.0$/, '')}K`;
  return String(Math.round(num));
};

const fmtCurrency = (amount: number, currency = 'INR'): string => {
  const val = Number(amount) || 0;
  const symbol = currency === 'USD' ? '$' : '₹';
  return `${symbol}${val.toFixed(val % 1 === 0 ? 0 : 2)}`;
};

export default function ProfessionalDashboardModal({
  visible,
  onClose,
  userId,
  userEmail,
  fallbackName = 'Creator',
  fallbackHandle = '',
  fallbackAvatar = '',
  fallbackVerified = false,
  hasActiveStory = false,
  hasUnviewedStory = false,
  onOpenStory,
  onCreateStory,
  onOpenUpload,
  fallbackReels = [],
  allVideos = [],
  onOpenReel,
  renderReelThumbnail,
}: ProfessionalDashboardModalProps) {
  const insets = useSafeAreaInsets();
  const [days, setDays] = useState<DashboardDays>(30);
  const [loading, setLoading] = useState(false);
  const [refreshing, setRefreshing] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');
  const [dashboard, setDashboard] = useState<any>(null);

  const loadDashboard = useCallback(
    async (targetDays: DashboardDays, isRefresh = false) => {
      if (isRefresh) setRefreshing(true);
      else setLoading(true);
      setErrorMsg('');

      const targetIdentifier = String(userEmail || userId || '').trim();
      const candidates = [
        mastiEndpoints.dashboard.me(targetDays),
        ...(targetIdentifier
          ? [
              mastiEndpoints.dashboard.byUser(targetIdentifier, targetDays),
              mastiEndpoints.dashboard.socialByUser(targetIdentifier, targetDays),
            ]
          : []),
      ];

      let loaded: any = null;
      for (const path of candidates) {
        try {
          const res = await mastiFetch(path, {
            method: 'GET',
            timeoutMs: 12000,
            omitContentType: true,
          });
          if (res.ok) {
            const json = await res.json().catch(() => null);
            const data = unwrapMastiResponse<any>(json);
            if (data && typeof data === 'object' && (data.insights || data.user || data.earnings)) {
              loaded = data;
              break;
            }
          }
        } catch {}
      }

      if (loaded) {
        setDashboard(loaded);
      } else if (!dashboard) {
        setErrorMsg('Dashboard data load nahi ho saka. Kripya dobara try karein.');
      }
      setLoading(false);
      setRefreshing(false);
    },
    [userEmail, userId, dashboard],
  );

  useEffect(() => {
    if (!visible) return;
    void loadDashboard(days);
  }, [visible, days]);

  if (!visible) return null;

  const user = dashboard?.user || {};
  const insights = dashboard?.insights || {};
  const earnings = dashboard?.earnings || {};
  const content = dashboard?.content || {};
  const tools = dashboard?.tools || {};
  const tips: Array<any> = Array.isArray(dashboard?.tips) ? dashboard.tips : [];
  const rawTopReels: Array<any> = Array.isArray(content?.topReels) ? content.topReels : [];
  const topReels: Array<any> = rawTopReels.length > 0 ? rawTopReels : (Array.isArray(fallbackReels) ? fallbackReels.slice(0, 8) : []);

  const displayName = String(user.name || fallbackName || 'Creator');
  const displayHandle = String(user.username || fallbackHandle || '').replace(/^@+/, '');
  const displayAvatar = String(user.avatarUrl || fallbackAvatar || '');
  const isVerified = Boolean(user.isVerified ?? fallbackVerified);
  const showStoryRing = Boolean(user.hasActiveStory ?? hasActiveStory);
  const showGradientRing = Boolean(user.hasUnviewedStory ?? (showStoryRing && hasUnviewedStory !== false));
  const ringColors: string[] =
    Array.isArray(user.storyRingColors) && user.storyRingColors.length >= 2
      ? user.storyRingColors
      : ['#ec4899', '#f43f5e', '#f97316', '#fb923c'];

  const totalViews =
    Number(insights.views ?? insights.reach ?? 0) ||
    Number(insights.reelsViews || 0) + Number(insights.storyViews || 0);
  const totalInteractions =
    Number(insights.interactions ?? 0) ||
    Number(insights.storyInteractions || 0) +
      Number(insights.postLikes || 0) +
      Number(insights.postComments || 0);

  const toolItems = [
    {
      label: 'Monetization',
      icon: 'cash-outline' as const,
      enabled: Boolean(tools.isMonetizationEnabled ?? earnings.isMonetized),
      accent: '#10B981',
    },
    {
      label: 'Ads / Boost',
      icon: 'megaphone-outline' as const,
      enabled: Boolean(tools.isAdMobEnabled),
      accent: '#60A5FA',
    },
    {
      label: 'Verification',
      icon: 'checkmark-circle-outline' as const,
      enabled: Boolean(tools.isVerificationEnabled),
      accent: '#38BDF8',
    },
    {
      label: 'Live Streaming',
      icon: 'radio-outline' as const,
      enabled: Boolean(tools.isLiveStreamingEnabled),
      accent: '#FE2C55',
    },
    {
      label: 'Virtual Gifts',
      icon: 'gift-outline' as const,
      enabled: Boolean(tools.isVirtualGiftingEnabled),
      accent: '#F59E0B',
    },
    {
      label: 'Subscriptions',
      icon: 'star-outline' as const,
      enabled: Boolean(tools.isSubscriptionsEnabled),
      accent: '#A855F7',
    },
  ];

  const getTipAction = (type?: string) => {
    if (type === 'story' && onCreateStory) {
      return () => {
        onClose();
        onCreateStory();
      };
    }
    if (type === 'reels' && onOpenUpload) {
      return () => {
        onClose();
        onOpenUpload();
      };
    }
    return undefined;
  };

  const getTipIcon = (type?: string) => {
    switch (type) {
      case 'story':
        return 'aperture-outline';
      case 'reels':
        return 'film-outline';
      case 'monetization':
        return 'wallet-outline';
      default:
        return 'trending-up-outline';
    }
  };

  return (
    <Modal visible={visible} animationType="slide" transparent={false} onRequestClose={onClose}>
      <View style={{ flex: 1, backgroundColor: '#000000' }}>
        {/* Header */}
        <View
          style={{
            flexDirection: 'row',
            alignItems: 'center',
            justifyContent: 'space-between',
            paddingHorizontal: 14,
            paddingTop: Math.max(insets.top + 8, 14),
            paddingBottom: 12,
            backgroundColor: '#000000',
            borderBottomWidth: 1,
            borderBottomColor: 'rgba(255,255,255,0.12)',
          }}
        >
          <TouchableOpacity
            onPress={onClose}
            hitSlop={{ top: 10, bottom: 10, left: 10, right: 10 }}
            style={{ width: 36, height: 36, alignItems: 'center', justifyContent: 'center' }}
          >
            <Ionicons name="arrow-back" size={24} color="#FFFFFF" />
          </TouchableOpacity>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: 9, flex: 1, marginLeft: 6 }}>
            <ProfessionalDashboardIcon size={26} />
            <Text style={{ color: '#FFFFFF', fontSize: 18, fontWeight: '800', flexShrink: 1 }} numberOfLines={1}>
              Professional dashboard
            </Text>
          </View>
          <TouchableOpacity
            onPress={() => void loadDashboard(days, true)}
            hitSlop={{ top: 10, bottom: 10, left: 10, right: 10 }}
            style={{ width: 36, height: 36, alignItems: 'center', justifyContent: 'center' }}
          >
            <Ionicons name="refresh" size={20} color="#FFFFFF" />
          </TouchableOpacity>
        </View>

        <ScrollView
          contentContainerStyle={{
            paddingHorizontal: 16,
            paddingTop: 16,
            paddingBottom: Math.max(insets.bottom + 28, 36),
          }}
          refreshControl={
            <RefreshControl
              refreshing={refreshing}
              onRefresh={() => void loadDashboard(days, true)}
              tintColor="#FFFFFF"
              colors={['#ec4899', '#f97316']}
            />
          }
        >
          {/* Profile header with StoryRingAvatar */}
          <View style={{ flexDirection: 'row', alignItems: 'center', marginBottom: 18 }}>
            <TouchableOpacity
              activeOpacity={showStoryRing ? 0.8 : 1}
              onPress={() => {
                if (showStoryRing && onOpenStory) {
                  onClose();
                  onOpenStory();
                } else if (onCreateStory) {
                  onClose();
                  onCreateStory();
                }
              }}
            >
              {showStoryRing ? (
                showGradientRing ? (
                  <LinearGradient
                    colors={ringColors as any}
                    start={{ x: 0, y: 1 }}
                    end={{ x: 1, y: 0 }}
                    style={{
                      width: 66,
                      height: 66,
                      borderRadius: 33,
                      padding: 2.5,
                      alignItems: 'center',
                      justifyContent: 'center',
                    }}
                  >
                    <View
                      style={{
                        width: 61,
                        height: 61,
                        borderRadius: 30.5,
                        backgroundColor: '#000000',
                        padding: 2,
                        alignItems: 'center',
                        justifyContent: 'center',
                      }}
                    >
                      {displayAvatar ? (
                        <Image
                          source={{ uri: displayAvatar }}
                          resizeMode="cover"
                          style={{ width: 57, height: 57, borderRadius: 28.5, backgroundColor: '#18181B' }}
                        />
                      ) : (
                        <View
                          style={{
                            width: 57,
                            height: 57,
                            borderRadius: 28.5,
                            backgroundColor: '#27272A',
                            alignItems: 'center',
                            justifyContent: 'center',
                          }}
                        >
                          <Text style={{ color: '#FFFFFF', fontSize: 22, fontWeight: '800' }}>
                            {displayName.slice(0, 1).toUpperCase()}
                          </Text>
                        </View>
                      )}
                    </View>
                  </LinearGradient>
                ) : (
                  <View
                    style={{
                      width: 66,
                      height: 66,
                      borderRadius: 33,
                      borderWidth: 2,
                      borderColor: '#52525B',
                      padding: 2.5,
                      alignItems: 'center',
                      justifyContent: 'center',
                    }}
                  >
                    {displayAvatar ? (
                      <Image
                        source={{ uri: displayAvatar }}
                        resizeMode="cover"
                        style={{ width: 57, height: 57, borderRadius: 28.5, backgroundColor: '#18181B' }}
                      />
                    ) : (
                      <View
                        style={{
                          width: 57,
                          height: 57,
                          borderRadius: 28.5,
                          backgroundColor: '#27272A',
                          alignItems: 'center',
                          justifyContent: 'center',
                        }}
                      >
                        <Text style={{ color: '#FFFFFF', fontSize: 22, fontWeight: '800' }}>
                          {displayName.slice(0, 1).toUpperCase()}
                        </Text>
                      </View>
                    )}
                  </View>
                )
              ) : (
                <View
                  style={{
                    width: 66,
                    height: 66,
                    borderRadius: 33,
                    borderWidth: 1,
                    borderColor: 'rgba(255,255,255,0.2)',
                    padding: 2.5,
                    alignItems: 'center',
                    justifyContent: 'center',
                  }}
                >
                  {displayAvatar ? (
                    <Image
                      source={{ uri: displayAvatar }}
                      resizeMode="cover"
                      style={{ width: 59, height: 59, borderRadius: 29.5, backgroundColor: '#18181B' }}
                    />
                  ) : (
                    <View
                      style={{
                        width: 59,
                        height: 59,
                        borderRadius: 29.5,
                        backgroundColor: '#27272A',
                        alignItems: 'center',
                        justifyContent: 'center',
                      }}
                    >
                      <Text style={{ color: '#FFFFFF', fontSize: 22, fontWeight: '800' }}>
                        {displayName.slice(0, 1).toUpperCase()}
                      </Text>
                    </View>
                  )}
                </View>
              )}
            </TouchableOpacity>
            <View style={{ flex: 1, marginLeft: 14 }}>
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
                <Text style={{ color: '#FFFFFF', fontSize: 18, fontWeight: '800', flexShrink: 1 }} numberOfLines={1}>
                  {displayName}
                </Text>
                {isVerified ? <VerifiedBadge size={16} /> : null}
              </View>
              {displayHandle ? (
                <Text style={{ color: '#A1A1AA', fontSize: 13.5, marginTop: 2 }} numberOfLines={1}>
                  @{displayHandle}
                </Text>
              ) : null}
            </View>
          </View>

          {/* Timeframe Pills: 7D | 30D | 90D */}
          <View style={{ flexDirection: 'row', gap: 8, marginBottom: 18 }}>
            {([7, 30, 90] as DashboardDays[]).map((d) => {
              const active = days === d;
              return (
                <TouchableOpacity
                  key={d}
                  activeOpacity={0.8}
                  onPress={() => setDays(d)}
                  style={{
                    paddingHorizontal: 18,
                    paddingVertical: 8,
                    borderRadius: 20,
                    backgroundColor: active ? '#FFFFFF' : '#1b1b1e',
                  }}
                >
                  <Text style={{ color: active ? '#000000' : '#FFFFFF', fontSize: 13.5, fontWeight: '700' }}>
                    {d}D
                  </Text>
                </TouchableOpacity>
              );
            })}
          </View>

          {loading && !dashboard ? (
            <View style={{ paddingVertical: 60, alignItems: 'center' }}>
              <ActivityIndicator size="large" color="#ec4899" />
              <Text style={{ color: '#A1A1AA', fontSize: 13.5, marginTop: 12 }}>
                Live insights load ho rahe hain...
              </Text>
            </View>
          ) : errorMsg && !dashboard ? (
            <View
              style={{
                borderRadius: 14,
                backgroundColor: '#1b1b1e',
                padding: 20,
                alignItems: 'center',
              }}
            >
              <Ionicons name="cloud-offline-outline" size={28} color="#A1A1AA" />
              <Text style={{ color: '#FFFFFF', fontSize: 14.5, fontWeight: '600', marginTop: 10, textAlign: 'center' }}>
                {errorMsg}
              </Text>
              <TouchableOpacity
                onPress={() => void loadDashboard(days)}
                style={{
                  marginTop: 14,
                  backgroundColor: '#FFFFFF',
                  paddingHorizontal: 20,
                  paddingVertical: 9,
                  borderRadius: 18,
                }}
              >
                <Text style={{ color: '#000000', fontSize: 13.5, fontWeight: '700' }}>Retry</Text>
              </TouchableOpacity>
            </View>
          ) : (
            <>
              {/* Account Insights */}
              <Text style={{ color: '#FFFFFF', fontSize: 17, fontWeight: '800', marginBottom: 10 }}>
                Account insights
              </Text>
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 10, marginBottom: 18 }}>
                <View
                  style={{
                    width: '48.4%',
                    borderRadius: 14,
                    padding: 14,
                    backgroundColor: '#1b1b1e',
                  }}
                >
                  <Text style={{ color: '#A1A1AA', fontSize: 12.5, fontWeight: '600' }}>Views / Reach</Text>
                  <Text style={{ color: '#FFFFFF', fontSize: 22, fontWeight: '800', marginTop: 4 }}>
                    {fmtCompact(totalViews)}
                  </Text>
                  <Text style={{ color: '#71717A', fontSize: 11.5, marginTop: 4 }}>
                    Reels {fmtCompact(insights.reelsViews || 0)} · Stories {fmtCompact(insights.storyViews || 0)}
                  </Text>
                </View>

                <View
                  style={{
                    width: '48.4%',
                    borderRadius: 14,
                    padding: 14,
                    backgroundColor: '#1b1b1e',
                  }}
                >
                  <Text style={{ color: '#A1A1AA', fontSize: 12.5, fontWeight: '600' }}>Interactions</Text>
                  <Text style={{ color: '#FFFFFF', fontSize: 22, fontWeight: '800', marginTop: 4 }}>
                    {fmtCompact(totalInteractions)}
                  </Text>
                  <Text style={{ color: '#71717A', fontSize: 11.5, marginTop: 4 }}>
                    Last {days} days
                  </Text>
                </View>

                <View
                  style={{
                    width: '48.4%',
                    borderRadius: 14,
                    padding: 14,
                    backgroundColor: '#1b1b1e',
                  }}
                >
                  <Text style={{ color: '#A1A1AA', fontSize: 12.5, fontWeight: '600' }}>Followers</Text>
                  <Text style={{ color: '#FFFFFF', fontSize: 22, fontWeight: '800', marginTop: 4 }}>
                    {fmtCompact(insights.followersCount || 0)}
                  </Text>
                  <Text style={{ color: '#71717A', fontSize: 11.5, marginTop: 4 }}>
                    Following {fmtCompact(insights.followingCount || 0)}
                  </Text>
                </View>

                <View
                  style={{
                    width: '48.4%',
                    borderRadius: 14,
                    padding: 14,
                    backgroundColor: '#1b1b1e',
                  }}
                >
                  <Text style={{ color: '#A1A1AA', fontSize: 12.5, fontWeight: '600' }}>Earnings</Text>
                  <Text style={{ color: '#10B981', fontSize: 22, fontWeight: '800', marginTop: 4 }}>
                    {fmtCurrency(earnings.walletBalance || 0, earnings.currency)}
                  </Text>
                  <Text style={{ color: '#71717A', fontSize: 11.5, marginTop: 4 }}>
                    ₹{Number(earnings.rpmRate || 0)}/1k · {earnings.isMonetized ? 'Active' : 'Locked'}
                  </Text>
                </View>
              </View>

              {/* Engagement Breakdown */}
              <View
                style={{
                  borderRadius: 14,
                  padding: 14,
                  marginBottom: 18,
                  backgroundColor: '#1b1b1e',
                }}
              >
                <Text style={{ color: '#FFFFFF', fontSize: 16, fontWeight: '800', marginBottom: 10 }}>
                  Engagement breakdown
                </Text>
                {[
                  { label: 'Likes', value: Number(insights.postLikes || 0) + Number(insights.storyReactions || 0), icon: 'heart-outline' as const, color: '#FE2C55' },
                  { label: 'Comments', value: Number(insights.postComments || 0) + Number(insights.storyReplies || 0), icon: 'chatbubble-outline' as const, color: '#60A5FA' },
                  { label: 'Shares', value: Number(insights.postShares || 0) + Number(insights.storyShares || 0), icon: 'arrow-redo-outline' as const, color: '#10B981' },
                  { label: 'Saves', value: Number(insights.postSaves || 0), icon: 'bookmark-outline' as const, color: '#F59E0B' },
                ].map((row, idx, arr) => (
                  <View
                    key={row.label}
                    style={{
                      flexDirection: 'row',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      paddingVertical: 10,
                      borderBottomWidth: idx < arr.length - 1 ? 0.5 : 0,
                      borderBottomColor: 'rgba(255,255,255,0.1)',
                    }}
                  >
                    <View style={{ flexDirection: 'row', alignItems: 'center', gap: 10 }}>
                      <Ionicons name={row.icon} size={18} color={row.color} />
                      <Text style={{ color: '#E4E4E7', fontSize: 14.5, fontWeight: '600' }}>{row.label}</Text>
                    </View>
                    <Text style={{ color: '#FFFFFF', fontSize: 15, fontWeight: '800' }}>{fmtCompact(row.value)}</Text>
                  </View>
                ))}
              </View>

              {/* Content You Shared */}
              <Text style={{ color: '#FFFFFF', fontSize: 17, fontWeight: '800', marginBottom: 10 }}>
                Content you shared
              </Text>
              <View style={{ flexDirection: 'row', gap: 8, marginBottom: 14 }}>
                {[
                  { label: 'Reels', value: Number(content.videosCount || 0) },
                  { label: 'Stories', value: Number(content.activeStoriesCount || 0) },
                  { label: 'Photos', value: Number(content.photosCount || 0) },
                  { label: 'Audio', value: Number(content.audioCount || 0) },
                ].map((item) => (
                  <View
                    key={item.label}
                    style={{
                      flex: 1,
                      borderRadius: 12,
                      paddingVertical: 12,
                      alignItems: 'center',
                      backgroundColor: '#1b1b1e',
                    }}
                  >
                    <Text style={{ color: '#FFFFFF', fontSize: 18, fontWeight: '800' }}>
                      {fmtCompact(item.value)}
                    </Text>
                    <Text style={{ color: '#A1A1AA', fontSize: 12, marginTop: 2 }}>{item.label}</Text>
                  </View>
                ))}
              </View>

              {topReels.length > 0 && (
                <View style={{ marginBottom: 18 }}>
                  <Text style={{ color: '#A1A1AA', fontSize: 13, fontWeight: '700', marginBottom: 8 }}>
                    Top Reels
                  </Text>
                  <ScrollView
                    horizontal
                    showsHorizontalScrollIndicator={false}
                    contentContainerStyle={{ gap: 10 }}
                    style={Platform.OS === 'web' ? ({ overflowX: 'auto' } as any) : undefined}
                  >
                    {topReels.map((reel: any, idx: number) => {
                      const cleanId = String(reel?.id || reel?.mediaId || reel?.videoId || reel?._id || '').replace(/^db-/, '').trim();
                      const reelUrlNorm = normalizeUrlForCompare(reel?.videoUrl || reel?.url || reel?.fileUrl);
                      const searchPool = Array.isArray(allVideos) && allVideos.length > 0
                        ? [...(Array.isArray(fallbackReels) ? fallbackReels : []), ...allVideos]
                        : (Array.isArray(fallbackReels) ? fallbackReels : []);
                      const matchedReel = searchPool.find((v: any) => {
                        const candidates = [v?.id, v?.mediaId, v?.videoId, v?.backendId, v?._id]
                          .map((x) => String(x || '').replace(/^db-/, '').trim())
                          .filter(Boolean);
                        if (cleanId && candidates.includes(cleanId)) return true;
                        if (reelUrlNorm) {
                          const vUrl = normalizeUrlForCompare(v?.url || v?.videoUrl || v?.fileUrl);
                          if (vUrl && vUrl === reelUrlNorm) return true;
                        }
                        return false;
                      });
                      return (
                        <DashboardReelCard
                          key={reel?.id || `top-reel-${idx}`}
                          reel={reel}
                          matchedReel={matchedReel}
                          renderThumbnail={renderReelThumbnail}
                          onPress={onOpenReel ? () => onOpenReel(matchedReel || reel) : undefined}
                        />
                      );
                    })}
                  </ScrollView>
                </View>
              )}

              {/* Your Tools */}
              <Text style={{ color: '#FFFFFF', fontSize: 17, fontWeight: '800', marginBottom: 10 }}>
                Your tools
              </Text>
              <View
                style={{
                  borderRadius: 14,
                  paddingHorizontal: 14,
                  marginBottom: 18,
                  backgroundColor: '#1b1b1e',
                }}
              >
                {toolItems.map((tool, idx) => (
                  <View
                    key={tool.label}
                    style={{
                      flexDirection: 'row',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      paddingVertical: 12,
                      borderBottomWidth: idx < toolItems.length - 1 ? 0.5 : 0,
                      borderBottomColor: 'rgba(255,255,255,0.1)',
                    }}
                  >
                    <View style={{ flexDirection: 'row', alignItems: 'center', gap: 11 }}>
                      <Ionicons name={tool.icon} size={20} color={tool.enabled ? tool.accent : '#71717A'} />
                      <Text style={{ color: '#FFFFFF', fontSize: 14.5, fontWeight: '600' }}>{tool.label}</Text>
                    </View>
                    <View
                      style={{
                        paddingHorizontal: 10,
                        paddingVertical: 3,
                        borderRadius: 12,
                        backgroundColor: tool.enabled ? 'rgba(16,185,129,0.16)' : 'rgba(255,255,255,0.08)',
                      }}
                    >
                      <Text
                        style={{
                          fontSize: 11.5,
                          fontWeight: '700',
                          color: tool.enabled ? '#34D399' : '#A1A1AA',
                        }}
                      >
                        {tool.enabled ? 'Active' : 'Coming soon'}
                      </Text>
                    </View>
                  </View>
                ))}
              </View>

              {/* Tips & Next Steps */}
              {tips.length > 0 && (
                <>
                  <Text style={{ color: '#FFFFFF', fontSize: 17, fontWeight: '800', marginBottom: 10 }}>
                    Tips & next steps
                  </Text>
                  <View style={{ gap: 10 }}>
                    {tips.map((tip: any, idx: number) => {
                      const onPress = getTipAction(tip.type);
                      return (
                        <TouchableOpacity
                          key={tip.id || idx}
                          activeOpacity={onPress ? 0.78 : 1}
                          onPress={onPress}
                          style={{
                            flexDirection: 'row',
                            alignItems: 'center',
                            gap: 12,
                            borderRadius: 14,
                            padding: 14,
                            backgroundColor: '#1b1b1e',
                          }}
                        >
                          <View
                            style={{
                              width: 38,
                              height: 38,
                              borderRadius: 19,
                              backgroundColor: 'rgba(236,72,153,0.16)',
                              alignItems: 'center',
                              justifyContent: 'center',
                              flexShrink: 0,
                            }}
                          >
                            <Ionicons name={getTipIcon(tip.type) as any} size={19} color="#ec4899" />
                          </View>
                          <View style={{ flex: 1 }}>
                            <Text style={{ color: '#FFFFFF', fontSize: 14.5, fontWeight: '700' }}>
                              {tip.title}
                            </Text>
                            <Text style={{ color: '#A1A1AA', fontSize: 12.5, lineHeight: 17, marginTop: 2 }}>
                              {tip.description}
                            </Text>
                          </View>
                          {onPress ? (
                            <Ionicons name="chevron-forward" size={18} color="#A1A1AA" />
                          ) : null}
                        </TouchableOpacity>
                      );
                    })}
                  </View>
                </>
              )}
            </>
          )}
        </ScrollView>
      </View>
    </Modal>
  );
}
