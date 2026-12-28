import React, { useEffect, useRef } from 'react';
import { Animated, Easing, Image, Platform, StyleSheet, Text, View } from 'react-native';
import Svg, { Path } from 'react-native-svg';
import { Ionicons } from '@expo/vector-icons';

const BOOKMARK_PATH =
  'M 19.2 20.5 L 12 15.3 L 4.8 20.5 L 4.8 5.2 C 4.8 4.2 5.6 3.4 6.6 3.4 L 17.4 3.4 C 18.4 3.4 19.2 4.2 19.2 5.2 Z';

interface InstagramSaveBookmarkProps {
  saved: boolean;
  size?: number;
  resetKey?: string | number | null;
  savedColor?: string;
  unsavedColor?: string;
}

const InstagramSaveBookmark: React.FC<InstagramSaveBookmarkProps> = ({
  saved,
  size = 31,
  resetKey,
  savedColor = '#FFFFFF',
  unsavedColor = '#FFFFFF',
}) => {
  const iconHostRef = useRef<any>(null);
  const waapiRef = useRef<Animation | null>(null);
  const scaleAnim = useRef(new Animated.Value(1)).current;

  const prevSavedRef = useRef(saved);
  const prevResetKeyRef = useRef(resetKey);

  useEffect(() => {
    const cancelAnimation = () => {
      try {
        waapiRef.current?.cancel();
      } catch {}
      waapiRef.current = null;
      scaleAnim.stopAnimation();
    };

    if (prevResetKeyRef.current !== resetKey) {
      prevResetKeyRef.current = resetKey;
      prevSavedRef.current = saved;
      cancelAnimation();
      scaleAnim.setValue(1);
      return;
    }

    if (prevSavedRef.current === saved) {
      return;
    }
    prevSavedRef.current = saved;
    cancelAnimation();

    const rawNode = iconHostRef.current;
    const node = (rawNode?.getNode?.() ?? rawNode) as HTMLElement | null;

    if (Platform.OS === 'web' && node && typeof node.animate === 'function') {
      if (saved) {
        waapiRef.current = node.animate(
          [
            { transform: 'scale3d(0.72, 0.72, 1)' },
            { transform: 'scale3d(1.28, 1.28, 1)', offset: 0.44 },
            { transform: 'scale3d(0.94, 0.94, 1)', offset: 0.76 },
            { transform: 'scale3d(1, 1, 1)' },
          ],
          {
            duration: 225,
            easing: 'cubic-bezier(0.22, 1, 0.36, 1)',
            fill: 'none',
          },
        );
      } else {
        waapiRef.current = node.animate(
          [
            { transform: 'scale3d(0.82, 0.82, 1)' },
            { transform: 'scale3d(1, 1, 1)' },
          ],
          {
            duration: 145,
            easing: 'cubic-bezier(0.22, 1, 0.36, 1)',
            fill: 'none',
          },
        );
      }
      return;
    }

    if (saved) {
      scaleAnim.setValue(0.72);
      Animated.sequence([
        Animated.timing(scaleAnim, {
          toValue: 1.28,
          duration: 100,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
        Animated.timing(scaleAnim, {
          toValue: 0.94,
          duration: 70,
          easing: Easing.inOut(Easing.quad),
          useNativeDriver: true,
        }),
        Animated.timing(scaleAnim, {
          toValue: 1,
          duration: 55,
          easing: Easing.out(Easing.quad),
          useNativeDriver: true,
        }),
      ]).start();
    } else {
      scaleAnim.setValue(0.82);
      Animated.timing(scaleAnim, {
        toValue: 1,
        duration: 145,
        easing: Easing.out(Easing.cubic),
        useNativeDriver: true,
      }).start();
    }
  }, [saved, resetKey, scaleAnim]);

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
        <View
          ref={iconHostRef}
          style={{
            alignItems: 'center',
            justifyContent: 'center',
            willChange: 'transform',
          } as any}
        >
          <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
            <Path
              d={BOOKMARK_PATH}
              fill={saved ? savedColor : 'none'}
              stroke={saved ? savedColor : unsavedColor}
              strokeWidth={2.2}
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </Svg>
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
      <Animated.View
        ref={iconHostRef}
        style={{
          alignItems: 'center',
          justifyContent: 'center',
          transform: [{ scale: scaleAnim }],
        }}
      >
        <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
          <Path
            d={BOOKMARK_PATH}
            fill={saved ? savedColor : 'none'}
            stroke={saved ? savedColor : unsavedColor}
            strokeWidth={2.2}
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        </Svg>
      </Animated.View>
    </View>
  );
};

export interface SaveFeedbackToastState {
  id: number;
  mode: 'saved' | 'removed';
  thumbUrl?: string;
}

interface InstagramSaveFeedbackOverlayProps {
  feedback: SaveFeedbackToastState | null;
  bottomOffset?: number;
}

export const InstagramSaveFeedbackOverlay: React.FC<InstagramSaveFeedbackOverlayProps> = ({
  feedback,
  bottomOffset = 98,
}) => {
  const opacityAnim = useRef(new Animated.Value(0)).current;
  const activeFeedbackIdRef = useRef<number | null>(null);

  useEffect(() => {
    if (!feedback) {
      activeFeedbackIdRef.current = null;
      opacityAnim.stopAnimation();
      opacityAnim.setValue(0);
      return;
    }

    let fadeOutTimer: ReturnType<typeof setTimeout> | null = null;
    const isNewToast = activeFeedbackIdRef.current !== feedback.id;
    activeFeedbackIdRef.current = feedback.id;

    if (isNewToast) {
      opacityAnim.stopAnimation();
      Animated.timing(opacityAnim, {
        toValue: 1,
        duration: 140,
        easing: Easing.out(Easing.quad),
        useNativeDriver: true,
      }).start();
    }

    fadeOutTimer = setTimeout(() => {
      Animated.timing(opacityAnim, {
        toValue: 0,
        duration: 180,
        easing: Easing.in(Easing.quad),
        useNativeDriver: true,
      }).start();
    }, feedback.mode === 'saved' ? 2100 : 1300);

    return () => {
      if (fadeOutTimer) clearTimeout(fadeOutTimer);
    };
  }, [feedback, opacityAnim]);

  if (!feedback || feedback.mode !== 'saved') return null;

  if (feedback.mode === 'saved') {
    return (
      <Animated.View
        pointerEvents="none"
        style={[
          saveToastStyles.savedBarWrap,
          {
            bottom: bottomOffset,
            opacity: opacityAnim,
          },
        ]}
      >
        <View style={saveToastStyles.savedBar}>
          <View style={saveToastStyles.thumbBox}>
            {feedback.thumbUrl ? (
              <Image
                source={{ uri: feedback.thumbUrl }}
                style={saveToastStyles.thumbImg}
                resizeMode="cover"
              />
            ) : (
              <Ionicons name="bookmark" size={13} color="#FFFFFF" />
            )}
          </View>
          <Text style={saveToastStyles.savedText} numberOfLines={1}>
            Saved to All Posts
          </Text>
          <Ionicons name="bookmark" size={16} color="#FFFFFF" />
        </View>
      </Animated.View>
    );
  }

  return (
    <Animated.View
      pointerEvents="none"
      style={[
        saveToastStyles.removedWrap,
        {
          opacity: opacityAnim,
        },
      ]}
    >
      <View style={saveToastStyles.removedPill}>
        <Text style={saveToastStyles.removedText}>Removed from saved</Text>
      </View>
    </Animated.View>
  );
};

const saveToastStyles = StyleSheet.create({
  savedBarWrap: {
    position: 'absolute',
    left: 14,
    right: 14,
    zIndex: 80,
    alignItems: 'center',
  },
  savedBar: {
    width: '100%',
    maxWidth: 400,
    flexDirection: 'row',
    alignItems: 'center',
    backgroundColor: '#1A1A1F',
    borderRadius: 10,
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.10)',
    shadowColor: '#000',
    shadowOffset: { width: 0, height: 4 },
    shadowOpacity: 0.4,
    shadowRadius: 8,
    elevation: 8,
  },
  thumbBox: {
    width: 24,
    height: 24,
    borderRadius: 5,
    backgroundColor: '#2A2A2E',
    overflow: 'hidden',
    alignItems: 'center',
    justifyContent: 'center',
    marginRight: 9,
  },
  thumbImg: {
    width: 24,
    height: 24,
  },
  savedText: {
    flex: 1,
    color: '#FFFFFF',
    fontSize: 12,
    fontWeight: '600',
  },
  removedWrap: {
    position: 'absolute',
    top: '46%',
    left: 24,
    right: 24,
    zIndex: 80,
    alignItems: 'center',
  },
  removedPill: {
    backgroundColor: '#1A1A1F',
    borderRadius: 9,
    paddingHorizontal: 14,
    paddingVertical: 8,
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.10)',
    shadowColor: '#000',
    shadowOffset: { width: 0, height: 3 },
    shadowOpacity: 0.35,
    shadowRadius: 8,
    elevation: 8,
  },
  removedText: {
    color: '#FFFFFF',
    fontSize: 12.5,
    fontWeight: '600',
  },
});

export default InstagramSaveBookmark;
