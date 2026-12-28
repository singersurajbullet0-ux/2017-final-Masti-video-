import { Network, type ConnectionStatus } from '@capacitor/network';

export interface SmartNetworkStateSnapshot {
  connected: boolean;
  connectionType: 'wifi' | 'cellular' | 'none' | 'unknown';
  isInternetReachable: boolean;
  updatedAt: number;
}

type ReachabilityListener = (reachable: boolean, reason: string) => void;
type NetworkStateListener = (snapshot: SmartNetworkStateSnapshot) => void;

const reachabilityListeners = new Set<ReachabilityListener>();
const networkStateListeners = new Set<NetworkStateListener>();

let realInternetReachable =
  typeof navigator === 'undefined' ? true : navigator.onLine !== false;
let lastReachabilityCheckAt = 0;
let consecutiveMediaFailures = 0;
let capacitorBridgeInitialized = false;

let capacitorSnapshot: SmartNetworkStateSnapshot = {
  connected: typeof navigator === 'undefined' ? true : navigator.onLine !== false,
  connectionType: 'unknown',
  isInternetReachable: realInternetReachable,
  updatedAt: Date.now(),
};

const emitReachability = (reachable: boolean, reason: string) => {
  reachabilityListeners.forEach((cb) => {
    try {
      cb(reachable, reason);
    } catch {}
  });
};

const emitNetworkState = () => {
  const snap = { ...capacitorSnapshot, isInternetReachable: realInternetReachable };
  networkStateListeners.forEach((cb) => {
    try {
      cb(snap);
    } catch {}
  });
};

export const isRealInternetReachableSync = (): boolean => {
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    return false;
  }
  if (!capacitorSnapshot.connected || capacitorSnapshot.connectionType === 'none') {
    return false;
  }
  return realInternetReachable;
};

export const setRealInternetReachable = (
  reachable: boolean,
  reason = 'probe',
) => {
  const next = Boolean(
    reachable &&
      (typeof navigator === 'undefined' || navigator.onLine !== false) &&
      capacitorSnapshot.connected &&
      capacitorSnapshot.connectionType !== 'none',
  );
  lastReachabilityCheckAt = Date.now();
  if (next) {
    consecutiveMediaFailures = 0;
  }
  const changed = realInternetReachable !== next;
  realInternetReachable = next;
  capacitorSnapshot = {
    ...capacitorSnapshot,
    isInternetReachable: next,
    updatedAt: lastReachabilityCheckAt,
  };
  if (changed) {
    emitReachability(next, reason);
    emitNetworkState();
  }
};

export const reportMediaNetworkOutcome = (success: boolean) => {
  if (success) {
    consecutiveMediaFailures = 0;
    if (!realInternetReachable && (typeof navigator === 'undefined' || navigator.onLine !== false)) {
      setRealInternetReachable(true, 'media_success');
    }
    return;
  }
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    setRealInternetReachable(false, 'browser_offline');
    return;
  }
  consecutiveMediaFailures += 1;
  if (consecutiveMediaFailures >= 2 && realInternetReachable) {
    setRealInternetReachable(false, 'media_failures_exhausted');
  }
};

export const getLastReachabilityCheckAt = (): number => lastReachabilityCheckAt;

export const getCapacitorNetworkSnapshot = (): SmartNetworkStateSnapshot => ({
  ...capacitorSnapshot,
  isInternetReachable: isRealInternetReachableSync(),
});

export const subscribeRealInternetReachability = (
  listener: ReachabilityListener,
): (() => void) => {
  reachabilityListeners.add(listener);
  return () => {
    reachabilityListeners.delete(listener);
  };
};

export const subscribeNetworkStateSnapshot = (
  listener: NetworkStateListener,
): (() => void) => {
  networkStateListeners.add(listener);
  return () => {
    networkStateListeners.delete(listener);
  };
};

const applyCapacitorStatus = (status: ConnectionStatus) => {
  const prevConnected = capacitorSnapshot.connected;
  const prevType = capacitorSnapshot.connectionType;
  const connType =
    status.connectionType === 'wifi' ||
    status.connectionType === 'cellular' ||
    status.connectionType === 'none'
      ? status.connectionType
      : 'unknown';
  const connected = Boolean(status.connected) && connType !== 'none';
  capacitorSnapshot = {
    connected,
    connectionType: connType,
    isInternetReachable: connected ? realInternetReachable : false,
    updatedAt: Date.now(),
  };

  if (!connected) {
    setRealInternetReachable(false, 'capacitor_disconnected');
  } else if (!prevConnected || prevType !== connType) {
    // Allow immediate probe/re-evaluation when transport switches (e.g. cellular -> wifi)
    consecutiveMediaFailures = 0;
    realInternetReachable = true;
    emitReachability(true, 'capacitor_transport_changed');
    emitNetworkState();
  }
};

// Expo-network compatible helper for retrieving live network state across Web & Android
export const getNetworkStateAsync = async (): Promise<SmartNetworkStateSnapshot> => {
  try {
    const status = await Network.getStatus();
    applyCapacitorStatus(status);
  } catch {}
  return getCapacitorNetworkSnapshot();
};

export const initNetworkStateBridge = () => {
  if (capacitorBridgeInitialized || typeof window === 'undefined') return;
  capacitorBridgeInitialized = true;

  void Network.getStatus()
    .then(applyCapacitorStatus)
    .catch(() => {});

  try {
    void Network.addListener('networkStatusChange', (status) => {
      applyCapacitorStatus(status);
    });
  } catch {}

  try {
    window.addEventListener('offline', () => {
      capacitorSnapshot = {
        ...capacitorSnapshot,
        connected: false,
        connectionType: 'none',
        isInternetReachable: false,
        updatedAt: Date.now(),
      };
      setRealInternetReachable(false, 'window_offline');
    });
    window.addEventListener('online', () => {
      void Network.getStatus()
        .then((status) => {
          applyCapacitorStatus(status);
          if (status.connected) {
            setRealInternetReachable(true, 'window_online');
          }
        })
        .catch(() => {
          capacitorSnapshot = {
            ...capacitorSnapshot,
            connected: true,
            updatedAt: Date.now(),
          };
          setRealInternetReachable(true, 'window_online');
        });
    });
  } catch {}
};

if (typeof window !== 'undefined') {
  initNetworkStateBridge();
}
