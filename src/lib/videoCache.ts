import {
  evaluateNetworkQualityPolicy,
  getAdaptiveNetworkQuality,
  getMastiBashQualityStreamUrl,
  getNetworkTelemetry,
  getResolvedStreamUrlSync,
  getVideoQualityModeSync,
  invalidateResolvedStreamUrl,
  isDataSaverEnabled,
  isHlsStreamUrl,
  isSlowNetworkConnection,
  isWifiOrUnmeteredConnection,
  logVideoDebug,
  recordObservedBandwidthSample,
  resolveDirectStreamUrl,
  triggerBackgroundHlsPrepare,
  type MastiVideoQuality,
} from './videoDelivery';
import {
  isRealInternetReachableSync,
  reportMediaNetworkOutcome,
  subscribeRealInternetReachability,
} from './networkState';
import { getDevicePerfProfile } from './devicePerformance';
import { MASTI_BASE_URL, buildMastiHeaders } from '../services/mastiApi';

const getOptionalMastiMediaHeaders = (targetUrl: string): Record<string, string> => {
  if (!targetUrl || (!targetUrl.startsWith(MASTI_BASE_URL) && !targetUrl.startsWith('/api/'))) {
    return {};
  }
  // Public CDN / HLS endpoints return Access-Control-Allow-Origin: * without auth;
  // omitting custom headers eliminates extra CORS preflight OPTIONS round-trips and shares browser cache with hls.js.
  if (/\/(uploads|api\/v1\/hls|api\/media\/hls)\//i.test(targetUrl)) {
    return {};
  }
  const h = buildMastiHeaders({}, false);
  const out: Record<string, string> = {};
  if (h['Authorization']) out['Authorization'] = h['Authorization'];
  if (h['x-api-key']) out['x-api-key'] = h['x-api-key'];
  if (h['x-user-id']) out['x-user-id'] = h['x-user-id'];
  return out;
};

const CACHE_STORAGE_NAME = 'masti-video-cache-v1';
const IDB_NAME = 'masti_video_cache_db_v1';
const IDB_VERSION = 1;
const IDB_META_STORE = 'meta';
const IDB_BLOB_STORE = 'blobs';
const META_INDEX_LS_KEY = '@masti_video_cache_index_v1';

// Device storage & RAM budgets scaled dynamically by device hardware tier
const HARD_MAX_CACHE_BYTES = 320 * 1024 * 1024; // 320 MB max on disk
const MIN_CACHE_BYTES = 24 * 1024 * 1024; // 24 MB floor when quota allows
const HARD_MAX_CACHED_ITEMS = 96;
const MAX_CACHE_AGE_MS = 7 * 24 * 60 * 60 * 1000; // 7 days
const getMaxRamBlobPool = () => getDevicePerfProfile().maxRamBlobPool;
const MIN_VALID_MEDIA_BYTES = 2048;

export interface VideoCacheMeta {
  key: string;
  url: string;
  videoId?: string;
  quality?: string;
  mimeType: string;
  sizeBytes: number;
  cachedAt: number;
  lastAccessedAt: number;
  isComplete: boolean;
  kind?: 'video' | 'audio';
}

export interface VideoCacheStats {
  totalEntries: number;
  totalBytes: number;
  maxBytes: number;
  ramBlobCount: number;
  activeDownloads: number;
  queuedDownloads: number;
}

interface RamBlobEntry {
  blobUrl: string;
  sizeBytes: number;
  lastUsedAt: number;
}

interface DownloadTask {
  key: string;
  url: string;
  videoId?: string;
  quality?: string;
  kind: 'video' | 'audio';
  priority: number;
  controller: AbortController;
}

const isCapacitorNativeRuntime = (): boolean => {
  if (typeof window === 'undefined') return false;
  const w = window as any;
  return Boolean(w.Capacitor?.isNativePlatform?.() || w.AndroidBridge);
};

export const isCacheableRemoteMediaUrl = (rawUrl?: unknown): boolean => {
  const s = typeof rawUrl === 'string' ? rawUrl.trim() : '';
  if (!s) return false;
  if (/^(blob:|data:|file:|capacitor:|content:|ph:)/i.test(s)) return false;
  return /^https?:\/\//i.test(s) || s.startsWith('/api/');
};

export const normalizeVideoCacheKey = (rawUrl?: unknown): string => {
  const s = typeof rawUrl === 'string' ? rawUrl.trim() : '';
  if (!s) return '';
  if (s.startsWith('/') && typeof window !== 'undefined' && window.location?.origin) {
    return `${window.location.origin}${s}`;
  }
  return s;
};

const isOfflineNow = (): boolean => !isRealInternetReachableSync();

const isVerySlowOrSaveDataConnection = (): boolean => {
  if (isDataSaverEnabled() || getVideoQualityModeSync() === 'low') return true;
  const telemetry = getNetworkTelemetry();
  if (!telemetry.online || telemetry.networkGeneration === '2g' || telemetry.networkGeneration === '3g') {
    return true;
  }
  return Boolean(telemetry.observedMbps !== null && telemetry.observedMbps < 1.5);
};

let cachedStorageHasHeadroom = true;
let lastStorageCheckAt = 0;

const refreshStorageHeadroomFlag = () => {
  if (typeof navigator === 'undefined' || !navigator.storage?.estimate) return;
  const now = Date.now();
  if (now - lastStorageCheckAt < 15_000) return;
  lastStorageCheckAt = now;
  void navigator.storage
    .estimate()
    .then((est) => {
      const quota = Number(est?.quota) || 0;
      const usage = Number(est?.usage) || 0;
      if (quota > 0) {
        const freeBytes = Math.max(0, quota - usage);
        cachedStorageHasHeadroom = freeBytes >= 60 * 1024 * 1024;
      }
    })
    .catch(() => {});
};

// ── In-memory synchronous state ──────────────────────────────────────────
const metaMap = new Map<string, VideoCacheMeta>();
const videoIdToKeys = new Map<string, string[]>();
const ramBlobPool = new Map<string, RamBlobEntry>();
const mountedBlobUrls = new Set<string>();
const hydratingKeys = new Set<string>();
const inFlightTasks = new Map<string, DownloadTask>();
const pendingQueue: DownloadTask[] = [];
const failedRecentlyAt = new Map<string, number>();
const warmedHlsControllers = new Map<string, AbortController>();
const warmedHlsCompletedAt = new Map<string, number>();
const warmedHlsSegmentCounts = new Map<string, number>();
const warmedRangeUrls = new Map<string, number>();
const inFlightHlsAssetMap = new Map<string, Promise<{ data: ArrayBuffer | string; contentType: string } | null>>();
let activeDownloadCount = 0;
let initialized = false;
let initPromise: Promise<void> | null = null;
let idbPromise: Promise<IDBDatabase | null> | null = null;
let currentProtectedKeys = new Set<string>();
let deferredPreloadTimer: ReturnType<typeof setTimeout> | null = null;
const staggeredPreloadTimers: Array<ReturnType<typeof setTimeout>> = [];

type CacheListener = (event: { key?: string; videoId?: string; blobUrl?: string; reason: string }) => void;
const cacheListeners = new Set<CacheListener>();

const emitCacheUpdate = (event: { key?: string; videoId?: string; blobUrl?: string; reason: string }) => {
  cacheListeners.forEach((cb) => {
    try {
      cb(event);
    } catch {}
  });
};

export const subscribeVideoCache = (listener: CacheListener): (() => void) => {
  cacheListeners.add(listener);
  return () => {
    cacheListeners.delete(listener);
  };
};

// ── Lightweight localStorage mirror of meta index (debounced to prevent scroll jank) ────
let metaIndexPersistTimer: ReturnType<typeof setTimeout> | null = null;
const flushMetaIndexToLocalStorageNow = () => {
  try {
    if (typeof localStorage === 'undefined') return;
    const entries = Array.from(metaMap.values())
      .filter((m) => m && m.isComplete)
      .sort((a, b) => b.lastAccessedAt - a.lastAccessedAt)
      .slice(0, HARD_MAX_CACHED_ITEMS);
    localStorage.setItem(META_INDEX_LS_KEY, JSON.stringify(entries));
  } catch {}
};
const persistMetaIndexToLocalStorage = () => {
  if (metaIndexPersistTimer) return;
  metaIndexPersistTimer = setTimeout(() => {
    metaIndexPersistTimer = null;
    flushMetaIndexToLocalStorageNow();
  }, 1200);
};

const indexMetaEntry = (entry: VideoCacheMeta) => {
  metaMap.set(entry.key, entry);
  if (entry.videoId) {
    const cleanId = String(entry.videoId).replace(/^db-/, '');
    [entry.videoId, cleanId].filter(Boolean).forEach((idKey) => {
      const prev = videoIdToKeys.get(idKey) || [];
      const next = [entry.key, ...prev.filter((k) => k !== entry.key)];
      videoIdToKeys.set(idKey, next);
    });
  }
};

const unindexMetaEntry = (key: string) => {
  const prev = metaMap.get(key);
  metaMap.delete(key);
  if (prev?.videoId) {
    const cleanId = String(prev.videoId).replace(/^db-/, '');
    [prev.videoId, cleanId].filter(Boolean).forEach((idKey) => {
      const arr = (videoIdToKeys.get(idKey) || []).filter((k) => k !== key);
      if (arr.length > 0) videoIdToKeys.set(idKey, arr);
      else videoIdToKeys.delete(idKey);
    });
  }
};

const loadMetaIndexFromLocalStorageSync = () => {
  try {
    if (typeof localStorage === 'undefined') return;
    const raw = localStorage.getItem(META_INDEX_LS_KEY);
    if (!raw) return;
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return;
    const now = Date.now();
    parsed.forEach((m: any) => {
      if (!m || !m.key || !m.isComplete) return;
      if (now - (Number(m.cachedAt) || 0) > MAX_CACHE_AGE_MS) return;
      indexMetaEntry({
        key: String(m.key),
        url: String(m.url || m.key),
        videoId: m.videoId ? String(m.videoId) : undefined,
        quality: m.quality ? String(m.quality) : undefined,
        mimeType: String(m.mimeType || 'video/mp4'),
        sizeBytes: Number(m.sizeBytes) || 0,
        cachedAt: Number(m.cachedAt) || now,
        lastAccessedAt: Number(m.lastAccessedAt) || now,
        isComplete: true,
        kind: m.kind === 'audio' ? 'audio' : 'video',
      });
    });
  } catch {}
};

loadMetaIndexFromLocalStorageSync();

// ── IndexedDB & CacheStorage Helpers ─────────────────────────────────────
const openVideoCacheDb = (): Promise<IDBDatabase | null> => {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null);
  if (idbPromise) return idbPromise;
  idbPromise = new Promise((resolve) => {
    try {
      const req = indexedDB.open(IDB_NAME, IDB_VERSION);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(IDB_META_STORE)) {
          db.createObjectStore(IDB_META_STORE, { keyPath: 'key' });
        }
        if (!db.objectStoreNames.contains(IDB_BLOB_STORE)) {
          db.createObjectStore(IDB_BLOB_STORE, { keyPath: 'key' });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
  return idbPromise;
};

const idbGetAllMeta = async (): Promise<VideoCacheMeta[]> => {
  const db = await openVideoCacheDb();
  if (!db) return [];
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(IDB_META_STORE, 'readonly');
      const req = tx.objectStore(IDB_META_STORE).getAll();
      req.onsuccess = () => resolve(Array.isArray(req.result) ? req.result : []);
      req.onerror = () => resolve([]);
    } catch {
      resolve([]);
    }
  });
};

const idbPutMeta = async (entry: VideoCacheMeta): Promise<void> => {
  const db = await openVideoCacheDb();
  if (!db) return;
  await new Promise<void>((resolve) => {
    try {
      const tx = db.transaction(IDB_META_STORE, 'readwrite');
      tx.objectStore(IDB_META_STORE).put(entry);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    } catch {
      resolve();
    }
  });
};

const idbDeleteEntry = async (key: string): Promise<void> => {
  const db = await openVideoCacheDb();
  if (!db) return;
  await new Promise<void>((resolve) => {
    try {
      const tx = db.transaction([IDB_META_STORE, IDB_BLOB_STORE], 'readwrite');
      tx.objectStore(IDB_META_STORE).delete(key);
      tx.objectStore(IDB_BLOB_STORE).delete(key);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    } catch {
      resolve();
    }
  });
};

const idbPutBlob = async (key: string, blob: Blob): Promise<boolean> => {
  const db = await openVideoCacheDb();
  if (!db) return false;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(IDB_BLOB_STORE, 'readwrite');
      tx.objectStore(IDB_BLOB_STORE).put({ key, blob });
      tx.oncomplete = () => resolve(true);
      tx.onerror = () => resolve(false);
    } catch {
      resolve(false);
    }
  });
};

const idbGetBlob = async (key: string): Promise<Blob | null> => {
  const db = await openVideoCacheDb();
  if (!db) return null;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(IDB_BLOB_STORE, 'readonly');
      const req = tx.objectStore(IDB_BLOB_STORE).get(key);
      req.onsuccess = () => resolve(req.result?.blob instanceof Blob ? req.result.blob : null);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
};

const openCacheStorage = async (): Promise<Cache | null> => {
  try {
    if (typeof window === 'undefined' || !('caches' in window)) return null;
    return await window.caches.open(CACHE_STORAGE_NAME);
  } catch {
    return null;
  }
};

const writeBlobToDisk = async (key: string, blob: Blob, mimeType: string): Promise<boolean> => {
  const cache = await openCacheStorage();
  if (cache) {
    try {
      const headers = new Headers({
        'Content-Type': mimeType || 'video/mp4',
        'Content-Length': String(blob.size),
        'X-Masti-Cached-At': String(Date.now()),
      });
      await cache.put(key, new Response(blob, { status: 200, headers }));
      return true;
    } catch (err) {
      console.warn('[VideoCache] CacheStorage put failed, trying IndexedDB fallback:', err);
    }
  }
  return await idbPutBlob(key, blob);
};

const readBlobFromDisk = async (key: string): Promise<Blob | null> => {
  const cache = await openCacheStorage();
  if (cache) {
    try {
      const res = await cache.match(key);
      if (res && res.ok) {
        const blob = await res.blob();
        if (blob && blob.size >= MIN_VALID_MEDIA_BYTES) {
          return blob;
        }
      }
    } catch {}
  }
  const idbBlob = await idbGetBlob(key);
  if (idbBlob && idbBlob.size >= MIN_VALID_MEDIA_BYTES) {
    return idbBlob;
  }
  return null;
};

const deleteBlobFromDisk = async (key: string): Promise<void> => {
  const cache = await openCacheStorage();
  if (cache) {
    try {
      await cache.delete(key);
    } catch {}
  }
  await idbDeleteEntry(key);
};

// ── RAM ObjectURL Pool Management ────────────────────────────────────────
const trimRamBlobPool = () => {
  const maxPool = getMaxRamBlobPool();
  if (ramBlobPool.size <= maxPool) return;
  const entries = Array.from(ramBlobPool.entries()).sort(
    (a, b) => a[1].lastUsedAt - b[1].lastUsedAt,
  );
  for (const [key, entry] of entries) {
    if (ramBlobPool.size <= maxPool) break;
    if (currentProtectedKeys.has(key) || mountedBlobUrls.has(entry.blobUrl)) continue;
    ramBlobPool.delete(key);
    try {
      URL.revokeObjectURL(entry.blobUrl);
    } catch {}
  }
  // Hard safety cap on low-RAM devices: never let total RAM blobs exceed maxPool * 1.5
  if (ramBlobPool.size > Math.ceil(maxPool * 1.5)) {
    for (const [key, entry] of entries) {
      if (ramBlobPool.size <= Math.ceil(maxPool * 1.5)) break;
      if (mountedBlobUrls.has(entry.blobUrl)) continue;
      ramBlobPool.delete(key);
      try {
        URL.revokeObjectURL(entry.blobUrl);
      } catch {}
    }
  }
};

export const markCachedBlobUrlMounted = (blobUrl?: string | null, isMounted = true) => {
  if (!blobUrl || !blobUrl.startsWith('blob:')) return;
  if (isMounted) mountedBlobUrls.add(blobUrl);
  else {
    mountedBlobUrls.delete(blobUrl);
    trimRamBlobPool();
  }
};

const putRamBlob = (key: string, blob: Blob): string | null => {
  if (typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') return null;
  const existing = ramBlobPool.get(key);
  if (existing) {
    existing.lastUsedAt = Date.now();
    return existing.blobUrl;
  }
  try {
    const blobUrl = URL.createObjectURL(blob);
    ramBlobPool.set(key, {
      blobUrl,
      sizeBytes: blob.size,
      lastUsedAt: Date.now(),
    });
    trimRamBlobPool();
    return blobUrl;
  } catch {
    return null;
  }
};

// ── Quota Calculation & Automatic LRU Eviction ───────────────────────────
const getEffectiveMaxCacheBytes = async (): Promise<number> => {
  try {
    if (typeof navigator !== 'undefined' && navigator.storage?.estimate) {
      const est = await navigator.storage.estimate();
      const quota = Number(est?.quota) || 0;
      const usage = Number(est?.usage) || 0;
      if (quota > 0) {
        const currentCacheSize = Array.from(metaMap.values()).reduce(
          (sum, m) => sum + (m.sizeBytes || 0),
          0,
        );
        const freeBytes = Math.max(0, quota - usage);
        const quarterQuota = Math.floor(quota * 0.25);
        const safeCeiling = Math.max(MIN_CACHE_BYTES, currentCacheSize + freeBytes - 50 * 1024 * 1024);
        return Math.max(
          MIN_CACHE_BYTES,
          Math.min(HARD_MAX_CACHE_BYTES, quarterQuota, safeCeiling),
        );
      }
    }
  } catch {}
  return HARD_MAX_CACHE_BYTES;
};

export const evictCachedMediaKey = async (key: string): Promise<void> => {
  const meta = metaMap.get(key);
  unindexMetaEntry(key);
  const ram = ramBlobPool.get(key);
  if (ram) {
    ramBlobPool.delete(key);
    if (!mountedBlobUrls.has(ram.blobUrl)) {
      try {
        URL.revokeObjectURL(ram.blobUrl);
      } catch {}
    }
  }
  await deleteBlobFromDisk(key);
  persistMetaIndexToLocalStorage();
  if (meta) {
    emitCacheUpdate({ key, videoId: meta.videoId, reason: 'evicted' });
  }
};

const enforceCacheBudgetAndCleanup = async (
  incomingBytes = 0,
  forceTrimFraction = 0,
): Promise<void> => {
  const now = Date.now();
  const maxBytes = await getEffectiveMaxCacheBytes();

  const allEntries = Array.from(metaMap.values());
  for (const m of allEntries) {
    if (!m.isComplete || now - m.cachedAt > MAX_CACHE_AGE_MS || m.sizeBytes < MIN_VALID_MEDIA_BYTES) {
      await evictCachedMediaKey(m.key);
    }
  }

  let remaining = Array.from(metaMap.values()).sort(
    (a, b) => a.lastAccessedAt - b.lastAccessedAt,
  );
  let totalBytes = remaining.reduce((sum, m) => sum + (m.sizeBytes || 0), 0);

  if (forceTrimFraction > 0 && remaining.length > 0) {
    const targetDropCount = Math.max(1, Math.ceil(remaining.length * forceTrimFraction));
    let dropped = 0;
    for (const m of remaining) {
      if (dropped >= targetDropCount) break;
      if (currentProtectedKeys.has(m.key)) continue;
      await evictCachedMediaKey(m.key);
      totalBytes = Math.max(0, totalBytes - m.sizeBytes);
      dropped += 1;
    }
    remaining = Array.from(metaMap.values()).sort(
      (a, b) => a.lastAccessedAt - b.lastAccessedAt,
    );
  }

  for (const m of remaining) {
    const overSize = totalBytes + incomingBytes > maxBytes;
    const overCount = metaMap.size >= HARD_MAX_CACHED_ITEMS;
    if (!overSize && !overCount) break;
    if (currentProtectedKeys.has(m.key)) continue;
    await evictCachedMediaKey(m.key);
    totalBytes = Math.max(0, totalBytes - m.sizeBytes);
  }
};

// ── Initialization & Startup Disk Sync ───────────────────────────────────
export const initVideoCache = async (): Promise<void> => {
  if (initialized) return;
  if (initPromise) return initPromise;

  initPromise = (async () => {
    try {
      const dbEntries = await idbGetAllMeta();
      const now = Date.now();
      for (const entry of dbEntries) {
        if (!entry || !entry.key || !entry.isComplete) continue;
        if (now - entry.cachedAt > MAX_CACHE_AGE_MS) {
          await deleteBlobFromDisk(entry.key);
          continue;
        }
        indexMetaEntry(entry);
      }

      const maxHydrateOnBoot = getDevicePerfProfile().isLowEnd ? 6 : 12;
      const recent = Array.from(metaMap.values())
        .sort((a, b) => b.lastAccessedAt - a.lastAccessedAt)
        .slice(0, Math.min(18, getMaxRamBlobPool()));
      let hydratedMp4Count = 0;
      for (const entry of recent) {
        if (isHlsMetaEntry(entry)) {
          // Verify HLS playlist in CacheStorage rather than readBlobFromDisk (playlists are <2KB)
          const hlsMaster = await readCachedHlsAsset(entry.key, true);
          if (!hlsMaster) {
            unindexMetaEntry(entry.key);
            await idbDeleteEntry(entry.key);
          }
          continue;
        }
        if (hydratedMp4Count >= maxHydrateOnBoot) continue;
        const blob = await readBlobFromDisk(entry.key);
        if (blob) {
          putRamBlob(entry.key, blob);
          hydratedMp4Count += 1;
        } else {
          unindexMetaEntry(entry.key);
          await idbDeleteEntry(entry.key);
        }
      }

      await enforceCacheBudgetAndCleanup(0);
      persistMetaIndexToLocalStorage();
      initialized = true;
      logVideoDebug('cache', `Initialized disk cache with ${metaMap.size} entries`);
      emitCacheUpdate({ reason: 'initialized' });
    } catch (err) {
      console.warn('[VideoCache] Init warning:', err);
      initialized = true;
    }
  })();

  return initPromise;
};

const isHlsMetaEntry = (meta?: VideoCacheMeta | null): boolean =>
  Boolean(
    meta &&
      (meta.mimeType?.toLowerCase().includes('mpegurl') || isHlsStreamUrl(meta.url || meta.key)),
  );

// ── Synchronous Lookup + Async Hydration ─────────────────────────────────
const findBestCachedKeyForItem = (
  rawUrl?: unknown,
  videoId?: string,
  allowCrossQualityFallback = false,
): string | null => {
  const key = normalizeVideoCacheKey(rawUrl);
  if (key && (ramBlobPool.has(key) || metaMap.has(key))) {
    return key;
  }
  if (allowCrossQualityFallback && videoId) {
    const cleanId = String(videoId).replace(/^db-/, '');
    const candidates = videoIdToKeys.get(videoId) || videoIdToKeys.get(cleanId) || [];
    for (const candKey of candidates) {
      if (ramBlobPool.has(candKey)) return candKey;
    }
    for (const candKey of candidates) {
      if (metaMap.has(candKey)) return candKey;
    }
  }
  return null;
};

export const touchCachedMediaKey = (key: string) => {
  const meta = metaMap.get(key);
  if (meta) {
    meta.lastAccessedAt = Date.now();
    void idbPutMeta(meta);
    persistMetaIndexToLocalStorage();
  }
  const ram = ramBlobPool.get(key);
  if (ram) {
    ram.lastUsedAt = Date.now();
  }
};

export const hydrateCachedMediaKey = async (key: string): Promise<string | null> => {
  if (!key) return null;
  const meta = metaMap.get(key);
  if (isHlsMetaEntry(meta)) {
    // HLS playlists/segments are served directly from CacheStorage via hls.js loader, never as single blob: URLs
    return null;
  }
  const existingRam = ramBlobPool.get(key);
  if (existingRam) {
    existingRam.lastUsedAt = Date.now();
    return existingRam.blobUrl;
  }
  if (hydratingKeys.has(key)) return null;
  hydratingKeys.add(key);
  try {
    const blob = await readBlobFromDisk(key);
    if (!blob) {
      if (metaMap.has(key) && !isHlsMetaEntry(metaMap.get(key))) {
        await evictCachedMediaKey(key);
      }
      return null;
    }
    const blobUrl = putRamBlob(key, blob);
    touchCachedMediaKey(key);
    if (blobUrl) {
      const currentMeta = metaMap.get(key);
      logVideoDebug('cache', 'Hydrated cached video from disk', { key, sizeBytes: blob.size }, currentMeta?.videoId);
      emitCacheUpdate({ key, videoId: currentMeta?.videoId, blobUrl, reason: 'hydrated' });
    }
    return blobUrl;
  } finally {
    hydratingKeys.delete(key);
  }
};

export const hydrateBestCachedMediaForItem = async (
  rawUrl?: unknown,
  videoId?: string,
  allowCrossQualityFallback = true,
): Promise<string | null> => {
  const key = findBestCachedKeyForItem(rawUrl, videoId, allowCrossQualityFallback);
  if (!key) return null;
  if (isHlsMetaEntry(metaMap.get(key))) return null;
  return await hydrateCachedMediaKey(key);
};

export const getCachedMediaUrlSync = (
  rawUrl?: unknown,
  videoId?: string,
  allowCrossQualityFallback = false,
): string | null => {
  const matchedKey = findBestCachedKeyForItem(rawUrl, videoId, allowCrossQualityFallback);
  if (!matchedKey) return null;
  const meta = metaMap.get(matchedKey);
  if (isHlsMetaEntry(meta)) {
    return null;
  }
  const ram = ramBlobPool.get(matchedKey);
  if (ram) {
    ram.lastUsedAt = Date.now();
    return ram.blobUrl;
  }
  if (meta) {
    void hydrateCachedMediaKey(matchedKey);
  }
  return null;
};

export const isMediaCachedSync = (
  rawUrl?: unknown,
  videoId?: string,
  allowCrossQualityFallback = true,
): boolean => {
  return Boolean(findBestCachedKeyForItem(rawUrl, videoId, allowCrossQualityFallback));
};

export const isFeedItemOfflinePlayableSync = (
  item: any,
  preferredQuality: MastiVideoQuality | 'auto' = 'auto',
): boolean => {
  if (!item || item.isSponsoredAd) return false;
  if (item.localAsset) return true;
  const vid = item.id ? String(item.id) : undefined;
  const candidateUrl = getMastiBashQualityStreamUrl(item, preferredQuality) || item.url;
  return Boolean(
    (candidateUrl && isMediaCachedSync(candidateUrl, vid, true)) ||
    (item.hlsMasterUrl && isMediaCachedSync(item.hlsMasterUrl, vid, true)) ||
    (item.hlsUrl && isMediaCachedSync(item.hlsUrl, vid, true)) ||
    (item.videoUrl && isMediaCachedSync(item.videoUrl, vid, true)) ||
    (item.url && isMediaCachedSync(item.url, vid, true)),
  );
};

// ── Persistent HLS Asset Cache (Playlists + Segments in CacheStorage) ────
const HLS_PLAYLIST_FRESH_MS = 20 * 60 * 1000;

export const readCachedHlsAsset = async (
  rawUrl: string,
  isPlaylist = false,
): Promise<{ data: ArrayBuffer | string; contentType: string; cachedAt: number } | null> => {
  const key = normalizeVideoCacheKey(rawUrl);
  if (!key) return null;
  const cache = await openCacheStorage();
  if (!cache) return null;
  try {
    const res = await cache.match(key);
    if (!res || !res.ok) return null;
    const cachedAt = Number(res.headers.get('X-Masti-Cached-At') || 0);
    if (isPlaylist && !isOfflineNow() && cachedAt > 0 && Date.now() - cachedAt > HLS_PLAYLIST_FRESH_MS) {
      return null;
    }
    const contentType = String(res.headers.get('Content-Type') || (isPlaylist ? 'application/vnd.apple.mpegurl' : 'video/mp2t'));
    if (isPlaylist) {
      const text = await res.text();
      if (!text || !text.includes('#EXTM3U')) return null;
      return { data: text, contentType, cachedAt };
    }
    const buf = await res.arrayBuffer();
    if (!buf || buf.byteLength < 64) return null;
    return { data: buf, contentType, cachedAt };
  } catch {
    return null;
  }
};

export const writeCachedHlsAsset = async (
  rawUrl: string,
  data: ArrayBuffer | string,
  contentType: string,
): Promise<void> => {
  const key = normalizeVideoCacheKey(rawUrl);
  if (!key) return;
  const cache = await openCacheStorage();
  if (!cache) return;
  try {
    const byteSize = typeof data === 'string' ? data.length : data.byteLength;
    if (byteSize < 32) return;
    const headers = new Headers({
      'Content-Type': contentType || (typeof data === 'string' ? 'application/vnd.apple.mpegurl' : 'video/mp2t'),
      'Content-Length': String(byteSize),
      'X-Masti-Cached-At': String(Date.now()),
    });
    const body = typeof data === 'string' ? data : data.slice(0);
    await cache.put(key, new Response(body, { status: 200, headers }));
  } catch {}
};

export const markHlsStreamCached = (
  masterUrl: string,
  videoId?: string,
  addedBytes = 0,
) => {
  const key = normalizeVideoCacheKey(masterUrl);
  if (!key) return;
  const now = Date.now();
  const prev = metaMap.get(key);
  const nextBytes = Math.max(MIN_VALID_MEDIA_BYTES, (prev?.sizeBytes || 0) + Math.max(0, addedBytes));
  const entry: VideoCacheMeta = {
    key,
    url: key,
    videoId: videoId || prev?.videoId,
    quality: prev?.quality || 'hls',
    mimeType: 'application/vnd.apple.mpegurl',
    sizeBytes: nextBytes,
    cachedAt: prev?.cachedAt || now,
    lastAccessedAt: now,
    isComplete: true,
    kind: 'video',
  };
  const isNew = !prev;
  indexMetaEntry(entry);
  void idbPutMeta(entry);
  persistMetaIndexToLocalStorage();
  if (isNew) {
    emitCacheUpdate({ key, videoId: entry.videoId, reason: 'cached' });
  }
};

export const fetchHlsAssetWithCache = async (params: {
  url: string;
  signal?: AbortSignal;
  headers?: Record<string, string>;
  isPlaylist?: boolean;
  videoId?: string;
}): Promise<{
  data: ArrayBuffer | string;
  contentType: string;
  fromCache: boolean;
  durationMs?: number;
  ttfbMs?: number;
} | null> => {
  const key = normalizeVideoCacheKey(params.url);
  if (!key) return null;
  const isPlaylist = Boolean(params.isPlaylist || /\.m3u8(\?|$)/i.test(key));

  // 1. Check CacheStorage first (works 100% offline + avoids duplicate downloads)
  const cached = await readCachedHlsAsset(key, isPlaylist);
  if (cached) {
    return { data: cached.data, contentType: cached.contentType, fromCache: true };
  }
  if (isOfflineNow() || params.signal?.aborted) {
    return null;
  }

  // 2. Deduplicate concurrent requests for the same playlist/segment URL
  const existing = inFlightHlsAssetMap.get(key);
  if (existing) {
    const shared = await existing;
    return shared ? { ...shared, fromCache: false } : null;
  }

  const task = (async (): Promise<{
    data: ArrayBuffer | string;
    contentType: string;
    durationMs: number;
    ttfbMs: number;
  } | null> => {
    const startedAt = typeof performance !== 'undefined' ? performance.now() : Date.now();
    try {
      const mergedHeaders = {
        ...getOptionalMastiMediaHeaders(key),
        ...(params.headers || {}),
      };
      const res = await fetch(key, {
        ...(Object.keys(mergedHeaders).length > 0 ? { headers: mergedHeaders } : {}),
        ...(params.signal ? { signal: params.signal } : {}),
      });
      const headersAt = typeof performance !== 'undefined' ? performance.now() : Date.now();
      const ttfbMs = Math.max(1, headersAt - startedAt);
      if (!res.ok) {
        if (res.status >= 500) reportMediaNetworkOutcome(false);
        return null;
      }
      reportMediaNetworkOutcome(true);
      const contentType = String(
        res.headers.get('content-type') ||
          (isPlaylist ? 'application/vnd.apple.mpegurl' : 'video/mp2t'),
      );
      if (isPlaylist) {
        const text = await res.text();
        if (!text || !text.includes('#EXTM3U')) return null;
        const doneAt = typeof performance !== 'undefined' ? performance.now() : Date.now();
        void writeCachedHlsAsset(key, text, contentType);
        return { data: text, contentType, durationMs: Math.max(1, doneAt - startedAt), ttfbMs };
      }
      const buf = await res.arrayBuffer();
      if (!buf || buf.byteLength < 64) return null;
      const doneAt = typeof performance !== 'undefined' ? performance.now() : Date.now();
      const durationMs = Math.max(16, doneAt - startedAt);
      recordObservedBandwidthSample(buf.byteLength, durationMs);
      void writeCachedHlsAsset(key, buf, contentType);
      return { data: buf, contentType, durationMs, ttfbMs };
    } catch (err: any) {
      if (err?.name !== 'AbortError' && !params.signal?.aborted) {
        reportMediaNetworkOutcome(false);
      }
      return null;
    } finally {
      inFlightHlsAssetMap.delete(key);
    }
  })();

  inFlightHlsAssetMap.set(key, task);
  const res = await task;
  return res ? { ...res, fromCache: false } : null;
};

// ── HLS & Byte-Range Startup Pre-warming (Conserves Mobile Data) ─────────
const warmHlsManifestAndInitialSegments = async (
  hlsUrl: string,
  videoId?: string,
  segmentCount = 2,
) => {
  if (!hlsUrl || isOfflineNow()) return;
  const key = normalizeVideoCacheKey(hlsUrl);
  const completedAt = warmedHlsCompletedAt.get(key) || 0;
  const completedSegs = warmedHlsSegmentCounts.get(key) || 0;
  if (
    completedAt &&
    Date.now() - completedAt < 5 * 60 * 1000 &&
    completedSegs >= segmentCount
  ) {
    return;
  }
  if (warmedHlsControllers.has(key)) return;

  const controller = new AbortController();
  warmedHlsControllers.set(key, controller);
  const startedAt = Date.now();
  try {
    const masterAsset = await fetchHlsAssetWithCache({
      url: key,
      signal: controller.signal,
      isPlaylist: true,
      videoId,
    });
    if (!masterAsset || typeof masterAsset.data !== 'string' || controller.signal.aborted) return;
    const masterText = masterAsset.data;

    const policy = evaluateNetworkQualityPolicy(videoId);
    const preferredQ = policy.targetQuality;
    const lines = masterText.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    const variantLines = lines.filter((l) => !l.startsWith('#'));
    const fastStartQ =
      policy.dataSaver || policy.mode === 'low_quality' || policy.mode === '2g' || policy.mode === '3g'
        ? '260p'
        : '360p';
    const chosenVariantRel =
      variantLines.find((l) => l.includes(`${fastStartQ}/`)) ||
      variantLines.find((l) => l.includes('360p/')) ||
      variantLines.find((l) => l.includes('260p/')) ||
      variantLines.find((l) => l.includes('240p/')) ||
      variantLines.find((l) => l.includes('480p/')) ||
      variantLines.find((l) => l.includes(`${preferredQ}/`)) ||
      variantLines[variantLines.length - 1] ||
      variantLines[0];
    if (!chosenVariantRel) return;

    const variantUrl = new URL(chosenVariantRel, key).toString();
    const playlistAsset = await fetchHlsAssetWithCache({
      url: variantUrl,
      signal: controller.signal,
      isPlaylist: true,
      videoId,
    });
    if (!playlistAsset || typeof playlistAsset.data !== 'string' || controller.signal.aborted) return;
    const playlistText = playlistAsset.data;

    const targetSegCount = Math.max(1, Math.min(14, segmentCount));
    const segRelList = playlistText
      .split(/\r?\n/)
      .map((l) => l.trim())
      .filter((l) => Boolean(l) && !l.startsWith('#'))
      .slice(0, targetSegCount);

    let warmedBytes = 0;
    let cachedAny = false;
    for (const segRel of segRelList) {
      if (controller.signal.aborted) break;
      const segUrl = new URL(segRel, variantUrl).toString();
      const segAsset = await fetchHlsAssetWithCache({
        url: segUrl,
        signal: controller.signal,
        isPlaylist: false,
        videoId,
      });
      if (segAsset && segAsset.data instanceof ArrayBuffer) {
        warmedBytes += segAsset.data.byteLength;
        cachedAny = true;
      }
    }
    if (cachedAny) {
      markHlsStreamCached(key, videoId, warmedBytes);
    }
    warmedHlsCompletedAt.set(key, Date.now());
    warmedHlsSegmentCounts.set(key, Math.max(completedSegs, targetSegCount));
    if (warmedHlsCompletedAt.size > 120) {
      const first = warmedHlsCompletedAt.keys().next().value;
      if (first) {
        warmedHlsCompletedAt.delete(first);
        warmedHlsSegmentCounts.delete(first);
      }
    }
    logVideoDebug(
      'preload',
      `Warmed HLS startup (${preferredQ}, ${segRelList.length} segs, ${Math.round(warmedBytes / 1024)}KB) in ${Date.now() - startedAt}ms`,
      { warmedBytes },
      videoId,
    );
  } catch {
    // Aborted or unavailable — fail silently
  } finally {
    warmedHlsControllers.delete(key);
  }
};

const warmMp4InitialByteRange = async (streamUrl: string, videoId?: string) => {
  if (!streamUrl || isOfflineNow() || isHlsStreamUrl(streamUrl)) return;
  const key = normalizeVideoCacheKey(streamUrl);
  if (metaMap.has(key) || inFlightTasks.has(key) || pendingQueue.some((t) => t.key === key)) {
    return;
  }
  const lastWarmed = warmedRangeUrls.get(key) || 0;
  if (lastWarmed && Date.now() - lastWarmed < 5 * 60 * 1000) return;
  warmedRangeUrls.set(key, Date.now());
  if (warmedRangeUrls.size > 120) {
    const first = warmedRangeUrls.keys().next().value;
    if (first) warmedRangeUrls.delete(first);
  }

  let directUrl = getResolvedStreamUrlSync(streamUrl);
  if (directUrl === streamUrl) {
    directUrl = await resolveDirectStreamUrl(streamUrl, { videoId });
  }
  const rangeEnd = isSlowNetworkConnection() ? 196607 : 524287; // 192KB on 4G/slow, 512KB on 5G/WiFi
  const controller = new AbortController();
  warmedHlsControllers.set(key, controller);
  const startedAt = Date.now();
  try {
    const isSameOrigin =
      directUrl.startsWith('/') ||
      (typeof window !== 'undefined' && directUrl.startsWith(window.location.origin));
    const res = await fetch(directUrl, {
      mode: isSameOrigin ? 'same-origin' : 'cors',
      credentials: 'omit',
      headers: {
        ...getOptionalMastiMediaHeaders(directUrl),
        Range: `bytes=0-${rangeEnd}`,
      },
      signal: controller.signal,
    });
    if (res.ok || res.status === 206) {
      const buf = await res.arrayBuffer();
      recordObservedBandwidthSample(buf.byteLength, Math.max(16, Date.now() - startedAt));
      logVideoDebug(
        'preload',
        `Warmed next-video byte range (${Math.round(buf.byteLength / 1024)}KB) in ${Date.now() - startedAt}ms`,
        { bytes: buf.byteLength },
        videoId,
      );
    }
  } catch {
  } finally {
    warmedHlsControllers.delete(key);
  }
};

// ── Background Download & Complete-File Verification ─────────────────────
const inferMimeType = (url: string, contentType: string | null, kind: 'video' | 'audio'): string => {
  const ct = String(contentType || '').split(';')[0].trim().toLowerCase();
  if (ct && !ct.includes('octet-stream') && !ct.includes('text/html')) {
    return ct;
  }
  if (kind === 'audio') return 'audio/mpeg';
  const lower = url.toLowerCase();
  if (lower.includes('.webm')) return 'video/webm';
  if (lower.includes('.mov')) return 'video/quicktime';
  return 'video/mp4';
};

const fetchCompleteMediaBlob = async (
  canonicalUrl: string,
  kind: 'video' | 'audio',
  signal: AbortSignal,
  videoId?: string,
): Promise<{ blob: Blob; mimeType: string; durationMs: number } | null> => {
  if (isHlsStreamUrl(canonicalUrl)) return null;
  const startedAt = Date.now();
  let directUrl = getResolvedStreamUrlSync(canonicalUrl);
  if (directUrl === canonicalUrl) {
    directUrl = await resolveDirectStreamUrl(canonicalUrl, { videoId });
  }
  if (signal.aborted) return null;

  const tryFetch = async (targetUrl: string): Promise<Response | null> => {
    try {
      const isSameOrigin =
        targetUrl.startsWith('/') ||
        (typeof window !== 'undefined' && targetUrl.startsWith(window.location.origin));
      const res = await fetch(targetUrl, {
        mode: isSameOrigin ? 'same-origin' : 'cors',
        credentials: 'omit',
        signal,
      });
      if (!res.ok || res.status === 206) {
        if (res.status === 403 || res.status === 404) {
          invalidateResolvedStreamUrl(targetUrl);
        }
        return null;
      }
      reportMediaNetworkOutcome(true);
      return res;
    } catch (err: any) {
      if (err?.name !== 'AbortError' && !signal.aborted) {
        reportMediaNetworkOutcome(false);
      }
      return null;
    }
  };

  let res = await tryFetch(directUrl);

  if (!res && directUrl !== canonicalUrl && !signal.aborted) {
    invalidateResolvedStreamUrl(directUrl);
    res = await tryFetch(canonicalUrl);
  }

  // Never fall back to proxying full multi-MB videos through our Node.js server during background caching.

  if (!res || signal.aborted) {
    return null;
  }

  const contentTypeHeader = res.headers.get('content-type');
  if (contentTypeHeader && contentTypeHeader.toLowerCase().includes('text/html')) {
    return null;
  }
  const expectedLengthHeader = res.headers.get('content-length');
  const expectedLength = expectedLengthHeader ? Number(expectedLengthHeader) : 0;

  // Enforce per-file cache cap scaled by device RAM tier & network
  const telemetry = getNetworkTelemetry();
  const devCapBytes = getDevicePerfProfile().maxCachedFileBytes;
  const netCapBytes = isWifiOrUnmeteredConnection()
    ? 22 * 1024 * 1024
    : telemetry.networkGeneration === '5g'
      ? 16 * 1024 * 1024
      : 12 * 1024 * 1024;
  const maxAllowedFileBytes = Math.min(devCapBytes, netCapBytes);
  if (expectedLength > maxAllowedFileBytes) {
    return null;
  }

  const blob = await res.blob();
  if (signal.aborted) return null;

  if (!blob || blob.size < MIN_VALID_MEDIA_BYTES || blob.size > maxAllowedFileBytes) return null;
  if (expectedLength > 0 && blob.size < Math.floor(expectedLength * 0.99)) {
    return null;
  }

  const elapsedMs = Date.now() - startedAt;
  recordObservedBandwidthSample(blob.size, elapsedMs);

  const mimeType = inferMimeType(canonicalUrl, contentTypeHeader, kind);
  return { blob, mimeType, durationMs: elapsedMs };
};

export const abortAllPendingNetworkPreloads = () => {
  if (deferredPreloadTimer) {
    clearTimeout(deferredPreloadTimer);
    deferredPreloadTimer = null;
  }
  while (staggeredPreloadTimers.length > 0) {
    const t = staggeredPreloadTimers.pop();
    if (t) clearTimeout(t);
  }
  pendingQueue.forEach((t) => t.controller.abort());
  pendingQueue.length = 0;
  inFlightTasks.forEach((t) => t.controller.abort());
  warmedHlsControllers.forEach((c) => c.abort());
  warmedHlsControllers.clear();
};

const pumpDownloadQueue = () => {
  if (isOfflineNow()) return;
  const devMaxConcurrency = getDevicePerfProfile().maxConcurrentCacheDownloads;
  const netConcurrency = isWifiOrUnmeteredConnection()
    ? 2
    : isSlowNetworkConnection()
      ? 1
      : 2;
  const maxConcurrency = Math.min(devMaxConcurrency, netConcurrency);
  while (activeDownloadCount < maxConcurrency && pendingQueue.length > 0) {
    pendingQueue.sort((a, b) => a.priority - b.priority);
    const task = pendingQueue.shift();
    if (!task) break;
    if (task.controller.signal.aborted) continue;
    if (metaMap.has(task.key) && ramBlobPool.has(task.key)) continue;

    activeDownloadCount += 1;
    inFlightTasks.set(task.key, task);

    void (async () => {
      try {
        if (metaMap.has(task.key)) {
          await hydrateCachedMediaKey(task.key);
          return;
        }
        const downloaded = await fetchCompleteMediaBlob(
          task.url,
          task.kind,
          task.controller.signal,
          task.videoId,
        );
        if (!downloaded || task.controller.signal.aborted) return;

        await enforceCacheBudgetAndCleanup(downloaded.blob.size);
        let stored = await writeBlobToDisk(task.key, downloaded.blob, downloaded.mimeType);
        if (!stored) {
          await enforceCacheBudgetAndCleanup(downloaded.blob.size, 0.35);
          stored = await writeBlobToDisk(task.key, downloaded.blob, downloaded.mimeType);
        }
        if (!stored) return;

        const now = Date.now();
        const entry: VideoCacheMeta = {
          key: task.key,
          url: task.url,
          videoId: task.videoId,
          quality: task.quality,
          mimeType: downloaded.mimeType,
          sizeBytes: downloaded.blob.size,
          cachedAt: now,
          lastAccessedAt: now,
          isComplete: true,
          kind: task.kind,
        };
        indexMetaEntry(entry);
        await idbPutMeta(entry);
        persistMetaIndexToLocalStorage();
        const blobUrl = putRamBlob(task.key, downloaded.blob);
        logVideoDebug(
          'preload',
          `Preloaded ${task.kind} (${task.quality || 'auto'}) in ${downloaded.durationMs}ms`,
          {
            sizeBytes: downloaded.blob.size,
            durationMs: downloaded.durationMs,
            priority: task.priority,
          },
          task.videoId,
        );
        emitCacheUpdate({
          key: task.key,
          videoId: task.videoId,
          blobUrl: blobUrl || undefined,
          reason: 'cached',
        });
      } catch {
        failedRecentlyAt.set(task.key, Date.now());
      } finally {
        inFlightTasks.delete(task.key);
        activeDownloadCount = Math.max(0, activeDownloadCount - 1);
        pumpDownloadQueue();
      }
    })();
  }
};

export const enqueueMediaCacheDownload = (params: {
  url: string;
  videoId?: string;
  quality?: string;
  kind?: 'video' | 'audio';
  priority?: number;
}) => {
  if (!isCacheableRemoteMediaUrl(params.url) || isHlsStreamUrl(params.url)) return;
  const key = normalizeVideoCacheKey(params.url);
  if (!key) return;

  if (metaMap.has(key)) {
    touchCachedMediaKey(key);
    if (!ramBlobPool.has(key)) {
      void hydrateCachedMediaKey(key);
    }
    return;
  }

  if (isOfflineNow()) return;

  const lastFail = failedRecentlyAt.get(key) || 0;
  if (lastFail && Date.now() - lastFail < 20_000) return;

  const priority = params.priority ?? 2;
  const activeTask = inFlightTasks.get(key);
  if (activeTask) {
    activeTask.priority = Math.min(activeTask.priority, priority);
    return;
  }

  const queuedTask = pendingQueue.find((t) => t.key === key);
  if (queuedTask) {
    queuedTask.priority = Math.min(queuedTask.priority, priority);
    return;
  }

  pendingQueue.push({
    key,
    url: key,
    videoId: params.videoId,
    quality: params.quality,
    kind: params.kind || 'video',
    priority,
    controller: new AbortController(),
  });
  pumpDownloadQueue();
};

const FEED_CACHE_BATCH_SIZE = 5;
const FEED_OFFLINE_BUFFER_SIZE = 6; // Active 0 + next 5 cached ahead for instant scroll & offline replay

/**
 * 5-video lookahead preload & offline cache:
 * - Active video (0) gets immediate startup priority and full persistent caching for 0 MB / offline replay
 * - Next +1..+5 videos pre-cache ahead in strict priority order so scrolling never shows a black screen
 *   and cached videos play with 0 MB data usage even when mobile data is turned off
 * - Strictly skips network downloads when offline or Wi-Fi-only restricted (disk hydration still runs)
 */
export const syncFeedVideoCacheWindow = (params: {
  videos: any[];
  activeIndex: number;
  preferredQuality: MastiVideoQuality | 'auto';
  qualityOverrides?: Record<string, MastiVideoQuality>;
  activeVideoReady?: boolean;
  allowNetworkPreload?: boolean;
}) => {
  const {
    videos,
    activeIndex,
    preferredQuality,
    qualityOverrides,
    activeVideoReady = false,
    allowNetworkPreload = true,
  } = params;
  if (!Array.isArray(videos) || videos.length === 0 || activeIndex < 0) return;

  if (
    !allowNetworkPreload ||
    (typeof document !== 'undefined' && document.visibilityState === 'hidden')
  ) {
    abortAllPendingNetworkPreloads();
    return;
  }

  const targetKeys = new Set<string>();
  const desiredTasks: Array<{
    key: string;
    url: string;
    videoId: string;
    quality: string;
    kind: 'video' | 'audio';
    priority: number;
    offset: number;
    rank: number;
    hintNextUrl?: string;
  }> = [];

  const devPerf = getDevicePerfProfile();
  const maxLookaheadTarget = Math.max(FEED_CACHE_BATCH_SIZE, devPerf.feedLookaheadCacheCount);

  const selectedIndices: Array<{ idx: number; offset: number; rank: number; priority: number }> = [];
  const seenIdx = new Set<number>();

  // 1. Active video (rank 0)
  selectedIndices.push({ idx: activeIndex, offset: 0, rank: 0, priority: 0 });
  seenIdx.add(activeIndex);

  // 2. Always target the next +1..+5 playable videos ahead of scroll
  let aheadRank = 0;
  for (let idx = activeIndex + 1; idx < videos.length && aheadRank < maxLookaheadTarget; idx++) {
    const cand = videos[idx];
    if (!cand || cand.isSponsoredAd || cand.isOfflineEndLoader) continue;
    aheadRank += 1;
    selectedIndices.push({
      idx,
      offset: idx - activeIndex,
      rank: aheadRank,
      priority: aheadRank,
    });
    seenIdx.add(idx);
  }

  // 3. Keep immediate previous playable video (-1) protected for instant 0 MB back-scroll
  for (let idx = activeIndex - 1; idx >= Math.max(0, activeIndex - 2); idx--) {
    const cand = videos[idx];
    if (!cand || cand.isSponsoredAd || seenIdx.has(idx)) continue;
    selectedIndices.push({ idx, offset: -1, rank: -1, priority: FEED_OFFLINE_BUFFER_SIZE + 2 });
    seenIdx.add(idx);
    break;
  }

  const activeItem = videos[activeIndex];
  const hintNextUrl = String(
    activeItem?.preloadHints?.nextHlsMasterUrl ||
      activeItem?.preloadHints?.nextVideoUrl ||
      '',
  ).trim();

  refreshStorageHeadroomFlag();
  const telemetry = getNetworkTelemetry();
  const offlineNow = isOfflineNow();
  const canDownloadAhead =
    !offlineNow &&
    !telemetry.wifiOnlyRestricted &&
    cachedStorageHasHeadroom;

  for (const { idx, offset, rank, priority } of selectedIndices) {
    const item = videos[idx];
    if (!item || item.isSponsoredAd) continue;

    const vid = String(item.id || '');
    const effQuality = (vid && qualityOverrides?.[vid]) || preferredQuality;
    const streamUrl =
      item.localAsset && !qualityOverrides?.[vid]
        ? String(item.localAsset)
        : getMastiBashQualityStreamUrl(item, effQuality) || String(item.url || '');

    const allowBackgroundNextVideoPrep =
      rank === 0 || (rank >= 1 && canDownloadAhead && rank <= FEED_CACHE_BATCH_SIZE);

    if (isCacheableRemoteMediaUrl(streamUrl) && allowBackgroundNextVideoPrep) {
      const key = normalizeVideoCacheKey(streamUrl);
      targetKeys.add(key);

      if (rank === 0 && !metaMap.has(key) && !isOfflineNow() && !isHlsStreamUrl(streamUrl)) {
        void resolveDirectStreamUrl(streamUrl, { videoId: vid }).then((resolved) => {
          if (resolved && resolved !== streamUrl) {
            emitCacheUpdate({ key, videoId: vid, reason: 'resolved' });
          }
        });
      }

      desiredTasks.push({
        key,
        url: key,
        videoId: vid,
        quality: String(effQuality),
        kind: 'video',
        priority,
        offset,
        rank,
        ...(rank === 1 && hintNextUrl && isCacheableRemoteMediaUrl(hintNextUrl)
          ? { hintNextUrl: normalizeVideoCacheKey(hintNextUrl) }
          : {}),
      });
    }

    const audioUrl = item.song?.audioUrl || item.song?.url;
    if (audioUrl && isCacheableRemoteMediaUrl(audioUrl) && allowBackgroundNextVideoPrep) {
      const audioKey = normalizeVideoCacheKey(audioUrl);
      targetKeys.add(audioKey);
      desiredTasks.push({
        key: audioKey,
        url: audioKey,
        videoId: vid,
        quality: 'audio',
        kind: 'audio',
        priority: priority + 0.2,
        offset,
        rank,
      });
    }
  }

  currentProtectedKeys = targetKeys;
  trimRamBlobPool();

  // Abort stale downloads & warmups outside active/rolling-batch window immediately
  for (let i = pendingQueue.length - 1; i >= 0; i--) {
    if (!targetKeys.has(pendingQueue[i].key)) {
      pendingQueue[i].controller.abort();
      pendingQueue.splice(i, 1);
    }
  }
  inFlightTasks.forEach((task) => {
    if (!targetKeys.has(task.key)) {
      task.controller.abort();
    }
  });
  warmedHlsControllers.forEach((controller, key) => {
    if (!targetKeys.has(key)) {
      controller.abort();
      warmedHlsControllers.delete(key);
    }
  });

  // Hydrate already-cached blobs from disk immediately (0 network MB)
  desiredTasks.forEach((t) => {
    if (metaMap.has(t.key)) {
      touchCachedMediaKey(t.key);
      if (t.kind === 'audio' || !isHlsStreamUrl(t.url)) {
        if (!ramBlobPool.has(t.key)) {
          void hydrateCachedMediaKey(t.key);
        }
      }
    }
  });

  if (deferredPreloadTimer) {
    clearTimeout(deferredPreloadTimer);
    deferredPreloadTimer = null;
  }
  while (staggeredPreloadTimers.length > 0) {
    const t = staggeredPreloadTimers.pop();
    if (t) clearTimeout(t);
  }

  // Skip network downloads while offline or Wi-Fi-only restricted (disk hydration above still runs).
  if (offlineNow || telemetry.wifiOnlyRestricted) {
    return;
  }

  const startDelayMs = activeVideoReady ? 60 : Math.max(120, devPerf.preloadDebounceMs);
  deferredPreloadTimer = setTimeout(() => {
    deferredPreloadTimer = null;
    if (
      isOfflineNow() ||
      (typeof document !== 'undefined' && document.visibilityState === 'hidden')
    ) {
      return;
    }

    const sortedTasks = [...desiredTasks]
      .filter((t) => t.rank >= 0 && t.rank <= FEED_CACHE_BATCH_SIZE)
      .sort((a, b) => a.priority - b.priority);

    sortedTasks.forEach((task) => {
      const staggerMs = task.rank === 0 ? 0 : Math.max(0, (task.rank - 1) * 140);
      const timer = setTimeout(() => {
        if (
          isOfflineNow() ||
          !currentProtectedKeys.has(task.key) ||
          (typeof document !== 'undefined' && document.visibilityState === 'hidden')
        ) {
          return;
        }
        if (task.kind === 'audio' || !isHlsStreamUrl(task.url)) {
          // Download complete MP4 / audio blob to CacheStorage + IndexedDB for 0 MB & offline replay
          if (!metaMap.has(task.key)) {
            enqueueMediaCacheDownload({
              url: task.url,
              videoId: task.videoId,
              quality: task.quality,
              kind: task.kind,
              priority: task.priority,
            });
          } else if (!ramBlobPool.has(task.key)) {
            void hydrateCachedMediaKey(task.key);
          }
        } else {
          // Warm HLS manifest + variant playlist + segments into CacheStorage for instant scroll & offline replay
          const segCount = task.rank === 0 ? 12 : task.rank <= 2 ? 8 : 6;
          void warmHlsManifestAndInitialSegments(task.url, task.videoId, segCount);
        }
      }, staggerMs);
      staggeredPreloadTimers.push(timer);
    });
  }, startDelayMs);
};

export const getVideoCacheStats = async (): Promise<VideoCacheStats> => {
  const maxBytes = await getEffectiveMaxCacheBytes();
  const entries = Array.from(metaMap.values());
  const totalBytes = entries.reduce((sum, m) => sum + (m.sizeBytes || 0), 0);
  return {
    totalEntries: entries.length,
    totalBytes,
    maxBytes,
    ramBlobCount: ramBlobPool.size,
    activeDownloads: activeDownloadCount,
    queuedDownloads: pendingQueue.length,
  };
};

export const clearAllVideoCache = async (): Promise<void> => {
  if (deferredPreloadTimer) {
    clearTimeout(deferredPreloadTimer);
    deferredPreloadTimer = null;
  }
  while (staggeredPreloadTimers.length > 0) {
    const t = staggeredPreloadTimers.pop();
    if (t) clearTimeout(t);
  }
  pendingQueue.forEach((t) => t.controller.abort());
  pendingQueue.length = 0;
  inFlightTasks.forEach((t) => t.controller.abort());
  inFlightTasks.clear();
  warmedHlsControllers.forEach((c) => c.abort());
  warmedHlsControllers.clear();
  warmedHlsCompletedAt.clear();
  warmedHlsSegmentCounts.clear();
  for (const key of Array.from(metaMap.keys())) {
    await evictCachedMediaKey(key);
  }
  try {
    if (typeof window !== 'undefined' && 'caches' in window) {
      await window.caches.delete(CACHE_STORAGE_NAME);
    }
  } catch {}
  try {
    if (typeof localStorage !== 'undefined') {
      localStorage.removeItem(META_INDEX_LS_KEY);
    }
  } catch {}
};

if (typeof window !== 'undefined') {
  (window as any).__mastiVideoCache = {
    getStats: getVideoCacheStats,
    getCachedKeys: () => Array.from(metaMap.keys()),
    getRamBlobKeys: () => Array.from(ramBlobPool.keys()),
    isCached: (url: string, videoId?: string) => isMediaCachedSync(url, videoId, true),
    clearAll: clearAllVideoCache,
  };
  subscribeRealInternetReachability((reachable) => {
    if (!reachable) {
      abortAllPendingNetworkPreloads();
      emitCacheUpdate({ reason: 'offline' });
    } else {
      failedRecentlyAt.clear();
      pumpDownloadQueue();
      emitCacheUpdate({ reason: 'online' });
    }
  });
  window.addEventListener('online', () => {
    if (!isOfflineNow()) {
      failedRecentlyAt.clear();
      pumpDownloadQueue();
      emitCacheUpdate({ reason: 'online' });
    }
  });
}
