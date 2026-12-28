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
  const translateYAnim = useRef(new Animated.Value(12)).current;
  const scaleAnim = useRef(new Animated.Value(0.94)).current;

  useEffect(() => {
    if (!feedback) {
      opacityAnim.setValue(0);
      return;
    }
    opacityAnim.stopAnimation();
    translateYAnim.stopAnimation();
    scaleAnim.stopAnimation();

    let fadeOutTimer: ReturnType<typeof setTimeout> | null = null;
    if (feedback.mode === 'saved') {
      opacityAnim.setValue(0);
      translateYAnim.setValue(14);
      Animated.parallel([
        Animated.timing(opacityAnim, {
          toValue: 1,
          duration: 180,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
        Animated.timing(translateYAnim, {
          toValue: 0,
          duration: 190,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
      ]).start();
      fadeOutTimer = setTimeout(() => {
        Animated.timing(opacityAnim, {
          toValue: 0,
          duration: 240,
          easing: Easing.in(Easing.quad),
          useNativeDriver: true,
        }).start();
      }, 2250);
    } else {
      opacityAnim.setValue(0);
      scaleAnim.setValue(0.94);
      Animated.parallel([
        Animated.timing(opacityAnim, {
          toValue: 1,
          duration: 150,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
        Animated.timing(scaleAnim, {
          toValue: 1,
          duration: 160,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
      ]).start();
      fadeOutTimer = setTimeout(() => {
        Animated.timing(opacityAnim, {
          toValue: 0,
          duration: 220,
          easing: Easing.in(Easing.quad),
          useNativeDriver: true,
        }).start();
      }, 1400);
    }
    return () => {
      if (fadeOutTimer) clearTimeout(fadeOutTimer);
    };
  }, [feedback, opacityAnim, translateYAnim, scaleAnim]);

  if (!feedback) return null;

  if (feedback.mode === 'saved') {
    return (
      <Animated.View
        pointerEvents="none"
        style={[
          saveToastStyles.savedBarWrap,
          {
            bottom: bottomOffset,
            opacity: opacityAnim,
            transform: [{ translateY: translateYAnim }],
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
              <Ionicons name="bookmark" size={16} color="#FFFFFF" />
            )}
          </View>
          <Text style={saveToastStyles.savedText} numberOfLines={1}>
            Saved to All Posts
          </Text>
          <Text style={saveToastStyles.createCollectionText} numberOfLines={1}>
            Create Collection
          </Text>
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
          transform: [{ scale: scaleAnim }],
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
    left: 12,
    right: 12,
    zIndex: 80,
    alignItems: 'center',
  },
  savedBar: {
    width: '100%',
    maxWidth: 440,
    flexDirection: 'row',
    alignItems: 'center',
    backgroundColor: 'rgba(26, 26, 29, 0.94)',
    borderRadius: 12,
    paddingHorizontal: 12,
    paddingVertical: 9,
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.08)',
    shadowColor: '#000',
    shadowOffset: { width: 0, height: 6 },
    shadowOpacity: 0.38,
    shadowRadius: 12,
    elevation: 10,
  },
  thumbBox: {
    width: 32,
    height: 32,
    borderRadius: 6,
    backgroundColor: '#2A2A2E',
    overflow: 'hidden',
    alignItems: 'center',
    justifyContent: 'center',
    marginRight: 11,
  },
  thumbImg: {
    width: 32,
    height: 32,
  },
  savedText: {
    flex: 1,
    color: '#FFFFFF',
    fontSize: 13.5,
    fontWeight: '600',
  },
  createCollectionText: {
    color: '#708DFF',
    fontSize: 13.5,
    fontWeight: '700',
    marginLeft: 10,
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
    backgroundColor: 'rgba(28, 28, 32, 0.9)',
    borderRadius: 10,
    paddingHorizontal: 18,
    paddingVertical: 11,
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.08)',
    shadowColor: '#000',
    shadowOffset: { width: 0, height: 4 },
    shadowOpacity: 0.35,
    shadowRadius: 10,
    elevation: 8,
  },
  removedText: {
    color: '#FFFFFF',
    fontSize: 14,
    fontWeight: '600',
  },
});

export default InstagramSaveBookmark;
