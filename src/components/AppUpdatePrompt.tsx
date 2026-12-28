import React, { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { AppState, Platform } from 'react-native';
import {
  applyAvailableAppUpdateNow,
  cancelAppUpdateDownload,
  checkForAppUpdates,
  getAppUpdateState,
  openAppUpdateInBrowserFallback,
  subscribeAppUpdateState,
  type AppUpdateState,
} from '../lib/appUpdater';
import { getDevicePerfProfile } from '../lib/devicePerformance';
import { setWebModalBlockingNativeFeed } from '../lib/reelsNativeAd';

export const AppUpdatePrompt: React.FC = () => {
  const [state, setState] = useState<AppUpdateState>(getAppUpdateState);

  useEffect(() => {
    const unsub = subscribeAppUpdateState(setState);

    // Check fresh against the website API on app open
    void checkForAppUpdates({ manual: false, force: true });

    const appSub = AppState.addEventListener('change', (nextState) => {
      if (nextState === 'active') {
        void checkForAppUpdates({ manual: false, force: true });
      }
    });

    let onlineHandler: (() => void) | null = null;
    if (Platform.OS === 'web' && typeof window !== 'undefined') {
      onlineHandler = () => {
        void checkForAppUpdates({ manual: false, force: true });
      };
      window.addEventListener('online', onlineHandler);
    }

    return () => {
      unsub();
      appSub.remove();
      if (onlineHandler && typeof window !== 'undefined') {
        window.removeEventListener('online', onlineHandler);
      }
    };
  }, []);

  const isDownloading = state.status === 'downloading_apk';
  const isInstalling = state.status === 'installing_apk' || state.status === 'ready_to_install';
  const needsPermission = state.status === 'needs_install_permission';
  const hasAvailableUpdate =
    Boolean(state.latestVersion && state.apkUrl) &&
    (state.status === 'apk_available' || isDownloading || isInstalling || needsPermission);

  useEffect(() => {
    setWebModalBlockingNativeFeed('app_update_prompt', hasAvailableUpdate);
    return () => {
      setWebModalBlockingNativeFeed('app_update_prompt', false);
    };
  }, [hasAvailableUpdate]);

  const [portalHost, setPortalHost] = useState<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!hasAvailableUpdate || typeof document === 'undefined' || !document.body) {
      setPortalHost(null);
      return;
    }
    const host = document.createElement('div');
    host.id = 'masti-app-update-portal';
    host.style.position = 'fixed';
    host.style.inset = '0';
    host.style.zIndex = '2147483647';
    host.style.pointerEvents = 'auto';
    document.body.appendChild(host);
    setPortalHost(host);

    const observer = new MutationObserver(() => {
      if (document.body.lastElementChild !== host) {
        document.body.appendChild(host);
      }
    });
    observer.observe(document.body, { childList: true });

    return () => {
      observer.disconnect();
      host.remove();
      setPortalHost(null);
    };
  }, [hasAvailableUpdate]);

  if (!hasAvailableUpdate) return null;

  const latestVersionLabel = state.latestVersion ? `v${state.latestVersion}` : '';
  const installedVersionLabel = state.runningVersion ? `v${state.runningVersion}` : '';

  const formatMb = (bytes?: number) => {
    if (!bytes || !Number.isFinite(bytes) || bytes <= 0) return '';
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  };
  const pct = Math.max(0, Math.min(100, Math.round(state.progress || 0)));
  const downloadedLabel = formatMb(state.downloadedBytes);
  const totalLabel = formatMb(state.totalBytes);
  const sizeLabel =
    downloadedLabel && totalLabel
      ? `${downloadedLabel} / ${totalLabel}`
      : downloadedLabel || '';

  const buttonLabel = isDownloading
    ? `Downloading... ${pct}%`
    : needsPermission
      ? 'Allow Permission & Install'
      : isInstalling
        ? 'Install Now'
        : state.error
          ? 'Retry Download'
          : 'Update Now';

  const dialogNode = (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Update available"
      style={{
        position: 'fixed',
        inset: 0,
        zIndex: 2147483647,
        pointerEvents: 'auto',
        backgroundColor: getDevicePerfProfile().disableBackdropBlur
          ? 'rgba(0, 0, 0, 0.92)'
          : 'rgba(0, 0, 0, 0.84)',
        ...(getDevicePerfProfile().disableBackdropBlur
          ? {}
          : { backdropFilter: 'blur(12px)' }),
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '20px 18px',
        fontFamily: 'Inter, system-ui, -apple-system, sans-serif',
      }}
    >
      <div
        style={{
          width: '100%',
          maxWidth: 380,
          backgroundColor: '#131318',
          border: '1px solid rgba(255, 255, 255, 0.12)',
          borderRadius: 22,
          padding: '26px 22px 22px',
          boxShadow: '0 24px 60px rgba(0, 0, 0, 0.72)',
          color: '#ffffff',
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'center',
          textAlign: 'center',
        }}
      >
        <div
          style={{
            width: 98,
            height: 98,
            borderRadius: 16,
            backgroundColor: '#ffffff',
            padding: 8,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            overflow: 'hidden',
            marginBottom: 18,
            boxShadow: '0 6px 20px rgba(0, 0, 0, 0.35)',
          }}
        >
          <img
            src="/assets/aistudio/20261204_222936_3b174abf.jpg"
            alt="Masti Video"
            style={{ width: '100%', height: '100%', objectFit: 'contain' }}
          />
        </div>

        <div style={{ fontSize: 21, fontWeight: 800, color: '#ffffff', letterSpacing: -0.3 }}>
          {isDownloading
            ? 'Downloading update'
            : isInstalling || needsPermission
              ? 'Update ready'
              : 'Update available'}
        </div>

        <div
          style={{
            marginTop: 6,
            fontSize: 13.5,
            fontWeight: 600,
            color: '#FE2C55',
            display: 'flex',
            alignItems: 'center',
            gap: 6,
          }}
        >
          {installedVersionLabel ? (
            <>
              <span style={{ color: '#a1a1aa' }}>{installedVersionLabel}</span>
              <span style={{ color: '#71717a' }}>→</span>
            </>
          ) : null}
          <span>{latestVersionLabel}</span>
        </div>

        <div
          style={{
            width: '100%',
            marginTop: 16,
            backgroundColor: '#1b1b22',
            border: '1px solid rgba(255, 255, 255, 0.08)',
            borderRadius: 14,
            padding: '13px 14px',
            textAlign: 'left',
          }}
        >
          <div
            style={{
              fontSize: 11.5,
              fontWeight: 700,
              color: '#a1a1aa',
              textTransform: 'uppercase',
              letterSpacing: 0.6,
            }}
          >
            {state.releaseNotes ? 'Release Notes' : 'Update Info'}
          </div>
          <div style={{ fontSize: 13.5, color: '#e4e4e7', marginTop: 5, lineHeight: '19px' }}>
            {needsPermission
              ? 'Download complete ho gaya! Install karne ke liye "Allow from this source" permission ON karein.'
              : isInstalling
                ? 'Download complete ho gaya hai. Install screen khul rahi hai — agar na khule to niche Install Now dabayein.'
                : state.releaseNotes ||
                  'Masti Video ka naya version available hai. Latest features aur improvements ke liye app update karein.'}
          </div>
        </div>

        {isDownloading || isInstalling || needsPermission ? (
          <div style={{ width: '100%', marginTop: 16 }}>
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                fontSize: 12.5,
                fontWeight: 700,
                marginBottom: 8,
              }}
            >
              <span style={{ color: '#e4e4e7' }}>
                {isDownloading ? 'Downloading APK...' : 'Download complete'}
              </span>
              <span style={{ color: '#FE2C55' }}>{isDownloading ? `${pct}%` : '100%'}</span>
            </div>
            <div
              style={{
                width: '100%',
                height: 8,
                borderRadius: 999,
                backgroundColor: '#27272f',
                overflow: 'hidden',
              }}
            >
              <div
                style={{
                  width: `${isDownloading ? pct : 100}%`,
                  height: '100%',
                  borderRadius: 999,
                  background: 'linear-gradient(90deg, #FE2C55 0%, #FF5C7C 100%)',
                  transition: 'width 180ms ease-out',
                }}
              />
            </div>
            {sizeLabel ? (
              <div
                style={{
                  marginTop: 6,
                  fontSize: 12,
                  color: '#a1a1aa',
                  textAlign: 'right',
                }}
              >
                {sizeLabel}
              </div>
            ) : null}
          </div>
        ) : null}

        {state.error ? (
          <div
            style={{
              width: '100%',
              marginTop: 12,
              padding: '9px 12px',
              borderRadius: 10,
              backgroundColor: 'rgba(254, 44, 85, 0.14)',
              border: '1px solid rgba(254, 44, 85, 0.35)',
              color: '#ff90a6',
              fontSize: 12.5,
              lineHeight: '17px',
              textAlign: 'left',
            }}
          >
            {state.error}
          </div>
        ) : null}

        <div style={{ width: '100%', marginTop: 18, display: 'flex', flexDirection: 'column', gap: 10 }}>
          <button
            type="button"
            disabled={isDownloading}
            onClick={() => void applyAvailableAppUpdateNow()}
            style={{
              width: '100%',
              height: 48,
              borderRadius: 12,
              border: 'none',
              backgroundColor: isDownloading ? '#2f2f38' : '#FE2C55',
              color: '#ffffff',
              fontSize: 15,
              fontWeight: 700,
              cursor: isDownloading ? 'default' : 'pointer',
              opacity: isDownloading ? 0.9 : 1,
            }}
          >
            {buttonLabel}
          </button>

          {isDownloading ? (
            <button
              type="button"
              onClick={() => cancelAppUpdateDownload()}
              style={{
                width: '100%',
                height: 36,
                borderRadius: 10,
                border: 'none',
                backgroundColor: 'transparent',
                color: '#a1a1aa',
                fontSize: 13,
                fontWeight: 600,
                cursor: 'pointer',
              }}
            >
              Cancel
            </button>
          ) : state.error ? (
            <button
              type="button"
              onClick={() => void openAppUpdateInBrowserFallback()}
              style={{
                width: '100%',
                height: 36,
                borderRadius: 10,
                border: 'none',
                backgroundColor: 'transparent',
                color: '#a1a1aa',
                fontSize: 13,
                fontWeight: 600,
                cursor: 'pointer',
              }}
            >
              Browser me download karein
            </button>
          ) : null}
        </div>
      </div>
    </div>
  );

  if (typeof document !== 'undefined') {
    return portalHost ? createPortal(dialogNode, portalHost) : null;
  }

  return dialogNode;
};
