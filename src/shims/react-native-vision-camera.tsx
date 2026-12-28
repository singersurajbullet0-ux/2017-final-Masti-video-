import React, { forwardRef, memo, useEffect, useImperativeHandle, useRef, useState } from 'react';
import { StyleSheet, Text, TouchableOpacity, View } from './react-native';
import { getDevicePerfProfile } from '../lib/devicePerformance';

const getInitialProfileIndex = (facing: 'user' | 'environment'): number => {
  try {
    if (typeof window !== 'undefined' && window.localStorage) {
      const saved = Number(window.localStorage.getItem(`masti_cam_profile_${facing}`));
      if (Number.isInteger(saved) && saved >= 0 && saved <= 3) return saved;
    }
  } catch {}
  return 0;
};

const cachedCameraProfileIndex: Record<'user' | 'environment', number> = {
  user: getInitialProfileIndex('user'),
  environment: getInitialProfileIndex('environment'),
};

const CameraBase = forwardRef<any, any>(
  (
    {
      style,
      device,
      cameraDevice = 'back',
      torch = 'off',
      flash = 'off',
      isActive = true,
      zoom = 0,
      filterCss,
      tintColor,
      isMirrored = false,
      isZoomEffect = false,
      activeEffect = 'None',
      audio = true,
      children,
      ...props
    },
    ref,
  ) => {
    const videoRef = useRef<HTMLVideoElement | null>(null);
    const freezeCanvasRef = useRef<HTMLCanvasElement | null>(null);
    const hasFrozenFrameRef = useRef(false);
    const streamRef = useRef<MediaStream | null>(null);
    const activeDeviceIdRef = useRef<string | null>(null);
    const mediaRecorderRef = useRef<MediaRecorder | null>(null);
    const recordCanvasRafRef = useRef<number | null>(null);
    const recordVideoFrameCbRef = useRef<number | null>(null);
    const recordCanvasStreamRef = useRef<MediaStream | null>(null);
    const maxDurationTimerRef = useRef<any>(null);
    const recordedChunksRef = useRef<Blob[]>([]);
    const resolveRecordingRef = useRef<((res: { uri: string; posterUri?: string }) => void) | null>(null);
    const lastRecordedPosterRef = useRef<string>('');
    const isRecordingNowRef = useRef<boolean>(false);
    const targetZoomRef = useRef(Number(zoom) || 0);
    const renderedZoomRef = useRef(Number(zoom) || 0);
    const zoomRafIdRef = useRef<number | null>(null);
    const lastZoomFrameAtRef = useRef(0);
    const zoomAnimRef = useRef<{
      active: boolean;
      startZoom: number;
      endZoom: number;
      elapsedMs: number;
      durationMs: number;
    }>({
      active: false,
      startZoom: 0,
      endZoom: 0,
      elapsedMs: 0,
      durationMs: 330,
    });
    const lastImperativeZoomAtRef = useRef(0);
    const prevZoomPropRef = useRef(Number(zoom) || 0);
    const hwZoomCapsRef = useRef<{ min: number; max: number; step: number; base1x: number; ultraWideMin: number; maxRange: number; minNorm: number } | null>(null);
    const hwZoomSupportedRef = useRef(false);
    const hwZoomInFlightRef = useRef(false);
    const hwZoomConsecFailuresRef = useRef(0);
    const hwZoomReqSeqRef = useRef(0);
    const hwZoomWatchdogRef = useRef<any>(null);
    const lastSentHwNormZoomRef = useRef(-999);
    const lastSentHwValueRef = useRef(-999);
    const onZoomCapabilitiesRef = useRef<any>(props.onZoomCapabilities);
    onZoomCapabilitiesRef.current = props.onZoomCapabilities;
    const facingRef = useRef<'user' | 'environment'>('environment');
    const isMirroredRef = useRef<boolean>(Boolean(isMirrored));
    const isZoomEffectRef = useRef<boolean>(Boolean(isZoomEffect));
    const desiredTorchRef = useRef<boolean>(false);
    const torchRetryTimerRef = useRef<any>(null);

    const [cameraError, setCameraError] = useState(false);
    const [isStreamReady, setIsStreamReady] = useState(false);
    const fileInputRef = useRef<HTMLInputElement | null>(null);

    const facing = (typeof device === 'string' ? device : device?.position ?? cameraDevice ?? 'back') === 'front' ? 'user' : 'environment';
    facingRef.current = facing;
    isMirroredRef.current = Boolean(isMirrored);
    isZoomEffectRef.current = Boolean(isZoomEffect);
    const isTorchOn = Boolean(isActive) && (torch === 'on' || torch === true || flash === 'on' || flash === 'torch');
    desiredTorchRef.current = isTorchOn;
    const captureAudio = audio !== false;

    const clampNormZoom = (normalizedZoom: number) => {
      const minNorm = hwZoomCapsRef.current?.minNorm ?? 0;
      return Math.max(minNorm, Math.min(1, Number(normalizedZoom) || 0));
    };

    const normToHardwareZoom = (normalizedZoom: number) => {
      const caps = hwZoomCapsRef.current;
      if (!caps) return 1;
      const clamped = Math.max(caps.minNorm, Math.min(1, normalizedZoom));
      let rawZoom: number;
      if (clamped < 0 && caps.minNorm < 0 && caps.ultraWideMin < caps.base1x) {
        const frac = Math.max(0, Math.min(1, -clamped / Math.abs(caps.minNorm)));
        rawZoom = caps.base1x * Math.pow(caps.ultraWideMin / caps.base1x, frac);
      } else {
        const posT = Math.max(0, Math.min(1, clamped));
        rawZoom = caps.base1x * Math.pow(caps.maxRange / Math.max(0.1, caps.base1x), posT);
      }
      if (caps.step > 0 && caps.step < 0.5) {
        rawZoom = caps.min + Math.round((rawZoom - caps.min) / caps.step) * caps.step;
      }
      return Number(Math.max(caps.min, Math.min(caps.max, rawZoom)).toFixed(4));
    };

    // Instagram Reels-like deceleration curve: cubic-bezier(0.22, 1, 0.36, 1)
    const easeOutReels = (t: number) => {
      if (t <= 0) return 0;
      if (t >= 1) return 1;
      const p1x = 0.22;
      const p1y = 1.0;
      const p2x = 0.36;
      const p2y = 1.0;
      const sampleX = (u: number) => {
        const inv = 1 - u;
        return 3 * inv * inv * u * p1x + 3 * inv * u * u * p2x + u * u * u;
      };
      const sampleDX = (u: number) => {
        const inv = 1 - u;
        return 3 * inv * inv * p1x + 6 * inv * u * (p2x - p1x) + 3 * u * u * (1 - p2x);
      };
      const sampleY = (u: number) => {
        const inv = 1 - u;
        return 3 * inv * inv * u * p1y + 3 * inv * u * u * p2y + u * u * u;
      };
      let u = t;
      for (let i = 0; i < 4; i++) {
        const err = sampleX(u) - t;
        const d = sampleDX(u);
        if (Math.abs(err) < 1e-4 || Math.abs(d) < 1e-5) break;
        u = Math.max(0, Math.min(1, u - err / d));
      }
      return sampleY(u);
    };

    const getNowMs = () =>
      typeof performance !== 'undefined' && typeof performance.now === 'function'
        ? performance.now()
        : Date.now();

    const buildVideoTransform = (normalizedZoom: number) => {
      const clamped = Math.max(0, Math.min(1, normalizedZoom));
      // When hardware camera zoom is active, avoid stacking duplicate CSS scale on top of hardware zoom.
      const cssZoomFactor = hwZoomSupportedRef.current ? 1 : Math.pow(3.5, clamped);
      const visualScale = cssZoomFactor * (isZoomEffectRef.current ? 1.16 : 1);
      const flipSign = (facingRef.current === 'user') !== isMirroredRef.current ? -1 : 1;
      // Keep translate3d(0, 0, 0) present at all zoom levels so GPU compositor layer never drops at 1.0x
      const parts: string[] = ['translate3d(0, 0, 0)'];
      if (flipSign === -1) parts.push('scaleX(-1)');
      if (visualScale > 1.0002) parts.push(`scale(${visualScale.toFixed(4)})`);
      return parts.join(' ');
    };

    const flushHardwareZoom = (normalizedZoom: number) => {
      const stream = streamRef.current;
      const caps = hwZoomCapsRef.current;
      if (!stream || !caps || !hwZoomSupportedRef.current) return;
      const videoTrack = stream.getVideoTracks()[0];
      if (!videoTrack || videoTrack.readyState !== 'live') return;
      const clamped = Math.max(caps.minNorm, Math.min(1, normalizedZoom));
      if (hwZoomInFlightRef.current) return;
      const hwZoom = normToHardwareZoom(clamped);
      const isBoundary = clamped === caps.minNorm || clamped === 0 || clamped === 1;
      if (!isBoundary && Math.abs(hwZoom - lastSentHwValueRef.current) < 0.0008) return;

      const reqSeq = ++hwZoomReqSeqRef.current;
      hwZoomInFlightRef.current = true;
      lastSentHwNormZoomRef.current = clamped;
      lastSentHwValueRef.current = hwZoom;

      if (hwZoomWatchdogRef.current) {
        clearTimeout(hwZoomWatchdogRef.current);
      }
      // Watchdog prevents zoom lockup if phone's Camera2 HAL stalls briefly
      hwZoomWatchdogRef.current = setTimeout(() => {
        hwZoomWatchdogRef.current = null;
        if (hwZoomReqSeqRef.current !== reqSeq || !hwZoomInFlightRef.current) return;
        hwZoomInFlightRef.current = false;
        const desiredNorm = renderedZoomRef.current;
        if (Math.abs(desiredNorm - lastSentHwNormZoomRef.current) > 0.002) {
          flushHardwareZoom(desiredNorm);
        }
      }, 320);

      (videoTrack as any)
        .applyConstraints({ advanced: [{ zoom: hwZoom }] })
        .then(() => {
          if (hwZoomReqSeqRef.current !== reqSeq) return;
          hwZoomConsecFailuresRef.current = 0;
        })
        .catch(() => {
          if (hwZoomReqSeqRef.current !== reqSeq) return;
          hwZoomConsecFailuresRef.current += 1;
          // Only fall back to CSS transform after repeated failures so one transient HAL busy error never snaps preview
          if (hwZoomConsecFailuresRef.current >= 3) {
            hwZoomSupportedRef.current = false;
            if (videoRef.current) {
              videoRef.current.style.transform = buildVideoTransform(renderedZoomRef.current);
            }
          }
        })
        .finally(() => {
          if (hwZoomReqSeqRef.current !== reqSeq) return;
          if (hwZoomWatchdogRef.current) {
            clearTimeout(hwZoomWatchdogRef.current);
            hwZoomWatchdogRef.current = null;
          }
          hwZoomInFlightRef.current = false;
          if (!hwZoomSupportedRef.current) return;
          const desiredNorm = zoomAnimRef.current.active ? renderedZoomRef.current : targetZoomRef.current;
          const nextHw = normToHardwareZoom(desiredNorm);
          const needsFinalBoundaryFlush =
            (desiredNorm === caps.minNorm && lastSentHwNormZoomRef.current !== caps.minNorm) ||
            (desiredNorm === 0 && lastSentHwNormZoomRef.current !== 0) ||
            (desiredNorm === 1 && lastSentHwNormZoomRef.current !== 1);
          if (needsFinalBoundaryFlush || Math.abs(nextHw - lastSentHwValueRef.current) >= 0.0008) {
            flushHardwareZoom(desiredNorm);
          }
        });
    };

    const scheduleZoomAnimation = (animated = false, durationMs = 330) => {
      const target = targetZoomRef.current;
      const current = renderedZoomRef.current;

      if (animated && Math.abs(target - current) > 0.001) {
        const clampedDuration = Math.max(240, Math.min(380, durationMs));
        zoomAnimRef.current = {
          active: true,
          startZoom: current,
          endZoom: target,
          elapsedMs: 0,
          durationMs: clampedDuration,
        };
      } else {
        zoomAnimRef.current.active = false;
      }

      if (zoomRafIdRef.current !== null) return;
      lastZoomFrameAtRef.current = getNowMs();

      const step = (rafNow?: number) => {
        zoomRafIdRef.current = null;
        const now = typeof rafNow === 'number' && rafNow > 0 ? rafNow : getNowMs();
        const prevFrameAt = lastZoomFrameAtRef.current || now;
        lastZoomFrameAtRef.current = now;
        // Clamp per-frame delta so brief frame drops glide instead of teleporting
        const rawDeltaMs = Math.max(1, now - prevFrameAt);
        const clampedDeltaMs = Math.min(32, rawDeltaMs);
        const dtSec = clampedDeltaMs / 1000;

        const anim = zoomAnimRef.current;
        const targetNow = targetZoomRef.current;
        let next = targetNow;
        let keepRunning = false;

        if (anim.active) {
          anim.elapsedMs += clampedDeltaMs;
          const progress = Math.min(1, anim.elapsedMs / Math.max(1, anim.durationMs));
          const eased = easeOutReels(progress);
          next = progress >= 1 ? anim.endZoom : anim.startZoom + (anim.endZoom - anim.startZoom) * eased;
          if (progress >= 1) {
            anim.active = false;
          } else {
            keepRunning = true;
          }
        } else {
          const diff = targetNow - renderedZoomRef.current;
          if (Math.abs(diff) <= 0.0008) {
            next = targetNow;
          } else {
            // Frame-rate-independent exponential smoothing (~97% settled in ~85ms across 60Hz/120Hz)
            const alpha = 1 - Math.exp(-42 * dtSec);
            next = renderedZoomRef.current + diff * alpha;
            if (Math.abs(targetNow - next) <= 0.0008) {
              next = targetNow;
            } else {
              keepRunning = true;
            }
          }
        }

        renderedZoomRef.current = next;

        if (hwZoomSupportedRef.current) {
          // Drive native hardware camera zoom using smoothed frame-by-frame interpolation
          flushHardwareZoom(next);
        } else if (videoRef.current) {
          videoRef.current.style.transform = buildVideoTransform(next);
        }

        if (keepRunning) {
          if (typeof requestAnimationFrame === 'function') {
            zoomRafIdRef.current = requestAnimationFrame(step);
          }
        } else {
          renderedZoomRef.current = targetNow;
          if (hwZoomSupportedRef.current) {
            flushHardwareZoom(targetNow);
          } else if (videoRef.current) {
            videoRef.current.style.transform = buildVideoTransform(targetNow);
          }
        }
      };

      if (typeof requestAnimationFrame === 'function') {
        zoomRafIdRef.current = requestAnimationFrame(step);
      } else {
        zoomAnimRef.current.active = false;
        renderedZoomRef.current = target;
        if (videoRef.current) {
          videoRef.current.style.transform = buildVideoTransform(target);
        }
        flushHardwareZoom(target);
      }
    };

    const captureFreezeFrame = (sharp = false) => {
      const el = videoRef.current;
      const canvas = freezeCanvasRef.current;
      if (!el || !canvas || el.readyState < 2 || !el.videoWidth || !el.videoHeight) return;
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
        const scale = Math.max(targetW / vw, targetH / vh);
        const drawW = vw * scale;
        const drawH = vh * scale;
        const dx = (targetW - drawW) / 2;
        const dy = (targetH - drawH) / 2;
        ctx.save();
        ctx.clearRect(0, 0, targetW, targetH);
        const currentIsMirrored = el.style.transform?.includes('scaleX(-1)');
        if (currentIsMirrored) {
          ctx.translate(targetW, 0);
          ctx.scale(-1, 1);
        }
        ctx.drawImage(el, dx, dy, drawW, drawH);
        ctx.restore();
        hasFrozenFrameRef.current = true;
        canvas.style.filter = sharp ? 'none' : 'blur(12px) brightness(0.85)';
        canvas.style.transform = sharp ? 'none' : 'scale(1.06)';
        canvas.style.opacity = '1';
      } catch {}
    };

    const hideFreezeFrame = () => {
      hasFrozenFrameRef.current = false;
      if (freezeCanvasRef.current) {
        freezeCanvasRef.current.style.opacity = '0';
      }
    };

    const stopStream = (stream: MediaStream | null) => {
      if (!stream) return;
      try {
        stream.getTracks().forEach((track) => {
          try {
            track.stop();
          } catch {}
        });
      } catch {}
    };

    const acquireCameraStream = async (targetFacing: 'user' | 'environment', wantAudio = true): Promise<MediaStream> => {
      const prevDeviceId = activeDeviceIdRef.current;

      const tryConstraints = async (videoConstraint: any, withAudio: boolean) => {
        if (!withAudio) {
          return navigator.mediaDevices.getUserMedia({ video: videoConstraint, audio: false });
        }
        try {
          return await navigator.mediaDevices.getUserMedia({
            video: videoConstraint,
            audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false },
          });
        } catch (err: any) {
          if (err?.name === 'OverconstrainedError' || err?.name === 'ConstraintNotSatisfiedError') {
            return navigator.mediaDevices.getUserMedia({ video: videoConstraint, audio: true });
          }
          throw err;
        }
      };

      const getStreamWithOptionalAudio = async (videoConstraint: any) => {
        if (!wantAudio) return tryConstraints(videoConstraint, false);
        try {
          return await tryConstraints(videoConstraint, true);
        } catch (err: any) {
          if (err?.name === 'OverconstrainedError' || err?.name === 'ConstraintNotSatisfiedError') throw err;
          return tryConstraints(videoConstraint, false);
        }
      };

      // Strictly prefer full-sensor 4:3/3:4 wide-FOV HD modes so Android Camera2 cannot pick cropped low-res streams
      const exactPortrait43 = {
        aspectRatio: { exact: 3 / 4 },
        width: { ideal: 1080, max: 1440 },
        height: { ideal: 1440, max: 1920 },
        frameRate: { ideal: 30, max: 30 },
      };
      const exactLandscape43 = {
        aspectRatio: { exact: 4 / 3 },
        width: { ideal: 1440, max: 1920 },
        height: { ideal: 1080, max: 1440 },
        frameRate: { ideal: 30, max: 30 },
      };
      const capped43Fallback = {
        aspectRatio: { ideal: 3 / 4 },
        width: { ideal: 1080, max: 1440 },
        height: { ideal: 1440, max: 1920 },
        frameRate: { ideal: 30 },
      };
      const profiles = [exactPortrait43, exactLandscape43, capped43Fallback, {}];
      const startIdx = cachedCameraProfileIndex[targetFacing] || 0;
      const orderedIndices = [
        startIdx,
        ...profiles.map((_, i) => i).filter((i) => i !== startIdx),
      ];
      const tryVideoProfiles = async (base: any): Promise<MediaStream> => {
        for (const idx of orderedIndices) {
          try {
            const s = await getStreamWithOptionalAudio({ ...base, ...profiles[idx] });
            cachedCameraProfileIndex[targetFacing] = idx;
            try {
              if (typeof window !== 'undefined' && window.localStorage) {
                window.localStorage.setItem(`masti_cam_profile_${targetFacing}`, String(idx));
              }
            } catch {}
            return s;
          } catch {}
        }
        return await getStreamWithOptionalAudio(base);
      };
      try {
        const exactStream = await tryVideoProfiles({ facingMode: { exact: targetFacing } });
        const track = exactStream.getVideoTracks()[0];
        activeDeviceIdRef.current = track?.getSettings?.()?.deviceId || null;
        return exactStream;
      } catch {
        try {
          const exactStreamFallback = await getStreamWithOptionalAudio({ facingMode: { exact: targetFacing } });
          const track = exactStreamFallback.getVideoTracks()[0];
          activeDeviceIdRef.current = track?.getSettings?.()?.deviceId || null;
          return exactStreamFallback;
        } catch {}
        try {
          if (typeof navigator.mediaDevices?.enumerateDevices === 'function') {
            const videoInputs = (await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === 'videoinput');
            if (videoInputs.length > 1) {
              const wantFront = targetFacing === 'user';
              let matched = videoInputs.find((d) => {
                const label = (d.label || '').toLowerCase();
                if (!label) return false;
                return wantFront
                  ? /front|user|selfie|facetime|integrated/.test(label)
                  : /back|rear|environment|wide|main/.test(label);
              });
              if (!matched && prevDeviceId) {
                matched = videoInputs.find((d) => d.deviceId && d.deviceId !== prevDeviceId);
              }
              if (matched?.deviceId) {
                const byIdStream = await tryVideoProfiles({ deviceId: { exact: matched.deviceId } });
                activeDeviceIdRef.current = matched.deviceId;
                return byIdStream;
              }
            }
          }
        } catch {}

        try {
          const softStream = await tryVideoProfiles({ facingMode: targetFacing });
          const track = softStream.getVideoTracks()[0];
          activeDeviceIdRef.current = track?.getSettings?.()?.deviceId || null;
          return softStream;
        } catch {
          const genericStream = await getStreamWithOptionalAudio(true);
          const track = genericStream.getVideoTracks()[0];
          activeDeviceIdRef.current = track?.getSettings?.()?.deviceId || null;
          return genericStream;
        }
      }
    };

    const clearTorchRetryTimer = () => {
      if (torchRetryTimerRef.current) {
        clearTimeout(torchRetryTimerRef.current);
        torchRetryTimerRef.current = null;
      }
    };

    const applyTorchToStream = async (stream: MediaStream | null, turnOn: boolean, attempt = 0): Promise<boolean> => {
      if (attempt === 0) {
        clearTorchRetryTimer();
      }
      if (!stream) return false;
      const videoTrack = stream.getVideoTracks()[0];
      if (!videoTrack || videoTrack.readyState !== 'live') return false;

      // On front camera, only attempt hardware torch if the track explicitly advertises torch capability.
      if (facingRef.current === 'user' && turnOn) {
        try {
          const frontCaps: any = typeof videoTrack.getCapabilities === 'function' ? videoTrack.getCapabilities() : null;
          if (!frontCaps || !frontCaps.torch) {
            return false;
          }
        } catch {
          return false;
        }
      }

      let applied = false;
      try {
        await (videoTrack as any).applyConstraints({ advanced: [{ torch: turnOn }] });
        applied = true;
      } catch {
        try {
          await (videoTrack as any).applyConstraints({ torch: turnOn });
          applied = true;
        } catch {
          applied = false;
        }
      }

      let confirmedState = applied;
      try {
        const settings: any = typeof videoTrack.getSettings === 'function' ? videoTrack.getSettings() : null;
        if (settings && typeof settings.torch === 'boolean') {
          confirmedState = settings.torch === turnOn;
        }
      } catch {}

      if (
        turnOn &&
        !confirmedState &&
        attempt < 4 &&
        desiredTorchRef.current &&
        streamRef.current === stream &&
        facingRef.current === 'environment'
      ) {
        const delays = [60, 140, 260, 480];
        const delayMs = delays[Math.min(attempt, delays.length - 1)];
        clearTorchRetryTimer();
        torchRetryTimerRef.current = setTimeout(() => {
          torchRetryTimerRef.current = null;
          if (desiredTorchRef.current && streamRef.current === stream) {
            void applyTorchToStream(stream, true, attempt + 1);
          }
        }, delayMs);
      }
      return confirmedState;
    };

    const captureFastPosterDataUrl = (): string => {
      const el = videoRef.current;
      if (!el || el.readyState < 2 || !el.videoWidth || !el.videoHeight) return '';
      try {
        const maxW = 480;
        const scale = Math.min(1, maxW / el.videoWidth);
        const w = Math.max(1, Math.round(el.videoWidth * scale));
        const h = Math.max(1, Math.round(el.videoHeight * scale));
        const c = document.createElement('canvas');
        c.width = w;
        c.height = h;
        const ctx = c.getContext('2d');
        if (!ctx) return '';
        const currentIsMirrored = el.style.transform?.includes('scaleX(-1)');
        if (currentIsMirrored) {
          ctx.translate(w, 0);
          ctx.scale(-1, 1);
        }
        ctx.drawImage(el, 0, 0, w, h);
        return c.toDataURL('image/jpeg', 0.72);
      } catch {
        return '';
      }
    };

    const cleanupRecordCanvas = () => {
      if (recordCanvasRafRef.current !== null) {
        if (typeof cancelAnimationFrame === 'function') {
          cancelAnimationFrame(recordCanvasRafRef.current);
        }
        recordCanvasRafRef.current = null;
      }
      if (recordVideoFrameCbRef.current !== null) {
        const vid = videoRef.current as any;
        if (vid && typeof vid.cancelVideoFrameCallback === 'function') {
          try {
            vid.cancelVideoFrameCallback(recordVideoFrameCbRef.current);
          } catch {}
        }
        recordVideoFrameCbRef.current = null;
      }
      if (recordCanvasStreamRef.current) {
        try {
          recordCanvasStreamRef.current.getVideoTracks().forEach((t) => {
            try { t.stop(); } catch {}
          });
        } catch {}
        recordCanvasStreamRef.current = null;
      }
    };

    const startRecorder = (stream: MediaStream, maxDuration: number) => {
      try {
        cleanupRecordCanvas();
        if (maxDurationTimerRef.current) {
          clearTimeout(maxDurationTimerRef.current);
          maxDurationTimerRef.current = null;
        }
        const hasAudioTrack = stream.getAudioTracks().length > 0;

        // Use zero-copy direct hardware stream whenever upright & no software mirror/zoom overlay is needed;
        // otherwise lock canvas capture 1:1 with decoded camera frames at 1080p HD so playback never stutters.
        let recordStream: MediaStream = stream;
        const el = videoRef.current;
        const isPortraitViewport = typeof window === 'undefined' ? true : window.innerHeight >= window.innerWidth;
        const mirroredAtStart = (facingRef.current === 'user') !== isMirroredRef.current;
        const isSourceLandscape = Boolean(el && el.videoWidth > 0 && el.videoHeight > 0 && el.videoWidth > el.videoHeight);
        const needsCanvas =
          mirroredAtStart ||
          isZoomEffectRef.current ||
          !hwZoomSupportedRef.current ||
          (isPortraitViewport && isSourceLandscape);

        if (
          needsCanvas &&
          el &&
          el.videoWidth > 0 &&
          el.videoHeight > 0 &&
          isPortraitViewport &&
          typeof document !== 'undefined'
        ) {
          const probeCanvas = document.createElement('canvas');
          if (typeof (probeCanvas as any).captureStream === 'function') {
            const devPerf = getDevicePerfProfile();
            const srcLong = Math.max(el.videoWidth, el.videoHeight);
            const use1080 = !devPerf.isLowEnd && srcLong >= 1080;
            const targetW = use1080 ? 1080 : 720;
            const targetH = use1080 ? 1920 : 1280;
            probeCanvas.width = targetW;
            probeCanvas.height = targetH;
            const ctx = (probeCanvas.getContext('2d', { alpha: false, desynchronized: true } as any) ||
              probeCanvas.getContext('2d')) as CanvasRenderingContext2D | null;
            if (ctx) {
              ctx.imageSmoothingEnabled = true;
              ctx.imageSmoothingQuality = devPerf.isLowEnd ? 'medium' : 'high';

              let canvasVideoTrack: any = null;
              const drawPortraitFrame = () => {
                const vid = videoRef.current;
                if (!vid || vid.readyState < 2 || !vid.videoWidth || !vid.videoHeight) return;
                try {
                  const vw = vid.videoWidth;
                  const vh = vid.videoHeight;
                  const cssZoomFactor = hwZoomSupportedRef.current
                    ? 1
                    : Math.pow(3.5, Math.max(0, Math.min(1, renderedZoomRef.current)));
                  const zoomMul = cssZoomFactor * (isZoomEffectRef.current ? 1.16 : 1);
                  const scale = Math.max(targetW / vw, targetH / vh) * zoomMul;
                  const drawW = vw * scale;
                  const drawH = vh * scale;
                  const dx = (targetW - drawW) / 2;
                  const dy = (targetH - drawH) / 2;
                  ctx.save();
                  const mirrored = (facingRef.current === 'user') !== isMirroredRef.current;
                  if (mirrored) {
                    ctx.translate(targetW, 0);
                    ctx.scale(-1, 1);
                  }
                  ctx.drawImage(vid, dx, dy, drawW, drawH);
                  ctx.restore();
                  if (canvasVideoTrack && typeof canvasVideoTrack.requestFrame === 'function') {
                    canvasVideoTrack.requestFrame();
                  }
                } catch {}
              };

              const probeStreamCheck: MediaStream = (probeCanvas as any).captureStream(0);
              const probeTrack: any = probeStreamCheck.getVideoTracks()[0];
              const supportsManualRequestFrame = Boolean(probeTrack && typeof probeTrack.requestFrame === 'function');
              const canvasStream: MediaStream = supportsManualRequestFrame
                ? probeStreamCheck
                : (() => {
                    try { probeTrack?.stop?.(); } catch {}
                    return (probeCanvas as any).captureStream(30);
                  })();
              canvasVideoTrack = supportsManualRequestFrame ? probeTrack : null;

              // Paint frame 0 immediately so clip never starts black
              drawPortraitFrame();

              if (typeof (el as any).requestVideoFrameCallback === 'function') {
                const pumpRvfc = () => {
                  drawPortraitFrame();
                  const vid = videoRef.current as any;
                  if (vid && typeof vid.requestVideoFrameCallback === 'function') {
                    recordVideoFrameCbRef.current = vid.requestVideoFrameCallback(pumpRvfc);
                  }
                };
                recordVideoFrameCbRef.current = (el as any).requestVideoFrameCallback(pumpRvfc);
              } else if (typeof requestAnimationFrame === 'function') {
                let lastVideoTime = -1;
                const pumpRaf = () => {
                  const vid = videoRef.current;
                  if (vid) {
                    const ct = vid.currentTime;
                    if (ct !== lastVideoTime || supportsManualRequestFrame) {
                      lastVideoTime = ct;
                      drawPortraitFrame();
                    }
                  }
                  recordCanvasRafRef.current = requestAnimationFrame(pumpRaf);
                };
                recordCanvasRafRef.current = requestAnimationFrame(pumpRaf);
              }

              recordCanvasStreamRef.current = canvasStream;
              recordStream = new MediaStream([
                ...canvasStream.getVideoTracks(),
                ...stream.getAudioTracks(),
              ]);
            }
          }
        }

        // Prefer hardware-accelerated H.264/MP4 before software VP8 so mobile WebView never lags/freezes
        const mimeCandidates = hasAudioTrack
          ? [
              'video/mp4;codecs=avc1.42E01E,mp4a.40.2',
              'video/mp4;codecs=avc1',
              'video/mp4',
              'video/webm;codecs=h264,opus',
              'video/webm;codecs=vp8,opus',
              'video/webm',
            ]
          : [
              'video/mp4;codecs=avc1.42E01E',
              'video/mp4;codecs=avc1',
              'video/mp4',
              'video/webm;codecs=h264',
              'video/webm;codecs=vp8',
              'video/webm',
            ];
        const mimeType =
          (typeof MediaRecorder.isTypeSupported === 'function'
            ? mimeCandidates.find((c) => MediaRecorder.isTypeSupported(c))
            : '') || '';

        let recorder: MediaRecorder;
        try {
          recorder = new MediaRecorder(recordStream, {
            ...(mimeType ? { mimeType } : {}),
            videoBitsPerSecond: 10_000_000,
            ...(hasAudioTrack ? { audioBitsPerSecond: 128_000 } : {}),
          });
        } catch {
          try {
            recorder = new MediaRecorder(recordStream, {
              ...(mimeType ? { mimeType } : {}),
              videoBitsPerSecond: 6_500_000,
              ...(hasAudioTrack ? { audioBitsPerSecond: 128_000 } : {}),
            });
          } catch {
            try {
              recorder = new MediaRecorder(recordStream, {
                ...(mimeType ? { mimeType } : {}),
                videoBitsPerSecond: 3_500_000,
                ...(hasAudioTrack ? { audioBitsPerSecond: 96_000 } : {}),
              });
            } catch {
              try {
                recorder = mimeType ? new MediaRecorder(recordStream, { mimeType }) : new MediaRecorder(recordStream);
              } catch {
                recorder = new MediaRecorder(recordStream);
              }
            }
          }
        }
        const effectiveMimeType = recorder.mimeType || mimeType || 'video/mp4';
        mediaRecorderRef.current = recorder;
        recordedChunksRef.current = [];
        lastRecordedPosterRef.current = '';
        isRecordingNowRef.current = true;
        if (videoRef.current) {
          videoRef.current.style.transition = 'opacity 140ms ease-out';
        }

        recorder.ondataavailable = (event) => {
          if (event.data && event.data.size > 0) recordedChunksRef.current.push(event.data);
        };

        recorder.onstop = () => {
          cleanupRecordCanvas();
          isRecordingNowRef.current = false;
          if (videoRef.current) {
            videoRef.current.style.transition = 'opacity 140ms ease-out, filter 160ms ease-out';
          }
          if (maxDurationTimerRef.current) {
            clearTimeout(maxDurationTimerRef.current);
            maxDurationTimerRef.current = null;
          }
          const posterUri = lastRecordedPosterRef.current || captureFastPosterDataUrl() || '';
          const blob = new Blob(recordedChunksRef.current, { type: effectiveMimeType });
          recordedChunksRef.current = [];
          const uri = URL.createObjectURL(blob);
          if (resolveRecordingRef.current) {
            resolveRecordingRef.current({ uri, ...(posterUri ? { posterUri } : {}) });
            resolveRecordingRef.current = null;
          }
        };

        try {
          // Single contiguous recording (no 1s fMP4 slicing) eliminates 1-second boundary stutters during Review playback
          recorder.start();
        } catch {
          recorder.start(1000);
        }

        if (maxDuration) {
          maxDurationTimerRef.current = setTimeout(() => {
            maxDurationTimerRef.current = null;
            if (mediaRecorderRef.current && mediaRecorderRef.current.state === 'recording') {
              lastRecordedPosterRef.current = captureFastPosterDataUrl();
              mediaRecorderRef.current.stop();
            }
          }, maxDuration * 1000);
        }
      } catch (e) {
        cleanupRecordCanvas();
        isRecordingNowRef.current = false;
        console.warn('startRecorder error:', e);
        if (resolveRecordingRef.current) {
          resolveRecordingRef.current({ uri: '' });
          resolveRecordingRef.current = null;
        }
      }
    };

    useImperativeHandle(ref, () => ({
      recordAsync: async ({ maxDuration = 60 } = {}) => {
        recordedChunksRef.current = [];
        lastRecordedPosterRef.current = '';
        return new Promise((resolve) => {
          resolveRecordingRef.current = resolve;
          try {
            if (!streamRef.current) {
              acquireCameraStream(facing, captureAudio)
                .then(async (s) => {
                  streamRef.current = s;
                  if (videoRef.current) {
                    videoRef.current.srcObject = s;
                    videoRef.current.play().then(() => setIsStreamReady(true)).catch(() => {});
                  }
                  if (isTorchOn && facing === 'environment') await applyTorchToStream(s, true);
                  startRecorder(s, maxDuration);
                })
                .catch((err) => {
                  console.warn('getUserMedia record error:', err);
                  setCameraError(true);
                  if (fileInputRef.current) fileInputRef.current.click();
                  else resolve({ uri: '' });
                });
            } else {
              startRecorder(streamRef.current, maxDuration);
            }
          } catch (err) {
            console.warn('recordAsync error:', err);
            resolve({ uri: '' });
          }
        });
      },
      stopRecording: () => {
        if (maxDurationTimerRef.current) {
          clearTimeout(maxDurationTimerRef.current);
          maxDurationTimerRef.current = null;
        }
        try {
          if (mediaRecorderRef.current && mediaRecorderRef.current.state === 'recording') {
            // Capture and hold the sharp last visible live frame so stopping recording never flashes black
            captureFreezeFrame(true);
            if (!lastRecordedPosterRef.current) {
              lastRecordedPosterRef.current = captureFastPosterDataUrl();
            }
            mediaRecorderRef.current.stop();
          } else if (resolveRecordingRef.current) {
            isRecordingNowRef.current = false;
            resolveRecordingRef.current({ uri: '' });
            resolveRecordingRef.current = null;
          }
        } catch (e) {
          isRecordingNowRef.current = false;
          console.warn('stopRecording error:', e);
        }
      },
      captureLastFrameDataUrl: captureFastPosterDataUrl,
      takePhoto: async () => {
        const el = videoRef.current;
        if (!el || el.readyState < 2 || !el.videoWidth || !el.videoHeight) {
          return { path: '' };
        }
        try {
          const maxW = 1080;
          const scale = Math.min(1, maxW / el.videoWidth);
          const w = Math.max(1, Math.round(el.videoWidth * scale));
          const h = Math.max(1, Math.round(el.videoHeight * scale));
          const c = document.createElement('canvas');
          c.width = w;
          c.height = h;
          const ctx = c.getContext('2d');
          if (!ctx) return { path: '' };
          const currentIsMirrored = el.style.transform?.includes('scaleX(-1)');
          if (currentIsMirrored) {
            ctx.translate(w, 0);
            ctx.scale(-1, 1);
          }
          ctx.drawImage(el, 0, 0, w, h);
          const dataUrl = c.toDataURL('image/jpeg', 0.92);
          return { path: dataUrl, uri: dataUrl };
        } catch {
          return { path: '' };
        }
      },
      setZoom: (nextZoom: number, options?: { animated?: boolean; durationMs?: number }) => {
        const clamped = clampNormZoom(nextZoom);
        lastImperativeZoomAtRef.current = Date.now();
        targetZoomRef.current = clamped;
        scheduleZoomAnimation(Boolean(options?.animated), options?.durationMs ?? 330);
      },
      setTorch: (enabled: boolean) => {
        const nextOn = Boolean(enabled);
        desiredTorchRef.current = nextOn;
        if (streamRef.current) {
          void applyTorchToStream(streamRef.current, nextOn, 0);
        }
      },
    }));

    const configureTrackBeforeReveal = async (stream: MediaStream) => {
      zoomAnimRef.current.active = false;
      ++hwZoomReqSeqRef.current;
      if (hwZoomWatchdogRef.current) {
        clearTimeout(hwZoomWatchdogRef.current);
        hwZoomWatchdogRef.current = null;
      }
      hwZoomCapsRef.current = null;
      hwZoomSupportedRef.current = false;
      hwZoomInFlightRef.current = false;
      lastSentHwNormZoomRef.current = -999;
      lastSentHwValueRef.current = -999;

      let reportedCaps = false;
      const videoTrack = stream.getVideoTracks()[0];
      if (videoTrack && typeof videoTrack.getCapabilities === 'function') {
        try {
          const caps: any = videoTrack.getCapabilities();
          if (caps && Array.isArray(caps.resizeMode) && caps.resizeMode.includes('none')) {
            await Promise.race([
              (videoTrack as any).applyConstraints({ resizeMode: 'none' }).catch(() => {}),
              new Promise((r) => setTimeout(r, 80)),
            ]);
          }
          if (caps && caps.zoom && typeof caps.zoom.min === 'number' && typeof caps.zoom.max === 'number' && caps.zoom.max > caps.zoom.min) {
            const base1x = caps.zoom.min <= 1 && caps.zoom.max >= 1 ? 1 : caps.zoom.min;
            const ultraWideMin = caps.zoom.min < base1x ? Math.max(caps.zoom.min, 0.5) : base1x;
            const maxRange = Math.min(caps.zoom.max, Math.max(base1x * 4.5, 4.5));
            const step = typeof caps.zoom.step === 'number' && caps.zoom.step > 0 ? caps.zoom.step : 0;
            const minNorm = ultraWideMin < base1x ? -0.35 : 0;
            hwZoomCapsRef.current = {
              min: caps.zoom.min,
              max: caps.zoom.max,
              step,
              base1x,
              ultraWideMin,
              maxRange,
              minNorm,
            };
            hwZoomSupportedRef.current = true;
            hwZoomConsecFailuresRef.current = 0;
            onZoomCapabilitiesRef.current?.({
              minNorm,
              minDisplayZoom: ultraWideMin,
              baseDisplayZoom: base1x,
              maxDisplayZoom: maxRange,
            });
            reportedCaps = true;
            targetZoomRef.current = clampNormZoom(targetZoomRef.current);
            renderedZoomRef.current = targetZoomRef.current;
            const initHwZoom = normToHardwareZoom(targetZoomRef.current);
            lastSentHwNormZoomRef.current = targetZoomRef.current;
            lastSentHwValueRef.current = initHwZoom;
            await Promise.race([
              (videoTrack as any).applyConstraints({ advanced: [{ zoom: initHwZoom }] }).catch(() => {}),
              new Promise((r) => setTimeout(r, 80)),
            ]);
          }
        } catch {}
      }
      if (!reportedCaps) {
        onZoomCapabilitiesRef.current?.({
          minNorm: 0,
          minDisplayZoom: 1,
          baseDisplayZoom: 1,
          maxDisplayZoom: 3.5,
        });
      }
      if (videoRef.current) {
        videoRef.current.style.transform = buildVideoTransform(renderedZoomRef.current);
      }
    };

    const revealedStreamRef = useRef<MediaStream | null>(null);
    const revealVideoOnceFrameReady = (el: HTMLVideoElement) => {
      const currentStream = streamRef.current;
      if (!el || !currentStream || revealedStreamRef.current === currentStream) return;
      const finishReveal = () => {
        if (streamRef.current !== currentStream || revealedStreamRef.current === currentStream) return;
        revealedStreamRef.current = currentStream;
        if (videoRef.current) {
          videoRef.current.style.transform = buildVideoTransform(renderedZoomRef.current);
        }
        setIsStreamReady(true);
        hideFreezeFrame();
      };
      if (typeof (el as any).requestVideoFrameCallback === 'function') {
        try {
          (el as any).requestVideoFrameCallback(() => finishReveal());
          return;
        } catch {}
      }
      if (typeof requestAnimationFrame === 'function') {
        requestAnimationFrame(() => finishReveal());
      } else {
        finishReveal();
      }
    };

    useEffect(() => {
      if (!isActive) {
        clearTorchRetryTimer();
        desiredTorchRef.current = false;
        if (streamRef.current) {
          captureFreezeFrame(true);
          applyTorchToStream(streamRef.current, false);
          stopStream(streamRef.current);
          streamRef.current = null;
        }
        if (videoRef.current) videoRef.current.srcObject = null;
        setIsStreamReady(false);
        return;
      }

      let isMounted = true;
      if (streamRef.current) {
        captureFreezeFrame();
      }
      setIsStreamReady(false);

      const startCamera = async () => {
        try {
          setCameraError(false);
          if (streamRef.current) {
            clearTorchRetryTimer();
            applyTorchToStream(streamRef.current, false);
            stopStream(streamRef.current);
            streamRef.current = null;
            if (videoRef.current) videoRef.current.srcObject = null;
            await new Promise((r) => setTimeout(r, 10));
          }
          if (!isMounted) return;
          if (typeof navigator.mediaDevices?.getUserMedia === 'function') {
            const s = await acquireCameraStream(facing, captureAudio);
            if (isMounted) {
              streamRef.current = s;
              // Configure resizeMode, hardware zoom caps, and mirror/zoom transform BEFORE attaching/revealing <video>
              // so Android/Web never snaps crop or zoom mid-fade after opening.
              await configureTrackBeforeReveal(s);
              if (!isMounted) {
                stopStream(s);
                return;
              }
              if (desiredTorchRef.current && facing === 'environment') {
                void applyTorchToStream(s, true, 0);
              }
              if (videoRef.current) {
                videoRef.current.srcObject = s;
                await videoRef.current.play().catch(() => {});
                if (isMounted && videoRef.current) {
                  revealVideoOnceFrameReady(videoRef.current);
                }
              }
              if (desiredTorchRef.current && facing === 'environment') {
                void applyTorchToStream(s, true, 0);
              }
            } else {
              stopStream(s);
            }
          }
        } catch (err) {
          console.warn('VisionCamera mediaDevices error:', err);
          if (isMounted) {
            hideFreezeFrame();
            setCameraError(true);
            setIsStreamReady(true);
          }
        }
      };

      startCamera();

      return () => {
        isMounted = false;
        clearTorchRetryTimer();
        cleanupRecordCanvas();
        zoomAnimRef.current.active = false;
        ++hwZoomReqSeqRef.current;
        if (hwZoomWatchdogRef.current) {
          clearTimeout(hwZoomWatchdogRef.current);
          hwZoomWatchdogRef.current = null;
        }
        if (zoomRafIdRef.current !== null && typeof cancelAnimationFrame === 'function') {
          cancelAnimationFrame(zoomRafIdRef.current);
          zoomRafIdRef.current = null;
        }
        hwZoomCapsRef.current = null;
        hwZoomSupportedRef.current = false;
        hwZoomInFlightRef.current = false;
        lastSentHwNormZoomRef.current = -999;
        lastSentHwValueRef.current = -999;
        if (streamRef.current) {
          captureFreezeFrame();
          applyTorchToStream(streamRef.current, false);
          stopStream(streamRef.current);
          streamRef.current = null;
        }
      };
    }, [facing, isActive, captureAudio]);

    useEffect(() => {
      if (!streamRef.current) return;
      if (facing === 'user') {
        if (!isTorchOn) {
          void applyTorchToStream(streamRef.current, false, 0);
        } else {
          void applyTorchToStream(streamRef.current, true, 0);
        }
        return;
      }
      void applyTorchToStream(streamRef.current, isTorchOn, 0);
    }, [isTorchOn, isStreamReady, facing]);

    useEffect(() => {
      const nextProp = Number(zoom) || 0;
      if (Math.abs(nextProp - prevZoomPropRef.current) <= 0.001) return;
      prevZoomPropRef.current = nextProp;
      // Never let React prop updates pull active live gestures or eased zoom transitions backwards
      if (zoomAnimRef.current.active || Date.now() - lastImperativeZoomAtRef.current < 800) return;
      const normalized = clampNormZoom(nextProp);
      if (Math.abs(targetZoomRef.current - normalized) > 0.001) {
        const shouldAnimate = Math.abs(normalized - renderedZoomRef.current) > 0.08;
        targetZoomRef.current = normalized;
        scheduleZoomAnimation(shouldAnimate, 320);
      }
    }, [zoom]);

    useEffect(() => {
      if (typeof document === 'undefined') return;
      if (document.getElementById('masti-camera-fx-style')) return;
      const styleEl = document.createElement('style');
      styleEl.id = 'masti-camera-fx-style';
      styleEl.textContent = `
        @keyframes mastiCamShake {
          0%, 100% { transform: translate3d(0, 0, 0); }
          20% { transform: translate3d(-4px, 3px, 0) scale(1.03); }
          40% { transform: translate3d(4px, -3px, 0) scale(1.03); }
          60% { transform: translate3d(-3px, -2px, 0) scale(1.03); }
          80% { transform: translate3d(3px, 4px, 0) scale(1.03); }
        }
        @keyframes mastiCamSparklePulse {
          0%, 100% { opacity: 0.35; transform: scale(0.9); }
          50% { opacity: 0.95; transform: scale(1.2); }
        }
        @keyframes mastiRecSpin {
          from { transform: rotate(0deg); }
          to { transform: rotate(360deg); }
        }
      `;
      document.head?.appendChild(styleEl);
    }, []);

    const videoTransform = buildVideoTransform(renderedZoomRef.current) || 'translate3d(0, 0, 0)';

    return (
      <View
        ref={ref}
        style={[
          styles.camera,
          style,
          activeEffect === 'Shake' ? ({ animation: 'mastiCamShake 0.42s infinite' } as any) : null,
        ]}
        onTouchStart={() => {
          if (videoRef.current && videoRef.current.paused) {
            videoRef.current.play().then(() => setIsStreamReady(true)).catch(() => {});
          }
        }}
        {...props}
      >
        <canvas
          ref={freezeCanvasRef}
          style={{
            position: 'absolute',
            inset: 0,
            width: '100%',
            height: '100%',
            pointerEvents: 'none',
            opacity: 0,
            filter: 'blur(12px) brightness(0.85)',
            transform: 'scale(1.06)',
            transition: 'opacity 180ms ease-out',
            zIndex: 1,
          }}
        />
        <video
          ref={videoRef}
          playsInline
          muted
          autoPlay
          controls={false}
          onLoadedMetadata={(e) => {
            if (desiredTorchRef.current && facingRef.current === 'environment' && streamRef.current) {
              void applyTorchToStream(streamRef.current, true, 0);
            }
            const el = e.currentTarget;
            el.play().then(() => {
              revealVideoOnceFrameReady(el);
            }).catch(() => {});
          }}
          onLoadedData={(e) => {
            revealVideoOnceFrameReady(e.currentTarget);
          }}
          onPlaying={(e) => {
            revealVideoOnceFrameReady(e.currentTarget);
            if (desiredTorchRef.current && facingRef.current === 'environment' && streamRef.current) {
              const t = streamRef.current.getVideoTracks()[0];
              const settings: any = typeof t?.getSettings === 'function' ? t.getSettings() : null;
              if (!settings || settings.torch !== true) {
                void applyTorchToStream(streamRef.current, true, 0);
              }
            }
          }}
          style={{
            position: 'absolute',
            top: 0,
            left: 0,
            right: 0,
            bottom: 0,
            zIndex: 2,
            width: '100%',
            height: '100%',
            objectFit: 'cover',
            backgroundColor: '#000',
            opacity: isStreamReady ? 1 : 0,
            transform: videoTransform,
            filter: filterCss || undefined,
            willChange: 'transform, opacity',
            transition: isRecordingNowRef.current ? 'opacity 140ms ease-out' : 'opacity 140ms ease-out, filter 160ms ease-out',
          }}
        />
        {tintColor && tintColor !== 'transparent' && (
          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              right: 0,
              bottom: 0,
              backgroundColor: tintColor,
              zIndex: 4,
            }}
          />
        )}
        {activeEffect === 'Sparkle' && (
          <View
            pointerEvents="none"
            style={{ position: 'absolute', top: 0, left: 0, right: 0, bottom: 0, zIndex: 5 }}
          >
            {[
              { top: '16%', left: '18%', delay: '0s' },
              { top: '26%', right: '22%', delay: '0.25s' },
              { top: '44%', left: '14%', delay: '0.5s' },
              { top: '52%', right: '18%', delay: '0.15s' },
              { top: '68%', left: '28%', delay: '0.4s' },
              { top: '34%', left: '54%', delay: '0.3s' },
            ].map((pos, idx) => (
              <Text
                key={idx}
                style={{
                  position: 'absolute',
                  ...(pos.top ? { top: pos.top } : {}),
                  ...(pos.left ? { left: pos.left } : {}),
                  ...(pos.right ? { right: pos.right } : {}),
                  fontSize: 22,
                  color: '#FFF7AE',
                  textShadowColor: '#FFD700',
                  textShadowRadius: 10,
                  animation: `mastiCamSparklePulse 1.1s ease-in-out ${pos.delay} infinite`,
                } as any}
              >
                ✦
              </Text>
            ))}
          </View>
        )}
        {activeEffect === 'Disposable' && (
          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              right: 0,
              bottom: 0,
              zIndex: 5,
              backgroundImage:
                'radial-gradient(circle at 12% 88%, rgba(255,126,38,0.42) 0%, rgba(255,95,20,0.14) 36%, rgba(0,0,0,0.34) 100%)',
            } as any}
          />
        )}
        {activeEffect === 'super 8mm' && (
          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              right: 0,
              bottom: 0,
              zIndex: 5,
              borderWidth: 10,
              borderColor: 'rgba(18,16,12,0.72)',
              backgroundImage:
                'radial-gradient(circle at 50% 50%, rgba(232,224,185,0.06) 45%, rgba(16,14,10,0.52) 100%)',
            } as any}
          />
        )}
        {activeEffect === 'Retro TV' && (
          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              right: 0,
              bottom: 0,
              zIndex: 5,
              backgroundImage:
                'repeating-linear-gradient(to bottom, rgba(0,0,0,0.22) 0px, rgba(0,0,0,0.22) 1px, transparent 1px, transparent 4px)',
              boxShadow: 'inset 0 0 38px rgba(0,0,0,0.55)',
            } as any}
          />
        )}
        {activeEffect === 'Light' && (
          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              right: 0,
              bottom: 0,
              zIndex: 5,
              backgroundImage:
                'radial-gradient(circle at 50% 35%, rgba(255,255,255,0.22) 0%, rgba(186,230,253,0.12) 48%, transparent 80%)',
            } as any}
          />
        )}
        {activeEffect === 'Crying' && (
          <View
            pointerEvents="none"
            style={{ position: 'absolute', top: 0, left: 0, right: 0, bottom: 0, zIndex: 5 }}
          >
            <Text style={{ position: 'absolute', top: '46%', left: '34%', fontSize: 22, opacity: 0.9 }}>💧</Text>
            <Text style={{ position: 'absolute', top: '46%', right: '34%', fontSize: 22, opacity: 0.9 }}>💧</Text>
          </View>
        )}

        {cameraError && (
          <View style={styles.errorOverlay}>
            <Text style={styles.errorText}>Camera stream restricted in WebView.</Text>
            <TouchableOpacity
              style={styles.uploadBtn}
              onPress={() => {
                if (fileInputRef.current) fileInputRef.current.click();
              }}
            >
              <Text style={styles.uploadBtnText}>Upload or Record Video</Text>
            </TouchableOpacity>
          </View>
        )}
        <input
          ref={fileInputRef}
          type="file"
          accept="video/*"
          style={{ display: 'none' }}
          onChange={(e) => {
            const file = e.target.files?.[0];
            if (file && resolveRecordingRef.current) {
              const uri = URL.createObjectURL(file);
              resolveRecordingRef.current({ uri });
              resolveRecordingRef.current = null;
            }
          }}
        />
        {children}
      </View>
    );
  },
);

export const Camera = memo(CameraBase);

export const useCameraDevice = (position: string) => position;
export const useCameraPermission = () => ({ hasPermission: true, requestPermission: async () => true });
export const useMicrophonePermission = () => ({ hasPermission: true, requestPermission: async () => true });

const styles = StyleSheet.create({
  camera: {
    overflow: 'hidden',
    backgroundColor: '#000',
    position: 'relative',
  },
  errorOverlay: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    backgroundColor: 'rgba(0,0,0,0.85)',
    justifyContent: 'center',
    alignItems: 'center',
    padding: 20,
    zIndex: 99,
  },
  errorText: {
    color: '#fff',
    fontSize: 16,
    textAlign: 'center',
    marginBottom: 16,
  },
  uploadBtn: {
    backgroundColor: '#FF2D55',
    paddingHorizontal: 20,
    paddingVertical: 12,
    borderRadius: 24,
  },
  uploadBtnText: {
    color: '#fff',
    fontSize: 16,
    fontWeight: 'bold',
  },
});

export default { Camera, useCameraDevice, useCameraPermission, useMicrophonePermission };
