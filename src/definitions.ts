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

export interface WifiManagerPlugin {
  connect(options: ConnectOptions): Promise<{ ssid: string }>;
  disconnect(options: NetworkIdentifier): Promise<{ ssid: string }>;
  getConnectedSSID(): Promise<{ ssid: string }>;
  getConnectedBSSID(): Promise<{ bssid: string }>;
  getWifiInfo(): Promise<WifiInfo>;
  isWifiEnabled(): Promise<{ enabled: boolean }>;
  scan(): Promise<{ networks: WifiNetwork[]; scanRequested: boolean }>;
  checkInternetAccess(options: InternetCheckOptions): Promise<InternetCheckResult>;
  addListener(
    eventName: 'wifiConnectionChange',
    listenerFunc: (event: WifiConnectionChange) => void,
  ): Promise<PluginListenerHandle>;

  iOSConnectNetwork(options: ConnectOptions): Promise<{ ssid: string }>;
  iOSDisconnectNetwork(options: NetworkIdentifier): Promise<{ ssid: string }>;
}