
import React from 'react';
import { View } from './react-native';

export const LinearGradient: React.FC<any> = ({
  colors,
  locations,
  start,
  end,
  style,
  children,
  ...props
}) => {
  const colorList = Array.isArray(colors) ? colors : [];
  const hasMultiple = colorList.length > 1;
  const fallbackBg = colorList.length === 1 ? colorList[0] : 'transparent';

  let angleDeg = 180;
  if (start && end && typeof start.x === 'number' && typeof start.y === 'number' && typeof end.x === 'number' && typeof end.y === 'number') {
    const dx = end.x - start.x;
    const dy = end.y - start.y;
    if (dx !== 0 || dy !== 0) {
      angleDeg = ((Math.atan2(dx, -dy) * 180) / Math.PI + 360) % 360;
    }
  }

  const stops = hasMultiple
    ? colorList
        .map((color, idx) => {
          const loc = Array.isArray(locations) && typeof locations[idx] === 'number'
            ? ` ${Math.round(locations[idx] * 1000) / 10}%`
            : '';
          return `${color}${loc}`;
        })
        .join(', ')
    : '';

  const gradientBg = hasMultiple ? `linear-gradient(${Math.round(angleDeg)}deg, ${stops})` : undefined;

  return (
    <View
      style={[
        {
          backgroundColor: fallbackBg,
          ...(gradientBg ? { backgroundImage: gradientBg } : null),
        } as any,
        style,
      ]}
      {...props}
    >
      {children}
    </View>
  );
};

export default LinearGradient;
