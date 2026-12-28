import React, { useEffect, useRef } from 'react';
import { Animated, Easing, Platform, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import Svg, { Defs, LinearGradient as SvgLinearGradient, Path as SvgPath, Stop as SvgStop } from 'react-native-svg';
import { getDevicePerfProfile } from '../lib/devicePerformance';

interface InstagramLikeHeartProps {
  liked: boolean;
  size?: number;
  resetKey?: string | number | null;
  likedColor?: string;
  unlikedColor?: string;
  burstEnabled?: boolean;
}

export const HEART_GRADIENT_PALETTES = [
  {
    id: 'pinkMagenta',
    stops: ['#FF4AB8', '#FF1A7A', '#F50068'] as const,
    shadow: 'rgba(255, 26, 122, 0.42)',
    shadowColor: '#FF1A7A',
  },
  {
    id: 'orangeGold',
    stops: ['#FFC400', '#FF7A00', '#FF3D00'] as const,
    shadow: 'rgba(255, 122, 0, 0.42)',
    shadowColor: '#FF7A00',
  },
  {
    id: 'coralRed',
    stops: ['#FF5E62', '#FF2E63', '#E11D48'] as const,
    shadow: 'rgba(255, 46, 99, 0.42)',
    shadowColor: '#FF2E63',
  },
  {
    id: 'purplePink',
    stops: ['#C84BFF', '#FF2EA6', '#FF1744'] as const,
    shadow: 'rgba(200, 75, 255, 0.40)',
    shadowColor: '#FF2EA6',
  },
] as const;

export const InstagramBigHeartIcon: React.FC<{ size?: number; variant?: number }> = ({
  size = 120,
  variant = 0,
}) => {
  const isLowEnd = getDevicePerfProfile().isLowEnd;
  const palette = HEART_GRADIENT_PALETTES[Math.abs(variant) % HEART_GRADIENT_PALETTES.length];
  const gradId = `instaDoubleTapHeartGrad_${palette.id}`;
  return (
    <View
      pointerEvents="none"
      style={{
        width: size,
        height: size,
        alignItems: 'center',
        justifyContent: 'center',
        ...(Platform.OS === 'web'
          ? (isLowEnd
              ? {}
              : ({ filter: `drop-shadow(0px 8px 20px ${palette.shadow})` } as any))
          : {
              shadowColor: palette.shadowColor,
              shadowOffset: { width: 0, height: 8 },
              shadowOpacity: 0.42,
              shadowRadius: 18,
            }),
      }}
    >
      <Svg width={size} height={size} viewBox="0 0 24 24">
        <Defs>
          <SvgLinearGradient id={gradId} x1="0.25" y1="0.05" x2="0.75" y2="0.98">
            <SvgStop offset="0" stopColor={palette.stops[0]} stopOpacity="1" />
            <SvgStop offset="0.52" stopColor={palette.stops[1]} stopOpacity="1" />
            <SvgStop offset="1" stopColor={palette.stops[2]} stopOpacity="1" />
          </SvgLinearGradient>
        </Defs>
        <SvgPath
          d="M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.92 0 3.74.99 4.5 2.45C12.76 3.99 14.58 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z"
          fill={`url(#${gradId})`}
        />
      </Svg>
    </View>
  );
};

const InstagramLikeHeart: React.FC<InstagramLikeHeartProps> = ({
  liked,
  size = 33,
  resetKey,
  likedColor = '#FF3040',
  unlikedColor = '#FFFFFF',
  burstEnabled = false,
}) => {
  const heartHostRef = useRef<any>(null);
  const ringHostRef = useRef<any>(null);
  const heartWaapiRef = useRef<Animation | null>(null);
  const ringWaapiRef = useRef<Animation | null>(null);

  const scaleAnim = useRef(new Animated.Value(1)).current;
  const ringScaleAnim = useRef(new Animated.Value(0.65)).current;
  const ringOpacityAnim = useRef(new Animated.Value(0)).current;

  const prevLikedRef = useRef(liked);
  const prevResetKeyRef = useRef(resetKey);

  useEffect(() => {
    const cancelAnimations = () => {
      try {
        heartWaapiRef.current?.cancel();
      } catch {}
      try {
        ringWaapiRef.current?.cancel();
      } catch {}
      heartWaapiRef.current = null;
      ringWaapiRef.current = null;
      scaleAnim.stopAnimation();
      ringScaleAnim.stopAnimation();
      ringOpacityAnim.stopAnimation();
    };

    if (prevResetKeyRef.current !== resetKey) {
      prevResetKeyRef.current = resetKey;
      prevLikedRef.current = liked;
      cancelAnimations();
      scaleAnim.setValue(1);
      ringScaleAnim.setValue(0.65);
      ringOpacityAnim.setValue(0);
      return;
    }

    if (prevLikedRef.current === liked) {
      return;
    }
    prevLikedRef.current = liked;
    cancelAnimations();

    // Direct DOM View + Web Animations API runs on the GPU compositor thread at 60/120fps
    // with zero JS-thread spring jitter even during feed updates.
    const rawHeartNode = heartHostRef.current;
    const rawRingNode = ringHostRef.current;
    const heartNode = (rawHeartNode?.getNode?.() ?? rawHeartNode) as HTMLElement | null;
    const ringNode = (rawRingNode?.getNode?.() ?? rawRingNode) as HTMLElement | null;

    if (Platform.OS === 'web' && heartNode && typeof heartNode.animate === 'function') {
      if (liked) {
        heartWaapiRef.current = heartNode.animate(
          [
            { transform: 'scale3d(0.82, 0.82, 1)' },
            { transform: 'scale3d(1.36, 1.36, 1)', offset: 0.42 },
            { transform: 'scale3d(0.95, 0.95, 1)', offset: 0.76 },
            { transform: 'scale3d(1, 1, 1)' },
          ],
          {
            duration: 190,
            easing: 'cubic-bezier(0.22, 1, 0.36, 1)',
            fill: 'none',
          },
        );

        if (burstEnabled && ringNode && typeof ringNode.animate === 'function') {
          ringWaapiRef.current = ringNode.animate(
            [
              { transform: 'scale3d(0.62, 0.62, 1)', opacity: 0.72 },
              { transform: 'scale3d(1.16, 1.16, 1)', opacity: 0.32, offset: 0.55 },
              { transform: 'scale3d(1.34, 1.34, 1)', opacity: 0 },
            ],
            {
              duration: 200,
              easing: 'cubic-bezier(0.16, 1, 0.3, 1)',
              fill: 'none',
            },
          );
        }
      } else {
        heartWaapiRef.current = heartNode.animate(
          [
            { transform: 'scale3d(0.84, 0.84, 1)' },
            { transform: 'scale3d(1.26, 1.26, 1)', offset: 0.42 },
            { transform: 'scale3d(0.96, 0.96, 1)', offset: 0.76 },
            { transform: 'scale3d(1, 1, 1)' },
          ],
          {
            duration: 175,
            easing: 'cubic-bezier(0.22, 1, 0.36, 1)',
            fill: 'none',
          },
        );
      }
      return;
    }

    // Native RN fallback: fast, smooth zooming curve on both like and unlike.
    if (liked) {
      scaleAnim.setValue(0.82);
      Animated.sequence([
        Animated.timing(scaleAnim, {
          toValue: 1.36,
          duration: 80,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
        Animated.timing(scaleAnim, {
          toValue: 0.95,
          duration: 60,
          easing: Easing.inOut(Easing.quad),
          useNativeDriver: true,
        }),
        Animated.timing(scaleAnim, {
          toValue: 1,
          duration: 50,
          easing: Easing.out(Easing.quad),
          useNativeDriver: true,
        }),
      ]).start();

      if (burstEnabled) {
        ringScaleAnim.setValue(0.62);
        ringOpacityAnim.setValue(0.72);
        Animated.parallel([
          Animated.timing(ringScaleAnim, {
            toValue: 1.34,
            duration: 200,
            easing: Easing.out(Easing.cubic),
            useNativeDriver: true,
          }),
          Animated.timing(ringOpacityAnim, {
            toValue: 0,
            duration: 200,
            easing: Easing.out(Easing.quad),
            useNativeDriver: true,
          }),
        ]).start();
      }
    } else {
      ringOpacityAnim.setValue(0);
      scaleAnim.setValue(0.84);
      Animated.sequence([
        Animated.timing(scaleAnim, {
          toValue: 1.26,
          duration: 75,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
        Animated.timing(scaleAnim, {
          toValue: 0.96,
          duration: 55,
          easing: Easing.inOut(Easing.quad),
          useNativeDriver: true,
        }),
        Animated.timing(scaleAnim, {
          toValue: 1,
          duration: 45,
          easing: Easing.out(Easing.quad),
          useNativeDriver: true,
        }),
      ]).start();
    }
  }, [liked, resetKey, burstEnabled, scaleAnim, ringScaleAnim, ringOpacityAnim]);

  const ringSize = Math.round(size * 1.12);

  if (Platform.OS === 'web') {
    return (
      <View
        style={{
          width: size,
          height: size,
          alignItems: 'center',
          justifyContent: 'center',
          overflow: 'visible',
        }}
      >
        {burstEnabled && (
          <View
            ref={ringHostRef}
            pointerEvents="none"
            style={{
              position: 'absolute',
              width: ringSize,
              height: ringSize,
              borderRadius: ringSize / 2,
              borderWidth: 2,
              borderColor: likedColor,
              opacity: 0,
              willChange: 'transform, opacity',
            } as any}
          />
        )}
        <View
          ref={heartHostRef}
          style={{
            alignItems: 'center',
            justifyContent: 'center',
            willChange: 'transform',
          } as any}
        >
          <Ionicons
            name={liked ? 'heart' : 'heart-outline'}
            size={size}
            color={liked ? likedColor : unlikedColor}
          />
        </View>
      </View>
    );
  }

  return (
    <View
      style={{
        width: size,
        height: size,
        alignItems: 'center',
        justifyContent: 'center',
        overflow: 'visible',
      }}
    >
      {burstEnabled && (
        <Animated.View
          ref={ringHostRef}
          pointerEvents="none"
          style={{
            position: 'absolute',
            width: ringSize,
            height: ringSize,
            borderRadius: ringSize / 2,
            borderWidth: 2,
            borderColor: likedColor,
            opacity: ringOpacityAnim,
            transform: [{ scale: ringScaleAnim }],
          }}
        />
      )}
      <Animated.View
        ref={heartHostRef}
        style={{
          alignItems: 'center',
          justifyContent: 'center',
          transform: [{ scale: scaleAnim }],
        }}
      >
        <Ionicons
          name={liked ? 'heart' : 'heart-outline'}
          size={size}
          color={liked ? likedColor : unlikedColor}
        />
      </Animated.View>
    </View>
  );
};

export default InstagramLikeHeart;
