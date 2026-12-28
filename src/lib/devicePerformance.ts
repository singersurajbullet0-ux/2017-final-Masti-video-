export type DevicePerformanceTier = 'low' | 'medium' | 'high';

export interface DevicePerformanceProfile {
  tier: DevicePerformanceTier;
  isLowEnd: boolean;
  totalRamMb: number | null;
  cpuCores: number;
  sdkInt: number | null;
  // Feed FlatList & Video mounting limits
  maxMountedAhead: number;
  maxVideoPoolSize: number;
  feedWindowSize: number;
  feedInitialNumToRender: number;
  feedMaxToRenderPerBatch: number;
  feedUpdateBatchingPeriodMs: number;
  // Cache & Preload budgets
  maxRamBlobPool: number;
  feedLookaheadCacheCount: number;
  maxConcurrentCacheDownloads: number;
  maxCachedFileBytes: number;
  preloadDebounceMs: number;
  // HLS buffer & decode caps
  hlsMaxBufferLength: number;
  hlsMaxMaxBufferLength: number;
  hlsMaxBufferSize: number;
  hlsBackBufferLength: number;
  hlsPreloadBufferLength: number;
  hlsPreloadMaxBufferLength: number;
  hlsPreloadMaxBufferSize: number;
  maxAutoVideoHeight: number;
  // Native ads & GPU effects
  nativeAdLookahead: number;
  disableBackdropBlur: boolean;
}

interface NativePerfPayload {
  totalRamMb?: number;
  availRamMb?: number;
  lowRamDevice?: boolean;
  cpuCores?: number;
  sdkInt?: number;
}

let cachedProfile: DevicePerformanceProfile | null = null;

const readAndroidBridgePerf = (): NativePerfPayload | null => {
  if (typeof window === 'undefined') return null;
  try {
    const raw = (window as any).AndroidBridge?.getDevicePerformanceInfoJson?.();
    if (!raw || typeof raw !== 'string') return null;
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? parsed : null;
  } catch {
    return null;
  }
};

const parseAndroidVersionFromUA = (): number | null => {
  if (typeof navigator === 'undefined') return null;
  try {
    const m = String(navigator.userAgent || '').match(/Android\s+(\d+)/i);
    if (m && m[1]) {
      const ver = Number(m[1]);
      return Number.isFinite(ver) ? ver : null;
    }
  } catch {}
  return null;
};

export const getDevicePerfProfile = (): DevicePerformanceProfile => {
  if (cachedProfile) return cachedProfile;

  const nativePerf = readAndroidBridgePerf();
  const navMemGb =
    typeof navigator !== 'undefined' &&
    typeof (navigator as any).deviceMemory === 'number' &&
    Number.isFinite((navigator as any).deviceMemory)
      ? Number((navigator as any).deviceMemory)
      : null;

  const totalRamMb =
    typeof nativePerf?.totalRamMb === 'number' && nativePerf.totalRamMb > 0
      ? nativePerf.totalRamMb
      : navMemGb !== null
        ? Math.round(navMemGb * 1024)
        : null;

  const cpuCores =
    typeof nativePerf?.cpuCores === 'number' && nativePerf.cpuCores > 0
      ? nativePerf.cpuCores
      : typeof navigator !== 'undefined' &&
          typeof navigator.hardwareConcurrency === 'number' &&
          navigator.hardwareConcurrency > 0
        ? navigator.hardwareConcurrency
        : 4;

  const sdkInt =
    typeof nativePerf?.sdkInt === 'number' && nativePerf.sdkInt > 0
      ? nativePerf.sdkInt
      : null;
  const androidMajor = parseAndroidVersionFromUA();
  const isOlderAndroid =
    (sdkInt !== null && sdkInt < 30) || (androidMajor !== null && androidMajor < 11);

  const isLowRam = Boolean(
    nativePerf?.lowRamDevice ||
      (totalRamMb !== null && totalRamMb <= 4400) ||
      (navMemGb !== null && navMemGb <= 4) ||
      cpuCores <= 4 ||
      (isOlderAndroid && (totalRamMb === null || totalRamMb <= 5200)),
  );

  const isMediumRam =
    !isLowRam &&
    Boolean(
      (totalRamMb !== null && totalRamMb <= 6500) ||
        (navMemGb !== null && navMemGb <= 6) ||
        isOlderAndroid,
    );

  const tier: DevicePerformanceTier = isLowRam
    ? 'low'
    : isMediumRam
      ? 'medium'
      : 'high';

  if (tier === 'low') {
    cachedProfile = {
      tier,
      isLowEnd: true,
      totalRamMb,
      cpuCores,
      sdkInt,
      // Keep max 3 <Video> mounted (-1 .. +1), while background cache pre-downloads 5 videos ahead
      maxMountedAhead: 1,
      maxVideoPoolSize: 3,
      feedWindowSize: 5,
      feedInitialNumToRender: 2,
      feedMaxToRenderPerBatch: 2,
      feedUpdateBatchingPeriodMs: 36,
      // Pre-cache 5 videos ahead in disk/RAM pool for instant scroll and 0 MB offline replay
      maxRamBlobPool: 8,
      feedLookaheadCacheCount: 5,
      maxConcurrentCacheDownloads: 1,
      maxCachedFileBytes: 12 * 1024 * 1024,
      preloadDebounceMs: 250,
      // Smooth HLS buffers + preload buffer for zero-black-screen scroll transitions
      hlsMaxBufferLength: 10,
      hlsMaxMaxBufferLength: 16,
      hlsMaxBufferSize: 8 * 1000 * 1000,
      hlsBackBufferLength: 6,
      hlsPreloadBufferLength: 4,
      hlsPreloadMaxBufferLength: 6,
      hlsPreloadMaxBufferSize: 4 * 1000 * 1000,
      maxAutoVideoHeight: 480,
      nativeAdLookahead: 1,
      disableBackdropBlur: true,
    };
  } else if (tier === 'medium') {
    cachedProfile = {
      tier,
      isLowEnd: false,
      totalRamMb,
      cpuCores,
      sdkInt,
      maxMountedAhead: 2,
      maxVideoPoolSize: 4,
      feedWindowSize: 5,
      feedInitialNumToRender: 2,
      feedMaxToRenderPerBatch: 2,
      feedUpdateBatchingPeriodMs: 24,
      maxRamBlobPool: 12,
      feedLookaheadCacheCount: 5,
      maxConcurrentCacheDownloads: 2,
      maxCachedFileBytes: 16 * 1024 * 1024,
      preloadDebounceMs: 140,
      hlsMaxBufferLength: 12,
      hlsMaxMaxBufferLength: 20,
      hlsMaxBufferSize: 10 * 1000 * 1000,
      hlsBackBufferLength: 8,
      hlsPreloadBufferLength: 6,
      hlsPreloadMaxBufferLength: 10,
      hlsPreloadMaxBufferSize: 6 * 1000 * 1000,
      maxAutoVideoHeight: 720,
      nativeAdLookahead: 2,
      disableBackdropBlur: false,
    };
  } else {
    cachedProfile = {
      tier,
      isLowEnd: false,
      totalRamMb,
      cpuCores,
      sdkInt,
      maxMountedAhead: 2,
      maxVideoPoolSize: 5,
      feedWindowSize: 6,
      feedInitialNumToRender: 3,
      feedMaxToRenderPerBatch: 3,
      feedUpdateBatchingPeriodMs: 16,
      maxRamBlobPool: 18,
      feedLookaheadCacheCount: 5,
      maxConcurrentCacheDownloads: 2,
      maxCachedFileBytes: 22 * 1024 * 1024,
      preloadDebounceMs: 80,
      hlsMaxBufferLength: 14,
      hlsMaxMaxBufferLength: 24,
      hlsMaxBufferSize: 14 * 1000 * 1000,
      hlsBackBufferLength: 10,
      hlsPreloadBufferLength: 8,
      hlsPreloadMaxBufferLength: 12,
      hlsPreloadMaxBufferSize: 10 * 1000 * 1000,
      maxAutoVideoHeight: 1080,
      nativeAdLookahead: 2,
      disableBackdropBlur: false,
    };
  }

  return cachedProfile;
};
