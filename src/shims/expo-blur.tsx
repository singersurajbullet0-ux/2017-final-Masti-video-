
import React from 'react';
import { View } from './react-native';
import { getDevicePerfProfile } from '../lib/devicePerformance';

export const BlurView: React.FC<any> = ({ style, children, ...props }) => {
  const disableBlur = getDevicePerfProfile().disableBackdropBlur;
  return (
    <View
      style={[
        disableBlur
          ? ({ backgroundColor: 'rgba(18, 18, 24, 0.9)' } as any)
          : ({ backgroundColor: 'rgba(18, 18, 24, 0.72)', backdropFilter: 'blur(12px)' } as any),
        style,
      ]}
      {...props}
    >
      {children}
    </View>
  );
};

export default BlurView;
