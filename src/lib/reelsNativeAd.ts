
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { getDevicePerfProfile } from './devicePerformance';
import { Capacitor, registerPlugin } from '@capacitor/core';
import type { PluginListenerHandle } from '@capacitor/core';
import type { MastiBaseAdsConfig } from './mastiBase';

export const GOOGLE_TEST_NATIVE_VIDEO_UNIT_ID = 'ca-app-pub-3940256099942544/1044960115';
export const GOOGLE_TEST_NATIVE_ADVANCED_UNIT_ID = 'ca-app-pub-3940256099942544/2247696110';

export interface ReelsNativeAdSocialState {
  liked: boolean;
  likesCount: number;
  commentsCount: number;
  saved: boolean;
  savesCount: number;
  sharesCount: number;
}

export interface ReelsNativeAdSlotData {
  loaded: boolean;
  slotKey: string;
  adUnitId: string;
  testMode: boolean;
  hasVideo: boolean;
  hasMainImage?: boolean;
  imagesCount?: number;
  advertiser: string;
  headline: string;
  body: string;
  callToAction: string;
  store?: string;
  price?: string;
  imageUrl?: string;
  hasIcon: boolean;
  error?: string;
  errorCode?: number;
}

export interface ReelsNativeAdPluginInterface {
  preloadSlot(options: {
    slotKey: string;
    adUnitId: string;
    testMode: boolean;
    allowTestFallback?: boolean;
    adVariantIndex?: number;
  }): Promise<ReelsNativeAdSlotData>;
  showSlot(options: {
    slotKey: string;
    topInsetDp: number;
    bottomInsetDp: number;
    statusBarInsetDp?: number;
    translationYDp: number;
    socialState: ReelsNativeAdSocialState;
    requiresSkip?: boolean;
    skipDelaySeconds?: number;
    activeTab?: 'foryou' | 'following';
    seq?: number;
  }): Promise<{ shown: boolean; reason?: string }>;
  updateSlotPosition(options: {
    slotKey: string;
    translationYDp: number;
    visible: boolean;
    topInsetDp?: number;
    bottomInsetDp?: number;
    statusBarInsetDp?: number;
    socialState?: ReelsNativeAdSocialState;
    seq?: number;
  }): Promise<void>;
  updateSocialState(options: {
    slotKey: string;
    socialState: ReelsNativeAdSocialState;
  }): Promise<void>;
  hideAll(options?: { seq?: number }): Promise<void>;
  destroySlot(options: { slotKey: string }): Promise<void>;
  destroyAll(): Promise<void>;
  syncFeedItems(options: {
    tab: 'foryou' | 'following';
    activeTab: 'foryou' | 'following';
    itemsJson: string;
    selectedIndex?: number;
    refreshEpoch?: number;
    visible: boolean;
    behindWebView?: boolean;
    topInsetDp: number;
    bottomInsetDp: number;
    statusBarInsetDp?: number;
  }): Promise<void>;
  setFeedVisible(options: {
    visible: boolean;
    behindWebView?: boolean;
    activeTab: 'foryou' | 'following';
    topInsetDp?: number;
    bottomInsetDp?: number;
    statusBarInsetDp?: number;
  }): Promise<void>;
  setVideoQualityPolicy(options: {
    maxHeightPx: number;
    maxBitrateBps: number;
    mode: string;
    forceLowest?: boolean;
  }): Promise<void>;
  scrollToIndex(options: {
    tab: 'foryou' | 'following';
    index: number;
    animated?: boolean;
  }): Promise<void>;
  setInboxUnreadPill(options: {
    visible: boolean;
    comments: number;
    likes: number;
    follows: number;
    bottomInsetDp: number;
  }): Promise<void>;
  setPullToRefreshState(options: {
    phase: 'idle' | 'pulling' | 'release' | 'refreshing';
    progress: number;
    topInsetDp: number;
  }): Promise<void>;
  setSaveFeedbackToast(options: {
    visible: boolean;
    mode?: 'saved' | 'removed';
    bottomInsetDp?: number;
    thumbUrl?: string;
  }): Promise<void>;
  setTopToast(options: {
    visible: boolean;
    message?: string;
    topInsetDp?: number;
  }): Promise<void>;
  addListener(
    eventName: 'adSocialAction',
    listenerFunc: (event: { slotKey: string; action: 'like' | 'comment' | 'save' | 'share' }) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'adHeaderAction',
    listenerFunc: (event: { slotKey: string; action: 'following' | 'foryou' | 'search' }) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'adSkipRequested',
    listenerFunc: (event: { slotKey: string }) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'adSkipUnlocked' | 'adPlaybackStarted',
    listenerFunc: (event: { slotKey: string }) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'feedPageChanged',
    listenerFunc: (event: {
      tab: 'foryou' | 'following';
      index: number;
      itemId: string;
      isSponsoredAd: boolean;
      slotKey: string;
    }) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'feedVideoAction',
    listenerFunc: (event: {
      videoId: string;
      action:
        | 'like'
        | 'like_only'
        | 'comment'
        | 'save'
        | 'share'
        | 'follow'
        | 'profile'
        | 'sound'
        | 'openLink'
        | 'longPress';
      tab: 'foryou' | 'following';
    }) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'feedHorizontalTabSwipe',
    listenerFunc: (event: { toTab: 'foryou' | 'following' }) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'feedPullToRefresh',
    listenerFunc: () => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'nativeAdLoaded' | 'nativeAdFailed' | 'nativeAdImpression' | 'nativeAdClicked' | 'nativeAdOpened',
    listenerFunc: (event: any) => void,
  ): Promise<PluginListenerHandle>;
}

const isAndroidNative = () =>
  Capacitor.isNativePlatform() && Capacitor.getPlatform() === 'android';

const WEB_SAMPLE_SPONSORED_ADS = [
  {
    advertiser: 'UrbanCraft Living',
    headline: 'Modern Comfort Sofas & Decor · Up to 45% Off',
    body: 'Upgrade your living space with handcrafted furniture delivered fast.',
    callToAction: 'Shop Now',
    imageUrl: 'https://images.unsplash.com/photo-1555041469-a586c61ea9bc?w=800',
  },
  {
    advertiser: 'PulseBeat Audio',
    headline: 'Wireless ANC Earbuds · 40H Battery Backup',
    body: 'Deep bass, crystal-clear calls, and splash resistance built for daily travel.',
    callToAction: 'Order Now',
    imageUrl: 'https://images.unsplash.com/photo-1505740420928-5e560c06d30e?w=800',
  },
  {
    advertiser: 'SwiftFit Studio',
    headline: 'Daily Home Workouts & Meal Tracker App',
    body: 'Start your 14-day transformation plan on Android with guided sessions.',
    callToAction: 'Install Now',
    imageUrl: 'https://images.unsplash.com/photo-1517836357463-d25dfeac3438?w=800',
  },
  {
    advertiser: 'LuxeWear India',
    headline: 'Fresh Streetwear Drop · Free Express Delivery',
    body: 'Oversized tees, sneakers & jackets curated for creators.',
    callToAction: 'Shop Now',
    imageUrl: 'https://images.unsplash.com/photo-1523381210434-271e8be1f52b?w=800',
  },
  {
    advertiser: 'SnapEdit Pro',
    headline: '4K Reels Video & AI Filter Editor',
    body: 'Cut, sync beats, and export crisp vertical reels in seconds.',
    callToAction: 'Install Now',
    imageUrl: 'https://images.unsplash.com/photo-1516035069371-29a1b244cc32?w=800',
  },
  {
    advertiser: 'SpiceRoute Kitchen',
    headline: 'Hot Meals in 20 Mins · Flat ₹120 Off First Order',
    body: 'Freshly prepared biryanis, bowls & desserts from top local kitchens.',
    callToAction: 'Order Now',
    imageUrl: 'https://images.unsplash.com/photo-1504674900247-0877df9cc836?w=800',
  },
];

export const ReelsNativeAd = registerPlugin<ReelsNativeAdPluginInterface>('ReelsNativeAd', {
  web: () => ({
    async preloadSlot(options) {
      const idxMatch = String(options.slotKey || '').match(/(\d+)$/);
      const slotNum = idxMatch ? Number(idxMatch[1]) : 0;
      const variantSeed = Math.abs(Math.floor(options.adVariantIndex ?? slotNum));
      const sample = WEB_SAMPLE_SPONSORED_ADS[variantSeed % WEB_SAMPLE_SPONSORED_ADS.length];
      return {
        loaded: true,
        slotKey: options.slotKey,
        adUnitId: options.adUnitId,
        testMode: options.testMode,
        hasVideo: false,
        hasMainImage: true,
        imagesCount: 1,
        advertiser: sample.advertiser,
        headline: sample.headline,
        body: sample.body,
        callToAction: sample.callToAction,
        imageUrl: sample.imageUrl,
        hasIcon: false,
      };
    },
    async showSlot() {
      return { shown: false };
    },
    async updateSlotPosition() {},
    async updateSocialState() {},
    async hideAll() {},
    async destroySlot() {},
    async destroyAll() {},
    async syncFeedItems() {},
    async setFeedVisible() {},
    async setVideoQualityPolicy() {},
    async scrollToIndex() {},
    async setInboxUnreadPill() {},
    async setPullToRefreshState() {},
    async setSaveFeedbackToast() {},
    async setTopToast() {},
    async addListener() {
      return { remove: async () => {} };
    },
  }),
});

const webModalBlockers = new Set<string>();
const webModalBlockerListeners = new Set<(blocked: boolean) => void>();

export const setWebModalBlockingNativeFeed = (key: string, active: boolean) => {
  const prevSize = webModalBlockers.size;
  if (active) webModalBlockers.add(key);
  else webModalBlockers.delete(key);
  const nextBlocked = webModalBlockers.size > 0;
  if ((prevSize > 0) !== nextBlocked) {
    webModalBlockerListeners.forEach((fn) => fn(nextBlocked));
  }
};

export const useWebModalBlockingNativeFeed = (): boolean => {
  const [blocked, setBlocked] = useState(() => webModalBlockers.size > 0);
  useEffect(() => {
    const listener = (next: boolean) => setBlocked(next);
    webModalBlockerListeners.add(listener);
    setBlocked(webModalBlockers.size > 0);
    return () => {
      webModalBlockerListeners.delete(listener);
    };
  }, []);
  return blocked;
};

let nativeAdVisibilitySeq = 0;
export const nextNativeAdVisibilitySeq = (): number => {
  nativeAdVisibilitySeq += 1;
  return nativeAdVisibilitySeq;
};

export interface AdSlotCountdownState {
  started: boolean;
  unlocked: boolean;
  durationSeconds: number;
  startedAtMs: number | null;
}

const adSlotCountdownStore = new Map<string, AdSlotCountdownState>();

export const getAdSlotCountdownState = (
  slotKey: string,
  durationSeconds = 5,
): AdSlotCountdownState => {
  const safeDuration = Math.max(1, Math.floor(durationSeconds || 5));
  const existing = adSlotCountdownStore.get(slotKey);
  if (existing) return existing;
  const fresh: AdSlotCountdownState = {
    started: false,
    unlocked: false,
    durationSeconds: safeDuration,
    startedAtMs: null,
  };
  adSlotCountdownStore.set(slotKey, fresh);
  return fresh;
};

export const markAdSlotPlaybackStarted = (
  slotKey: string,
  durationSeconds = 5,
): AdSlotCountdownState => {
  const safeDuration = Math.max(1, Math.floor(durationSeconds || 5));
  const existing = adSlotCountdownStore.get(slotKey);
  if (existing?.started) {
    return existing;
  }
  const next: AdSlotCountdownState = {
    started: true,
    unlocked: Boolean(existing?.unlocked),
    durationSeconds: safeDuration,
    startedAtMs: existing?.startedAtMs ?? Date.now(),
  };
  adSlotCountdownStore.set(slotKey, next);
  return next;
};

export const markAdSlotUnlocked = (slotKey: string): AdSlotCountdownState => {
  const existing = adSlotCountdownStore.get(slotKey);
  const next: AdSlotCountdownState = {
    started: true,
    unlocked: true,
    durationSeconds: existing?.durationSeconds ?? 5,
    startedAtMs: existing?.startedAtMs ?? Date.now(),
  };
  adSlotCountdownStore.set(slotKey, next);
  return next;
};

export const computeAdSlotSecondsLeft = (state: AdSlotCountdownState): number => {
  if (!state || state.unlocked) return 0;
  if (!state.started || !state.startedAtMs) return state.durationSeconds;
  const elapsedMs = Math.max(0, Date.now() - state.startedAtMs);
  return Math.max(0, Math.ceil((state.durationSeconds * 1000 - elapsedMs) / 1000));
};

export const clearAdSlotCountdown = (slotKey: string): void => {
  if (slotKey) adSlotCountdownStore.delete(slotKey);
};

export const resetAllAdSlotCountdowns = (): void => {
  adSlotCountdownStore.clear();
};

export const resolveReelsNativeAdUnitId = (config?: MastiBaseAdsConfig | null): string => {
  if (!config) return '';
  const configured = String(config.nativeAdUnitId || '').trim();
  if (configured) return configured;
  return config.testAdsEnabled ? GOOGLE_TEST_NATIVE_VIDEO_UNIT_ID : '';
};

export const resolveReelsNativeAdUnitPools = (
  config?: MastiBaseAdsConfig | null,
): {
  regularPool: string[];
  skipPool: string[];
  allPool: string[];
} => {
  if (!config) {
    return { regularPool: [], skipPool: [], allPool: [] };
  }
  const regularPool: string[] = [];
  const skipPool: string[] = [];
  const allPool: string[] = [];

  const addUnique = (target: string[], raw?: string | null) => {
    const clean = String(raw || '').trim();
    if (clean && !target.includes(clean)) {
      target.push(clean);
    }
  };

  const primaryNative = resolveReelsNativeAdUnitId(config);
  addUnique(regularPool, primaryNative);
  addUnique(allPool, primaryNative);

  if (config.skipAdUnitId) {
    addUnique(skipPool, config.skipAdUnitId);
    addUnique(allPool, config.skipAdUnitId);
  }

  if (Array.isArray(config.customAdUnits)) {
    for (const unit of config.customAdUnits) {
      if (!unit || unit.isEnabled === false) continue;
      const cleanId = String(unit.adUnitId || '').trim();
      if (!cleanId) continue;

      const descriptor = `${unit.type || ''} ${unit.placement || ''} ${unit.name || ''} ${unit.id || ''}`
        .toLowerCase()
        .trim();

      const hasFeedOrSkipCue =
        /(native|reel|reels|feed|video|sponsored|skip|skippable|ads?|custom)/.test(descriptor);
      const isNonFeedOnly =
        /(banner|app_?open|splash)/.test(descriptor) && !/(native|reel|reels|feed|skip|skippable)/.test(descriptor);
      const isFullscreenOnlyFormat =
        /(^|[^a-z])(interstitial|reward|rewarded)([^a-z]|$)/.test(descriptor) &&
        !/(native|reel|reels|feed|skip|skippable|sponsored)/.test(descriptor);

      if (isNonFeedOnly || isFullscreenOnlyFormat) {
        continue;
      }

      if (!descriptor || hasFeedOrSkipCue || true) {
        const isSkipTagged = /(skip|skippable|skip_ad|reels_skip)/.test(descriptor);
        if (isSkipTagged) {
          addUnique(skipPool, cleanId);
        } else {
          addUnique(regularPool, cleanId);
        }
        addUnique(allPool, cleanId);
      }
    }
  }

  // In test mode when only Google's single default unit is configured, include both test formats
  // so regular ads and Skip Ads look distinct instead of repeating the same creative.
  if (config.testAdsEnabled && allPool.length <= 1) {
    addUnique(regularPool, GOOGLE_TEST_NATIVE_ADVANCED_UNIT_ID);
    addUnique(skipPool, GOOGLE_TEST_NATIVE_VIDEO_UNIT_ID);
    addUnique(allPool, GOOGLE_TEST_NATIVE_ADVANCED_UNIT_ID);
    addUnique(allPool, GOOGLE_TEST_NATIVE_VIDEO_UNIT_ID);
  }

  if (regularPool.length === 0 && allPool.length > 0) {
    for (const id of allPool) addUnique(regularPool, id);
  }

  return { regularPool, skipPool, allPool };
};

export const resolveReelsNativeAdUnitPool = (config?: MastiBaseAdsConfig | null): string[] =>
  resolveReelsNativeAdUnitPools(config).allPool;

export const resolveReelsAdFrequency = (config?: MastiBaseAdsConfig | null): number => {
  const parsed = Number(config?.adFrequency ?? config?.interstitialFrequency ?? 4);
  return Number.isFinite(parsed) && parsed >= 1 ? Math.floor(parsed) : 4;
};

export const isReelsNativeAdsEnabled = (config?: MastiBaseAdsConfig | null): boolean => {
  if (!config?.globalAdsEnabled) return false;
  return Boolean(
    config.testAdsEnabled || resolveReelsNativeAdUnitPool(config).length > 0,
  );
};

export const resolveReelsSlotPlan = (
  slotIndex: number,
  options: {
    adUnitId: string;
    regularUnitPool?: string[];
    skipUnitPool?: string[];
    allUnitPool?: string[];
    refreshEpoch?: number;
    skipAdEnabled?: boolean;
    skipAdCycle?: number;
  },
): { requiresSkip: boolean; adUnitId: string } => {
  const safeSlot = Math.max(0, Math.floor(slotIndex));
  const refreshEpoch = Math.max(0, Math.floor(options.refreshEpoch ?? 0));
  const skipEnabled = options.skipAdEnabled !== false;
  const skipCycle = Math.max(2, Math.floor(options.skipAdCycle ?? 2));
  const requiresSkip = skipEnabled;
  const preferSkipPool = skipEnabled && safeSlot % skipCycle === 1;

  const allPool =
    Array.isArray(options.allUnitPool) && options.allUnitPool.length > 0
      ? options.allUnitPool
      : [options.adUnitId].filter(Boolean);
  const regularPool =
    Array.isArray(options.regularUnitPool) && options.regularUnitPool.length > 0
      ? options.regularUnitPool
      : allPool;
  const skipPool =
    Array.isArray(options.skipUnitPool) && options.skipUnitPool.length > 0
      ? options.skipUnitPool
      : [];

  let chosenUnit = options.adUnitId;
  if (preferSkipPool && skipPool.length > 0) {
    const skipOccurrence = Math.floor(safeSlot / skipCycle);
    chosenUnit = skipPool[(skipOccurrence + refreshEpoch) % skipPool.length] || options.adUnitId;
  } else if (regularPool.length > 0) {
    chosenUnit = regularPool[(safeSlot + refreshEpoch) % regularPool.length] || options.adUnitId;
  } else if (allPool.length > 0) {
    chosenUnit = allPool[(safeSlot + refreshEpoch) % allPool.length] || options.adUnitId;
  }

  return {
    requiresSkip,
    adUnitId: chosenUnit || options.adUnitId,
  };
};

export const resolveAdMobCtaLabel = (ad?: {
  callToAction?: string | null;
  store?: string | null;
  price?: string | null;
  headline?: string | null;
  body?: string | null;
  advertiser?: string | null;
  testMode?: boolean;
} | null): string => {
  const rawCta = String(ad?.callToAction ?? '').trim();
  const lowerCta = rawCta.toLowerCase();
  const store = String(ad?.store ?? '').trim();
  const price = String(ad?.price ?? '').trim();
  const contextText = [ad?.headline, ad?.body, ad?.advertiser]
    .filter(Boolean)
    .join(' ')
    .toLowerCase();

  const hasShopKeyword =
    lowerCta.includes('shop') ||
    lowerCta.includes('buy') ||
    lowerCta.includes('order') ||
    lowerCta.includes('cart') ||
    lowerCta.includes('purchase') ||
    Boolean(price) ||
    /\b(shop|shopping|buy|order|sale|deal|discount|offer|product|store|price|amazon|flipkart|meesho|myntra|ajio|shopsy|nykaa)\b/i.test(
      contextText,
    ) ||
    contextText.includes('₹') ||
    contextText.includes('rs.') ||
    contextText.includes('mrp');

  const hasAppKeyword =
    lowerCta.includes('install') ||
    lowerCta.includes('download') ||
    lowerCta.includes('get app') ||
    lowerCta === 'get' ||
    lowerCta === 'play' ||
    Boolean(store) ||
    /\b(install|download app|play store|app store|android app|mobile app|game|apk)\b/i.test(
      contextText,
    );

  if (lowerCta.includes('shop') || lowerCta.includes('buy') || lowerCta.includes('order')) {
    return 'Shop Now';
  }
  if (lowerCta.includes('install') || lowerCta.includes('download') || lowerCta === 'get') {
    return 'Install Now';
  }
  if (hasShopKeyword && !hasAppKeyword) {
    return 'Shop Now';
  }
  if (hasAppKeyword && !hasShopKeyword) {
    return 'Install Now';
  }
  if (hasShopKeyword) {
    return 'Shop Now';
  }
  if (rawCta) {
    return rawCta;
  }
  return ad?.testMode ? 'Install Now' : 'Shop Now';
};

export interface SponsoredAdFeedItem {
  id: string;
  isSponsoredAd: true;
  adSlotKey: string;
  adIndex: number;
  adUnitId: string;
  testMode: boolean;
  requiresSkip: boolean;
  skipDelaySeconds: number;
  nativeAd: ReelsNativeAdSlotData | null;
  user: string;
  name: string;
  title: string;
  desc: string;
  callToAction: string;
  likes: number;
  comments: number;
  saves: number;
  shares: number;
  isLiked: boolean;
  isSaved: boolean;
}

export const injectSponsoredAdsIntoFeed = (
  baseVideos: any[],
  options: {
    tabKey: 'foryou' | 'following';
    enabled: boolean;
    frequency: number;
    adUnitId: string;
    adUnitIds?: string[];
    regularUnitIds?: string[];
    skipAdUnitIds?: string[];
    refreshEpoch?: number;
    testMode: boolean;
    loadedSlots: Record<string, ReelsNativeAdSlotData>;
    failedSlots: Record<string, boolean>;
    isNative: boolean;
    skipAdEnabled?: boolean;
    skipAdCycle?: number;
    skipAdEveryVideos?: number;
    skipDelaySeconds?: number;
  },
): any[] => {
  if (!Array.isArray(baseVideos) || baseVideos.length === 0) return [];
  if (!options.enabled || !options.adUnitId) return baseVideos;

  const frequency = Math.max(1, Math.floor(options.frequency || 4));
  const skipEnabled = options.skipAdEnabled !== false;
  const skipCycle = Math.max(
    2,
    Math.floor(
      options.skipAdCycle ??
        (options.skipAdEveryVideos && options.skipAdEveryVideos > 0
          ? Math.max(2, Math.round(options.skipAdEveryVideos / frequency))
          : 2),
    ),
  );
  const skipDelay = Math.max(1, Math.floor(options.skipDelaySeconds ?? 5));
  const refreshEpoch = Math.max(0, Math.floor(options.refreshEpoch ?? 0));
  const allUnitPool =
    Array.isArray(options.adUnitIds) && options.adUnitIds.length > 0
      ? options.adUnitIds
      : [options.adUnitId];
  const regularUnitPool =
    Array.isArray(options.regularUnitIds) && options.regularUnitIds.length > 0
      ? options.regularUnitIds
      : allUnitPool;
  const skipUnitPool =
    Array.isArray(options.skipAdUnitIds) && options.skipAdUnitIds.length > 0
      ? options.skipAdUnitIds
      : [];

  if (baseVideos.length < frequency) return baseVideos;

  const result: any[] = [];
  const seenAdSlotKeys = new Set<string>();
  let normalCount = 0;
  let adSequence = 0;
  let insertedAdCount = 0;
  let consecutiveNonSkipAds = 0;

  for (let i = 0; i < baseVideos.length; i++) {
    const video = baseVideos[i];
    if (!video || video.isSponsoredAd) continue;
    result.push(video);
    normalCount += 1;

    if (normalCount % frequency === 0 && i < baseVideos.length - 1) {
      const slotKey = `${options.tabKey}_native_ad_${refreshEpoch}_${adSequence}`;
      const plan = resolveReelsSlotPlan(adSequence, {
        adUnitId: options.adUnitId,
        regularUnitPool,
        skipUnitPool,
        allUnitPool,
        refreshEpoch,
        skipAdEnabled: skipEnabled,
        skipAdCycle: skipCycle,
      });
      const loadedData = options.loadedSlots[slotKey];
      const hasFailed = Boolean(options.failedSlots[slotKey]);
      // Lock & show 5s countdown + Skip Ad on every sponsored ad when skipEnabled
      const requiresSkip = skipEnabled && (plan.requiresSkip || insertedAdCount >= 0 || consecutiveNonSkipAds >= 0);

      // Only insert when the ad is genuinely loaded, never duplicate a slotKey, and never stack back-to-back ads.
      const prevIsAd = result.length > 0 && Boolean(result[result.length - 1]?.isSponsoredAd);
      const shouldInsert =
        !hasFailed &&
        !prevIsAd &&
        !seenAdSlotKeys.has(slotKey) &&
        Boolean(loadedData?.loaded);
      if (shouldInsert) {
        seenAdSlotKeys.add(slotKey);
        const adItem: SponsoredAdFeedItem = {
          id: slotKey,
          isSponsoredAd: true,
          adSlotKey: slotKey,
          adIndex: adSequence,
          adUnitId: loadedData?.adUnitId || plan.adUnitId,
          testMode: options.testMode,
          requiresSkip,
          skipDelaySeconds: requiresSkip ? skipDelay : 0,
          nativeAd: loadedData || null,
          user: loadedData?.advertiser || 'Sponsored',
          name: loadedData?.advertiser || 'Sponsored',
          title: loadedData?.headline || '',
          desc: loadedData?.body || '',
          callToAction: resolveAdMobCtaLabel({
            callToAction: loadedData?.callToAction,
            store: loadedData?.store,
            price: loadedData?.price,
            headline: loadedData?.headline,
            body: loadedData?.body,
            advertiser: loadedData?.advertiser,
            testMode: options.testMode,
          }),
          likes: 0,
          comments: 0,
          saves: 0,
          shares: 0,
          isLiked: false,
          isSaved: false,
        };
        result.push(adItem);
        insertedAdCount += 1;
        consecutiveNonSkipAds = requiresSkip ? 0 : consecutiveNonSkipAds + 1;
      }
      adSequence += 1;
    }
  }

  return result;
};

export const useReelsNativeAdManager = (
  adsConfig: MastiBaseAdsConfig | null,
  forYouCount: number,
  followingCount: number,
  activeTab: boolean,
  currentVideoIndex: number,
  refreshEpoch = 0,
) => {
  const [loadedSlots, setLoadedSlots] = useState<Record<string, ReelsNativeAdSlotData>>({});
  const [failedSlots, setFailedSlots] = useState<Record<string, boolean>>({});
  const inflightRef = useRef<Set<string>>(new Set());
  const retryTimersRef = useRef<Record<string, ReturnType<typeof setTimeout>>>({});
  const disposedNativeSlotsRef = useRef<Set<string>>(new Set());
  const retiredSlotsRef = useRef<Set<string>>(new Set());
  const passedSlotFloorRef = useRef<{ foryou: number; following: number }>({
    foryou: -1,
    following: -1,
  });
  const generationRef = useRef(0);

  const enabled = isReelsNativeAdsEnabled(adsConfig);
  const frequency = resolveReelsAdFrequency(adsConfig);
  const { regularPool, skipPool, allPool: adUnitPool } = useMemo(
    () => resolveReelsNativeAdUnitPools(adsConfig),
    [adsConfig],
  );
  const adUnitId = adUnitPool[0] || resolveReelsNativeAdUnitId(adsConfig);
  const isGoogleTestUnit = /^ca-app-pub-3940256099942544(\/|$)/.test(adUnitId);
  const testMode = adUnitId && !isGoogleTestUnit ? false : Boolean(adsConfig?.testAdsEnabled);
  const allowTestFallback = Boolean(adsConfig?.rawTestMode || adsConfig?.testAdsEnabled);
  const skipAdEnabled = adsConfig?.skipAdEnabled !== false;
  const skipAdCycle = Math.max(2, Math.floor(adsConfig?.skipAdFrequency ?? 2));
  const skipDelaySeconds = Math.max(1, Math.floor(adsConfig?.skipAdDelaySeconds ?? 5));
  const isNative = isAndroidNative();

  const configSignature = useMemo(
    () =>
      `${enabled}|${adUnitPool.join(',')}|${skipPool.join(',')}|${testMode}|${allowTestFallback}|${frequency}|${skipAdEnabled}|${skipAdCycle}|${skipDelaySeconds}|${refreshEpoch}`,
    [
      enabled,
      adUnitPool,
      skipPool,
      testMode,
      allowTestFallback,
      frequency,
      skipAdEnabled,
      skipAdCycle,
      skipDelaySeconds,
      refreshEpoch,
    ],
  );

  // Reset and re-apply whenever backend Ad Unit ID, Test Mode, Frequency, or Feed Refresh changes
  useEffect(() => {
    generationRef.current += 1;
    inflightRef.current.clear();
    disposedNativeSlotsRef.current.clear();
    retiredSlotsRef.current.clear();
    passedSlotFloorRef.current = { foryou: -1, following: -1 };
    Object.values(retryTimersRef.current).forEach((timer) => clearTimeout(timer));
    retryTimersRef.current = {};
    resetAllAdSlotCountdowns();
    setLoadedSlots({});
    setFailedSlots({});
    if (isNative) {
      void ReelsNativeAd.destroyAll().catch(() => {});
    }
    return () => {
      Object.values(retryTimersRef.current).forEach((timer) => clearTimeout(timer));
      retryTimersRef.current = {};
    };
  }, [configSignature, isNative]);

  const scheduleFailedSlotRetry = useCallback((slotKey: string, gen: number) => {
    if (retiredSlotsRef.current.has(slotKey)) return;
    if (retryTimersRef.current[slotKey]) return;
    retryTimersRef.current[slotKey] = setTimeout(() => {
      delete retryTimersRef.current[slotKey];
      if (generationRef.current !== gen) return;
      if (retiredSlotsRef.current.has(slotKey)) return;
      setFailedSlots((prev) => {
        if (!prev[slotKey]) return prev;
        const next = { ...prev };
        delete next[slotKey];
        return next;
      });
    }, 10000);
  }, []);

  const preloadSlotKey = useCallback(
    async (slotKey: string, slotAdIndex: number, gen: number) => {
      if (!enabled || !adUnitId) return;
      if (inflightRef.current.has(slotKey)) return;
      if (retiredSlotsRef.current.has(slotKey)) return;
      inflightRef.current.add(slotKey);
      const tabMatch = slotKey.startsWith('following_') ? 'following' : 'foryou';
      const isAlreadyPassed = slotAdIndex <= passedSlotFloorRef.current[tabMatch];
      if (isAlreadyPassed) {
        retiredSlotsRef.current.add(slotKey);
        inflightRef.current.delete(slotKey);
        return;
      }
      const plan = resolveReelsSlotPlan(slotAdIndex, {
        adUnitId,
        regularUnitPool: regularPool,
        skipUnitPool: skipPool,
        allUnitPool: adUnitPool,
        refreshEpoch,
        skipAdEnabled,
        skipAdCycle,
      });
      const targetUnitId = plan.adUnitId;
      const isSlotGoogleTest = /^ca-app-pub-3940256099942544(\/|$)/.test(targetUnitId);
      const slotTestMode = targetUnitId && !isSlotGoogleTest ? false : testMode;
      try {
        const result = await ReelsNativeAd.preloadSlot({
          slotKey,
          adUnitId: targetUnitId,
          testMode: slotTestMode,
          allowTestFallback,
          adVariantIndex: slotAdIndex + refreshEpoch * 7,
        });
        if (generationRef.current !== gen) return;
        const resultTab = slotKey.startsWith('following_') ? 'following' : 'foryou';
        if (retiredSlotsRef.current.has(slotKey) || slotAdIndex <= passedSlotFloorRef.current[resultTab]) {
          retiredSlotsRef.current.add(slotKey);
          if (isNative) {
            void ReelsNativeAd.destroySlot({ slotKey }).catch(() => {});
          }
          setFailedSlots((prev) => (prev[slotKey] ? prev : { ...prev, [slotKey]: true }));
          return;
        }
        if (result?.loaded) {
          disposedNativeSlotsRef.current.delete(slotKey);
          if (retryTimersRef.current[slotKey]) {
            clearTimeout(retryTimersRef.current[slotKey]);
            delete retryTimersRef.current[slotKey];
          }
          setLoadedSlots((prev) => ({ ...prev, [slotKey]: result }));
          setFailedSlots((prev) => {
            if (!prev[slotKey]) return prev;
            const next = { ...prev };
            delete next[slotKey];
            return next;
          });
        } else {
          setFailedSlots((prev) => ({ ...prev, [slotKey]: true }));
          scheduleFailedSlotRetry(slotKey, gen);
        }
      } catch (err) {
        if (generationRef.current !== gen) return;
        console.warn('[ReelsNativeAd] preloadSlot failed:', slotKey, err);
        setFailedSlots((prev) => ({ ...prev, [slotKey]: true }));
        scheduleFailedSlotRetry(slotKey, gen);
      } finally {
        inflightRef.current.delete(slotKey);
      }
    },
    [
      enabled,
      adUnitId,
      regularPool,
      skipPool,
      adUnitPool,
      testMode,
      allowTestFallback,
      refreshEpoch,
      skipAdEnabled,
      skipAdCycle,
      scheduleFailedSlotRetry,
    ],
  );

  // Proactively preload upcoming Ad slots (always >= 2 ahead so Skip Ads are ready in advance)
  // and dispose old slots scrolled far past to protect RAM on 4GB Android phones.
  useEffect(() => {
    if (!enabled || !adUnitId) return;
    const gen = generationRef.current;
    const tabKey = activeTab ? 'following' : 'foryou';
    const count = activeTab ? followingCount : forYouCount;
    const totalPossibleAds = Math.floor(count / frequency);
    if (totalPossibleAds <= 0) return;

    const lookahead = Math.max(2, getDevicePerfProfile().nativeAdLookahead);
    const prefix = `${tabKey}_native_ad_${refreshEpoch}_`;
    // Walk exact blocks of real videos + already-inserted ads so an unloaded ad
    // is permanently retired the moment the user reaches or passes its slot index.
    let cursor = 0;
    let realVideosPassed = 0;
    let exactPassedFloor = passedSlotFloorRef.current[tabKey];
    let firstAheadAdIdx = 0;
    const retiredNow: string[] = [];

    for (let adIdx = 0; adIdx < totalPossibleAds; adIdx++) {
      const slotKey = `${prefix}${adIdx}`;
      const isInserted = Boolean(loadedSlots[slotKey]) && !failedSlots[slotKey];
      const adStartsAtVideo = (adIdx + 1) * frequency;
      const videosInBlock = adStartsAtVideo - realVideosPassed;
      const blockEndArrayIdx = cursor + videosInBlock;

      if (currentVideoIndex < blockEndArrayIdx) {
        firstAheadAdIdx = adIdx;
        break;
      }

      if (!isInserted) {
        if (adIdx > exactPassedFloor) {
          exactPassedFloor = adIdx;
        }
        if (!retiredSlotsRef.current.has(slotKey)) {
          retiredSlotsRef.current.add(slotKey);
          retiredNow.push(slotKey);
        }
        if (retryTimersRef.current[slotKey]) {
          clearTimeout(retryTimersRef.current[slotKey]);
          delete retryTimersRef.current[slotKey];
        }
      }

      cursor = blockEndArrayIdx + (isInserted ? 1 : 0);
      realVideosPassed = adStartsAtVideo;
      firstAheadAdIdx = adIdx + 1;
    }

    if (exactPassedFloor > passedSlotFloorRef.current[tabKey]) {
      passedSlotFloorRef.current[tabKey] = exactPassedFloor;
    }
    if (retiredNow.length > 0) {
      setFailedSlots((prev) => {
        const next = { ...prev };
        let changed = false;
        for (const rk of retiredNow) {
          if (!next[rk]) {
            next[rk] = true;
            changed = true;
          }
        }
        return changed ? next : prev;
      });
    }

    const currentApproxAdIdx = Math.max(0, firstAheadAdIdx);
    const startIdx = Math.max(0, currentApproxAdIdx);
    const endIdx = Math.min(totalPossibleAds - 1, currentApproxAdIdx + lookahead);

    for (let idx = startIdx; idx <= endIdx; idx++) {
      const slotKey = `${prefix}${idx}`;
      if (
        !retiredSlotsRef.current.has(slotKey) &&
        (!loadedSlots[slotKey] || disposedNativeSlotsRef.current.has(slotKey)) &&
        !failedSlots[slotKey] &&
        !inflightRef.current.has(slotKey)
      ) {
        void preloadSlotKey(slotKey, idx, gen);
      }
    }

    if (isNative) {
      // Release heavy Android native views far behind the user, WITHOUT removing from loadedSlots
      // so the FlatList item array never shrinks above currentVideoIndex and never jumps.
      const pruneBeforeIdx = currentApproxAdIdx - 6;
      if (pruneBeforeIdx > 0) {
        const prefix = `${tabKey}_native_ad_${refreshEpoch}_`;
        for (const sk of Object.keys(loadedSlots)) {
          if (!sk.startsWith(prefix)) continue;
          if (disposedNativeSlotsRef.current.has(sk)) continue;
          const idxNum = Number(sk.slice(prefix.length));
          if (Number.isFinite(idxNum) && idxNum < pruneBeforeIdx) {
            disposedNativeSlotsRef.current.add(sk);
            void ReelsNativeAd.destroySlot({ slotKey: sk }).catch(() => {});
          }
        }
      }
    }
  }, [
    enabled,
    adUnitId,
    activeTab,
    forYouCount,
    followingCount,
    frequency,
    currentVideoIndex,
    refreshEpoch,
    loadedSlots,
    failedSlots,
    isNative,
    preloadSlotKey,
  ]);

  const markSlotMissing = useCallback((slotKey: string) => {
    const cleanKey = String(slotKey || '').trim();
    if (!cleanKey) return;
    clearAdSlotCountdown(cleanKey);
    retiredSlotsRef.current.add(cleanKey);
    disposedNativeSlotsRef.current.delete(cleanKey);
    if (retryTimersRef.current[cleanKey]) {
      clearTimeout(retryTimersRef.current[cleanKey]);
      delete retryTimersRef.current[cleanKey];
    }
    setFailedSlots((prev) => (prev[cleanKey] ? prev : { ...prev, [cleanKey]: true }));
    setLoadedSlots((prev) => {
      if (!prev[cleanKey]) return prev;
      const next = { ...prev };
      delete next[cleanKey];
      return next;
    });
  }, []);

  return {
    enabled,
    frequency,
    adUnitId,
    adUnitIds: adUnitPool,
    regularUnitIds: regularPool,
    skipAdUnitIds: skipPool,
    skipAdEnabled,
    skipAdCycle,
    skipDelaySeconds,
    refreshEpoch,
    testMode,
    isNative,
    loadedSlots,
    failedSlots,
    markSlotMissing,
  };
};
