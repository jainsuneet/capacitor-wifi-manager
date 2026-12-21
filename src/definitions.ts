export interface WifiNetwork {
  SSID: string;
  BSSID?: string;
  level?: number;
  frequency?: number;
  capabilities?: string;
}

export interface ConnectOptions {
  ssid: string;
  password?: string;
  isWEP?: boolean;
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

export interface WifiManagerPlugin {
  connect(options: ConnectOptions): Promise<{ ssid: string }>;
  disconnect(options: NetworkIdentifier): Promise<{ ssid: string }>;
  getConnectedSSID(): Promise<{ ssid: string }>;
  getConnectedBSSID(): Promise<{ bssid: string }>;
  isWifiEnabled(): Promise<{ enabled: boolean }>;
  scan(): Promise<{ networks: WifiNetwork[] }>;

  iOSConnectNetwork(options: ConnectOptions): Promise<{ ssid: string }>;
  iOSDisconnectNetwork(options: NetworkIdentifier): Promise<{ ssid: string }>;
}