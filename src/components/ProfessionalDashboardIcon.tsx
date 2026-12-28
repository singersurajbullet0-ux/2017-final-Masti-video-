import React from 'react';
import Svg, {
  Defs,
  LinearGradient,
  Path,
  Rect,
  Stop,
  Circle,
} from 'react-native-svg';

interface ProfessionalDashboardIconProps {
  size?: number;
}

export default function ProfessionalDashboardIcon({ size = 34 }: ProfessionalDashboardIconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 40 40">
      <Defs>
        <LinearGradient id="proDashBg" x1="0" y1="1" x2="1" y2="0">
          <Stop offset="0" stopColor="#ec4899" />
          <Stop offset="0.38" stopColor="#f43f5e" />
          <Stop offset="0.72" stopColor="#f97316" />
          <Stop offset="1" stopColor="#fb923c" />
        </LinearGradient>
        <LinearGradient id="proDashBar" x1="0" y1="1" x2="0" y2="0">
          <Stop offset="0" stopColor="rgba(255,255,255,0.88)" />
          <Stop offset="1" stopColor="#FFFFFF" />
        </LinearGradient>
      </Defs>
      {/* Rounded squircle badge */}
      <Rect x="1.5" y="1.5" width="37" height="37" rx="11" fill="url(#proDashBg)" />
      {/* Subtle inner dark core for crisp Masti pure-black look */}
      <Rect x="3.5" y="3.5" width="33" height="33" rx="9" fill="#0B0B0E" fillOpacity="0.88" />
      {/* Three ascending creator analytics bars */}
      <Rect x="9.5" y="22.5" width="4.5" height="8.5" rx="2.2" fill="url(#proDashBar)" />
      <Rect x="17.75" y="16.5" width="4.5" height="14.5" rx="2.2" fill="url(#proDashBar)" />
      <Rect x="26" y="11" width="4.5" height="20" rx="2.2" fill="url(#proDashBg)" />
      {/* Rising trend line + peak dot */}
      <Path
        d="M11 18.5 L19.5 13 L28 8.5"
        stroke="#FFFFFF"
        strokeWidth="2.1"
        strokeLinecap="round"
        strokeLinejoin="round"
        fill="none"
      />
      <Circle cx="28.2" cy="8.5" r="2.3" fill="#fb923c" stroke="#FFFFFF" strokeWidth="1.2" />
    </Svg>
  );
}
