import React, { useEffect, useMemo, useRef } from 'react';
import { Animated, Easing, Platform, StyleSheet, View } from 'react-native';
import Svg, { Path as SvgPath } from 'react-native-svg';

interface InstagramOfflineLoaderProps {
  width: number;
  height: number;
  bottomInset?: number;
  aboveBottomNav?: boolean;
  transparentOverlay?: boolean;
}

const SPINNER_SIZE = 74;
const CENTER = SPINNER_SIZE / 2;
const RING_RADIUS = 30.5;
const SEG_COUNT = 34;

const polarToCartesian = (cx: number, cy: number, r: number, angleDeg: number) => {
  const rad = ((angleDeg - 90) * Math.PI) / 180;
  return {
    x: cx + r * Math.cos(rad),
    y: cy + r * Math.sin(rad),
  };
};

const describeArc = (cx: number, cy: number, r: number, startAngle: number, endAngle: number) => {
  const start = polarToCartesian(cx, cy, r, startAngle);
  const end = polarToCartesian(cx, cy, r, endAngle);
  return `M ${start.x.toFixed(2)} ${start.y.toFixed(2)} A ${r} ${r} 0 0 1 ${end.x.toFixed(2)} ${end.y.toFixed(2)}`;
};

const InstagramOfflineLoader: React.FC<InstagramOfflineLoaderProps> = ({
  width,
  height,
  bottomInset = 0,
  aboveBottomNav = false,
  transparentOverlay = false,
}) => {
  const spinAnim = useRef(new Animated.Value(0)).current;
  const pulseAnim = useRef(new Animated.Value(0.86)).current;

  useEffect(() => {
    if (Platform.OS === 'web' && typeof document !== 'undefined') {
      const styleId = 'masti-insta-offline-spin-style';
      if (!document.getElementById(styleId)) {
        const styleEl = document.createElement('style');
        styleEl.id = styleId;
        styleEl.textContent =
          '@keyframes mastiInstaDottedSpin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }';
        document.head.appendChild(styleEl);
      }
    }

    const spinLoop =
      Platform.OS !== 'web'
        ? Animated.loop(
            Animated.timing(spinAnim, {
              toValue: 1,
              duration: 1120,
              easing: Easing.linear,
              useNativeDriver: true,
            }),
          )
        : null;
    spinLoop?.start();

    const pulseLoop = Animated.loop(
      Animated.sequence([
        Animated.timing(pulseAnim, {
          toValue: 1,
          duration: 950,
          easing: Easing.inOut(Easing.ease),
          useNativeDriver: true,
        }),
        Animated.timing(pulseAnim, {
          toValue: 0.78,
          duration: 950,
          easing: Easing.inOut(Easing.ease),
          useNativeDriver: true,
        }),
      ]),
    );
    pulseLoop.start();

    return () => {
      spinLoop?.stop();
      pulseLoop.stop();
    };
  }, [spinAnim, pulseAnim]);

  // Curved dash segments tapering from faint hairline dots to thick bright white arcs (Instagram Reels loader)
  const segments = useMemo(() => {
    const slotDeg = 360 / SEG_COUNT;
    return Array.from({ length: SEG_COUNT }, (_, idx) => {
      const t = idx / (SEG_COUNT - 1);
      // t = 0 is faintest tail; t = 1 is boldest bright leading head
      const startAngle = idx * slotDeg;
      const arcSpan = 1.1 + Math.pow(t, 2.3) * 6.4;
      const strokeWidth = 1.1 + Math.pow(t, 1.9) * 1.95;
      const opacity = 0.22 + Math.pow(t, 1.35) * 0.78;
      return {
        d: describeArc(CENTER, CENTER, RING_RADIUS, startAngle, startAngle + arcSpan),
        strokeWidth,
        opacity,
      };
    });
  }, []);

  const spinRotate = spinAnim.interpolate({
    inputRange: [0, 1],
    outputRange: ['0deg', '360deg'],
  });

  const spinnerSvg = (
    <Svg width={SPINNER_SIZE} height={SPINNER_SIZE} viewBox={`0 0 ${SPINNER_SIZE} ${SPINNER_SIZE}`}>
      {segments.map((seg, i) => (
        <SvgPath
          key={i}
          d={seg.d}
          stroke="#FFFFFF"
          strokeWidth={seg.strokeWidth}
          strokeOpacity={seg.opacity}
          strokeLinecap="round"
          fill="none"
        />
      ))}
    </Svg>
  );

  return (
    <View
      style={[
        styles.container,
        {
          width,
          height,
          backgroundColor: transparentOverlay ? 'rgba(0, 0, 0, 0.25)' : '#4A4A48',
        },
      ]}
      pointerEvents="none"
    >
      <View style={styles.centerWrap}>
        {Platform.OS === 'web' ? (
          <View
            style={{
              width: SPINNER_SIZE,
              height: SPINNER_SIZE,
              alignItems: 'center',
              justifyContent: 'center',
              animationName: 'mastiInstaDottedSpin',
              animationDuration: '1120ms',
              animationTimingFunction: 'linear',
              animationIterationCount: 'infinite',
              willChange: 'transform',
            } as any}
          >
            {spinnerSvg}
          </View>
        ) : (
          <Animated.View
            style={{
              width: SPINNER_SIZE,
              height: SPINNER_SIZE,
              alignItems: 'center',
              justifyContent: 'center',
              transform: [{ rotate: spinRotate }],
            }}
          >
            {spinnerSvg}
          </Animated.View>
        )}
      </View>

      {!transparentOverlay && (
        <Animated.View
          style={[
            styles.bottomSkeleton,
            {
              bottom: aboveBottomNav ? 20 : 110 + bottomInset,
              opacity: pulseAnim,
            },
          ]}
        >
          <View style={styles.authorRow}>
            <View style={styles.avatarSkeleton} />
            <View style={styles.usernameBar} />
          </View>
          <View style={styles.captionBarShort} />
          <View style={styles.captionBarLong} />
        </Animated.View>
      )}
    </View>
  );
};

const styles = StyleSheet.create({
  container: {
    backgroundColor: '#4A4A48',
    justifyContent: 'center',
    alignItems: 'center',
  },
  centerWrap: {
    alignItems: 'center',
    justifyContent: 'center',
  },
  bottomSkeleton: {
    position: 'absolute',
    left: 16,
    right: 52,
  },
  authorRow: {
    flexDirection: 'row',
    alignItems: 'center',
    marginBottom: 11,
  },
  avatarSkeleton: {
    width: 32,
    height: 32,
    borderRadius: 16,
    backgroundColor: 'rgba(255, 255, 255, 0.22)',
    marginRight: 10,
  },
  usernameBar: {
    width: 174,
    height: 12,
    borderRadius: 6,
    backgroundColor: 'rgba(255, 255, 255, 0.22)',
  },
  captionBarShort: {
    width: 132,
    height: 11,
    borderRadius: 5.5,
    backgroundColor: 'rgba(255, 255, 255, 0.22)',
    marginBottom: 10,
  },
  captionBarLong: {
    width: 264,
    height: 11,
    borderRadius: 5.5,
    backgroundColor: 'rgba(255, 255, 255, 0.22)',
  },
});

export default InstagramOfflineLoader;
