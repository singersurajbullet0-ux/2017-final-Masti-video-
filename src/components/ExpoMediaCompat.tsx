import Hls from 'hls.js';
import React, { forwardRef, useEffect, useImperativeHandle, useRef } from 'react';
import { StyleSheet, View } from 'react-native';
import {
  enqueueMediaCacheDownload,
  fetchHlsAssetWithCache,
  getCachedMediaUrlSync,
  markCachedBlobUrlMounted,
  markHlsStreamCached,
} from '../lib/videoCache';
import {
  evaluateNetworkQualityPolicy,
  getNetworkTelemetry,
  getSavedVideoPlaybackPositionMs,
  invalidateResolvedStreamUrl,
  isHlsStreamUrl,
  logVideoDebug,
  qualityToHeightPx,
  recordObservedBandwidthSample,
  recordPlaybackStallMetric,
  saveVideoPlaybackPositionMs,
  subscribeNetworkQualityChange,
  updatePlaybackBufferHealth,
} from '../lib/videoDelivery';
import {
  isRealInternetReachableSync,
  reportMediaNetworkOutcome,
  subscribeRealInternetReachability,
} from '../lib/networkState';
import { getDevicePerfProfile } from '../lib/devicePerformance';
import { MASTI_BASE_URL, buildMastiHeaders } from '../services/mastiApi';

const computeBufferedAheadSec = (el: HTMLVideoElement): number => {
  try {
    const cur = Number.isFinite(el.currentTime) ? el.currentTime : 0;
    const len = el.buffered?.length || 0;
    for (let i = 0; i < len; i++) {
      const start = el.buffered.start(i);
      const end = el.buffered.end(i);
      if (cur >= start - 0.5 && cur <= end) {
        return Math.max(0, end - cur);
      }
    }
  } catch {}
  return 0;
};

const inferHlsLevelHeight = (bitrate: number): number => {
  if (bitrate <= 0) return 480;
  if (bitrate <= 420_000) return 260;
  if (bitrate <= 850_000) return 360;
  if (bitrate <= 1_300_000) return 480;
  if (bitrate <= 2_800_000) return 720;
  return 1080;
};

const stripAdaptiveQueryParams = (rawUrl?: string | null): string => {
  const trimmed = String(rawUrl || '').trim();
  if (!trimmed) return '';
  const hashIdx = trimmed.indexOf('#');
  const hashPart = hashIdx >= 0 ? trimmed.slice(hashIdx) : '';
  const withoutHash = hashIdx >= 0 ? trimmed.slice(0, hashIdx) : trimmed;
  const qIdx = withoutHash.indexOf('?');
  if (qIdx < 0) return trimmed;
  const basePath = withoutHash.slice(0, qIdx);
  const query = withoutHash.slice(qIdx + 1);
  const kept = query
    .split('&')
    .filter((pair) => {
      if (!pair) return false;
      const eqIdx = pair.indexOf('=');
      const key = (eqIdx >= 0 ? pair.slice(0, eqIdx) : pair).trim().toLowerCase();
      return key !== 'networktype' && key !== 'downlinkmbps' && key !== 'datasaver';
    });
  return kept.length > 0 ? `${basePath}?${kept.join('&')}${hashPart}` : `${basePath}${hashPart}`;
};

const applyHlsPolicyCapping = (
  hls: Hls,
  videoId?: string,
  isInitialManifest = false,
  isInactivePreload = false,
  immediateSwitch = false,
) => {
  try {
    const levels = hls.levels;
    if (!Array.isArray(levels) || levels.length === 0) return;
    const policy = evaluateNetworkQualityPolicy(videoId);

    // Build level descriptors using explicit height or inferred height from bitrate
    const indexed = levels.map((lvl, idx) => {
      const rawHeight = Number(lvl?.height || 0);
      const bitrate = Number(lvl?.bitrate || 0);
      return {
        idx,
        height: rawHeight > 0 ? rawHeight : inferHlsLevelHeight(bitrate),
        bitrate,
      };
    });

    // Find max allowed level <= policy.maxHeightPx (when offline, allow any cached variant level to play)
    const isOfflinePolicy = policy.mode === 'offline' || !isRealInternetReachableSync();
    let capIdx = isOfflinePolicy ? Math.max(0, indexed.length - 1) : -1;
    let bestCapHeight = -1;
    if (!isOfflinePolicy) {
      for (const l of indexed) {
        const h = l.height;
        if (h <= policy.maxHeightPx + 24 && h >= bestCapHeight) {
          bestCapHeight = h;
          capIdx = l.idx;
        }
      }
    }
    if (capIdx < 0) {
      // Pick smallest available level
      capIdx = indexed.reduce((min, cur) =>
        (cur.height || cur.bitrate) < (min.height || min.bitrate) ? cur : min,
      indexed[0]).idx;
    }

    // Find ideal target level closest to policy.targetQuality height within <= policy.maxHeightPx
    const targetH = qualityToHeightPx(policy.targetQuality);

    let targetIdx = capIdx;
    let bestDiff = Infinity;
    for (const l of indexed) {
      const h = l.height;
      if (h > policy.maxHeightPx + 24) continue;
      const diff = Math.abs(h - targetH);
      if (diff < bestDiff) {
        bestDiff = diff;
        targetIdx = l.idx;
      }
    }

    hls.autoLevelCapping = capIdx;
    if (hls.config) {
      const devPerf = getDevicePerfProfile();
      // Never lock minAutoBitrate above available levels; allow hls.js ABR to step down smoothly on slow segments.
      hls.config.minAutoBitrate = 0;
      if (isInactivePreload) {
        hls.config.maxBufferLength = devPerf.hlsPreloadBufferLength;
        hls.config.maxMaxBufferLength = devPerf.hlsPreloadMaxBufferLength;
        hls.config.maxBufferSize = devPerf.hlsPreloadMaxBufferSize;
      } else if (policy.dataSaver || policy.mode === 'low_quality') {
        hls.config.maxBufferLength = Math.min(12, devPerf.hlsMaxBufferLength);
        hls.config.maxMaxBufferLength = Math.min(20, devPerf.hlsMaxMaxBufferLength);
        hls.config.maxBufferSize = Math.min(14 * 1000 * 1000, devPerf.hlsMaxBufferSize);
      } else {
        hls.config.maxBufferLength = devPerf.hlsMaxBufferLength;
        hls.config.maxMaxBufferLength = devPerf.hlsMaxMaxBufferLength;
        hls.config.maxBufferSize = devPerf.hlsMaxBufferSize;
      }
    }

    const shouldLockTarget =
      !isOfflinePolicy &&
      !policy.weak5GFallback &&
      (policy.mode === '5g' ||
        policy.mode === '4g' ||
        policy.mode === 'high_quality' ||
        (policy.mode === 'wifi' && !policy.dataSaver));

    if (isInitialManifest) {
      const lowestIdx = indexed.reduce((min, cur) =>
        (cur.height || cur.bitrate) < (min.height || min.bitrate) ? cur : min,
      indexed[0]).idx;
      const shouldStartLowest =
        policy.mode === '2g' ||
        policy.mode === '3g' ||
        policy.mode === '4g' ||
        policy.mode === 'low_quality' ||
        policy.dataSaver;
      let initialStartIdx = lowestIdx;
      if (!shouldStartLowest) {
        if (
          policy.networkGeneration === '5g' ||
          policy.mode === 'high_quality' ||
          (policy.networkGeneration === 'wifi' && !policy.weak5GFallback)
        ) {
          // 5G, High Quality & healthy Wi-Fi start straight at the policy target (720p on 5G!)
          initialStartIdx = targetIdx;
        } else {
          let fastIdx = lowestIdx;
          let bestFastDiff = Infinity;
          for (const l of indexed) {
            if (l.idx > capIdx && (l.height || 0) > policy.maxHeightPx + 24) continue;
            const h = l.height || 360;
            const diff = Math.abs(h - 360);
            if (diff < bestFastDiff) {
              bestFastDiff = diff;
              fastIdx = l.idx;
            }
          }
          initialStartIdx = fastIdx;
        }
      } else {
        initialStartIdx = targetIdx;
      }
      hls.startLevel = initialStartIdx;
      hls.loadLevel = initialStartIdx;
      hls.nextLoadLevel = shouldLockTarget ? targetIdx : -1;
      hls.nextLevel = shouldLockTarget ? targetIdx : -1;
    } else {
      const curLvl = hls.currentLevel;
      const curHeight = curLvl >= 0 && indexed[curLvl] ? indexed[curLvl].height : 0;
      const forceDown = curLvl > capIdx || (curHeight > 0 && curHeight > policy.maxHeightPx + 24);
      const needsLevelSwap = curLvl !== targetIdx || (curHeight > 0 && Math.abs(curHeight - targetH) > 24);
      if (immediateSwitch && needsLevelSwap) {
        // Live 4G <-> 5G switch: queue the new HLS level for the next segment boundary
        // without flushing the currently rendered decoder frame (prevents black flashes on Android WebView).
        hls.loadLevel = targetIdx;
        hls.nextLoadLevel = targetIdx;
        hls.nextLevel = targetIdx;
      } else if (forceDown || shouldLockTarget) {
        hls.nextLoadLevel = targetIdx;
        hls.nextLevel = targetIdx;
      } else {
        hls.nextLevel = -1;
      }
    }

    logVideoDebug(
      'playback',
      `HLS policy [${policy.mode}] -> target=${policy.targetQuality} (cap=${levels[capIdx]?.height || '?'}p, lvl=${targetIdx})`,
      { reason: policy.reason, autoLevelCapping: capIdx },
      videoId,
    );
  } catch {}
};

const BLACK_POSTER_DATA_URI =
  'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=';

const VIDEO_STYLE_VERSION = '3';
let videoStyleInjected = false;
const ensureWebVideoStyle = () => {
  if (videoStyleInjected || typeof document === 'undefined') return;
  const existingEl = document.getElementById('masti-expo-video-style');
  if (existingEl && existingEl.getAttribute('data-v') === VIDEO_STYLE_VERSION) {
    videoStyleInjected = true;
    return;
  }
  const styleEl = existingEl || document.createElement('style');
  styleEl.id = 'masti-expo-video-style';
  styleEl.setAttribute('data-v', VIDEO_STYLE_VERSION);
  styleEl.textContent = `
    video.masti-expo-video::-webkit-media-controls-overlay-play-button,
    video.masti-expo-video::-webkit-media-controls-start-playback-button {
      display: none !important;
      opacity: 0 !important;
      pointer-events: none !important;
      -webkit-appearance: none !important;
    }
    video.masti-expo-video:not([controls])::-webkit-media-controls {
      display: none !important;
    }
    @keyframes mastiAnimZoomOut {
      0% { transform: scale(1.42); }
      75% { transform: scale(1); }
      100% { transform: scale(1); }
    }
    @keyframes mastiAnimZoomIn {
      0% { transform: scale(1); }
      75% { transform: scale(1.38); }
      100% { transform: scale(1.38); }
    }
    @keyframes mastiAnimPulseZoom {
      0%, 100% { transform: scale(1); }
      50% { transform: scale(1.22); }
    }
    @keyframes mastiAnimBounce {
      0%, 100% { transform: scale(1) translateY(0px); }
      25% { transform: scale(1.18) translateY(-6px); }
      50% { transform: scale(1.04) translateY(3px); }
      75% { transform: scale(1.12) translateY(-2px); }
    }
    @keyframes mastiAnimShakeCam {
      0%, 100% { transform: scale(1.08) translate3d(0px, 0px, 0px) rotate(0deg); }
      20% { transform: scale(1.08) translate3d(-6px, 4px, 0px) rotate(-0.8deg); }
      40% { transform: scale(1.08) translate3d(6px, -4px, 0px) rotate(0.8deg); }
      60% { transform: scale(1.08) translate3d(-5px, -3px, 0px) rotate(-0.4deg); }
      80% { transform: scale(1.08) translate3d(5px, 5px, 0px) rotate(0.4deg); }
    }
    @keyframes mastiAnimKenBurns {
      0% { transform: scale(1.26) translate3d(-4%, -2%, 0px); }
      50% { transform: scale(1.06) translate3d(3%, 2%, 0px); }
      100% { transform: scale(1.26) translate3d(-4%, -2%, 0px); }
    }
    @keyframes mastiAnimSlideUp {
      0% { transform: scale(1.16) translateY(24px); opacity: 0.72; }
      65%, 100% { transform: scale(1) translateY(0px); opacity: 1; }
    }
    @keyframes mastiAnimSpinPop {
      0%, 100% { transform: scale(1.30) rotate(-4deg); }
      50% { transform: scale(1) rotate(0deg); }
    }
    video.masti-expo-video.masti-anim-zoom-out {
      animation: mastiAnimZoomOut 2.4s cubic-bezier(0.16, 1, 0.3, 1) infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-zoom-in {
      animation: mastiAnimZoomIn 2.4s cubic-bezier(0.16, 1, 0.3, 1) infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-pulse-zoom {
      animation: mastiAnimPulseZoom 1.5s ease-in-out infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-bounce {
      animation: mastiAnimBounce 1.4s ease-in-out infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-shake-cam {
      animation: mastiAnimShakeCam 0.55s linear infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-ken-burns {
      animation: mastiAnimKenBurns 5s ease-in-out infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-slide-up {
      animation: mastiAnimSlideUp 2.0s cubic-bezier(0.22, 1, 0.36, 1) infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-spin-pop {
      animation: mastiAnimSpinPop 2.4s ease-in-out infinite;
      transform-origin: center center;
      will-change: transform;
    }
    video.masti-expo-video.masti-anim-paused {
      animation-play-state: paused !important;
    }
  `;
  if (!existingEl) {
    document.head?.appendChild(styleEl);
  }
  videoStyleInjected = true;
};

const resolveVideoAnimationClass = (raw?: string): string => {
  if (!raw || raw === 'None') return '';
  if (raw.includes('mastiAnimZoomOut') || raw === 'Zoom Out') return 'masti-anim-zoom-out';
  if (raw.includes('mastiAnimZoomIn') || raw === 'Zoom In') return 'masti-anim-zoom-in';
  if (raw.includes('mastiAnimPulseZoom') || raw === 'Pulse Zoom') return 'masti-anim-pulse-zoom';
  if (raw.includes('mastiAnimBounce') || raw === 'Bounce') return 'masti-anim-bounce';
  if (raw.includes('mastiAnimShakeCam') || raw === 'Shake Cam') return 'masti-anim-shake-cam';
  if (raw.includes('mastiAnimKenBurns') || raw === 'Ken Burns') return 'masti-anim-ken-burns';
  if (raw.includes('mastiAnimSlideUp') || raw === 'Slide Up') return 'masti-anim-slide-up';
  if (raw.includes('mastiAnimSpinPop') || raw === 'Spin Pop') return 'masti-anim-spin-pop';
  return '';
};

// ── CacheStorage-backed HLS Loader (offline playback + 0-duplicate preload) ─
const createMastiHlsLoaderClass = (
  getMeta: () => { masterUri: string; videoId?: string },
) => {
  const BaseLoader = Hls.DefaultConfig.loader as any;
  return class MastiCachedHlsLoader extends BaseLoader {
    private _mastiAbort: AbortController | null = null;
    private _usingCacheBridge = false;
    private _destroyed = false;
    private _aborted = false;

    load(context: any, config: any, callbacks: any) {
      if (this._destroyed || !this.stats || !this.stats.loading) {
        return;
      }
      this._aborted = false;
      const url = String(context?.url || '');
      const hasRange = context?.rangeStart !== undefined || context?.rangeEnd !== undefined;
      const isRemoteOrApi = /^https?:\/\//i.test(url) || url.startsWith('/api/');

      if (hasRange || !isRemoteOrApi) {
        this._usingCacheBridge = false;
        super.load(context, config, callbacks);
        return;
      }

      this._usingCacheBridge = true;
      const abortCtrl = new AbortController();
      this._mastiAbort = abortCtrl;
      const startedAt = typeof performance !== 'undefined' ? performance.now() : Date.now();
      const isPlaylist =
        context?.type === 'manifest' ||
        context?.type === 'level' ||
        /\.m3u8(\?|$)/i.test(url);
      const { masterUri, videoId } = getMeta();

      void fetchHlsAssetWithCache({
        url,
        signal: abortCtrl.signal,
        headers: context?.headers,
        isPlaylist,
        videoId,
      })
        .then((res) => {
          if (this._destroyed || this._aborted || abortCtrl.signal.aborted || !this.stats?.loading) {
            return;
          }
          if (!res) {
            const offlineNow = !isRealInternetReachableSync();
            if (offlineNow) {
              callbacks?.onError?.({ code: 0, text: 'Offline' }, context, null, this.stats);
              return;
            }
            this._usingCacheBridge = false;
            super.load(context, config, callbacks);
            return;
          }

          let payload: string | ArrayBuffer = res.data;
          if (context?.responseType === 'arraybuffer' && typeof payload === 'string') {
            payload = new TextEncoder().encode(payload).buffer;
          } else if (context?.responseType !== 'arraybuffer' && payload instanceof ArrayBuffer) {
            payload = new TextDecoder().decode(payload);
          }

          const byteLen =
            typeof payload === 'string' ? payload.length : payload.byteLength;
          const now = typeof performance !== 'undefined' ? performance.now() : Date.now();
          if (this.stats) {
            this.stats.loaded = byteLen;
            this.stats.total = byteLen;
            this.stats.aborted = false;
            if (res.fromCache) {
              // Avoid feeding local CacheStorage read speeds into hls.js ABR (prevents fake 1000+ Mbps spikes to 720p/1080p)
              const estBps = Math.max(
                350_000,
                Math.min(2_500_000, Number(this.stats.bwEstimate) || 950_000),
              );
              const syntheticMs = Math.max(20, (byteLen * 8 * 1000) / estBps);
              this.stats.loading = {
                start: now - syntheticMs,
                first: now - syntheticMs * 0.85,
                end: now,
              };
            } else {
              const totalMs = Math.max(20, res.durationMs || now - startedAt);
              const ttfbMs = Math.max(1, Math.min(totalMs * 0.85, res.ttfbMs || totalMs * 0.35));
              this.stats.loading = {
                start: now - totalMs,
                first: now - totalMs + ttfbMs,
                end: now,
              };
            }
          }

          if (!isPlaylist && masterUri) {
            markHlsStreamCached(masterUri, videoId, byteLen);
          }

          callbacks?.onSuccess?.(
            { url, data: payload },
            this.stats,
            context,
            null,
          );
        })
        .catch(() => {
          if (this._destroyed || this._aborted || abortCtrl.signal.aborted || !this.stats?.loading) {
            return;
          }
          const offlineNow = !isRealInternetReachableSync();
          if (offlineNow) {
            callbacks?.onError?.({ code: 0, text: 'Offline' }, context, null, this.stats);
            return;
          }
          this._usingCacheBridge = false;
          super.load(context, config, callbacks);
        });
    }

    abort() {
      this._aborted = true;
      if (this._mastiAbort) {
        try {
          this._mastiAbort.abort();
        } catch {}
      }
      if (!this._usingCacheBridge && !this._destroyed) {
        super.abort?.();
      }
    }

    destroy() {
      this._destroyed = true;
      this._aborted = true;
      if (this._mastiAbort) {
        try {
          this._mastiAbort.abort();
        } catch {}
        this._mastiAbort = null;
      }
      super.destroy?.();
    }
  };
};

// ── Reusable HTMLVideoElement Pool (prevents WebView/Chrome decoder leaks) ─
const getMaxPooledVideoElements = () => getDevicePerfProfile().maxVideoPoolSize;
const videoElementPool: HTMLVideoElement[] = [];

const acquirePooledVideoElement = (): HTMLVideoElement => {
  const recycled = videoElementPool.pop();
  if (recycled) {
    return recycled;
  }
  const el = document.createElement('video');
  el.playsInline = true;
  el.setAttribute('playsinline', '');
  el.setAttribute('webkit-playsinline', '');
  el.disablePictureInPicture = true;
  el.setAttribute('controlsList', 'nodownload noplaybackrate noremoteplayback');
  return el;
};

const releasePooledVideoElement = (el: HTMLVideoElement | null) => {
  if (!el) return;
  try {
    el.pause();
    el.loop = false;
    el.muted = true;
    el.playbackRate = 1;
    el.defaultPlaybackRate = 1;
    el.autoplay = false;
    el.controls = false;
    el.className = '';
    el.srcObject = null;
    el.removeAttribute('src');
    el.removeAttribute('poster');
    el.preload = 'none';
    el.load(); // Aborts pending HTTP range requests and releases media decoder buffer
    if (el.parentNode) {
      el.parentNode.removeChild(el);
    }
  } catch {}
  if (videoElementPool.length < getMaxPooledVideoElements()) {
    videoElementPool.push(el);
  }
};

export const Video = forwardRef<any, any>((props, ref) => {
  const videoHostRef = useRef<HTMLDivElement | null>(null);
  const videoElRef = useRef<HTMLVideoElement | null>(null);
  const hlsRef = useRef<Hls | null>(null);
  const activeHlsUriRef = useRef<string>('');
  const hlsLoadActiveRef = useRef<boolean>(false);
  const pendingDeferredHlsUriRef = useRef<string>('');
  const hlsRecoveryCountRef = useRef<number>(0);
  const pendingHlsOnlineResumeRef = useRef<boolean>(false);
  const pendingNetworkResumeRef = useRef<boolean>(false);
  const freezeCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const hasFrozenFrameRef = useRef(false);
  const lastRetryKeyRef = useRef<number | undefined>(props.retryKey);
  const uri = typeof props.source === 'string' ? props.source : props.source?.uri;
  const fixingInfinityDurRef = useRef(false);
  const infinityCheckedUriRef = useRef<string>('');
  const unmountedRef = useRef(false);
  const autoMutedByPolicyRef = useRef(false);
  const isBufferingRef = useRef(false);
  const bufferingStartedAtRef = useRef<number>(0);
  const hasStartedPlayingRef = useRef(false);
  const firstFrameEmittedRef = useRef(false);
  const loadStartedAtRef = useRef<number>(0);
  const lastTimeUpdatePosRef = useRef<number>(0);
  const lastTimeUpdateAtRef = useRef<number>(0);
  const lastFreezeCaptureAtRef = useRef<number>(0);
  const lastStatusEmitAtRef = useRef<number>(0);
  const lastStatusEmittedStateRef = useRef<string>('');
  const lastStallRecoveryAtRef = useRef<number>(0);
  const lastVideoIdRef = useRef<string>(String(props.videoId || ''));
  const lastKnownPosSecRef = useRef<number>(0);
  const pendingSeamlessSwitchRef = useRef<{
    targetSec: number;
    wasPlaying: boolean;
    videoId: string;
    createdAt: number;
  } | null>(null);
  const codecWarningTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const isViewportVisibleRef = useRef(true);
  const isPageVisibleRef = useRef(
    typeof document === 'undefined' ? true : document.visibilityState === 'visible',
  );
  const latestPropsRef = useRef(props);
  latestPropsRef.current = props;
  const latestUriRef = useRef(uri);
  latestUriRef.current = uri;

  ensureWebVideoStyle();

  const destroyHlsInstance = () => {
    if (hlsRef.current) {
      try {
        hlsRef.current.destroy();
      } catch {}
      hlsRef.current = null;
    }
    activeHlsUriRef.current = '';
    hlsLoadActiveRef.current = false;
    pendingDeferredHlsUriRef.current = '';
    hlsRecoveryCountRef.current = 0;
    pendingHlsOnlineResumeRef.current = false;
  };

  const clearFreezeCanvas = () => {
    if (freezeCanvasRef.current && hasFrozenFrameRef.current) {
      freezeCanvasRef.current.style.opacity = '0';
      freezeCanvasRef.current.width = 0;
      freezeCanvasRef.current.height = 0;
      hasFrozenFrameRef.current = false;
    }
  };

  const captureLastFrame = (force = false) => {
    const el = videoElRef.current;
    const canvas = freezeCanvasRef.current;
    if (!el || !canvas || el.readyState < 2 || !el.videoWidth || !el.videoHeight) return;
    const now = Date.now();
    if (!force && hasFrozenFrameRef.current && now - lastFreezeCaptureAtRef.current < 450) {
      return;
    }
    lastFreezeCaptureAtRef.current = now;
    try {
      const rect = el.getBoundingClientRect();
      const scaleFactor = getDevicePerfProfile().isLowEnd ? 0.5 : 0.75;
      const targetW = Math.max(1, Math.round((rect.width || el.clientWidth || el.videoWidth) * scaleFactor));
      const targetH = Math.max(1, Math.round((rect.height || el.clientHeight || el.videoHeight) * scaleFactor));
      if (canvas.width !== targetW || canvas.height !== targetH) {
        canvas.width = targetW;
        canvas.height = targetH;
      }
      const ctx = canvas.getContext('2d');
      if (!ctx) return;
      const vw = el.videoWidth;
      const vh = el.videoHeight;
      const isContain = latestPropsRef.current.resizeMode === 'contain';
      const scale = isContain
        ? Math.min(targetW / vw, targetH / vh)
        : Math.max(targetW / vw, targetH / vh);
      const drawW = vw * scale;
      const drawH = vh * scale;
      const dx = (targetW - drawW) / 2;
      const dy = (targetH - drawH) / 2;
      ctx.clearRect(0, 0, targetW, targetH);
      ctx.drawImage(el, dx, dy, drawW, drawH);
      hasFrozenFrameRef.current = true;
      canvas.style.opacity = '1';
    } catch {}
  };

  const finishBufferingTracking = () => {
    if (bufferingStartedAtRef.current > 0) {
      const dur = Date.now() - bufferingStartedAtRef.current;
      bufferingStartedAtRef.current = 0;
      if (dur >= 600) {
        recordPlaybackStallMetric(
          String(latestPropsRef.current.videoId || latestUriRef.current || 'unknown'),
          dur,
        );
      }
    }
    isBufferingRef.current = false;
  };

  const startBufferingTracking = () => {
    if (!isBufferingRef.current) {
      isBufferingRef.current = true;
      bufferingStartedAtRef.current = Date.now();
    }
  };

  const emitStatusUpdate = (isBuffering = false) => {
    if (isBuffering) {
      startBufferingTracking();
    } else {
      finishBufferingTracking();
    }
    const el = videoElRef.current;
    const cb = latestPropsRef.current.onPlaybackStatusUpdate;
    if (!el || fixingInfinityDurRef.current) return;
    const durMs = Number.isFinite(el.duration) && el.duration > 0 ? el.duration * 1000 : 0;
    const posSec = Number.isFinite(el.currentTime) ? el.currentTime : 0;
    const posMs = posSec * 1000;
    if (posSec > 0.05 && !pendingSeamlessSwitchRef.current) {
      lastKnownPosSecRef.current = posSec;
    }
    const buffering = Boolean(
      isBuffering || (!el.paused && !el.ended && el.readyState < 3),
    );
    const bufferedAheadSec = computeBufferedAheadSec(el);
    if (latestPropsRef.current.shouldPlay && latestPropsRef.current.videoId) {
      updatePlaybackBufferHealth(
        String(latestPropsRef.current.videoId),
        bufferedAheadSec,
        buffering,
      );
    }
    if (!cb) return;
    const started = hasStartedPlayingRef.current || posMs > 20;
    if (started && !hasStartedPlayingRef.current) {
      hasStartedPlayingRef.current = true;
    }
    const isPlayingNow = !el.paused && !buffering && started;
    const stateSig = `${isPlayingNow ? 1 : 0}|${buffering ? 1 : 0}|${el.muted ? 1 : 0}`;
    const now = Date.now();
    if (
      stateSig === lastStatusEmittedStateRef.current &&
      now - lastStatusEmitAtRef.current < 90
    ) {
      return;
    }
    lastStatusEmittedStateRef.current = stateSig;
    lastStatusEmitAtRef.current = now;
    cb({
      isLoaded: true,
      isPlaying: isPlayingNow,
      durationMillis: durMs,
      positionMillis: posMs,
      isLooping: el.loop,
      isMuted: el.muted,
      isBuffering: buffering,
      bufferedAheadSec,
    });
  };

  const emitFirstFrameReady = (sourceTag: string) => {
    const el = videoElRef.current;
    if (!el || unmountedRef.current || fixingInfinityDurRef.current) return;
    if (el.readyState < 2 || el.videoWidth <= 0 || el.videoHeight <= 0) return;

    if (codecWarningTimerRef.current) {
      clearTimeout(codecWarningTimerRef.current);
      codecWarningTimerRef.current = null;
    }

    clearFreezeCanvas();

    if (!firstFrameEmittedRef.current) {
      firstFrameEmittedRef.current = true;
      const startupMs = loadStartedAtRef.current > 0 ? Date.now() - loadStartedAtRef.current : 0;
      logVideoDebug(
        'playback',
        `First frame rendered (${el.videoWidth}x${el.videoHeight}) via ${sourceTag} in ${startupMs}ms`,
        {
          startupMs,
          readyState: el.readyState,
          srcType: isHlsStreamUrl(latestUriRef.current)
            ? 'hls-abr'
            : latestUriRef.current?.startsWith('blob:')
              ? 'cache-blob'
              : 'stream',
        },
        latestPropsRef.current.videoId,
      );
      latestPropsRef.current.onFirstFrame?.();
    }
    latestPropsRef.current.onReadyForDisplay?.();
  };

  const refreshViewportVisibilityFallback = () => {
    if (isViewportVisibleRef.current) return true;
    const host = videoHostRef.current;
    if (!host || typeof window === 'undefined') return isViewportVisibleRef.current;
    try {
      const rect = host.getBoundingClientRect();
      if (rect.height > 0 && rect.bottom > 20 && rect.top < window.innerHeight - 20) {
        isViewportVisibleRef.current = true;
      }
    } catch {}
    return isViewportVisibleRef.current;
  };

  const canPlayNow = () => {
    if (
      !latestPropsRef.current.shouldPlay ||
      unmountedRef.current ||
      !latestUriRef.current ||
      !isPageVisibleRef.current
    ) {
      return false;
    }
    return refreshViewportVisibilityFallback();
  };

  const attemptAutoPlay = (el: HTMLVideoElement) => {
    const pProps = latestPropsRef.current;
    if (!canPlayNow()) return;
    if (!pProps.isMuted) {
      el.muted = false;
      el.volume =
        typeof pProps.volume === 'number'
          ? Math.max(0, Math.min(1, pProps.volume))
          : 1;
      autoMutedByPolicyRef.current = false;
    } else {
      el.muted = true;
    }
    const playPromise = el.play();
    if (playPromise !== undefined) {
      playPromise.catch((err: any) => {
        if (unmountedRef.current || videoElRef.current !== el) return;
        if (!canPlayNow()) return;
        if (err?.name === 'NotAllowedError' && !latestPropsRef.current.isMuted) {
          autoMutedByPolicyRef.current = true;
          el.muted = true;
          el.play().catch(() => {});
        }
      });
    }
  };

  const applyPlaybackRate = (el: HTMLVideoElement) => {
    const rateProp = latestPropsRef.current.playbackRate ?? latestPropsRef.current.rate;
    if (typeof rateProp === 'number' && Number.isFinite(rateProp) && rateProp > 0) {
      const rate = Math.max(0.25, Math.min(4, rateProp));
      el.defaultPlaybackRate = rate;
      if (Math.abs(el.playbackRate - rate) > 0.01) el.playbackRate = rate;
    }
  };

  const attachMediaUriToElement = (el: HTMLVideoElement, targetUri: string) => {
    loadStartedAtRef.current = Date.now();
    if (isHlsStreamUrl(targetUri)) {
      if (Hls.isSupported()) {
        const desiredPreload = targetUri.startsWith('blob:')
          ? 'auto'
          : (latestPropsRef.current.preload ?? (latestPropsRef.current.shouldPlay ? 'auto' : 'none'));
        const shouldPlayNow = Boolean(latestPropsRef.current.shouldPlay);
        const shouldStartDownloading = shouldPlayNow || desiredPreload === 'auto';

        // Do not download manifests or segments for off-screen preload='none' videos
        if (!shouldPlayNow && desiredPreload === 'none') {
          destroyHlsInstance();
          pendingDeferredHlsUriRef.current = targetUri;
          try {
            el.removeAttribute('src');
          } catch {}
          return;
        }

        destroyHlsInstance();
        pendingDeferredHlsUriRef.current = '';
        const net = getNetworkTelemetry();
        const policy = evaluateNetworkQualityPolicy(
          latestPropsRef.current.videoId ? String(latestPropsRef.current.videoId) : undefined,
        );
        // Use real measured MastiBase throughput if available; otherwise start conservatively (~950 Kbps)
        // so cold-start doesn't assume 15 Mbps and stall on heavy 720p segments.
        const estimatedBps = net.observedMbps
          ? Math.round(net.observedMbps * 1_000_000)
          : (policy.dataSaver || policy.mode === 'low_quality' || policy.mode === '2g' || policy.mode === '3g'
              ? 450_000
              : 950_000);

        const isInactivePreload = !shouldPlayNow;
        const devPerf = getDevicePerfProfile();
        const mastiLoaderClass = createMastiHlsLoaderClass(() => ({
          masterUri: activeHlsUriRef.current || targetUri,
          videoId: latestPropsRef.current.videoId ? String(latestPropsRef.current.videoId) : undefined,
        }));

        const activeMaxBufLen =
          policy.dataSaver || policy.mode === 'low_quality'
            ? Math.min(12, devPerf.hlsMaxBufferLength)
            : devPerf.hlsMaxBufferLength;
        const activeMaxMaxBufLen =
          policy.dataSaver || policy.mode === 'low_quality'
            ? Math.min(20, devPerf.hlsMaxMaxBufferLength)
            : devPerf.hlsMaxMaxBufferLength;
        const activeMaxBufSize =
          policy.dataSaver || policy.mode === 'low_quality'
            ? Math.min(14 * 1000 * 1000, devPerf.hlsMaxBufferSize)
            : devPerf.hlsMaxBufferSize;

        const isHdTargetMode =
          !policy.dataSaver &&
          !policy.weak5GFallback &&
          (policy.mode === '5g' || policy.mode === 'wifi' || policy.mode === 'high_quality');
        const hlsDefaultEstimateBps = isHdTargetMode
          ? Math.max(estimatedBps, 4_500_000)
          : Math.min(estimatedBps, 900_000);

        const hls = new Hls({
          enableWorker: true,
          autoStartLoad: shouldStartDownloading,
          lowLatencyMode: false,
          startLevel: -1,
          // Explicit applyHlsPolicyCapping handles level limits; player-size capping can wrongly downgrade preloaded/portrait reels
          capLevelToPlayerSize: false,
          testBandwidth: false,
          startFragPrefetch: shouldPlayNow,
          loader: mastiLoaderClass as any,
          maxBufferLength: isInactivePreload ? devPerf.hlsPreloadBufferLength : activeMaxBufLen,
          maxMaxBufferLength: isInactivePreload ? devPerf.hlsPreloadMaxBufferLength : activeMaxMaxBufLen,
          maxBufferSize: isInactivePreload ? devPerf.hlsPreloadMaxBufferSize : activeMaxBufSize,
          backBufferLength: devPerf.hlsBackBufferLength,
          maxBufferHole: 0.8,
          nudgeOffset: 0.2,
          nudgeMaxRetry: 8,
          highBufferWatchdogPeriod: 2,
          abrEwmaDefaultEstimate: hlsDefaultEstimateBps,
          abrEwmaFastVoD: isHdTargetMode ? 2.0 : 3.0,
          abrEwmaSlowVoD: isHdTargetMode ? 5.0 : 9.0,
          abrBandWidthFactor: isHdTargetMode ? 0.85 : 0.65,
          abrBandWidthUpFactor: isHdTargetMode ? 0.78 : 0.6,
          fragLoadPolicy: {
            default: {
              maxTimeToFirstByteMs: 12000,
              maxLoadTimeMs: 22000,
              timeoutRetry: { maxNumRetry: 3, retryDelayMs: 600, maxRetryDelayMs: 4000 },
              errorRetry: { maxNumRetry: 4, retryDelayMs: 600, maxRetryDelayMs: 5000 },
            },
          },
          manifestLoadPolicy: {
            default: {
              maxTimeToFirstByteMs: 10000,
              maxLoadTimeMs: 15000,
              timeoutRetry: { maxNumRetry: 3, retryDelayMs: 500, maxRetryDelayMs: 3000 },
              errorRetry: { maxNumRetry: 3, retryDelayMs: 500, maxRetryDelayMs: 4000 },
            },
          },
          xhrSetup: (xhr: XMLHttpRequest, reqUrl: string) => {
            // Public HLS & upload paths return Access-Control-Allow-Origin: * without auth;
            // skipping custom headers eliminates extra CORS OPTIONS preflights on every .m3u8/.ts segment!
            if (
              reqUrl &&
              (reqUrl.startsWith(MASTI_BASE_URL) || reqUrl.startsWith('/api/')) &&
              !/\/(uploads|api\/v1\/hls|api\/media\/hls)\//i.test(reqUrl) &&
              !/[?&]st=/i.test(reqUrl) &&
              !/\.(m3u8|ts)(\?|$)/i.test(reqUrl)
            ) {
              const authHdrs = buildMastiHeaders({}, false);
              if (authHdrs['Authorization']) xhr.setRequestHeader('Authorization', authHdrs['Authorization']);
              if (authHdrs['x-api-key']) xhr.setRequestHeader('x-api-key', authHdrs['x-api-key']);
              if (authHdrs['x-user-id']) xhr.setRequestHeader('x-user-id', authHdrs['x-user-id']);
            }
          },
        });
        hlsRef.current = hls;
        activeHlsUriRef.current = targetUri;
        hlsLoadActiveRef.current = shouldStartDownloading;
        hlsRecoveryCountRef.current = 0;

        try {
          el.removeAttribute('src');
        } catch {}

        hls.on(Hls.Events.MANIFEST_PARSED, () => {
          if (hlsRef.current !== hls || unmountedRef.current) return;
          applyHlsPolicyCapping(
            hls,
            latestPropsRef.current.videoId ? String(latestPropsRef.current.videoId) : undefined,
            true,
            !latestPropsRef.current.shouldPlay,
          );
          const pending = pendingSeamlessSwitchRef.current;
          const activeNow = Boolean(
            latestPropsRef.current.shouldPlay ||
              (latestPropsRef.current.preload ?? 'none') === 'auto',
          );
          if (activeNow) {
            hlsLoadActiveRef.current = true;
            if (pending && pending.targetSec > 0.05) {
              try {
                hls.startLoad(pending.targetSec);
              } catch {}
            } else if (!shouldStartDownloading) {
              try {
                hls.startLoad();
              } catch {}
            }
          }
        });

        let lastAppliedPolicyKey = '';
        hls.on(Hls.Events.FRAG_LOADED, () => {
          // Network bandwidth is already measured once inside fetchHlsAssetWithCache (skipping cache hits).
          if (hlsRef.current === hls && !unmountedRef.current) {
            const bufAhead = computeBufferedAheadSec(el);
            const curVideoId = String(latestPropsRef.current.videoId || '');
            updatePlaybackBufferHealth(curVideoId, bufAhead, false);
            const p = evaluateNetworkQualityPolicy(curVideoId || undefined);
            const pKey = `${p.mode}|${p.networkGeneration}|${p.targetQuality}|${p.dataSaver ? 1 : 0}|${p.maxHeightPx}|${latestPropsRef.current.shouldPlay ? 1 : 0}`;
            if (pKey !== lastAppliedPolicyKey) {
              const hadPrev = lastAppliedPolicyKey !== '';
              lastAppliedPolicyKey = pKey;
              applyHlsPolicyCapping(
                hls,
                curVideoId || undefined,
                false,
                !latestPropsRef.current.shouldPlay,
                hadPrev,
              );
            }
          }
        });

        hls.on(Hls.Events.LEVEL_SWITCHED, (_evt, data) => {
          const lvl = hls.levels?.[data.level];
          logVideoDebug(
            'playback',
            `HLS ABR switched to ${lvl?.height ? `${lvl.height}p` : `level ${data.level}`}`,
            { bitrate: lvl?.bitrate, width: lvl?.width, height: lvl?.height },
            latestPropsRef.current.videoId,
          );
        });

        hls.on(Hls.Events.ERROR, (_evt, data) => {
          if (!data?.fatal || unmountedRef.current || hlsRef.current !== hls) return;
          if (data.type === Hls.ErrorTypes.NETWORK_ERROR) {
            reportMediaNetworkOutcome(false);
          }
          const offlineNow = !isRealInternetReachableSync();
          if (data.type === Hls.ErrorTypes.NETWORK_ERROR && offlineNow) {
            pendingHlsOnlineResumeRef.current = true;
            const bufAhead = computeBufferedAheadSec(el);
            if (bufAhead > 0.35) {
              // Keep playing remaining buffered video smoothly while offline
              return;
            }
            if (el.buffered && el.buffered.length > 0) {
              const bufStart = el.buffered.start(0);
              const bufEnd = el.buffered.end(el.buffered.length - 1);
              if (bufEnd - bufStart > 0.45) {
                try {
                  el.currentTime = bufStart;
                  if (latestPropsRef.current.shouldPlay) {
                    void el.play().catch(() => {});
                  }
                  return;
                } catch {}
              }
            }
          }
          if (!offlineNow && hlsRecoveryCountRef.current < 3) {
            hlsRecoveryCountRef.current += 1;
            if (data.type === Hls.ErrorTypes.NETWORK_ERROR) {
              hlsLoadActiveRef.current = true;
              hls.startLoad();
              return;
            }
            if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
              hls.recoverMediaError();
              return;
            }
          }
          logVideoDebug(
            'player_error',
            `HLS fatal error (${data.type}): ${data.details}`,
            { uri: targetUri, details: data.details },
            latestPropsRef.current.videoId,
          );
          if (offlineNow) {
            // Preserve HLS recovery state so reconnect resumes smoothly
            pendingHlsOnlineResumeRef.current = true;
          }
          destroyHlsInstance();
          latestPropsRef.current.onError?.({
            code: 'HLS_FATAL_ERROR',
            message: String(data.details || 'HLS stream failed'),
            uri: targetUri,
          });
        });

        hls.on(Hls.Events.MEDIA_ATTACHED, () => {
          if (hlsRef.current === hls && !unmountedRef.current) {
            hls.loadSource(targetUri);
          }
        });
        hls.attachMedia(el);
        return;
      }

      if (el.canPlayType && el.canPlayType('application/vnd.apple.mpegurl')) {
        destroyHlsInstance();
        el.setAttribute('src', targetUri);
        el.load();
        return;
      }

      destroyHlsInstance();
      latestPropsRef.current.onError?.({
        code: 'HLS_UNSUPPORTED',
        message: 'HLS not supported on this browser',
        uri: targetUri,
      });
      return;
    }

    destroyHlsInstance();
    el.setAttribute('src', targetUri);
    el.load();
  };

  // Acquire pooled <video> element once per mount and enforce automatic visibility pause
  useEffect(() => {
    unmountedRef.current = false;
    const host = videoHostRef.current;
    if (!host || typeof document === 'undefined') {
      return () => {
        unmountedRef.current = true;
      };
    }

    const el = acquirePooledVideoElement();
    videoElRef.current = el;

    el.style.position = 'relative';
    el.style.zIndex = '1';
    el.style.width = '100%';
    el.style.height = '100%';
    el.style.display = 'block';
    el.style.backgroundColor = 'transparent';
    el.style.pointerEvents = latestPropsRef.current.useNativeControls ? 'auto' : 'none';

    host.appendChild(el);

    const resolveInfinityDurationIfNeeded = () => {
      if (fixingInfinityDurRef.current) return;
      const curUri = latestUriRef.current || '';
      if (!curUri || infinityCheckedUriRef.current === curUri) return;
      if (el.duration === Infinity && !hlsRef.current) {
        infinityCheckedUriRef.current = curUri;
        if (canPlayNow() && el.readyState >= 2 && el.videoWidth > 0) {
          emitFirstFrameReady('infinity-precheck');
        }
        fixingInfinityDurRef.current = true;
        const wasPlaying = !el.paused;
        let done = false;
        const finishFix = () => {
          if (done) return;
          done = true;
          clearTimeout(safetyTimer);
          el.removeEventListener('timeupdate', finishFix);
          el.removeEventListener('seeked', finishFix);
          try {
            if (el.currentTime > 0.05) el.currentTime = 0;
          } catch {}
          fixingInfinityDurRef.current = false;
          if (wasPlaying || canPlayNow()) {
            attemptAutoPlay(el);
          }
          if (el.readyState >= 2 && el.videoWidth > 0) {
            emitFirstFrameReady('infinity-resolved');
          }
          emitStatusUpdate(false);
        };
        const safetyTimer = setTimeout(finishFix, 260);
        el.addEventListener('timeupdate', finishFix, { once: true });
        el.addEventListener('seeked', finishFix, { once: true });
        try {
          el.currentTime = 1e101;
        } catch {
          finishFix();
        }
      }
    };

    const scheduleCodecZeroDimensionCheck = () => {
      if (codecWarningTimerRef.current) clearTimeout(codecWarningTimerRef.current);
      codecWarningTimerRef.current = setTimeout(() => {
        codecWarningTimerRef.current = null;
        if (unmountedRef.current || videoElRef.current !== el) return;
        const currentUri = latestUriRef.current;
        if (!currentUri) return;
        if (el.readyState >= 2 && (el.videoWidth === 0 || el.videoHeight === 0)) {
          logVideoDebug(
            'player_error',
            'Video decoded 0x0 frames (unsupported codec)',
            { uri: currentUri, readyState: el.readyState, currentTime: el.currentTime },
            latestPropsRef.current.videoId,
          );
          latestPropsRef.current.onError?.({
            code: 'MEDIA_CODEC_UNSUPPORTED',
            message: 'Video track has 0x0 dimensions (unsupported codec)',
            uri: currentUri,
          });
        }
      }, 350);
    };

    const applyPendingSeamlessSeekIfAny = () => {
      const pending = pendingSeamlessSwitchRef.current;
      if (!pending || el.readyState < 1) return;
      const curVid = String(latestPropsRef.current.videoId || '');
      if (pending.videoId && curVid && pending.videoId !== curVid) {
        pendingSeamlessSwitchRef.current = null;
        return;
      }
      const dur = Number.isFinite(el.duration) && el.duration > 0 ? el.duration : 0;
      const rawTarget = dur > 0 && pending.targetSec >= dur - 0.35 ? 0 : pending.targetSec;
      const maxSec = dur > 0 ? Math.max(0, dur - 0.1) : rawTarget;
      const targetSec = Math.max(0, Math.min(rawTarget, maxSec));
      if (Math.abs(el.currentTime - targetSec) > 0.22) {
        try {
          el.currentTime = targetSec;
        } catch {}
      } else {
        pendingSeamlessSwitchRef.current = null;
      }
      if (pending.wasPlaying && canPlayNow() && el.paused) {
        attemptAutoPlay(el);
      }
    };

    const onLoadStart = () => {
      loadStartedAtRef.current = Date.now();
      if (!pendingSeamlessSwitchRef.current) {
        firstFrameEmittedRef.current = false;
        hasStartedPlayingRef.current = false;
        lastTimeUpdatePosRef.current = 0;
      }
      lastTimeUpdateAtRef.current = Date.now();
      startBufferingTracking();
      latestPropsRef.current.onLoadStart?.();
    };

    const onLoadedMetadata = () => {
      applyPlaybackRate(el);
      applyPendingSeamlessSeekIfAny();
      resolveInfinityDurationIfNeeded();
      if (el.videoWidth === 0 || el.videoHeight === 0) {
        scheduleCodecZeroDimensionCheck();
      }
      if (!fixingInfinityDurRef.current) {
        emitStatusUpdate(el.readyState < 3);
      }
    };

    const onLoadedData = () => {
      applyPlaybackRate(el);
      applyPendingSeamlessSeekIfAny();
      resolveInfinityDurationIfNeeded();
      if (el.videoWidth > 0 && el.videoHeight > 0) {
        if (typeof (el as any).requestVideoFrameCallback === 'function') {
          try {
            (el as any).requestVideoFrameCallback(() => {
              emitFirstFrameReady('rvfc-loadeddata');
            });
          } catch {
            emitFirstFrameReady('loadeddata');
          }
        } else {
          emitFirstFrameReady('loadeddata');
        }
      } else {
        scheduleCodecZeroDimensionCheck();
      }
      if (canPlayNow() && el.paused) {
        attemptAutoPlay(el);
      }
    };

    const onCanPlay = () => {
      applyPlaybackRate(el);
      applyPendingSeamlessSeekIfAny();
      resolveInfinityDurationIfNeeded();
      if (el.readyState >= 2 && el.videoWidth > 0) {
        emitFirstFrameReady('canplay');
      }
      if (canPlayNow() && el.paused) {
        attemptAutoPlay(el);
      }
      if (fixingInfinityDurRef.current) return;
      const pProps = latestPropsRef.current;
      if (pProps.onLoad) {
        const durMs = Number.isFinite(el.duration) && el.duration > 0 ? el.duration * 1000 : 0;
        const posMs = Number.isFinite(el.currentTime) ? el.currentTime * 1000 : 0;
        pProps.onLoad({
          isLoaded: true,
          isPlaying: !el.paused,
          durationMillis: durMs,
          positionMillis: posMs,
          isLooping: el.loop,
          isMuted: el.muted,
        });
      }
      emitStatusUpdate(false);
    };

    const onCanPlayThrough = () => {
      emitFirstFrameReady('canplaythrough');
      emitStatusUpdate(false);
    };

    const onPlay = () => {
      if (!isPageVisibleRef.current || !isViewportVisibleRef.current) {
        el.pause();
        return;
      }
      applyPlaybackRate(el);
      emitStatusUpdate(Boolean(el.readyState < 3 && !hasStartedPlayingRef.current));
    };

    const onPlaying = () => {
      if (!isPageVisibleRef.current || !isViewportVisibleRef.current) {
        el.pause();
        return;
      }
      if (pendingSeamlessSwitchRef.current) {
        const target = pendingSeamlessSwitchRef.current.targetSec;
        if (Math.abs((el.currentTime || 0) - target) <= 1.0) {
          pendingSeamlessSwitchRef.current = null;
        } else {
          applyPendingSeamlessSeekIfAny();
        }
      }
      hasStartedPlayingRef.current = true;
      lastTimeUpdateAtRef.current = Date.now();
      applyPlaybackRate(el);
      const playingUri = latestUriRef.current;
      if (
        playingUri &&
        /^https?:\/\//i.test(playingUri) &&
        !isHlsStreamUrl(playingUri) &&
        isRealInternetReachableSync()
      ) {
        enqueueMediaCacheDownload({
          url: playingUri,
          videoId: latestPropsRef.current.videoId ? String(latestPropsRef.current.videoId) : undefined,
          kind: 'video',
          priority: 0,
        });
      }
      if (el.videoWidth > 0 && el.videoHeight > 0) {
        emitFirstFrameReady('playing');
      } else {
        scheduleCodecZeroDimensionCheck();
      }
      emitStatusUpdate(false);
    };

    const persistPositionIfEnabled = (posSec: number) => {
      if (
        latestPropsRef.current.preservePlaybackPosition &&
        latestPropsRef.current.videoId &&
        Number.isFinite(posSec) &&
        posSec > 0.1 &&
        !pendingSeamlessSwitchRef.current
      ) {
        saveVideoPlaybackPositionMs(String(latestPropsRef.current.videoId), posSec * 1000);
      }
    };

    const onTimeUpdate = () => {
      applyPlaybackRate(el);
      const pos = Number.isFinite(el.currentTime) ? el.currentTime : 0;
      const advanced = Math.abs(pos - lastTimeUpdatePosRef.current) > 0.015;
      if (advanced) {
        lastTimeUpdatePosRef.current = pos;
        lastTimeUpdateAtRef.current = Date.now();
      }
      if (pos > 0.05 && !pendingSeamlessSwitchRef.current) {
        lastKnownPosSecRef.current = pos;
        persistPositionIfEnabled(pos);
      }
      if (pos > 0.02) {
        hasStartedPlayingRef.current = true;
        if (el.videoWidth > 0 && el.videoHeight > 0) {
          emitFirstFrameReady('timeupdate');
        }
      }
      emitStatusUpdate(false);
    };

    const onDurationChange = () => emitStatusUpdate(false);
    const onSeeked = () => {
      if (pendingSeamlessSwitchRef.current) {
        const target = pendingSeamlessSwitchRef.current.targetSec;
        if (Math.abs((el.currentTime || 0) - target) <= 1.0) {
          pendingSeamlessSwitchRef.current = null;
          if (canPlayNow() && el.paused) {
            attemptAutoPlay(el);
          }
        }
      }
      emitStatusUpdate(false);
    };

    const onPause = () => {
      const pos = Number.isFinite(el.currentTime) ? el.currentTime : 0;
      persistPositionIfEnabled(pos > 0.05 ? pos : lastKnownPosSecRef.current);
      if (latestPropsRef.current.shouldPlay === false || !isViewportVisibleRef.current || !isPageVisibleRef.current) {
        captureLastFrame();
      }
      emitStatusUpdate(false);
    };

    const isLocalBlobPlayback = () =>
      Boolean(
        latestUriRef.current?.startsWith('blob:') ||
          el.currentSrc?.startsWith('blob:') ||
          el.src?.startsWith('blob:'),
      );

    const onWaiting = () => {
      const pos = Number.isFinite(el.currentTime) ? el.currentTime : 0;
      persistPositionIfEnabled(pos > 0.05 ? pos : lastKnownPosSecRef.current);
      if (isLocalBlobPlayback()) {
        return;
      }
      if (!isRealInternetReachableSync()) {
        pendingNetworkResumeRef.current = true;
      }
      if (!el.paused && !el.ended && el.readyState < 3) {
        if (el.readyState < 2) {
          captureLastFrame();
        }
        emitStatusUpdate(true);
      }
    };

    const onStalled = () => {
      const pos = Number.isFinite(el.currentTime) ? el.currentTime : 0;
      persistPositionIfEnabled(pos > 0.05 ? pos : lastKnownPosSecRef.current);
      if (isLocalBlobPlayback() || el.readyState >= 3) {
        return;
      }
      if (!isRealInternetReachableSync()) {
        pendingNetworkResumeRef.current = true;
      }
      if (!el.paused && !el.ended) {
        if (el.readyState < 2) {
          captureLastFrame();
        }
        emitStatusUpdate(true);
      }
    };

    const onEnded = () => {
      finishBufferingTracking();
      const cb = latestPropsRef.current.onPlaybackStatusUpdate;
      if (!cb) return;
      const durMs = Number.isFinite(el.duration) && el.duration > 0 ? el.duration * 1000 : 0;
      cb({
        isLoaded: true,
        isPlaying: false,
        didJustFinish: true,
        durationMillis: durMs,
        positionMillis: durMs,
        isLooping: el.loop,
        isMuted: el.muted,
      });
    };

    const onError = (e: Event) => {
      captureLastFrame();
      finishBufferingTracking();
      const currentUri = latestUriRef.current;
      if (unmountedRef.current || !currentUri) return;
      if (!el.getAttribute('src') && !hlsRef.current) return;
      const errCode = el.error?.code ?? 0;
      if (errCode === 1) return;
      if (errCode === 2 || (errCode === 4 && el.readyState < 2)) {
        reportMediaNetworkOutcome(false);
      }
      if (!isRealInternetReachableSync()) {
        pendingNetworkResumeRef.current = true;
      }
      const errMsg = el.error?.message || `MediaError code ${errCode}`;
      invalidateResolvedStreamUrl(currentUri);
      logVideoDebug(
        'player_error',
        `Player error (code=${errCode}): ${errMsg}`,
        {
          uri: currentUri,
          code: errCode,
          networkState: el.networkState,
          readyState: el.readyState,
        },
        latestPropsRef.current.videoId,
      );
      latestPropsRef.current.onError?.(e);
    };

    // Automatic pause when browser tab / app hidden or container scrolls/hides out of view
    const handleDocumentVisibility = () => {
      const visible = document.visibilityState === 'visible';
      isPageVisibleRef.current = visible;
      if (!visible) {
        if (!el.paused) el.pause();
      } else if (canPlayNow() && el.paused) {
        attemptAutoPlay(el);
      }
    };
    const handlePageHide = () => {
      isPageVisibleRef.current = false;
      if (!el.paused) el.pause();
    };
    document.addEventListener('visibilitychange', handleDocumentVisibility);
    if (typeof window !== 'undefined') {
      window.addEventListener('pagehide', handlePageHide);
    }

    let io: IntersectionObserver | null = null;
    if (typeof IntersectionObserver !== 'undefined') {
      io = new IntersectionObserver(
        (entries) => {
          const entry = entries[0];
          if (!entry) return;
          const visibleNow = entry.isIntersecting && entry.intersectionRatio >= 0.2;
          isViewportVisibleRef.current = visibleNow;
          if (!visibleNow) {
            if (!el.paused) el.pause();
          } else if (canPlayNow() && el.paused) {
            attemptAutoPlay(el);
          }
        },
        { threshold: [0, 0.2, 0.5] },
      );
      io.observe(host);
    }

    const unsubNetworkPolicy = subscribeNetworkQualityChange((reason) => {
      if (unmountedRef.current) return;
      if (hlsRef.current) {
        const shouldSwitchNow =
          reason === 'network_change' ||
          reason === 'data_saver' ||
          reason === 'quality_mode' ||
          reason === 'throughput' ||
          reason === 'stall' ||
          reason === 'buffer_health';
        applyHlsPolicyCapping(
          hlsRef.current,
          latestPropsRef.current.videoId ? String(latestPropsRef.current.videoId) : undefined,
          false,
          !latestPropsRef.current.shouldPlay,
          shouldSwitchNow,
        );
      }
    });

    const handleNetworkOnline = () => {
      if (unmountedRef.current || videoElRef.current !== el) return;
      const curUri = latestUriRef.current;
      if (!curUri) return;
      const curVid = String(latestPropsRef.current.videoId || '');
      const savedSec =
        latestPropsRef.current.preservePlaybackPosition && curVid
          ? getSavedVideoPlaybackPositionMs(curVid) / 1000
          : 0;
      const resumeSec = Math.max(
        Number.isFinite(el.currentTime) ? el.currentTime : 0,
        lastKnownPosSecRef.current || 0,
        savedSec,
      );

      if (hlsRef.current && isHlsStreamUrl(curUri)) {
        const shouldResumeLoad =
          pendingHlsOnlineResumeRef.current ||
          hlsLoadActiveRef.current ||
          Boolean(latestPropsRef.current.shouldPlay);
        if (shouldResumeLoad) {
          pendingHlsOnlineResumeRef.current = false;
          hlsRecoveryCountRef.current = 0;
          hlsLoadActiveRef.current = true;
          try {
            hlsRef.current.startLoad(resumeSec > 0.05 ? resumeSec : -1);
          } catch {}
          if (canPlayNow() && el.paused) {
            attemptAutoPlay(el);
          }
        }
        return;
      }

      const needsReattach =
        pendingNetworkResumeRef.current ||
        pendingHlsOnlineResumeRef.current ||
        Boolean(el.error) ||
        el.networkState === 3 ||
        (isHlsStreamUrl(curUri) && !hlsRef.current) ||
        (canPlayNow() && el.readyState < 3 && computeBufferedAheadSec(el) < 0.5);

      if (needsReattach) {
        pendingNetworkResumeRef.current = false;
        pendingHlsOnlineResumeRef.current = false;
        if (resumeSec > 0.05) {
          pendingSeamlessSwitchRef.current = {
            targetSec: resumeSec,
            wasPlaying: Boolean(latestPropsRef.current.shouldPlay),
            videoId: curVid,
            createdAt: Date.now(),
          };
        }
        if (el.error || el.networkState === 3 || (isHlsStreamUrl(curUri) && !hlsRef.current)) {
          attachMediaUriToElement(el, curUri);
        }
        if (canPlayNow()) {
          attemptAutoPlay(el);
        }
      }
    };
    if (typeof window !== 'undefined') {
      window.addEventListener('online', handleNetworkOnline);
    }
    const unsubReachability = subscribeRealInternetReachability((reachable) => {
      if (reachable) {
        handleNetworkOnline();
      } else {
        pendingNetworkResumeRef.current = true;
        if (hlsRef.current) {
          pendingHlsOnlineResumeRef.current = true;
        }
      }
    });

    el.addEventListener('loadstart', onLoadStart);
    el.addEventListener('loadedmetadata', onLoadedMetadata);
    el.addEventListener('loadeddata', onLoadedData);
    el.addEventListener('canplay', onCanPlay);
    el.addEventListener('canplaythrough', onCanPlayThrough);
    el.addEventListener('play', onPlay);
    el.addEventListener('playing', onPlaying);
    el.addEventListener('timeupdate', onTimeUpdate);
    el.addEventListener('durationchange', onDurationChange);
    el.addEventListener('seeked', onSeeked);
    el.addEventListener('pause', onPause);
    el.addEventListener('waiting', onWaiting);
    el.addEventListener('stalled', onStalled);
    el.addEventListener('ended', onEnded);
    el.addEventListener('error', onError);

    return () => {
      unmountedRef.current = true;
      if (
        latestPropsRef.current.preservePlaybackPosition &&
        latestPropsRef.current.videoId
      ) {
        const finalPos = Math.max(
          Number.isFinite(el.currentTime) ? el.currentTime : 0,
          lastKnownPosSecRef.current || 0,
        );
        if (finalPos > 0.1) {
          saveVideoPlaybackPositionMs(String(latestPropsRef.current.videoId), finalPos * 1000);
        }
      }
      unsubNetworkPolicy();
      unsubReachability();
      if (codecWarningTimerRef.current) {
        clearTimeout(codecWarningTimerRef.current);
        codecWarningTimerRef.current = null;
      }
      document.removeEventListener('visibilitychange', handleDocumentVisibility);
      if (typeof window !== 'undefined') {
        window.removeEventListener('pagehide', handlePageHide);
        window.removeEventListener('online', handleNetworkOnline);
      }
      io?.disconnect();
      clearFreezeCanvas();
      destroyHlsInstance();
      el.removeEventListener('loadstart', onLoadStart);
      el.removeEventListener('loadedmetadata', onLoadedMetadata);
      el.removeEventListener('loadeddata', onLoadedData);
      el.removeEventListener('canplay', onCanPlay);
      el.removeEventListener('canplaythrough', onCanPlayThrough);
      el.removeEventListener('play', onPlay);
      el.removeEventListener('playing', onPlaying);
      el.removeEventListener('timeupdate', onTimeUpdate);
      el.removeEventListener('durationchange', onDurationChange);
      el.removeEventListener('seeked', onSeeked);
      el.removeEventListener('pause', onPause);
      el.removeEventListener('waiting', onWaiting);
      el.removeEventListener('stalled', onStalled);
      el.removeEventListener('ended', onEnded);
      el.removeEventListener('error', onError);
      videoElRef.current = null;
      releasePooledVideoElement(el);
    };
  }, []);

  useEffect(() => {
    if (!uri || !uri.startsWith('blob:')) return;
    markCachedBlobUrlMounted(uri, true);
    return () => {
      markCachedBlobUrlMounted(uri, false);
    };
  }, [uri]);

  // Sync visual attributes onto the pooled <video> element
  useEffect(() => {
    const el = videoElRef.current;
    if (!el) return;
    const objectFit = props.resizeMode === 'contain' ? 'contain' : 'cover';
    el.style.objectFit = objectFit;

    const animClass = resolveVideoAnimationClass(props.videoAnimation);
    el.className = [
      'masti-expo-video',
      animClass,
      animClass && props.shouldPlay === false ? 'masti-anim-paused' : '',
    ]
      .filter(Boolean)
      .join(' ');

    const posterUri = props.posterSource?.uri || BLACK_POSTER_DATA_URI;
    if (el.getAttribute('poster') !== posterUri) {
      el.setAttribute('poster', posterUri);
    }

    const desiredPreload = uri?.startsWith('blob:')
      ? 'auto'
      : (props.preload ?? (props.shouldPlay ? 'auto' : 'none'));
    if (el.preload !== desiredPreload) {
      el.preload = desiredPreload;
    }

    el.controls = Boolean(props.useNativeControls);
    el.style.pointerEvents = props.useNativeControls ? 'auto' : 'none';
    el.loop = Boolean(props.isLooping);
  }, [
    props.resizeMode,
    props.videoAnimation,
    props.shouldPlay,
    props.posterSource?.uri,
    props.preload,
    props.useNativeControls,
    props.isLooping,
    uri,
  ]);

  // Update src / HLS pipeline when uri changes (with seamless position retention on quality switches)
  useEffect(() => {
    fixingInfinityDurRef.current = false;
    finishBufferingTracking();
    if (codecWarningTimerRef.current) {
      clearTimeout(codecWarningTimerRef.current);
      codecWarningTimerRef.current = null;
    }

    const el = videoElRef.current;
    const curVideoId = String(props.videoId || '');
    const prevVideoId = lastVideoIdRef.current;
    const isSameVideoId = Boolean(curVideoId && prevVideoId && curVideoId === prevVideoId);
    const currentPosSec = el && Number.isFinite(el.currentTime) ? el.currentTime : 0;
    const storedPosSec =
      props.preservePlaybackPosition && curVideoId && typeof props.positionMillis !== 'number'
        ? getSavedVideoPlaybackPositionMs(curVideoId) / 1000
        : 0;
    const resumeTargetSec = Math.max(currentPosSec, lastKnownPosSecRef.current || 0, storedPosSec);
    const isSameVideoSwitch = Boolean(
      isSameVideoId &&
        uri &&
        (resumeTargetSec > 0.05 || hasStartedPlayingRef.current || firstFrameEmittedRef.current),
    );
    lastVideoIdRef.current = curVideoId;

    if (!isSameVideoSwitch) {
      hasStartedPlayingRef.current = false;
      firstFrameEmittedRef.current = false;
      lastKnownPosSecRef.current = storedPosSec > 0.35 ? storedPosSec : 0;
      pendingSeamlessSwitchRef.current =
        storedPosSec > 0.35 && curVideoId
          ? {
              targetSec: storedPosSec,
              wasPlaying: Boolean(latestPropsRef.current.shouldPlay),
              videoId: curVideoId,
              createdAt: Date.now(),
            }
          : null;
    }

    if (!el) return;

    if (!uri) {
      clearFreezeCanvas();
      destroyHlsInstance();
      pendingSeamlessSwitchRef.current = null;
      if (el.getAttribute('src')) {
        try {
          el.pause();
          el.removeAttribute('src');
          el.load();
        } catch {}
      }
      return;
    }

    const uriKey = isHlsStreamUrl(uri) ? stripAdaptiveQueryParams(uri) : uri;
    const activeHlsKey = activeHlsUriRef.current ? stripAdaptiveQueryParams(activeHlsUriRef.current) : '';
    const deferredHlsKey = pendingDeferredHlsUriRef.current ? stripAdaptiveQueryParams(pendingDeferredHlsUriRef.current) : '';
    const isSameHls =
      isHlsStreamUrl(uri) &&
      ((activeHlsKey && activeHlsKey === uriKey && Boolean(hlsRef.current)) ||
        (deferredHlsKey && deferredHlsKey === uriKey));
    const currentAttrSrc = el.getAttribute('src') || '';
    const isSameSrc = !isHlsStreamUrl(uri) && !hlsRef.current && currentAttrSrc === uri;

    if (!isSameHls && !isSameSrc) {
      if (isSameVideoSwitch && resumeTargetSec > 0.05) {
        pendingSeamlessSwitchRef.current = {
          targetSec: resumeTargetSec,
          wasPlaying: !el.paused || Boolean(latestPropsRef.current.shouldPlay),
          videoId: curVideoId,
          createdAt: Date.now(),
        };
      }
      if (el.readyState >= 2 && el.videoWidth > 0) {
        captureLastFrame(true);
      }
      attachMediaUriToElement(el, uri);
      if (canPlayNow()) {
        attemptAutoPlay(el);
      }
    } else if (isSameHls && hlsRef.current) {
      // Only adaptive query params (networkType/downlinkMbps/dataSaver) changed on the same master playlist:
      // keep the HLS instance alive and immediately swap target level with zero black flash.
      activeHlsUriRef.current = uri;
      applyHlsPolicyCapping(hlsRef.current, curVideoId || undefined, false, !props.shouldPlay, true);
    } else if (el.readyState >= 2 && el.videoWidth > 0) {
      emitFirstFrameReady('uri-already-ready');
    }

    return () => {
      if (!unmountedRef.current && latestPropsRef.current.shouldPlay !== false) {
        captureLastFrame(true);
      }
    };
  }, [uri]);

  useEffect(() => {
    if (props.retryKey === undefined || props.retryKey === lastRetryKeyRef.current) return;
    lastRetryKeyRef.current = props.retryKey;
    const el = videoElRef.current;
    if (!el || !uri) return;
    const curVid = String(props.videoId || '');
    const storedSec =
      props.preservePlaybackPosition && curVid
        ? getSavedVideoPlaybackPositionMs(curVid) / 1000
        : 0;
    const resumeSec = Math.max(
      Number.isFinite(el.currentTime) ? el.currentTime : 0,
      lastKnownPosSecRef.current || 0,
      storedSec,
    );
    if (resumeSec > 0.1) {
      pendingSeamlessSwitchRef.current = {
        targetSec: resumeSec,
        wasPlaying: Boolean(latestPropsRef.current.shouldPlay),
        videoId: curVid,
        createdAt: Date.now(),
      };
    }
    captureLastFrame(true);
    firstFrameEmittedRef.current = false;
    hasStartedPlayingRef.current = false;
    try {
      attachMediaUriToElement(el, uri);
      if (canPlayNow()) {
        attemptAutoPlay(el);
      }
    } catch {}
  }, [props.retryKey, uri]);

  useEffect(() => {
    const tryUnmute = () => {
      const el = videoElRef.current;
      if (!el || unmountedRef.current) return;
      if (autoMutedByPolicyRef.current && !props.isMuted && canPlayNow()) {
        autoMutedByPolicyRef.current = false;
        el.muted = false;
        if (typeof props.volume === 'number') {
          el.volume = Math.max(0, Math.min(1, props.volume));
        } else {
          el.volume = 1;
        }
        el.play().catch(() => {});
      }
    };

    if (typeof window !== 'undefined') {
      window.addEventListener('click', tryUnmute, { capture: true, passive: true });
      window.addEventListener('touchstart', tryUnmute, { capture: true, passive: true });
      window.addEventListener('pointerdown', tryUnmute, { capture: true, passive: true });
      return () => {
        window.removeEventListener('click', tryUnmute, { capture: true });
        window.removeEventListener('touchstart', tryUnmute, { capture: true });
        window.removeEventListener('pointerdown', tryUnmute, { capture: true });
      };
    }
  }, [props.isMuted, props.shouldPlay, props.volume]);

  useImperativeHandle(ref, () => ({
    playAsync: async () => {
      const el = videoElRef.current;
      const viewportVisible = refreshViewportVisibilityFallback();
      if (!el || !isPageVisibleRef.current || !viewportVisible) return;
      if (!latestPropsRef.current.isMuted) {
        el.muted = false;
        if (typeof latestPropsRef.current.volume === 'number') {
          el.volume = Math.max(0, Math.min(1, latestPropsRef.current.volume));
        } else {
          el.volume = 1;
        }
        autoMutedByPolicyRef.current = false;
      }
      try {
        await el.play();
      } catch {
        const el2 = videoElRef.current;
        if (el2 && !latestPropsRef.current.isMuted && isPageVisibleRef.current && refreshViewportVisibilityFallback()) {
          autoMutedByPolicyRef.current = true;
          el2.muted = true;
          try {
            await el2.play();
          } catch {}
        }
      }
    },
    pauseAsync: async () => {
      if (videoElRef.current) videoElRef.current.pause();
    },
    setStatusAsync: async (status: { shouldPlay?: boolean; isMuted?: boolean; volume?: number; positionMillis?: number }) => {
      const el = videoElRef.current;
      if (!el || !status) return;
      if (typeof status.isMuted === 'boolean') {
        el.muted = status.isMuted;
        if (!status.isMuted) autoMutedByPolicyRef.current = false;
      }
      if (typeof status.volume === 'number' && Number.isFinite(status.volume)) {
        el.volume = Math.max(0, Math.min(1, status.volume));
      }
      if (typeof status.positionMillis === 'number' && Number.isFinite(status.positionMillis) && el.readyState >= 1) {
        try {
          el.currentTime = Math.max(0, status.positionMillis / 1000);
        } catch {}
      }
      if (typeof status.shouldPlay === 'boolean') {
        if (status.shouldPlay && isPageVisibleRef.current && refreshViewportVisibilityFallback()) {
          attemptAutoPlay(el);
        } else {
          el.pause();
        }
      }
    },
    stopAsync: async () => {
      if (videoElRef.current) {
        videoElRef.current.pause();
        try {
          videoElRef.current.currentTime = 0;
        } catch {}
      }
    },
    setPositionAsync: async (millis: number) => {
      const el = videoElRef.current;
      if (!el) return;
      const seekNow = () => {
        const targetSec = Math.max(0, (Number(millis) || 0) / 1000);
        const maxSec = Number.isFinite(el.duration) && el.duration > 0 ? el.duration : targetSec;
        try {
          el.currentTime = Math.min(targetSec, maxSec);
        } catch {}
      };
      if (el.readyState >= 1) {
        seekNow();
      } else {
        el.addEventListener('loadedmetadata', seekNow, { once: true });
      }
    },
    seekTo: async (millis: number) => {
      const el = videoElRef.current;
      if (!el) return;
      const seekNow = () => {
        const targetSec = Math.max(0, (Number(millis) || 0) / 1000);
        const maxSec = Number.isFinite(el.duration) && el.duration > 0 ? el.duration : targetSec;
        try {
          el.currentTime = Math.min(targetSec, maxSec);
        } catch {}
      };
      if (el.readyState >= 1) {
        seekNow();
      } else {
        el.addEventListener('loadedmetadata', seekNow, { once: true });
      }
    },
    setIsMutedAsync: async (muted: boolean) => {
      if (videoElRef.current) {
        videoElRef.current.muted = muted;
        if (!muted) {
          autoMutedByPolicyRef.current = false;
        }
      }
    },
    setVolumeAsync: async (volume: number) => {
      if (videoElRef.current) {
        const vol = Math.max(0, Math.min(1, Number(volume) || 0));
        videoElRef.current.volume = vol;
        if (vol > 0 && !latestPropsRef.current.isMuted) {
          videoElRef.current.muted = false;
          autoMutedByPolicyRef.current = false;
        }
      }
    },
    setRateAsync: async (rate: number) => {
      if (videoElRef.current && Number.isFinite(rate) && rate > 0) {
        videoElRef.current.playbackRate = Math.max(0.25, Math.min(4, rate));
      }
    },
    unloadAsync: async () => {
      destroyHlsInstance();
      if (videoElRef.current) {
        videoElRef.current.pause();
        videoElRef.current.removeAttribute('src');
        videoElRef.current.load();
      }
    },
    getStatusAsync: async () => {
      if (!videoElRef.current) return { isLoaded: false, isPlaying: false };
      const el = videoElRef.current;
      const durMs = Number.isFinite(el.duration) && el.duration > 0 ? el.duration * 1000 : 0;
      const posMs = Number.isFinite(el.currentTime) ? el.currentTime * 1000 : 0;
      return {
        isLoaded: true,
        isPlaying: !el.paused,
        durationMillis: durMs,
        positionMillis: posMs,
        isLooping: el.loop,
        isMuted: el.muted,
      };
    },
    getPlaybackProgressSync: () => {
      const el = videoElRef.current;
      if (!el) return null;
      const durMs = Number.isFinite(el.duration) && el.duration > 0 ? el.duration * 1000 : 0;
      const posMs = Number.isFinite(el.currentTime) ? el.currentTime * 1000 : 0;
      const buffering =
        isBufferingRef.current ||
        (!el.paused && !el.ended && el.readyState < 3);
      return {
        posMs,
        durMs,
        isPlaying: !el.paused && !el.ended && !buffering,
        isBuffering: buffering,
      };
    },
  }));

  useEffect(() => {
    const el = videoElRef.current;
    if (!el || !uri) return;
    const effectivePreload = uri.startsWith('blob:')
      ? 'auto'
      : (props.preload ?? (props.shouldPlay ? 'auto' : 'none'));

    if (
      pendingDeferredHlsUriRef.current &&
      pendingDeferredHlsUriRef.current === uri &&
      (props.shouldPlay || effectivePreload !== 'none')
    ) {
      pendingDeferredHlsUriRef.current = '';
      attachMediaUriToElement(el, uri);
    } else if (hlsRef.current && isHlsStreamUrl(uri)) {
      applyHlsPolicyCapping(
        hlsRef.current,
        props.videoId ? String(props.videoId) : undefined,
        false,
        !props.shouldPlay,
      );
      if ((props.shouldPlay || effectivePreload === 'auto') && !hlsLoadActiveRef.current) {
        hlsLoadActiveRef.current = true;
        try {
          hlsRef.current.startLoad();
        } catch {}
      } else if (!props.shouldPlay && effectivePreload === 'none' && hlsLoadActiveRef.current) {
        hlsLoadActiveRef.current = false;
        try {
          hlsRef.current.stopLoad();
        } catch {}
      }
    }

    if (canPlayNow()) {
      attemptAutoPlay(el);
    } else {
      el.pause();
    }
  }, [props.shouldPlay, props.preload, uri, props.isMuted, props.volume]);

  useEffect(() => {
    if (videoElRef.current) {
      videoElRef.current.muted = !!props.isMuted;
      if (!props.isMuted) {
        autoMutedByPolicyRef.current = false;
      }
    }
  }, [props.isMuted]);

  useEffect(() => {
    if (videoElRef.current && typeof props.volume === 'number') {
      const vol = Math.max(0, Math.min(1, props.volume));
      videoElRef.current.volume = vol;
      if (vol > 0 && !props.isMuted && videoElRef.current.muted && !autoMutedByPolicyRef.current) {
        videoElRef.current.muted = false;
      }
    }
  }, [props.volume, props.isMuted]);

  useEffect(() => {
    const el = videoElRef.current;
    if (!el) return;
    applyPlaybackRate(el);
  }, [props.playbackRate, props.rate, uri]);

  useEffect(() => {
    const el = videoElRef.current;
    if (!el || typeof props.positionMillis !== 'number' || !Number.isFinite(props.positionMillis)) return;
    if (el.readyState >= 1 && !props.shouldPlay) {
      try {
        el.currentTime = Math.max(0, props.positionMillis / 1000);
      } catch {}
    }
  }, [props.positionMillis, props.shouldPlay]);

  useEffect(() => {
    if (!props.shouldPlay) return;
    const pollMs = getDevicePerfProfile().isLowEnd ? 180 : 120;
    const interval = setInterval(() => {
      const el = videoElRef.current;
      const cb = latestPropsRef.current.onPlaybackStatusUpdate;
      if (!el || fixingInfinityDurRef.current) return;
      const now = Date.now();
      if (pendingSeamlessSwitchRef.current && now - pendingSeamlessSwitchRef.current.createdAt > 3000) {
        pendingSeamlessSwitchRef.current = null;
      }
      if (el.paused) return;
      const durMs = Number.isFinite(el.duration) && el.duration > 0 ? el.duration * 1000 : 0;
      const posSec = Number.isFinite(el.currentTime) ? el.currentTime : 0;
      const posMs = posSec * 1000;
      if (posSec > 0.05 && !pendingSeamlessSwitchRef.current) {
        lastKnownPosSecRef.current = posSec;
      }
      const bufferedAheadSec = computeBufferedAheadSec(el);
      const timeStalledMs = now - lastTimeUpdateAtRef.current;
      // Only treat as buffering if decoder actually lacks buffered data (prevents spinner flashes on brief CPU hangs)
      const stalledMidPlay =
        !el.paused &&
        !el.ended &&
        (el.readyState < 2 ||
          (el.readyState < 3 && bufferedAheadSec < 0.4 && timeStalledMs > 1000));
      const buffering = isBufferingRef.current || stalledMidPlay;

      // Auto-recover hung hardware decoder after a phone freeze without flashing black
      if (
        !el.ended &&
        canPlayNow() &&
        bufferedAheadSec > 0.4 &&
        timeStalledMs > 1800 &&
        now - lastStallRecoveryAtRef.current > 3000
      ) {
        lastStallRecoveryAtRef.current = now;
        try {
          if (el.readyState >= 2) {
            el.currentTime = Math.max(0, posSec + 0.03);
          }
          void el.play().catch(() => {});
        } catch {}
      }

      if (latestPropsRef.current.videoId) {
        updatePlaybackBufferHealth(
          String(latestPropsRef.current.videoId),
          bufferedAheadSec,
          buffering,
        );
      }
      if (buffering) {
        startBufferingTracking();
      } else {
        finishBufferingTracking();
      }
      if (!cb) return;
      const started = hasStartedPlayingRef.current || posMs > 20;
      if (started && !hasStartedPlayingRef.current) {
        hasStartedPlayingRef.current = true;
      }
      const isPlayingNow = !el.paused && !buffering && started;
      const stateSig = `${isPlayingNow ? 1 : 0}|${buffering ? 1 : 0}|${el.muted ? 1 : 0}`;
      if (stateSig === lastStatusEmittedStateRef.current && now - lastStatusEmitAtRef.current < pollMs - 10) {
        return;
      }
      lastStatusEmittedStateRef.current = stateSig;
      lastStatusEmitAtRef.current = now;
      cb({
        isLoaded: true,
        isPlaying: isPlayingNow,
        durationMillis: durMs,
        positionMillis: posMs,
        isLooping: el.loop,
        isMuted: el.muted,
        isBuffering: buffering,
        bufferedAheadSec,
      });
    }, pollMs);
    return () => clearInterval(interval);
  }, [props.shouldPlay, uri]);

  return (
    <View style={[styles.container, props.style]}>
      <canvas
        ref={freezeCanvasRef}
        style={{
          position: 'absolute',
          inset: 0,
          width: '100%',
          height: '100%',
          pointerEvents: 'none',
          opacity: 0,
          zIndex: 0,
        }}
      />
      <div
        ref={videoHostRef}
        style={{
          position: 'relative',
          zIndex: 1,
          width: '100%',
          height: '100%',
          visibility: uri ? 'visible' : 'hidden',
          pointerEvents: props.useNativeControls ? 'auto' : 'none',
          userSelect: 'none',
          WebkitUserSelect: 'none',
        }}
      />
      {props.children}
    </View>
  );
});

const isVideoStreamUrlForAudio = (rawUri: string): boolean => {
  const clean = String(rawUri || '').split('?')[0].split('#')[0].toLowerCase();
  return (
    clean.endsWith('.mp4') ||
    clean.endsWith('.m3u8') ||
    clean.endsWith('.webm') ||
    clean.endsWith('.mov') ||
    clean.endsWith('.mkv') ||
    clean.endsWith('.ts')
  );
};

export class LegacyAudioSound {
  audio: HTMLAudioElement | null = null;
  onUpdate: ((status: any) => void) | null = null;
  pendingSeekSec: number | null = null;
  pendingPlayOnInteraction = false;
  targetMuted = false;
  targetVolume = 1;
  isBuffering = false;
  userInteractionCleanup: (() => void) | null = null;

  constructor(uri?: string) {
    if (uri && typeof window !== 'undefined') {
      const isVideoUrl = isVideoStreamUrlForAudio(uri);
      const cachedAudioUri = getCachedMediaUrlSync(uri);
      const initialUri = cachedAudioUri || uri;
      // Avoid downloading an entire MP4/HLS video file into RAM a second time just for audio playback
      if (!cachedAudioUri && !uri.startsWith('blob:') && !isVideoUrl) {
        enqueueMediaCacheDownload({ url: uri, kind: 'audio', priority: 1 });
      }
      const el = new window.Audio(initialUri);
      el.preload = isVideoUrl ? 'metadata' : 'auto';
      this.audio = el;
      let fellBackToRemote = false;
      el.addEventListener('error', () => {
        if (!fellBackToRemote && el.src.startsWith('blob:') && uri && !uri.startsWith('blob:')) {
          fellBackToRemote = true;
          el.src = uri;
          el.load();
        }
      });

      const emitStatus = (didJustFinish = false) => {
        if (!this.onUpdate || !this.audio) return;
        const dur = Number.isFinite(this.audio.duration) ? this.audio.duration * 1000 : 0;
        const pos = Number.isFinite(this.audio.currentTime) ? this.audio.currentTime * 1000 : 0;
        this.onUpdate({
          isLoaded: true,
          isPlaying: !this.audio.paused && !didJustFinish,
          isBuffering: this.isBuffering,
          durationMillis: dur,
          positionMillis: pos,
          isLooping: this.audio.loop,
          isMuted: this.audio.muted,
          ...(didJustFinish ? { didJustFinish: true } : {}),
        });
      };

      const applyPendingSeek = (clearAfter = false) => {
        if (!this.audio || this.pendingSeekSec === null) return;
        const target = this.pendingSeekSec;
        try {
          const maxSec = Number.isFinite(this.audio.duration) && this.audio.duration > 0 ? this.audio.duration : target;
          const clamped = Math.max(0, Math.min(target, maxSec));
          if (Math.abs(this.audio.currentTime - clamped) > 0.35) this.audio.currentTime = clamped;
          if (clearAfter && Math.abs(this.audio.currentTime - clamped) <= 0.6) this.pendingSeekSec = null;
        } catch {}
      };

      el.addEventListener('loadedmetadata', () => {
        applyPendingSeek(false);
        emitStatus(false);
      });
      el.addEventListener('canplay', () => {
        this.isBuffering = false;
        applyPendingSeek(false);
      });
      el.addEventListener('waiting', () => {
        this.isBuffering = true;
        emitStatus(false);
      });
      el.addEventListener('stalled', () => {
        this.isBuffering = true;
        emitStatus(false);
      });
      el.addEventListener('seeked', () => {
        if (this.pendingSeekSec !== null && Math.abs(el.currentTime - this.pendingSeekSec) <= 0.6) {
          this.pendingSeekSec = null;
        }
        emitStatus(false);
      });
      el.addEventListener('playing', () => {
        this.isBuffering = false;
        applyPendingSeek(true);
        emitStatus(false);
      });
      el.addEventListener('timeupdate', () => emitStatus(false));
      el.addEventListener('ended', () => {
        this.isBuffering = false;
        emitStatus(true);
      });

      const onInteraction = () => {
        if (this.pendingPlayOnInteraction && this.audio && this.audio.paused) {
          this.pendingPlayOnInteraction = false;
          this.playAsync().catch(() => {});
        }
      };
      window.addEventListener('click', onInteraction, { capture: true, passive: true });
      window.addEventListener('touchstart', onInteraction, { capture: true, passive: true });
      window.addEventListener('pointerdown', onInteraction, { capture: true, passive: true });
      this.userInteractionCleanup = () => {
        window.removeEventListener('click', onInteraction, { capture: true });
        window.removeEventListener('touchstart', onInteraction, { capture: true });
        window.removeEventListener('pointerdown', onInteraction, { capture: true });
      };
    }
  }

  async playAsync() {
    if (!this.audio) return;
    if (this.audio.muted !== this.targetMuted) {
      this.audio.muted = this.targetMuted;
    }
    if (Math.abs(this.audio.volume - this.targetVolume) > 0.01) {
      this.audio.volume = this.targetVolume;
    }
    if (!this.audio.paused && this.pendingSeekSec === null) {
      this.pendingPlayOnInteraction = false;
      return;
    }
    if (this.pendingSeekSec !== null && this.audio.readyState >= 1) {
      const target = this.pendingSeekSec;
      this.pendingSeekSec = null;
      try {
        const maxSec = Number.isFinite(this.audio.duration) && this.audio.duration > 0 ? this.audio.duration : target;
        const clamped = Math.max(0, Math.min(target, maxSec));
        if (Math.abs(this.audio.currentTime - clamped) > 0.25) {
          this.audio.currentTime = clamped;
        }
      } catch {}
    }
    if (!this.audio.paused) {
      this.pendingPlayOnInteraction = false;
      return;
    }
    try {
      await this.audio.play();
      this.pendingPlayOnInteraction = false;
    } catch {
      this.pendingPlayOnInteraction = true;
    }
  }

  async pauseAsync() {
    this.pendingPlayOnInteraction = false;
    this.audio?.pause();
  }

  async stopAsync() {
    this.pendingPlayOnInteraction = false;
    if (this.audio) {
      this.audio.pause();
      this.pendingSeekSec = null;
      try {
        this.audio.currentTime = 0;
      } catch {}
    }
  }

  async unloadAsync() {
    this.pendingPlayOnInteraction = false;
    if (this.userInteractionCleanup) {
      this.userInteractionCleanup();
      this.userInteractionCleanup = null;
    }
    if (this.audio) {
      this.audio.pause();
      this.audio.src = '';
      this.audio = null;
      this.pendingSeekSec = null;
      this.onUpdate = null;
    }
  }

  async setPositionAsync(millis: number) {
    if (!this.audio) return;
    const sec = Math.max(0, (Number(millis) || 0) / 1000);
    if (this.audio.readyState < 1) {
      this.pendingSeekSec = sec;
      return;
    }
    try {
      const maxSec = Number.isFinite(this.audio.duration) && this.audio.duration > 0 ? this.audio.duration : sec;
      const clamped = Math.min(sec, maxSec);
      if (Math.abs(this.audio.currentTime - clamped) > 0.25) {
        this.audio.currentTime = clamped;
      }
      this.pendingSeekSec = null;
    } catch {
      this.pendingSeekSec = sec;
    }
  }

  async setIsMutedAsync(muted: boolean) {
    this.targetMuted = !!muted;
    if (this.audio) this.audio.muted = this.targetMuted;
  }

  async setVolumeAsync(vol: number) {
    this.targetVolume = Math.max(0, Math.min(1, Number(vol) || 0));
    if (this.audio) this.audio.volume = this.targetVolume;
  }

  async setIsLoopingAsync(loop: boolean) {
    if (this.audio) this.audio.loop = !!loop;
  }

  async setRateAsync(rate: number, _shouldCorrectPitch?: boolean) {
    if (this.audio && Number.isFinite(rate) && rate > 0) {
      const clamped = Math.max(0.25, Math.min(4, rate));
      this.audio.defaultPlaybackRate = clamped;
      this.audio.playbackRate = clamped;
    }
  }

  async getStatusAsync() {
    if (!this.audio) return { isLoaded: false, isPlaying: false };
    const dur = Number.isFinite(this.audio.duration) ? this.audio.duration * 1000 : 0;
    const pos = Number.isFinite(this.audio.currentTime) ? this.audio.currentTime * 1000 : 0;
    return {
      isLoaded: true,
      isPlaying: !this.audio.paused,
      durationMillis: dur,
      positionMillis: pos,
      isLooping: this.audio.loop,
      isMuted: this.audio.muted,
    };
  }

  setOnPlaybackStatusUpdate(callback: (status: any) => void) {
    this.onUpdate = callback;
  }
}

export const Audio = {
  Sound: {
    createAsync: async (source: { uri: string }, initialStatus?: any, onPlaybackStatusUpdate?: any) => {
      const sound = new LegacyAudioSound(source.uri);
      if (onPlaybackStatusUpdate) sound.setOnPlaybackStatusUpdate(onPlaybackStatusUpdate);
      if (typeof initialStatus?.volume === 'number') await sound.setVolumeAsync(initialStatus.volume);
      if (typeof initialStatus?.isLooping === 'boolean') await sound.setIsLoopingAsync(initialStatus.isLooping);
      if (typeof initialStatus?.isMuted === 'boolean') await sound.setIsMutedAsync(initialStatus.isMuted);
      if (typeof initialStatus?.positionMillis === 'number') await sound.setPositionAsync(initialStatus.positionMillis);
      if (initialStatus?.shouldPlay !== false) {
        try {
          await sound.playAsync();
        } catch {}
      }
      return { sound, status: await sound.getStatusAsync() };
    },
  },
  setAudioModeAsync: async () => {},
};

const styles = StyleSheet.create({
  container: {
    overflow: 'hidden',
    backgroundColor: '#000',
  },
});
