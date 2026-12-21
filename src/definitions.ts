import type { PluginListenerHandle } from '@capacitor/core';

export interface WifiNetwork {
  SSID: string;
  BSSID?: string;
  level?: number;
  frequency?: number;
  capabilities?: string;
  ageMs?: number;
}

export interface ConnectOptions {
  ssid: string;
  password?: string;
  isWEP?: boolean;
  isWPA3?: boolean;
  isHiddenSSID?: boolean;
  joinOnce?: boolean;
}

export interface NetworkIdentifier {
  ssid: string;
}

export interface WifiInfo {
  ip: string;
  subnet: string;
}

export interface WifiConnectionChange {
  connected: boolean;
}

export interface InternetCheckOptions {
  url: string;
  timeoutMs?: number;
}

export interface InternetCheckResult {
  reachable: boolean;
  statusCode?: number;
  durationMs: number;
}

export type WifiPermissionState =
  | 'granted'
  | 'denied'
  | 'prompt'
  | 'prompt-with-rationale'
  | 'not-required'
  | 'unknown';

export interface WifiCapabilities {
  platform: 'android' | 'ios';
  supportedOperations: string[];
  unsupportedOperations: string[];
  permissions: {
    location: WifiPermissionState;
    nearbyWifi: WifiPermissionState;
  };
  requiredAppCapabilities: string[];
  appCapabilitiesVerifiable: boolean;
}

export interface WifiScanOptions {
  timeoutMs?: number;
}

export interface WifiScanResult {
  networks: WifiNetwork[];
  scanRequested: boolean;
  resultsFresh: boolean;
  timedOut: boolean;
  status: 'fresh' | 'cached' | 'timed-out' | 'request-rejected';
  durationMs: number;
}

export interface WifiManagerPlugin {
  connect(options: ConnectOptions): Promise<{ ssid: string }>;
  disconnect(options: NetworkIdentifier): Promise<{ ssid: string }>;
  getConnectedSSID(): Promise<{ ssid: string }>;
  getConnectedBSSID(): Promise<{ bssid: string }>;
  getWifiInfo(): Promise<WifiInfo>;
  getCapabilities(): Promise<WifiCapabilities>;
  isWifiEnabled(): Promise<{ enabled: boolean }>;
  scan(options?: WifiScanOptions): Promise<WifiScanResult>;
  checkInternetAccess(options: InternetCheckOptions): Promise<InternetCheckResult>;
  addListener(
    eventName: 'wifiConnectionChange',
    listenerFunc: (event: WifiConnectionChange) => void,
  ): Promise<PluginListenerHandle>;

  iOSConnectNetwork(options: ConnectOptions): Promise<{ ssid: string }>;
  iOSDisconnectNetwork(options: NetworkIdentifier): Promise<{ ssid: string }>;
}