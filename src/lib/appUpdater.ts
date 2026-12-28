import { Capacitor } from '@capacitor/core';
import { App as CapacitorApp } from '@capacitor/app';

declare const process: { env: Record<string, string | undefined> };

export interface WebsiteAppUpdateResponse {
  latestVersionName: string;
  latestVersionCode: number;
  downloadUrl: string;
  releaseNotes: string;
  updateAvailable: boolean;
}

export interface NativeAppUpdateInfo {
  apkVersionName: string;
  apkVersionCode: number;
}

export type AppUpdateStatus =
  | 'idle'
  | 'checking'
  | 'up_to_date'
  | 'update_available'
  | 'ota_ready'
  | 'ota_applied'
  | 'apk_available'
  | 'downloading_ota'
  | 'downloading_apk'
  | 'installing_apk'
  | 'ready_to_install'
  | 'needs_install_permission'
  | 'web_update_ready'
  | 'error';

export interface AppUpdateState {
  status: AppUpdateStatus;
  runningVersion: string;
  runningVersionCode: number;
  latestVersion?: string;
  latestVersionCode?: number;
  progress: number;
  downloadedBytes?: number;
  totalBytes?: number;
  releaseNotes?: string;
  apkUrl?: string;
  mandatory?: boolean;
  error?: string;
  lastCheckedAt?: number;
  promptNonce: number;
}

const readEnv = (key: string, fallback = ''): string => {
  try {
    const val = process?.env?.[key];
    if (typeof val === 'string' && val.trim()) return val.trim();
  } catch {}
  try {
    const metaVal = (import.meta as any)?.env?.[`VITE_${key}`] || (import.meta as any)?.env?.[key];
    if (typeof metaVal === 'string' && metaVal.trim()) return metaVal.trim();
  } catch {}
  return fallback;
};

export const BUNDLED_APP_VERSION = readEnv('APP_VERSION', '');
export const BUNDLED_APP_VERSION_CODE = Number(readEnv('APP_VERSION_CODE', '0')) || 0;
export const APP_UPDATE_WEBSITE_URL = readEnv(
  'APP_UPDATE_WEBSITE_URL',
  'https://masti-video.lovable.app',
).replace(/\/+$/, '');

export const UPDATE_CHECK_ERROR_MESSAGE = 'Update check nahi ho saka';
export const UP_TO_DATE_MESSAGE = 'Aap latest version par hain';

const LEGACY_WEBSITE_META_STORAGE_KEY = '@masti_website_update_meta_v1';

// Clear any legacy cached update response so stale data is never shown.
if (typeof window !== 'undefined') {
  try {
    window.localStorage.removeItem(LEGACY_WEBSITE_META_STORAGE_KEY);
  } catch {}
}

const getAndroidBridge = (): any => {
  if (typeof window === 'undefined') return null;
  return (window as any).AndroidBridge || null;
};

export const isNativeAndroidPlatform = (): boolean => {
  try {
    return Capacitor.isNativePlatform() && Capacitor.getPlatform() === 'android';
  } catch {
    return false;
  }
};

export const isNativeAndroidUpdateSupported = (): boolean => {
  const bridge = getAndroidBridge();
  return Boolean(bridge && typeof bridge.getAppUpdateNativeInfoJson === 'function');
};

export const getNativeAppUpdateInfo = (): NativeAppUpdateInfo | null => {
  try {
    const bridge = getAndroidBridge();
    if (!bridge || typeof bridge.getAppUpdateNativeInfoJson !== 'function') return null;
    const raw = bridge.getAppUpdateNativeInfoJson();
    if (!raw || typeof raw !== 'string') return null;
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object') return null;
    const apkVersionName =
      typeof parsed.apkVersionName === 'string' ? parsed.apkVersionName.trim() : '';
    const apkVersionCodeRaw = Number(parsed.apkVersionCode);
    const apkVersionCode =
      Number.isFinite(apkVersionCodeRaw) && apkVersionCodeRaw > 0 ? Math.floor(apkVersionCodeRaw) : 0;
    return {
      apkVersionName,
      apkVersionCode,
    };
  } catch {
    return null;
  }
};

let cachedNativeAppInfo: NativeAppUpdateInfo | null = null;
let nativeInfoPromise: Promise<NativeAppUpdateInfo | null> | null = null;

const getInjectedWindowAppInfo = (): NativeAppUpdateInfo | null => {
  if (typeof window === 'undefined') return null;
  try {
    const w = window as any;
    const apkVersionName =
      typeof w.__MASTI_APP_VERSION__ === 'string' ? w.__MASTI_APP_VERSION__.trim() : '';
    const codeRaw = Number(w.__MASTI_APP_VERSION_CODE__);
    const apkVersionCode =
      Number.isFinite(codeRaw) && codeRaw > 0 ? Math.floor(codeRaw) : 0;
    if (apkVersionName || apkVersionCode > 0) {
      return { apkVersionName, apkVersionCode };
    }
  } catch {}
  return null;
};

/**
 * Reads the real installed APK versionName from Android PackageInfo (AndroidBridge /
 * @capacitor/app / injected window meta), falling back to the Gradle-bundled version.
 */
export const getRunningAppVersion = (): string => {
  const bridgeInfo = getNativeAppUpdateInfo();
  if (bridgeInfo?.apkVersionName) {
    cachedNativeAppInfo = {
      apkVersionName: bridgeInfo.apkVersionName,
      apkVersionCode: bridgeInfo.apkVersionCode || cachedNativeAppInfo?.apkVersionCode || 0,
    };
    return bridgeInfo.apkVersionName;
  }
  if (cachedNativeAppInfo?.apkVersionName) {
    return cachedNativeAppInfo.apkVersionName;
  }
  const injected = getInjectedWindowAppInfo();
  if (injected?.apkVersionName) {
    return injected.apkVersionName;
  }
  return BUNDLED_APP_VERSION;
};

/**
 * Reads the real installed APK versionCode from Android PackageInfo (AndroidBridge /
 * @capacitor/app / injected window meta), falling back to the Gradle-bundled versionCode.
 */
export const getRunningAppVersionCode = (): number => {
  const bridgeInfo = getNativeAppUpdateInfo();
  if (bridgeInfo?.apkVersionCode && bridgeInfo.apkVersionCode > 0) {
    cachedNativeAppInfo = {
      apkVersionName: bridgeInfo.apkVersionName || cachedNativeAppInfo?.apkVersionName || '',
      apkVersionCode: bridgeInfo.apkVersionCode,
    };
    return bridgeInfo.apkVersionCode;
  }
  if (cachedNativeAppInfo?.apkVersionCode && cachedNativeAppInfo.apkVersionCode > 0) {
    return cachedNativeAppInfo.apkVersionCode;
  }
  const injected = getInjectedWindowAppInfo();
  if (injected?.apkVersionCode && injected.apkVersionCode > 0) {
    return injected.apkVersionCode;
  }
  return BUNDLED_APP_VERSION_CODE;
};

export const resolveNativeAppUpdateInfo = async (): Promise<NativeAppUpdateInfo | null> => {
  const bridgeInfo = getNativeAppUpdateInfo();
  if (bridgeInfo && (bridgeInfo.apkVersionName || bridgeInfo.apkVersionCode > 0)) {
    cachedNativeAppInfo = bridgeInfo;
    return bridgeInfo;
  }

  if (cachedNativeAppInfo && cachedNativeAppInfo.apkVersionName && cachedNativeAppInfo.apkVersionCode > 0) {
    return cachedNativeAppInfo;
  }

  if (isNativeAndroidPlatform()) {
    if (!nativeInfoPromise) {
      nativeInfoPromise = CapacitorApp.getInfo()
        .then((info) => {
          const apkVersionName = typeof info?.version === 'string' ? info.version.trim() : '';
          const buildNum = Number(info?.build);
          const apkVersionCode =
            Number.isFinite(buildNum) && buildNum > 0 ? Math.floor(buildNum) : 0;
          if (apkVersionName || apkVersionCode > 0) {
            cachedNativeAppInfo = { apkVersionName, apkVersionCode };
            return cachedNativeAppInfo;
          }
          return null;
        })
        .catch(() => null)
        .finally(() => {
          nativeInfoPromise = null;
        });
    }
    const pluginInfo = await nativeInfoPromise;
    if (pluginInfo) return pluginInfo;
  }

  const injected = getInjectedWindowAppInfo();
  if (injected) {
    cachedNativeAppInfo = injected;
    return injected;
  }

  if (BUNDLED_APP_VERSION || BUNDLED_APP_VERSION_CODE > 0) {
    return {
      apkVersionName: BUNDLED_APP_VERSION,
      apkVersionCode: BUNDLED_APP_VERSION_CODE,
    };
  }
  return null;
};

export const resolveSafeDownloadUrl = (rawUrl: unknown, baseUrl = APP_UPDATE_WEBSITE_URL): string => {
  const trimmed = String(rawUrl ?? '').trim();
  if (!trimmed) return '';
  try {
    const resolved = trimmed.startsWith('/')
      ? new URL(trimmed, baseUrl).toString()
      : new URL(trimmed).toString();
    if (resolved.startsWith('https://') || resolved.startsWith('http://')) {
      return resolved;
    }
    return '';
  } catch {
    return '';
  }
};

export const buildUpdateCheckUrl = (
  installedVersionCode: number,
  baseUrl = APP_UPDATE_WEBSITE_URL,
  cacheBust = Date.now(),
): string => {
  const cleanBase = baseUrl.replace(/\/+$/, '');
  return `${cleanBase}/api/app-update/latest?currentVersionCode=${encodeURIComponent(
    String(installedVersionCode),
  )}&t=${encodeURIComponent(String(cacheBust))}`;
};

export const parseWebsiteUpdateResponse = (
  raw: unknown,
  baseUrl = APP_UPDATE_WEBSITE_URL,
): WebsiteAppUpdateResponse | null => {
  if (!raw || typeof raw !== 'object') return null;
  const payload =
    (raw as any).data && typeof (raw as any).data === 'object' ? (raw as any).data : raw;

  const latestVersionName =
    typeof payload.latestVersionName === 'string' ? payload.latestVersionName.trim() : '';
  const latestVersionCodeRaw = Number(payload.latestVersionCode);
  const latestVersionCode =
    Number.isFinite(latestVersionCodeRaw) && latestVersionCodeRaw > 0
      ? Math.floor(latestVersionCodeRaw)
      : 0;
  const updateAvailable = payload.updateAvailable;
  const releaseNotes =
    typeof payload.releaseNotes === 'string' ? payload.releaseNotes.trim() : '';
  const downloadUrl = resolveSafeDownloadUrl(payload.downloadUrl, baseUrl);

  if (typeof updateAvailable !== 'boolean') return null;
  if (!latestVersionName || latestVersionCode <= 0) return null;
  if (updateAvailable && !downloadUrl) return null;

  return {
    latestVersionName,
    latestVersionCode,
    downloadUrl,
    releaseNotes,
    updateAvailable,
  };
};

export const evaluateWebsiteAppUpdate = async (options: {
  installedVersionName: string;
  installedVersionCode: number;
  baseUrl?: string;
  fetchImpl?: typeof fetch;
  timeoutMs?: number;
}): Promise<{
  status: 'apk_available' | 'up_to_date' | 'error';
  latestVersion?: string;
  latestVersionCode?: number;
  apkUrl?: string;
  releaseNotes?: string;
  error?: string;
}> => {
  const baseUrl = (options.baseUrl || APP_UPDATE_WEBSITE_URL).replace(/\/+$/, '');
  const installedCode = options.installedVersionCode;

  if (!baseUrl || !/^https?:\/\//i.test(baseUrl)) {
    return {
      status: 'error',
      latestVersion: undefined,
      latestVersionCode: undefined,
      apkUrl: undefined,
      releaseNotes: undefined,
      error: UPDATE_CHECK_ERROR_MESSAGE,
    };
  }

  if (!Number.isFinite(installedCode) || installedCode <= 0) {
    return {
      status: 'error',
      latestVersion: undefined,
      latestVersionCode: undefined,
      apkUrl: undefined,
      releaseNotes: undefined,
      error: UPDATE_CHECK_ERROR_MESSAGE,
    };
  }

  const doFetch = options.fetchImpl || (typeof fetch === 'function' ? fetch : null);
  if (!doFetch) {
    return {
      status: 'error',
      latestVersion: undefined,
      latestVersionCode: undefined,
      apkUrl: undefined,
      releaseNotes: undefined,
      error: UPDATE_CHECK_ERROR_MESSAGE,
    };
  }

  const timeoutMs = options.timeoutMs ?? 12000;
  const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
  const timer = controller ? setTimeout(() => controller.abort(), timeoutMs) : null;

  try {
    const url = buildUpdateCheckUrl(installedCode, baseUrl);
    // Keep request headers minimal (Accept only) so CORS preflight is not triggered;
    // cache: 'no-store' + timestamp query parameter guarantee a fresh response.
    const res = await doFetch(url, {
      method: 'GET',
      headers: {
        Accept: 'application/json',
      },
      cache: 'no-store',
      signal: controller?.signal,
    });
    if (!res.ok) {
      return {
        status: 'error',
        latestVersion: undefined,
        latestVersionCode: undefined,
        apkUrl: undefined,
        releaseNotes: undefined,
        error: UPDATE_CHECK_ERROR_MESSAGE,
      };
    }

    const json = await res.json();
    const parsed = parseWebsiteUpdateResponse(json, baseUrl);
    if (!parsed) {
      return {
        status: 'error',
        latestVersion: undefined,
        latestVersionCode: undefined,
        apkUrl: undefined,
        releaseNotes: undefined,
        error: UPDATE_CHECK_ERROR_MESSAGE,
      };
    }

    if (parsed.updateAvailable) {
      return {
        status: 'apk_available',
        latestVersion: parsed.latestVersionName,
        latestVersionCode: parsed.latestVersionCode,
        apkUrl: parsed.downloadUrl,
        releaseNotes: parsed.releaseNotes || undefined,
        error: undefined,
      };
    }

    return {
      status: 'up_to_date',
      latestVersion: parsed.latestVersionName,
      latestVersionCode: parsed.latestVersionCode,
      apkUrl: undefined,
      releaseNotes: parsed.releaseNotes || undefined,
      error: undefined,
    };
  } catch {
    return {
      status: 'error',
      latestVersion: undefined,
      latestVersionCode: undefined,
      apkUrl: undefined,
      releaseNotes: undefined,
      error: UPDATE_CHECK_ERROR_MESSAGE,
    };
  } finally {
    if (timer) clearTimeout(timer);
  }
};

let currentState: AppUpdateState = {
  status: 'idle',
  runningVersion: getRunningAppVersion(),
  runningVersionCode: getRunningAppVersionCode(),
  latestVersion: undefined,
  latestVersionCode: undefined,
  releaseNotes: undefined,
  apkUrl: undefined,
  progress: 0,
  error: undefined,
  promptNonce: 0,
};

const listeners = new Set<(state: AppUpdateState) => void>();

const setUpdateState = (patch: Partial<AppUpdateState>) => {
  currentState = {
    ...currentState,
    ...patch,
    runningVersion: getRunningAppVersion(),
    runningVersionCode: getRunningAppVersionCode(),
  };
  listeners.forEach((cb) => {
    try {
      cb(currentState);
    } catch {}
  });
};

export const getAppUpdateState = (): AppUpdateState => currentState;

export const subscribeAppUpdateState = (cb: (state: AppUpdateState) => void): (() => void) => {
  listeners.add(cb);
  cb(currentState);
  return () => {
    listeners.delete(cb);
  };
};

if (typeof window !== 'undefined') {
  window.addEventListener('masti-app-version-ready', () => {
    setUpdateState({});
  });
  (window as any).__onNativeApkDownloadProgress = (payload: {
    status?: string;
    progress?: number;
    error?: string;
    downloadedBytes?: number;
    totalBytes?: number;
  }) => {
    if (!payload || typeof payload !== 'object') return;
    const rawStatus = String(payload.status || '').trim();
    const rawPct = Number(payload.progress);
    const pct = Number.isFinite(rawPct) ? Math.max(0, Math.min(100, Math.round(rawPct))) : 0;
    const downloadedBytes = Number(payload.downloadedBytes) || 0;
    const totalBytes = Number(payload.totalBytes) || 0;
    const errorMsg = typeof payload.error === 'string' && payload.error.trim() ? payload.error.trim() : undefined;

    if (rawStatus === 'downloading') {
      setUpdateState({
        status: 'downloading_apk',
        progress: pct,
        downloadedBytes,
        totalBytes,
        error: undefined,
      });
    } else if (rawStatus === 'needs_install_permission') {
      setUpdateState({
        status: 'needs_install_permission',
        progress: 100,
        downloadedBytes: downloadedBytes || currentState.downloadedBytes,
        totalBytes: totalBytes || currentState.totalBytes,
        error: undefined,
      });
    } else if (rawStatus === 'installing') {
      setUpdateState({
        status: 'installing_apk',
        progress: 100,
        downloadedBytes: downloadedBytes || currentState.downloadedBytes,
        totalBytes: totalBytes || currentState.totalBytes,
        error: undefined,
      });
    } else if (rawStatus === 'ready_to_install') {
      setUpdateState({
        status: 'ready_to_install',
        progress: 100,
        downloadedBytes: downloadedBytes || currentState.downloadedBytes,
        totalBytes: totalBytes || currentState.totalBytes,
        error: undefined,
      });
    } else if (rawStatus === 'cancelled') {
      setUpdateState({
        status: currentState.apkUrl ? 'apk_available' : 'idle',
        progress: 0,
        downloadedBytes: 0,
        totalBytes: 0,
        error: undefined,
      });
    } else if (rawStatus === 'error') {
      setUpdateState({
        status: currentState.apkUrl ? 'apk_available' : 'error',
        progress: 0,
        downloadedBytes: 0,
        totalBytes: 0,
        error: errorMsg || 'APK download fail ho gaya. Dobara try karein.',
      });
    }
  };
  void resolveNativeAppUpdateInfo().then((info) => {
    if (info) setUpdateState({});
  });
}

let checkInFlight: Promise<AppUpdateState> | null = null;

export const checkForAppUpdates = async (options?: {
  manual?: boolean;
  autoDownload?: boolean;
  force?: boolean;
}): Promise<AppUpdateState> => {
  const manual = Boolean(options?.manual);

  // Never interrupt an active in-app APK download/install modal when app resumes
  if (
    !manual &&
    (currentState.status === 'downloading_apk' ||
      currentState.status === 'installing_apk' ||
      currentState.status === 'ready_to_install' ||
      currentState.status === 'needs_install_permission')
  ) {
    return currentState;
  }

  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    setUpdateState({
      status: 'error',
      latestVersion: undefined,
      latestVersionCode: undefined,
      apkUrl: undefined,
      releaseNotes: undefined,
      progress: 0,
      error: UPDATE_CHECK_ERROR_MESSAGE,
      lastCheckedAt: Date.now(),
    });
    return currentState;
  }

  if (checkInFlight) return checkInFlight;

  checkInFlight = (async () => {
    // Always clear previous latest metadata before fetching so stale responses never appear.
    setUpdateState({
      status: 'checking',
      latestVersion: undefined,
      latestVersionCode: undefined,
      apkUrl: undefined,
      releaseNotes: undefined,
      progress: 0,
      error: undefined,
    });

    await resolveNativeAppUpdateInfo();
    const installedVersionName = getRunningAppVersion();
    const installedVersionCode = getRunningAppVersionCode();

    const result = await evaluateWebsiteAppUpdate({
      installedVersionName,
      installedVersionCode,
    });

    if (result.status === 'apk_available') {
      setUpdateState({
        status: 'apk_available',
        latestVersion: result.latestVersion,
        latestVersionCode: result.latestVersionCode,
        apkUrl: result.apkUrl,
        releaseNotes: result.releaseNotes,
        mandatory: true,
        progress: 0,
        error: undefined,
        lastCheckedAt: Date.now(),
        promptNonce: currentState.promptNonce + 1,
      });
      return currentState;
    }

    if (result.status === 'up_to_date') {
      setUpdateState({
        status: 'up_to_date',
        latestVersion: result.latestVersion,
        latestVersionCode: result.latestVersionCode,
        apkUrl: undefined,
        releaseNotes: result.releaseNotes,
        mandatory: false,
        progress: 0,
        error: undefined,
        lastCheckedAt: Date.now(),
      });
      return currentState;
    }

    setUpdateState({
      status: 'error',
      latestVersion: undefined,
      latestVersionCode: undefined,
      apkUrl: undefined,
      releaseNotes: undefined,
      mandatory: false,
      progress: 0,
      error: result.error || UPDATE_CHECK_ERROR_MESSAGE,
      lastCheckedAt: Date.now(),
      ...(manual ? {} : {}),
    });
    return currentState;
  })().finally(() => {
    checkInFlight = null;
  });

  return checkInFlight;
};

/**
 * Starts downloading the verified APK inside the app with live percentage progress
 * and launches Android's system Package Installer when finished (never silently installs).
 * Falls back to browser download on web or older APK shells without the native downloader.
 */
export const applyAvailableAppUpdateNow = async (): Promise<boolean> => {
  const safeUrl = resolveSafeDownloadUrl(currentState.apkUrl);
  if (!safeUrl) return false;

  const bridge = getAndroidBridge();
  const isNative = isNativeAndroidPlatform();

  if (isNative && bridge) {
    if (
      currentState.status === 'needs_install_permission' &&
      typeof bridge.openInstallPermissionSettings === 'function'
    ) {
      return Boolean(bridge.openInstallPermissionSettings());
    }
    if (
      (currentState.status === 'ready_to_install' || currentState.status === 'installing_apk') &&
      typeof bridge.installPendingDownloadedApk === 'function'
    ) {
      const launched = Boolean(bridge.installPendingDownloadedApk());
      if (launched) return true;
    }
    if (typeof bridge.downloadAndInstallApk === 'function') {
      setUpdateState({
        status: 'downloading_apk',
        progress: 0,
        downloadedBytes: 0,
        totalBytes: 0,
        error: undefined,
      });
      const started = Boolean(
        bridge.downloadAndInstallApk(safeUrl, currentState.latestVersion || ''),
      );
      if (started) return true;
      setUpdateState({
        status: 'apk_available',
        progress: 0,
        error: 'Download start nahi ho saka. Dobara try karein.',
      });
      return false;
    }
    if (typeof bridge.openExternalUrl === 'function') {
      return Boolean(bridge.openExternalUrl(safeUrl));
    }
  }

  if (typeof window !== 'undefined' && typeof document !== 'undefined') {
    const a = document.createElement('a');
    a.href = safeUrl;
    a.target = '_blank';
    a.rel = 'noopener noreferrer';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    return true;
  }

  return false;
};

export const cancelAppUpdateDownload = (): void => {
  const bridge = getAndroidBridge();
  if (bridge && typeof bridge.cancelApkDownload === 'function') {
    try {
      bridge.cancelApkDownload();
    } catch {}
  }
  setUpdateState({
    status: currentState.apkUrl ? 'apk_available' : 'idle',
    progress: 0,
    downloadedBytes: 0,
    totalBytes: 0,
    error: undefined,
  });
};

export const openAppUpdateInBrowserFallback = (): boolean => {
  const safeUrl = resolveSafeDownloadUrl(currentState.apkUrl);
  if (!safeUrl) return false;
  const bridge = getAndroidBridge();
  if (isNativeAndroidPlatform() && bridge && typeof bridge.openExternalUrl === 'function') {
    return Boolean(bridge.openExternalUrl(safeUrl));
  }
  if (typeof window !== 'undefined' && typeof document !== 'undefined') {
    const a = document.createElement('a');
    a.href = safeUrl;
    a.target = '_blank';
    a.rel = 'noopener noreferrer';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    return true;
  }
  return false;
};
