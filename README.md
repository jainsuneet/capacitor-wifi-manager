# Capacitor Wi-Fi Manager

Capacitor Wi-Fi Manager provides native Wi-Fi connection and network-information methods for Capacitor apps on Android and iOS. It uses each platform's public networking APIs and reports platform limitations instead of relying on private APIs.

## Compatibility

- Capacitor 8.x
- Android API 23 and later
- iOS 15 and later

Wi-Fi features require a physical device for meaningful testing. Simulators do not provide normal Wi-Fi scanning or hotspot-connection behavior.

## Installation

Install the package and synchronize native projects:

```sh
npm install capacitor-wifi-manager
npx cap sync
```

Then open the Android or iOS project with its native IDE and configure the platform capabilities described below. If installing from a local checkout, install the package from its directory or use your package manager's local-path syntax, then run `npx cap sync`.

## Quick Start

```ts
import { WifiManager } from 'capacitor-wifi-manager';

async function joinNetwork() {
  try {
    const connection = await WifiManager.connect({
      ssid: 'Office Wi-Fi',
      password: 'correct-horse-battery'
    });

    console.log(`Connection request accepted for ${connection.ssid}`);

    const { ssid } = await WifiManager.getConnectedSSID();
    console.log(`Current network: ${ssid}`);
  } catch (error) {
    const pluginError = error as { code?: string; message?: string };
    console.error(pluginError.code, pluginError.message);
  }
}
```

For an open network, omit `password`:

```ts
await WifiManager.connect({ ssid: 'Guest Wi-Fi' });
```

## API

All methods return promises. Capacitor rejects a promise when an operation fails or is unavailable on the current platform.

### `connect(options)`

Requests a connection to a network and resolves with `{ ssid }` when the native platform reports success.

```ts
await WifiManager.connect({
  ssid: 'Office Wi-Fi',
  password: 'correct-horse-battery',
  isHiddenSSID: false,
  isWPA3: false,
  joinOnce: false
});
```

| Option | Type | Description |
| --- | --- | --- |
| `ssid` | `string` | Required network name. |
| `password` | `string` | Optional passphrase. Omit for an open network. |
| `isWEP` | `boolean` | Use WEP authentication where the platform supports it. |
| `isWPA3` | `boolean` | Explicitly request WPA3-Personal on Android 10 and later. iOS does not expose explicit security-mode selection. |
| `isHiddenSSID` | `boolean` | Marks an Android network as hidden. |
| `joinOnce` | `boolean` | iOS only. Do not persist the hotspot configuration after the session. Defaults to `false`. |

Android 10 and later display the system Wi-Fi request prompt and create an app-scoped network request. A successful result does not mean the network has internet access, and it does not add a network that other apps can use. Android 9 and earlier use the legacy Wi-Fi configuration API.

WPA3 selection is supported on Android 10 and later and requires a passphrase. iOS does not expose explicit security-mode selection through this API; setting `isWPA3` on iOS rejects with `UNSUPPORTED_AUTH_TYPE`.

### `disconnect({ ssid })`

On iOS, removes the hotspot configuration for the supplied SSID. On Android 10 and later, releases the app-scoped Wi-Fi request created by this plugin. On Android 9 and earlier, asks the system to disconnect from Wi-Fi. Resolves with `{ ssid }` when the request is submitted.

```ts
await WifiManager.disconnect({ ssid: 'Office Wi-Fi' });
```

### `getConnectedSSID()`

Resolves with `{ ssid }` when the current network name is available. The operating system may hide this value unless the required permission, capability, and device settings are enabled.

### `getConnectedBSSID()`

Resolves with `{ bssid }` when the current access point identifier is available. Android or iOS may redact this value for privacy.

### `getWifiInfo()`

Resolves with `{ ip, subnet }` for the current Wi-Fi IPv4 interface. `subnet` is the IPv4 netmask, for example `255.255.255.0`. It rejects with `NETWORK_INFO_UNAVAILABLE` when no Wi-Fi IPv4 address is available.

### `getCapabilities()`

Returns the current platform, `supportedOperations`, `unsupportedOperations`, runtime permission states, and required app capabilities. Android permission states are `granted`, `denied`, `prompt`, `prompt-with-rationale`, or `not-required`. iOS reports the current location authorization state and lists **Hotspot Configuration** and **Access Wi-Fi Information** as required capabilities. iOS does not provide an API to inspect whether those entitlements are enabled, so `appCapabilitiesVerifiable` is `false`; check them in the containing app's Xcode target.

```ts
const capabilities = await WifiManager.getCapabilities();
if (capabilities.unsupportedOperations.includes('scan')) {
  console.log('Nearby Wi-Fi scanning is unavailable on this platform');
}
```

### `isWifiEnabled()`

Android only. Resolves with `{ enabled: boolean }` indicating the Wi-Fi radio state. iOS does not expose a public API for querying this state and rejects with code `UNSUPPORTED`.

### `checkInternetAccess({ url, timeoutMs? })`

Sends a `HEAD` request to the supplied HTTP or HTTPS URL and resolves with `{ reachable, statusCode?, durationMs }`. Any HTTP response means the endpoint is reachable; a network or timeout error resolves with `reachable: false`. The default timeout is 5000 ms, clamped to 100–30000 ms. This checks only the supplied endpoint, not general internet access. Android uses the active app-scoped Wi-Fi network when available; iOS uses the operating system's selected route.

```ts
const result = await WifiManager.checkInternetAccess({
  url: 'https://example.com/health',
  timeoutMs: 3000
});
```

### `addListener('wifiConnectionChange', listener)`

Receives `{ connected }` when the operating system reports a Wi-Fi connectivity transition. Remove the listener with the returned handle's `remove()` method. The event reports connectivity changes, not SSID identity; use `getConnectedSSID()` when that value is available.

```ts
const listener = await WifiManager.addListener('wifiConnectionChange', ({ connected }) => {
  console.log('Wi-Fi connected:', connected);
});

await listener.remove();
```

### `scan({ timeoutMs? })` (Android only)

Requests location permission if needed, asks Android to refresh scan results, and waits for Android's scan-results broadcast. The default timeout is 10000 ms, clamped to 1000–30000 ms. It resolves with `{ networks, scanRequested, resultsFresh, timedOut, status, durationMs }`. `status` is `fresh`, `cached`, `timed-out`, or `request-rejected`. A fresh result means Android reported updated results in the broadcast; a timed-out or rejected request returns the most recently available results. Concurrent scans reject with `SCAN_IN_PROGRESS`.

Android may throttle scans. `scanRequested` reports whether Android accepted the refresh request, not whether the radio scan completed. Each result includes `ageMs`, the age of that cached or refreshed result when returned. A scan result has this shape:

```ts
interface WifiNetwork {
  SSID: string;
  BSSID?: string;
  level?: number;        // Signal strength in dBm
  frequency?: number;    // Frequency in MHz
  capabilities?: string; // Security and authentication capabilities
  ageMs?: number;        // Age of the result in milliseconds
}
```

Android controls scan frequency and may return cached results. `ageMs` is measured using the device's elapsed clock, not wall-clock time. iOS does not provide a public API for scanning nearby Wi-Fi networks and rejects with code `UNSUPPORTED`.

### iOS compatibility aliases

`iOSConnectNetwork(options)` and `iOSDisconnectNetwork({ ssid })` are aliases for `connect` and `disconnect`. New code should use the platform-neutral method names.

## Platform Setup

### Android

The plugin declares `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, and `ACCESS_NETWORK_STATE`. It requests additional permissions at runtime when required:

- Android 13 and later: `NEARBY_WIFI_DEVICES` for connection requests.
- Scanning: `ACCESS_FINE_LOCATION`; Android may also require Location Services to be enabled before it discloses scan results.

The user can deny or revoke these permissions at any time. Android also applies scan throttling, so repeated calls may return the same cached results.

Android 10 and later restrict Wi-Fi configuration management. This plugin uses `WifiNetworkSpecifier` for an app-scoped connection; it cannot silently save, enumerate, or manage arbitrary networks, toggle the Wi-Fi radio, or bind every app's traffic to the requested network. WPA3 selection is available on Android 10 and later. WEP is available only through the legacy connection path on Android 9 and earlier; the modern request API does not support WEP.

### iOS

In the iOS app target's Signing & Capabilities, enable:

- **Hotspot Configuration** for connecting to and removing configured networks.
- **Access Wi-Fi Information** for current SSID and BSSID lookups.

Apple may require Location Services and location authorization before current network details are returned. The plugin cannot grant these capabilities or permissions on behalf of the containing app.

iOS does not expose public APIs for scanning nearby networks or reading or changing Wi-Fi radio state. `scan()` and `isWifiEnabled()` therefore reject with `UNSUPPORTED` on iOS. The operating system handles security negotiation for ordinary passphrase-based connections; the plugin cannot force WPA3 mode.

`getWifiInfo()` reports the IPv4 address and netmask of the Wi-Fi interface when available. `checkInternetAccess()` checks the supplied endpoint over the system-selected route. iOS does not expose explicit WPA3 mode selection through this plugin; leave `isWPA3` unset to let the system choose a supported network configuration.

## Errors

Catch rejected promises and inspect the Capacitor error's `code` and `message` properties. Common codes include:

| Code | Meaning |
| --- | --- |
| `SSID_REQUIRED` | The SSID was missing or empty. |
| `INVALID_PASSWORD` | The supplied password does not meet the platform's WPA requirements. |
| `UNSUPPORTED_AUTH_TYPE` | The platform or Android version cannot honor the requested authentication mode. |
| `INVALID_AUTH_TYPE` | WPA3 was requested without a passphrase or together with WEP on Android. |
| `PERMISSION_DENIED` | A required Android permission was denied. |
| `CONNECT_FAILED` | The platform could not complete the connection request. |
| `SSID_UNAVAILABLE` / `BSSID_UNAVAILABLE` | The current network identifier is unavailable or hidden by the OS. |
| `NETWORK_INFO_UNAVAILABLE` | iOS could not provide current network information; check capabilities and device settings. |
| `SCAN_IN_PROGRESS` | An Android scan is already waiting for completion. |
| `SCAN_FAILED` / `SCAN_CANCELLED` | Android could not start the scan or the plugin was destroyed before completion. |
| `UNSUPPORTED` | The operating system does not expose the requested public API. |

Error messages and availability can vary by OS version and device policy. A resolved connection request does not verify internet connectivity.

## TypeScript

The package exports `WifiManagerPlugin`, `ConnectOptions`, `NetworkIdentifier`, `WifiNetwork`, `WifiInfo`, `WifiConnectionChange`, `InternetCheckOptions`, `InternetCheckResult`, `WifiCapabilities`, `WifiPermissionState`, `WifiScanOptions`, and `WifiScanResult` types:

```ts
import { WifiManager } from 'capacitor-wifi-manager';
import type { ConnectOptions, WifiConnectionChange, WifiNetwork } from 'capacitor-wifi-manager';

const options: ConnectOptions = { ssid: 'Guest Wi-Fi' };
const result: { networks: WifiNetwork[] } = await WifiManager.scan();
await WifiManager.connect(options);
```

## Development

```sh
npm install
npm run typecheck
npm run build
npm pack --dry-run
```

Native sources are in `android/` and `ios/Sources/WifiManagerPlugin/`. The iOS package manifest is `ios/Package.swift`, and the CocoaPods specification is `WifiManager.podspec`.