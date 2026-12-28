export type PhoneNotificationKind = 'message' | 'views_milestone' | 'social';

export interface PhoneNotificationPayload {
  kind: PhoneNotificationKind;
  peerId?: string;
  peerUserId?: string;
  peerEmail?: string;
  peerAuthId?: string;
  peerName?: string;
  peerAvatar?: string;
  peerAliases?: string[];
  conversationId?: string;
  videoId?: string;
  videoTitle?: string;
  notificationId?: string;
  notificationType?: string;
}

export interface ShowPhoneNotificationOptions {
  title: string;
  body: string;
  image?: string;
  tag: string;
  kind: PhoneNotificationKind;
  payload: PhoneNotificationPayload;
  accountUid?: string;
  seenKey?: string;
}

export interface BackgroundNotifAccount {
  uid: string;
  mastiBaseUserId?: string;
  email?: string;
  userId?: string;
  token?: string;
  apiKey?: string;
  aliases?: string[];
}

const DEFAULT_APP_ICON = '/apple-touch-icon.png';
const SEEN_KEYS_STORAGE_PREFIX = 'masti_seen_phone_notifs_';
const MAX_SEEN_KEYS = 400;

const getAndroidBridge = (): any => {
  if (typeof window === 'undefined') return null;
  return (window as any).AndroidBridge || null;
};

export const normalizeNotifUid = (raw?: string | null): string =>
  String(raw || '').trim().replace(/^@+/, '').toLowerCase();

export const buildDmNotifKey = (
  peerNorm: string,
  lastMessageAt?: string | null,
  lastMessage?: string | null,
): string => {
  const peer = normalizeNotifUid(peerNorm);
  const at = String(lastMessageAt || '').trim();
  const msg = String(lastMessage || '').trim();
  return `dm::${peer}::${at}::${msg}`;
};

export const buildMbNotifKey = (rawId?: string | null): string => {
  const clean = String(rawId || '').replace(/^fs_/, '').trim();
  return clean ? `mb::${clean}` : '';
};

const readLocalSeenKeys = (uid: string): string[] => {
  if (typeof window === 'undefined' || !uid) return [];
  try {
    const raw = window.localStorage.getItem(`${SEEN_KEYS_STORAGE_PREFIX}${uid}`);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed)
      ? parsed.map((v) => String(v || '').trim()).filter(Boolean)
      : [];
  } catch {
    return [];
  }
};

const writeLocalSeenKeys = (uid: string, keys: Set<string>): void => {
  if (typeof window === 'undefined' || !uid) return;
  try {
    const trimmed = Array.from(keys).slice(-MAX_SEEN_KEYS);
    window.localStorage.setItem(`${SEEN_KEYS_STORAGE_PREFIX}${uid}`, JSON.stringify(trimmed));
  } catch {}
};

export const loadPhoneNotifSeenKeys = (accountUid?: string | null): Set<string> => {
  const uid = normalizeNotifUid(accountUid);
  const merged = new Set<string>();
  if (!uid) return merged;
  readLocalSeenKeys(uid).forEach((k) => merged.add(k));
  const bridge = getAndroidBridge();
  if (bridge && typeof bridge.getSeenNotifKeysJson === 'function') {
    try {
      const raw = bridge.getSeenNotifKeysJson(uid);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (Array.isArray(parsed)) {
          parsed.forEach((v) => {
            const clean = String(v || '').trim();
            if (clean) merged.add(clean);
          });
        }
      }
    } catch {}
  }
  return merged;
};

export const isPhoneNotifSeen = (accountUid?: string | null, seenKey?: string | null): boolean => {
  const uid = normalizeNotifUid(accountUid);
  const key = String(seenKey || '').trim();
  if (!uid || !key) return false;
  if (readLocalSeenKeys(uid).includes(key)) return true;
  const bridge = getAndroidBridge();
  if (bridge && typeof bridge.isNotifSeen === 'function') {
    try {
      return Boolean(bridge.isNotifSeen(uid, key));
    } catch {}
  }
  return false;
};

export const markPhoneNotifSeen = (accountUid?: string | null, seenKey?: string | null): void => {
  const uid = normalizeNotifUid(accountUid);
  const key = String(seenKey || '').trim();
  if (!uid || !key) return;
  const keys = new Set<string>(readLocalSeenKeys(uid));
  if (!keys.has(key)) {
    keys.add(key);
    writeLocalSeenKeys(uid, keys);
  }
  const bridge = getAndroidBridge();
  if (bridge && typeof bridge.markNotifSeen === 'function') {
    try {
      bridge.markNotifSeen(uid, key);
    } catch {}
  }
};

export const cancelPhoneNotification = (tag?: string | null): void => {
  const cleanTag = String(tag || '').trim();
  if (!cleanTag) return;
  const bridge = getAndroidBridge();
  if (bridge && typeof bridge.cancelNotification === 'function') {
    try {
      bridge.cancelNotification(cleanTag);
    } catch {}
  }
};

export const syncBackgroundNotifAccount = (
  account: BackgroundNotifAccount | null,
  baseUrl?: string,
): void => {
  const bridge = getAndroidBridge();
  if (!bridge || typeof bridge.syncNotificationAccount !== 'function') return;
  try {
    if (!account || !normalizeNotifUid(account.uid)) {
      if (typeof bridge.clearNotificationAccount === 'function') {
        bridge.clearNotificationAccount();
      }
      return;
    }
    bridge.syncNotificationAccount(JSON.stringify(account), String(baseUrl || '').trim());
  } catch {}
};

export const clearBackgroundNotifAccount = (): void => {
  const bridge = getAndroidBridge();
  if (!bridge || typeof bridge.clearNotificationAccount !== 'function') return;
  try {
    bridge.clearNotificationAccount();
  } catch {}
};

const toAbsoluteUrl = (raw?: string): string => {
  const val = String(raw || '').trim();
  if (!val) return '';
  if (/^https?:\/\//i.test(val) || /^data:image\//i.test(val)) return val;
  if (typeof window !== 'undefined' && val.startsWith('/')) {
    return `${window.location.origin}${val}`;
  }
  return val;
};

export const requestPhoneNotificationPermission = async (): Promise<boolean> => {
  if (typeof window === 'undefined') return false;

  const bridge = getAndroidBridge();
  if (bridge && typeof bridge.requestSinglePermission === 'function') {
    try {
      const statesRaw = typeof bridge.getPermissionStatesJson === 'function'
        ? bridge.getPermissionStatesJson()
        : '';
      if (statesRaw) {
        const parsed = JSON.parse(statesRaw);
        if (parsed?.notifications) return true;
      }
      bridge.requestSinglePermission('notifications');
      return true;
    } catch {
      return false;
    }
  }

  if (typeof Notification === 'undefined') return false;
  if (Notification.permission === 'granted') return true;
  if (Notification.permission === 'denied') return false;
  try {
    const result = await Notification.requestPermission();
    return result === 'granted';
  } catch {
    return false;
  }
};

export const showPhoneNotification = async (opts: ShowPhoneNotificationOptions): Promise<boolean> => {
  if (typeof window === 'undefined') return false;

  const title = String(opts.title || 'Masti Video').trim() || 'Masti Video';
  const body = String(opts.body || '').trim();
  const imageUrl = toAbsoluteUrl(opts.image);
  const tag = String(opts.tag || `${opts.kind}_${Date.now()}`);
  const payloadJson = JSON.stringify(opts.payload || { kind: opts.kind });

  const accountUid = normalizeNotifUid(opts.accountUid);
  const seenKey = String(opts.seenKey || '').trim();
  if (accountUid && seenKey && isPhoneNotifSeen(accountUid, seenKey)) {
    return false;
  }

  // 1. Native Android APK (Instagram-style NotificationCompat with circular avatar / rounded reel thumb)
  // IMPORTANT: Do NOT call bridge.markNotifSeen() BEFORE bridge.showNotificationWithKey(),
  // otherwise MastiNotifHelper.showNotificationSync() sees the key as already seen and drops it!
  const bridge = getAndroidBridge();
  if (bridge && typeof bridge.showNotificationWithKey === 'function') {
    try {
      if (accountUid && seenKey) {
        const localKeys = new Set<string>(readLocalSeenKeys(accountUid));
        if (!localKeys.has(seenKey)) {
          localKeys.add(seenKey);
          writeLocalSeenKeys(accountUid, localKeys);
        }
      }
      bridge.showNotificationWithKey(title, body, imageUrl, tag, opts.kind, payloadJson, accountUid, seenKey);
      return true;
    } catch {
      // Fall through to legacy bridge or browser Notification API
    }
  }
  if (accountUid && seenKey) {
    markPhoneNotifSeen(accountUid, seenKey);
  }
  if (bridge && typeof bridge.showNotification === 'function') {
    try {
      bridge.showNotification(title, body, imageUrl, tag, opts.kind, payloadJson);
      return true;
    } catch {
      // Fall through to browser Notification API if bridge call fails
    }
  }

  // 2. Web / Mobile Browser / PWA Notification API
  if (typeof Notification === 'undefined' || Notification.permission !== 'granted') {
    return false;
  }

  const useAvatarAsIcon = (opts.kind === 'message' || opts.kind === 'social') && Boolean(imageUrl);
  const iconUrl = toAbsoluteUrl(useAvatarAsIcon ? imageUrl : DEFAULT_APP_ICON) || DEFAULT_APP_ICON;
  const badgeUrl = toAbsoluteUrl(DEFAULT_APP_ICON);
  const notifOptions: NotificationOptions & { vibrate?: number[]; renotify?: boolean } = {
    body,
    icon: iconUrl,
    badge: badgeUrl,
    tag,
    renotify: true,
    vibrate: opts.kind === 'views_milestone' ? [180, 80, 180] : [120, 60, 120],
    data: opts.payload,
  };

  if (opts.kind === 'views_milestone' && imageUrl) {
    (notifOptions as any).image = imageUrl;
  }

  try {
    if ('serviceWorker' in navigator) {
      const reg = await navigator.serviceWorker.getRegistration();
      if (reg && typeof reg.showNotification === 'function') {
        await reg.showNotification(title, notifOptions);
        return true;
      }
    }
  } catch {
    // Fall back to direct Notification constructor
  }

  try {
    const n = new Notification(title, notifOptions);
    n.onclick = () => {
      try { window.focus(); } catch {}
      try {
        window.dispatchEvent(new CustomEvent('masti:notification_click', { detail: opts.payload }));
      } catch {}
      try { n.close(); } catch {}
    };
    return true;
  } catch {
    return false;
  }
};

export const subscribePhoneNotificationClicks = (
  onClick: (payload: PhoneNotificationPayload) => void,
): (() => void) => {
  if (typeof window === 'undefined') return () => {};

  const parseAndDispatch = (raw: unknown) => {
    try {
      const parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
      if (parsed && typeof parsed === 'object' && ('kind' in parsed)) {
        onClick(parsed as PhoneNotificationPayload);
      }
    } catch {}
  };

  // Native Android bridge click callback
  const prevNativeHandler = (window as any).__onNativeNotificationClick;
  (window as any).__onNativeNotificationClick = (payloadJson: string) => {
    parseAndDispatch(payloadJson);
    if (typeof prevNativeHandler === 'function') {
      try { prevNativeHandler(payloadJson); } catch {}
    }
  };

  // Consume any cold-start pending click payload from Android MainActivity
  try {
    const bridge = getAndroidBridge();
    if (bridge && typeof bridge.consumePendingNotificationClick === 'function') {
      const pending = bridge.consumePendingNotificationClick();
      if (pending) {
        setTimeout(() => parseAndDispatch(pending), 350);
      }
    }
  } catch {}

  const handleDomEvent = (evt: Event) => {
    parseAndDispatch((evt as CustomEvent).detail);
  };
  window.addEventListener('masti:notification_click', handleDomEvent);

  const handleSwMessage = (evt: MessageEvent) => {
    if (evt?.data?.type === 'masti:notification_click') {
      parseAndDispatch(evt.data.payload);
    }
  };
  if ('serviceWorker' in navigator && typeof navigator.serviceWorker.addEventListener === 'function') {
    navigator.serviceWorker.addEventListener('message', handleSwMessage);
  }

  return () => {
    (window as any).__onNativeNotificationClick = prevNativeHandler;
    window.removeEventListener('masti:notification_click', handleDomEvent);
    if ('serviceWorker' in navigator && typeof navigator.serviceWorker.removeEventListener === 'function') {
      navigator.serviceWorker.removeEventListener('message', handleSwMessage);
    }
  };
};
