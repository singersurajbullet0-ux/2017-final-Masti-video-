import fs from 'fs';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import path from 'path';
import { fileURLToPath } from 'url';
import { defineConfig, loadEnv } from 'vite';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const readAppVersionMeta = () => {
  let version = '1.0.11';
  let versionCode = 12;
  try {
    const pkg = JSON.parse(fs.readFileSync(path.resolve(__dirname, 'package.json'), 'utf-8'));
    if (pkg?.version) version = String(pkg.version).trim();
  } catch {}
  try {
    const gradle = fs.readFileSync(path.resolve(__dirname, 'android/app/build.gradle'), 'utf-8');
    const vcMatch = gradle.match(/versionCode\s+(\d+)/);
    if (vcMatch?.[1]) versionCode = Number(vcMatch[1]) || 12;
    const vnMatch = gradle.match(/versionName\s+"([^"]+)"/);
    if (vnMatch?.[1]) version = vnMatch[1].trim();
  } catch {}
  return { version, versionCode };
};

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const { version: appVersion, versionCode: appVersionCode } = readAppVersionMeta();
  const rawViteMastiBaseUrl = String(
    env.MASTI_BASE_URL ||
      process.env.MASTI_BASE_URL ||
      env.VITE_MASTI_API_BASE ||
      process.env.VITE_MASTI_API_BASE ||
      'https://mastibase8.lovable.app',
  )
    .trim()
    .replace(/\/+$/, '');
  const mastiBaseUrl =
    !rawViteMastiBaseUrl ||
    /^https?:\/\/(masti-base[kn2o]?|mastibase[1-7]?)\.lovable\.app$/i.test(rawViteMastiBaseUrl)
      ? 'https://mastibase8.lovable.app'
      : rawViteMastiBaseUrl;
  const rawMastiApiKey = String(
    (process.env.CAPACITOR_BUILD === 'true'
      ? env.VITE_MASTI_API_KEY || process.env.VITE_MASTI_API_KEY || env.MASTI_API_KEY || process.env.MASTI_API_KEY
      : env.VITE_MASTI_API_KEY || process.env.VITE_MASTI_API_KEY) || '',
  ).trim();
  const mastiApiKey =
    !rawMastiApiKey ||
    rawMastiApiKey === 'SIGN_IN_TO_VIEW_YOUR_API_KEY' ||
    rawMastiApiKey === 'MY_MASTI_API_KEY'
      ? ''
      : rawMastiApiKey;
  const liveUpdateUrl = String(
    env.VITE_LIVE_UPDATE_URL ||
      process.env.VITE_LIVE_UPDATE_URL ||
      env.APP_URL ||
      process.env.APP_URL ||
      'https://ais-pre-zlflou53lbz37utakjbhj7-709272842692.asia-east1.run.app',
  )
    .trim()
    .replace(/\/+$/, '');
  const githubRepo = String(
    env.VITE_GITHUB_REPO ||
      process.env.VITE_GITHUB_REPO ||
      env.GITHUB_REPOSITORY ||
      process.env.GITHUB_REPOSITORY ||
      '',
  ).trim();
  const appUpdateWebsiteUrl = String(
    env.VITE_APP_UPDATE_WEBSITE_URL ||
      process.env.VITE_APP_UPDATE_WEBSITE_URL ||
      env.APP_UPDATE_WEBSITE_URL ||
      process.env.APP_UPDATE_WEBSITE_URL ||
      '',
  )
    .trim()
    .replace(/\/+$/, '');

  return {
    plugins: [react(), tailwindcss()],
    define: {
      global: 'window',
      __DEV__: JSON.stringify(process.env.NODE_ENV !== 'production'),
      'process.env.EXPO_PUBLIC_DOMAIN': JSON.stringify(''),
      'process.env.MASTI_BASE_URL': JSON.stringify(mastiBaseUrl),
      'process.env.MASTI_API_KEY': JSON.stringify(mastiApiKey),
      'process.env.APP_VERSION': JSON.stringify(appVersion),
      'process.env.APP_VERSION_CODE': JSON.stringify(String(appVersionCode)),
      'process.env.APP_BUILD_TIME': JSON.stringify(new Date().toISOString()),
      'process.env.LIVE_UPDATE_URL': JSON.stringify(liveUpdateUrl),
      'process.env.APP_UPDATE_WEBSITE_URL': JSON.stringify(appUpdateWebsiteUrl),
      'process.env.GITHUB_REPO': JSON.stringify(githubRepo),
    },
    optimizeDeps: {
      include: [
        'firebase/app',
        'firebase/auth',
        '@firebase/app',
        '@firebase/auth',
        '@firebase/component',
      ],
    },
    resolve: {
      dedupe: [
        'firebase',
        'firebase/app',
        'firebase/auth',
        '@firebase/app',
        '@firebase/auth',
        '@firebase/component',
      ],
      alias: {
        'firebase/app': '@firebase/app',
        'firebase/auth': '@firebase/auth',
        '@': path.resolve(__dirname, 'src'),
        'react-native': path.resolve(__dirname, 'src/shims/react-native.ts'),
        'expo-router': path.resolve(__dirname, 'src/shims/expo-router.tsx'),
        '@expo/vector-icons': path.resolve(__dirname, 'src/shims/expo-vector-icons.tsx'),
        '@react-native-async-storage/async-storage': path.resolve(__dirname, 'src/shims/async-storage.ts'),
        'expo-camera': path.resolve(__dirname, 'src/shims/expo-camera.tsx'),
        'expo-image-picker': path.resolve(__dirname, 'src/shims/expo-image-picker.ts'),
        'expo-file-system': path.resolve(__dirname, 'src/shims/expo-file-system.ts'),
        'expo-location': path.resolve(__dirname, 'src/shims/expo-location.ts'),
        'expo-blur': path.resolve(__dirname, 'src/shims/expo-blur.tsx'),
        'expo-video-thumbnails': path.resolve(__dirname, 'src/shims/expo-video-thumbnails.ts'),
        'expo-haptics': path.resolve(__dirname, 'src/shims/expo-haptics.ts'),
        'expo-status-bar': path.resolve(__dirname, 'src/shims/expo-status-bar.tsx'),
        'expo-navigation-bar': path.resolve(__dirname, 'src/shims/expo-navigation-bar.ts'),
        'expo-font': path.resolve(__dirname, 'src/shims/expo-font.ts'),
        'expo-linear-gradient': path.resolve(__dirname, 'src/shims/expo-linear-gradient.tsx'),
        'expo-splash-screen': path.resolve(__dirname, 'src/shims/expo-splash-screen.ts'),
        '@expo-google-fonts/inter': path.resolve(__dirname, 'src/shims/expo-google-fonts.ts'),
        'react-native-gesture-handler': path.resolve(__dirname, 'src/shims/react-native-gesture-handler.tsx'),
        'react-native-keyboard-controller': path.resolve(__dirname, 'src/shims/react-native-keyboard-controller.tsx'),
        'react-native-reanimated': path.resolve(__dirname, 'src/shims/react-native-reanimated.ts'),
        'react-native-svg': path.resolve(__dirname, 'src/shims/react-native-svg.tsx'),
        'react-native-safe-area-context': path.resolve(__dirname, 'src/shims/react-native-safe-area-context.tsx'),
        'react-native-vision-camera': path.resolve(__dirname, 'src/shims/react-native-vision-camera.tsx'),
        '@workspace/api-client-react': path.resolve(__dirname, 'src/shims/api-client-react.ts'),
      },
      extensions: [
        '.web.mjs',
        '.web.js',
        '.web.jsx',
        '.web.ts',
        '.web.tsx',
        '.mjs',
        '.js',
        '.jsx',
        '.ts',
        '.tsx',
        '.json',
      ],
    },
    server: {
      port: 3000,
      host: '0.0.0.0',
      allowedHosts: true,
      hmr: false,
      watch: process.env.DISABLE_HMR === 'true' ? null : {},
    },
  };
});
