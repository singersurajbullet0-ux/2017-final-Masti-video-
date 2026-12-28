import React, { useEffect, useMemo, useRef } from 'react';
import { Animated, Easing, Platform, StyleSheet, View } from 'react-native';
import Svg, { Path as SvgPath, Polygon as SvgPolygon } from 'react-native-svg';
import type { PullPhase } from '../hooks/usePullToRefresh';

const CIRCLE_SIZE = 42;
const PULL_START_OFFSET_Y = -44;
const USE_NATIVE = Platform.OS !== 'web';
const ICON_SIZE = 24;
const CX = ICON_SIZE / 2;
const CY = ICON_SIZE / 2;
const ARC_R = 7.4;

const polarToCartesian = (cx: number, cy: number, r: number, angleDeg: number) => {
  const rad = ((angleDeg - 90) * Math.PI) / 180;
  return { x: cx + r * Math.cos(rad), y: cy + r * Math.sin(rad) };
};

const describeClockwiseArc = (cx: number, cy: number, r: number, startAngle: number, sweepDeg: number) => {
  const clamped = Math.max(12, Math.min(315, sweepDeg));
  const start = polarToCartesian(cx, cy, r, startAngle);
  const end = polarToCartesian(cx, cy, r, startAngle + clamped);
  const largeArc = clamped > 180 ? 1 : 0;
  return `M ${start.x.toFixed(2)} ${start.y.toFixed(2)} A ${r} ${r} 0 ${largeArc} 1 ${end.x.toFixed(2)} ${end.y.toFixed(2)}`;
};

const buildArrowHeadPoints = (cx: number, cy: number, r: number, tipAngleDeg: number) => {
  // Outward/normal + clockwise tangent vectors at the leading tip of the arc
  const rad = ((tipAngleDeg - 90) * Math.PI) / 180;
  const nx = Math.cos(rad);
  const ny = Math.sin(rad);
  const tx = -Math.sin(rad);
  const ty = Math.cos(rad);
  const bx = cx + r * nx;
  const by = cy + r * ny;
  // Filled solid triangle pointing strictly clockwise along the tangent
  const tipX = bx + tx * 5.1;
  const tipY = by + ty * 5.1;
  const leftX = bx - tx * 0.5 + nx * 3.7;
  const leftY = by - ty * 0.5 + ny * 3.7;
  const rightX = bx - tx * 0.5 - nx * 3.7;
  const rightY = by - ty * 0.5 - ny * 3.7;
  return `${tipX.toFixed(2)},${tipY.toFixed(2)} ${leftX.toFixed(2)},${leftY.toFixed(2)} ${rightX.toFixed(2)},${rightY.toFixed(2)}`;
};

interface PullToRefreshIndicatorProps {
  phase: PullPhase;
  progress?: number;
  top?: number;
}

export default function PullToRefreshIndicator({ phase, progress = 0, top = 8 }: PullToRefreshIndicatorProps) {
  const opacity = useRef(new Animated.Value(0)).current;
  const scale = useRef(new Animated.Value(0.8)).current;
  const translateY = useRef(new Animated.Value(PULL_START_OFFSET_Y)).current;
  const pullRotate = useRef(new Animated.Value(0)).current;
  const spin = useRef(new Animated.Value(0)).current;
  const spinLoopRef = useRef<any>(null);
  const prevPhaseRef = useRef<PullPhase>('idle');

  useEffect(() => {
    const prevPhase = prevPhaseRef.current;
    prevPhaseRef.current = phase;

    if (phase === 'pulling' || phase === 'release') {
      const clampedProgress = Math.max(0, Math.min(progress, 1.15));
      const baseProgress = Math.min(clampedProgress, 1);
      const overshoot = Math.max(0, clampedProgress - 1);
      const targetY = PULL_START_OFFSET_Y + baseProgress * Math.abs(PULL_START_OFFSET_Y) + overshoot * 24;
      const targetOpacity = Math.min(1, clampedProgress * 1.75);
      const targetScale = 0.8 + baseProgress * 0.2;
      const targetAngle = clampedProgress * 220;

      Animated.parallel([
        Animated.timing(opacity, { toValue: targetOpacity, duration: 40, easing: Easing.out(Easing.quad), useNativeDriver: USE_NATIVE }),
        Animated.timing(scale, { toValue: targetScale, duration: 40, easing: Easing.out(Easing.quad), useNativeDriver: USE_NATIVE }),
        Animated.timing(translateY, { toValue: targetY, duration: 40, easing: Easing.out(Easing.quad), useNativeDriver: USE_NATIVE }),
        Animated.timing(pullRotate, { toValue: targetAngle, duration: 40, easing: Easing.linear, useNativeDriver: USE_NATIVE }),
      ]).start();
      return;
    }

    if (phase === 'refreshing') {
      if (prevPhase === 'idle') {
        opacity.setValue(0);
        scale.setValue(0.8);
        translateY.setValue(PULL_START_OFFSET_Y);
      }
      Animated.parallel([
        Animated.timing(opacity, { toValue: 1, duration: 160, easing: Easing.out(Easing.cubic), useNativeDriver: USE_NATIVE }),
        Animated.timing(scale, { toValue: 1, duration: 160, easing: Easing.out(Easing.cubic), useNativeDriver: USE_NATIVE }),
        Animated.timing(translateY, { toValue: 0, duration: 180, easing: Easing.out(Easing.cubic), useNativeDriver: USE_NATIVE }),
      ]).start();
      return;
    }

    Animated.parallel([
      Animated.timing(opacity, { toValue: 0, duration: 190, easing: Easing.out(Easing.cubic), useNativeDriver: USE_NATIVE }),
      Animated.timing(scale, { toValue: 0.72, duration: 190, easing: Easing.out(Easing.cubic), useNativeDriver: USE_NATIVE }),
      Animated.timing(translateY, { toValue: PULL_START_OFFSET_Y, duration: 190, easing: Easing.out(Easing.cubic), useNativeDriver: USE_NATIVE }),
    ]).start();
  }, [phase, progress, opacity, scale, translateY, pullRotate]);

  useEffect(() => {
    if (phase === 'refreshing') {
      spin.setValue(0);
      spinLoopRef.current = Animated.loop(
        Animated.timing(spin, {
          toValue: 1,
          duration: 850,
          easing: Easing.linear,
          useNativeDriver: USE_NATIVE,
        }),
      );
      spinLoopRef.current.start();
    } else {
      spinLoopRef.current?.stop?.();
      spinLoopRef.current = null;
    }
    return () => {
      spinLoopRef.current?.stop?.();
    };
  }, [phase, spin]);

  const sweepDeg = phase === 'refreshing' ? 268 : Math.max(24, Math.min(268, progress * 268));
  const startAngle = -140;
  const endAngle = startAngle + sweepDeg;

  const { arcPath, arrowPoints } = useMemo(
    () => ({
      arcPath: describeClockwiseArc(CX, CY, ARC_R, startAngle, sweepDeg),
      arrowPoints: buildArrowHeadPoints(CX, CY, ARC_R, endAngle),
    }),
    [sweepDeg, endAngle],
  );

  const rotate =
    phase === 'refreshing'
      ? spin.interpolate({ inputRange: [0, 1], outputRange: ['0deg', '360deg'] })
      : pullRotate.interpolate({ inputRange: [0, 360], outputRange: ['0deg', '360deg'] });

  const iconColor = phase === 'refreshing' ? '#3A3A3C' : '#111111';

  return (
    <Animated.View
      pointerEvents="none"
      style={[
        styles.container,
        {
          top,
          opacity,
          transform: [{ translateY }, { scale }],
        },
      ]}
    >
      <View style={styles.circle}>
        <Animated.View style={{ transform: [{ rotate }] }}>
          <Svg width={ICON_SIZE} height={ICON_SIZE} viewBox={`0 0 ${ICON_SIZE} ${ICON_SIZE}`}>
            <SvgPath
              d={arcPath}
              stroke={iconColor}
              strokeWidth={2.55}
              strokeLinecap="butt"
              fill="none"
            />
            <SvgPolygon points={arrowPoints} fill={iconColor} />
          </Svg>
        </Animated.View>
      </View>
    </Animated.View>
  );
}

const styles = StyleSheet.create({
  container: {
    position: 'absolute',
    left: 0,
    right: 0,
    zIndex: 9999,
    alignItems: 'center',
    justifyContent: 'center',
  },
  circle: {
    width: CIRCLE_SIZE,
    height: CIRCLE_SIZE,
    borderRadius: CIRCLE_SIZE / 2,
    backgroundColor: '#FFFFFF',
    alignItems: 'center',
    justifyContent: 'center',
    ...(Platform.select({
      ios: {
        shadowColor: '#000',
        shadowOffset: { width: 0, height: 2 },
        shadowOpacity: 0.22,
        shadowRadius: 6,
      },
      android: { elevation: 7 },
      web: { boxShadow: '0 2px 8px rgba(0,0,0,0.22)' },
    }) as any),
  },
});
