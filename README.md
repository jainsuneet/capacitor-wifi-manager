# Capacitor Wi-Fi Manager

Native Wi-Fi connection and network diagnostics for Capacitor 8 apps on Android and iOS. Built on public platform APIs, with platform differences surfaced in the API instead of hidden behind false cross-platform promises.

> **Use it for:** requesting a Wi-Fi connection, reading available connection details, checking a chosen endpoint, monitoring Wi-Fi path changes, and scanning nearby networks on Android.
>
> **Not a fit for:** silently managing saved networks, toggling the Wi-Fi radio, or scanning nearby networks on iOS. Those operations are restricted by the operating systems.

| Platform | Minimum | Notes |
| --- | --- | --- |
| Capacitor | 8.x | `@capacitor/core`, `@capacitor/android`, and `@capacitor/ios` should use the same major version. |
| Android | API 23 | Android 10+ uses app-scoped Wi-Fi requests; Android 13+ uses the Nearby Wi-Fi permission for connection requests. |
| iOS | iOS 15 | Requires the host app to configure Apple capabilities for hotspot configuration and Wi-Fi information. |

Wi-Fi behavior must be verified on physical devices. Simulators can compile the plugin, but they do not reproduce normal Wi-Fi radio, scan, permission-prompt, or hotspot-join behavior.

## Contents

- [Availability and installation](#availability-and-installation)
- [First connection](#first-connection)
- [Platform support](#platform-support)
- [Native project setup](#native-project-setup)
- [API guide](#api-guide)
- [Permissions and preflight](#getcapabilities)
- [Limitations](#limitations)
- [Errors and troubleshooting](#errors-and-troubleshooting)
- [Development](#development)

## Availability and installation

**The package is not currently published to the npm registry.** Until an npm release is available, build a local package tarball from the GitHub repository and install that tarball in your app.

### Build the local package

Use Node.js 22 or later for the Capacitor 8 CLI and package tooling.

```sh
git clone https://github.com/jainsuneet/capacitor-wifi-manager.git
cd capacitor-wifi-manager
npm ci
npm run typecheck
npm run build
npm pack
```

This creates `capacitor-wifi-manager-4.0.0.tgz` in the repository directory. Install it from your Capacitor app's root directory; adjust the relative path for your folder layout:

```sh
cd /path/to/my-capacitor-app
npm install ../capacitor-wifi-manager/capacitor-wifi-manager-4.0.0.tgz
npx cap sync
```

`npx cap sync` copies the plugin into the native projects and updates native dependencies. Run it again after changing the plugin version or adding a native platform. Do not run `npx cap add` for a platform that already exists.

When the package is published to npm, the install step will become:

```sh
npm install capacitor-wifi-manager
npx cap sync
```

### Framework integration

This is a standard Capacitor plugin, not a framework-specific package. It works with Capacitor apps built using Ionic (Angular, React, or Vue), Quasar, standalone Angular/React/Vue/Svelte apps, or plain JavaScript. No framework adapter or additional framework dependency is required.

Install the package in the app workspace that contains `@capacitor/core` and `capacitor.config.*`, then run `npx cap sync` there. Import `WifiManager` from application code that runs in the Capacitor app's WebView; do not call it during server-side rendering or a build-time render, where native Capacitor APIs are unavailable.

In component-based apps, call methods from user actions or after the component mounts, and remove event listeners when their owning component/service is disposed. For example, use the framework's effect/lifecycle cleanup for `wifiConnectionChange`. The plugin API and native setup are otherwise the same across frameworks.

Keep the Capacitor packages on major version 8:

```sh
npm ls @capacitor/core @capacitor/cli @capacitor/android @capacitor/ios
```

### Add native platforms if needed

Most existing Capacitor projects already have their native projects. If yours does not, install the matching Capacitor platform package and add the platform once:

```sh
npm install @capacitor/android@^8 @capacitor/ios@^8
npx cap add android
npx cap add ios
npx cap sync
```

Only add the platform(s) your app uses. For an existing app, prefer its established Capacitor workflow rather than recreating native project folders.

## First connection

```ts
import { WifiManager } from 'capacitor-wifi-manager';

const joinNetwork = async () => {
  try {
    const { ssid } = await WifiManager.connect({
      ssid: 'Office Wi-Fi',
      password: 'replace-with-a-real-secret'
    });

    console.info(`Connected to ${ssid}`);
  } catch (error) {
    const { code, message } = error as { code?: string; message?: string };
    console.error('Wi-Fi connection failed', code, message);
  }
};
```

For an open network, omit `password`:

```ts
await WifiManager.connect({ ssid: 'Guest Wi-Fi' });
```

The operating system may display a confirmation prompt. A resolved connection means the native API accepted/completed the connection operation; it does **not** prove that the network can reach the internet. Use [`checkInternetAccess()`](#check-internet-access) when you need to test a specific endpoint.

## Platform support

| Capability | Android | iOS |
| --- | --- | --- |
| Connect to a named network | Yes; Android 10+ uses a system-approved, app-scoped request | Yes; the system manages approval and configuration |
| Disconnect a network | Releases this plugin's request on Android 10+; legacy disconnect on older Android | Removes this app's hotspot configuration for the SSID |
| Read current SSID/BSSID | When Android permissions and OS privacy rules allow | Requires Access Wi-Fi Information; may also require location authorization/settings |
| Read IPv4 address/netmask | Yes, for the Wi-Fi network | Yes, when the Wi-Fi interface has an IPv4 address |
| Check Wi-Fi radio state | Yes, read-only | No public API; returns `UNSUPPORTED` |
| Scan nearby networks | Yes; throttled/cached results are reported | No public API; returns `UNSUPPORTED` |
| Wi-Fi connectivity-change event | Yes | Yes; reports path changes, not SSID identity |
| Check a caller-supplied HTTP(S) endpoint | Yes; uses the active app-scoped Wi-Fi network when available | Yes; uses the system-selected route |
| Explicit WPA3-Personal selection | Android 10+ | Not exposed by the iOS API; explicit `isWPA3` requests reject |
| Enumerate/manage arbitrary saved networks | No on modern Android | No |

For a runtime snapshot, call [`getCapabilities()`](#getcapabilities): it reports supported operations, permission states, and platform-specific requirements.

## Native project setup

### Android

The plugin manifest contributes these permissions to the host app through manifest merging:

- `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, and `ACCESS_NETWORK_STATE` for Wi-Fi and connectivity operations.
- `ACCESS_FINE_LOCATION` for scanning. Android may require Location Services to be enabled before scan details are disclosed.
- `NEARBY_WIFI_DEVICES` for connection requests on Android 13 and later. The plugin requests this permission when needed.

The app must handle permission denial and later revocation. `scan()` requests the location permission if it has not been granted. `connect()` requests Nearby Wi-Fi permission on Android 13+ when needed. The plugin cannot bypass Android's system confirmation dialog or scan throttling.

### iOS

In the containing app's Xcode target, open **Signing & Capabilities** and enable:

1. **Hotspot Configuration** to add/remove hotspot configurations.
2. **Access Wi-Fi Information** to read the current SSID/BSSID when iOS permits it.

Some devices/iOS versions also require Location Services and location authorization to expose current network identifiers. The plugin does not request location authorization for your app; if your app requests it, provide the appropriate `NSLocationWhenInUseUsageDescription` in the host app's `Info.plist`.

The iOS APIs do not let an app query whether those entitlements are enabled. `getCapabilities()` therefore returns the required capability names and sets `appCapabilitiesVerifiable` to `false`; confirm them in Xcode and validate on a signed physical device.

## API guide

All plugin methods are asynchronous. Native errors reject the promise with a `code` and `message`. Unsupported operations reject rather than returning misleading placeholder data.

### `getCapabilities()`

Returns a snapshot with this shape:

```ts
interface WifiCapabilities {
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
```

Permission states are `granted`, `denied`, `prompt`, `prompt-with-rationale`, `not-required`, or `unknown`. On iOS, the location status is reported, but Xcode entitlements remain unverifiable at runtime. Preflight describes the current platform; it does not request permissions or grant capabilities.

```ts
const capabilities = await WifiManager.getCapabilities();

if (capabilities.unsupportedOperations.includes('scan')) {
  console.info('Nearby Wi-Fi scanning is not available on this platform');
}

if (capabilities.platform === 'ios' && !capabilities.appCapabilitiesVerifiable) {
  console.info('Verify required entitlements in the iOS app target');
}
```

Supported operation names include `connect`, `disconnect`, `getConnectedSSID`, `getConnectedBSSID`, `getWifiInfo`, `isWifiEnabled`, `scan`, `checkInternetAccess`, `wifiConnectionChange`, and `wpa3` where applicable.

### `connect(options)`

Requests a connection and resolves with `{ ssid }` when the native platform reports success.

```ts
await WifiManager.connect({
  ssid: 'Office Wi-Fi',
  password: 'your-network-passphrase',
  isHiddenSSID: false,
  isWPA3: false,
  joinOnce: false
});
```

| Option | Type | Platforms | Details |
| --- | --- | --- | --- |
| `ssid` | `string` | Android, iOS | Required network name. Empty values reject with `SSID_REQUIRED`. |
| `password` | `string` | Android, iOS | Omit for an open network. WPA passphrases generally need 8–63 characters. |
| `isWEP` | `boolean` | Android, iOS | WEP where supported. Android's modern Android 10+ request API rejects WEP; Android 9 and earlier use the legacy path. |
| `isWPA3` | `boolean` | Android 10+ | Explicitly requests WPA3-Personal and requires a passphrase. iOS rejects explicit mode selection with `UNSUPPORTED_AUTH_TYPE`. |
| `isHiddenSSID` | `boolean` | Android | Marks an Android network as hidden. It has no effect on iOS. |
| `joinOnce` | `boolean` | iOS | Do not persist the hotspot configuration after the session. Defaults to `false`; ignored on Android. |

Android 10+ uses `WifiNetworkSpecifier`, presents system UI, and creates a connection scoped to the app. It does not silently save a network for other apps. Android 9 and earlier use legacy configuration APIs, subject to OS restrictions. On iOS, `NEHotspotConfiguration` applies the configuration and may present a system prompt.

Passwords are passed to the native OS API. Do not log them, put them in analytics, or hard-code production credentials in source code.

### `disconnect({ ssid })`

Requires an SSID. iOS removes this app's hotspot configuration for that SSID. Android 10+ releases the app-scoped network request created by this plugin; Android 9 and earlier asks the system to disconnect from Wi-Fi. It does not delete or manage arbitrary saved networks.

```ts
await WifiManager.disconnect({ ssid: 'Office Wi-Fi' });
```

### `getConnectedSSID()` and `getConnectedBSSID()`

Return `{ ssid }` and `{ bssid }` respectively. These values may be unavailable, redacted, or hidden by OS privacy rules. On iOS, configure **Access Wi-Fi Information** and check Location Services if the values are missing. Do not treat BSSID as a stable device identifier.

### `getWifiInfo()`

Returns `{ ip, subnet }` for the current Wi-Fi IPv4 interface. `subnet` is the netmask, such as `255.255.255.0`; this method does not currently return gateway, DNS, IPv6, or routing-table information. It rejects with `NETWORK_INFO_UNAVAILABLE` when no IPv4 Wi-Fi address is available.

### `isWifiEnabled()`

Android only. Returns `{ enabled: boolean }` and is read-only. iOS intentionally rejects with `UNSUPPORTED`; neither platform implementation in this plugin toggles the Wi-Fi radio.

<a id="check-internet-access"></a>

### `checkInternetAccess({ url, timeoutMs? })`

Sends an HTTP `HEAD` request to the supplied HTTP(S) URL. Returns `{ reachable, statusCode?, durationMs }`.

```ts
const result = await WifiManager.checkInternetAccess({
  url: 'https://example.com/health',
  timeoutMs: 3000
});

if (!result.reachable) {
  console.warn('The endpoint could not be reached');
}
```

- Default timeout: 5000 ms. Values are clamped to 100–30000 ms.
- Any HTTP response, including an error status such as 404 or 503, counts as `reachable: true`; `statusCode` tells you what the endpoint returned.
- A timeout or transport error resolves with `reachable: false` and no `statusCode`.
- This tests only the supplied endpoint. A successful check does not prove that every internet service is reachable; a failed check may mean that the endpoint blocks `HEAD`.
- Android uses the active app-scoped Wi-Fi network when available, otherwise its Wi-Fi/default route. iOS uses the system-selected route; it cannot force this request onto a specific Wi-Fi network.

Use an endpoint you control when checking private networks or captive portals. The plugin does not contact a vendor analytics or default health-check server.

### `addListener('wifiConnectionChange', listener)`

Receives `{ connected: boolean }` when the OS reports a Wi-Fi connectivity transition. The event does not include SSID/BSSID and is not a guaranteed initial-state snapshot. Call the relevant getter after registering if you need current details.

```ts
const wifiListener = await WifiManager.addListener('wifiConnectionChange', ({ connected }) => {
  console.info(connected ? 'Wi-Fi available' : 'Wi-Fi unavailable');
});

// When the screen or service no longer needs updates:
await wifiListener.remove();
```

Always remove listeners when their owning view or service is disposed. Availability and timing follow native OS network callbacks.

### `scan({ timeoutMs? })` (Android only)

Requests Android scan results and waits for `SCAN_RESULTS_AVAILABLE_ACTION`. It requests location permission when required. The default timeout is 10000 ms, clamped to 1000–30000 ms.

```ts
const scan = await WifiManager.scan({ timeoutMs: 12000 });

switch (scan.status) {
  case 'fresh':
    console.info('Android reported refreshed scan results');
    break;
  case 'cached':
    console.info('Android returned results without confirming a refresh');
    break;
  case 'timed-out':
    console.info('The wait expired; results may be cached');
    break;
  case 'request-rejected':
    console.info('Android did not accept the scan request; results may be cached');
    break;
}
```

The result includes:

| Field | Meaning |
| --- | --- |
| `networks` | Available scan results; may be cached. |
| `scanRequested` | Whether `WifiManager.startScan()` accepted the request. This does not mean a scan completed. |
| `resultsFresh` | Whether Android's broadcast reported updated results. |
| `timedOut` | Whether the plugin's wait expired before the broadcast. |
| `status` | `fresh`, `cached`, `timed-out`, or `request-rejected`. |
| `durationMs` | Time spent waiting for this call. |

Each network contains `SSID`, optional `BSSID`, signal `level` in dBm, `frequency` in MHz, `capabilities`, and `ageMs`. `ageMs` uses Android's elapsed clock, not wall time. Android controls scan frequency and can throttle requests. Only one scan can be pending at a time; concurrent requests reject with `SCAN_IN_PROGRESS`. A timeout or rejected request returns the latest results available to Android rather than fabricating an empty fresh scan.

iOS does not expose a public API for nearby Wi-Fi scans, so `scan()` rejects with `UNSUPPORTED` there.

### iOS compatibility aliases

`iOSConnectNetwork(options)` and `iOSDisconnectNetwork({ ssid })` are retained for compatibility. They call the same implementation as `connect()` and `disconnect()`. New code should use the platform-neutral names.

## Limitations

### What this plugin can do

- Ask the OS to connect to a named Wi-Fi network using public APIs.
- Read SSID/BSSID or IPv4 interface details when the OS, permission state, and app configuration allow it.
- Check a caller-selected endpoint and report Wi-Fi path transitions.
- Read Wi-Fi state and scan nearby networks on Android, with the permissions and throttling described above.

### What this plugin cannot do

- Scan nearby Wi-Fi networks on iOS.
- Read or toggle the Wi-Fi radio state on iOS; this plugin does not toggle the radio on Android either.
- Silently join a network or bypass OS confirmation prompts.
- Enumerate, silently save, remove, or otherwise manage arbitrary saved networks on modern Android or iOS.
- Make an Android 10+ app-scoped Wi-Fi connection the default route for every app.
- Guarantee that a connected network has internet access.
- Force a WPA3 mode through the iOS API.
- Guarantee SSID/BSSID visibility, fresh scan results, IPv4 availability, or identical behavior across device vendors.
- Return gateway, DNS, IPv6, enterprise EAP, or signal-history data in the current API.

These are platform/API boundaries, not configuration switches. Check [`getCapabilities()`](#getcapabilities) and handle unsupported operations rather than trying to work around OS restrictions.

## Errors and troubleshooting

Catch plugin rejections and inspect `code` before presenting a message to the user:

```ts
try {
  await WifiManager.connect({ ssid: 'Office Wi-Fi' });
} catch (error) {
  const { code, message } = error as { code?: string; message?: string };
  // Use `code` for app logic and `message` for diagnostic logging.
  console.error(code, message);
}
```

| Code | Meaning / next step |
| --- | --- |
| `SSID_REQUIRED` | Provide a non-empty SSID. |
| `INVALID_PASSWORD` | Check the passphrase length/format required by the selected security mode. |
| `INVALID_AUTH_TYPE` | WPA3 needs a passphrase and cannot be combined with WEP. |
| `UNSUPPORTED_AUTH_TYPE` | The OS/version cannot honor the requested security mode; explicit WPA3 selection is Android 10+ only. |
| `PERMISSION_DENIED` | The user denied or revoked an Android permission. Explain why the permission is needed and let the user retry from app settings if appropriate. |
| `CONNECT_FAILED` | The OS could not complete the request. Check the SSID, credentials, device policy, and system prompt. |
| `SSID_UNAVAILABLE` / `BSSID_UNAVAILABLE` | The OS withheld the current identifier or required permissions/capabilities are missing. |
| `NETWORK_INFO_UNAVAILABLE` | No current Wi-Fi network detail is available. Check iOS capabilities/location settings or Android connection state. |
| `INVALID_URL` | Supply an HTTP or HTTPS endpoint with a host. |
| `SCAN_IN_PROGRESS` | Wait for the current Android scan to settle before starting another. |
| `SCAN_FAILED` / `SCAN_CANCELLED` | Android could not start the scan, or the plugin was destroyed while it was pending. |
| `UNSUPPORTED` | The current OS does not expose that operation through the public API. |

Common situations:

- **The package cannot be found by npm:** it is not published yet. Build/install the local tarball using [the steps above](#availability-and-installation).
- **`getConnectedSSID()` returns unavailable on iOS:** confirm **Access Wi-Fi Information**, location authorization/Services, signing, and device policy; iOS does not let the plugin inspect the entitlement itself.
- **A scan says `cached` or `request-rejected`:** Android may be throttling scans. Respect `status` and `ageMs`; do not loop rapidly to force a new scan.
- **`connect()` succeeds but requests fail:** association and internet reachability are separate. Check a URL with `checkInternetAccess()` and account for Android's app-scoped routing.
- **Wi-Fi works in the browser but not in the app:** on Android 10+, the requested network can be app-scoped and may not become the general device default route.
- **iOS returns `UNSUPPORTED`:** scan and radio-state APIs are deliberately unavailable there; no entitlement can enable these private OS capabilities.

## TypeScript

The package exports `WifiManager` plus these types: `WifiManagerPlugin`, `ConnectOptions`, `NetworkIdentifier`, `WifiNetwork`, `WifiInfo`, `WifiConnectionChange`, `InternetCheckOptions`, `InternetCheckResult`, `WifiCapabilities`, `WifiPermissionState`, `WifiScanOptions`, and `WifiScanResult`.

```ts
import { WifiManager } from 'capacitor-wifi-manager';
import type {
  ConnectOptions,
  WifiCapabilities,
  WifiScanResult
} from 'capacitor-wifi-manager';

const options: ConnectOptions = { ssid: 'Guest Wi-Fi' };
const capabilities: WifiCapabilities = await WifiManager.getCapabilities();
const scan: WifiScanResult = await WifiManager.scan();

await WifiManager.connect(options);
console.info(capabilities.platform, scan.status);
```

## Development

From the plugin repository:

```sh
npm ci
npm run typecheck
npm run build
npm pack --dry-run
```

Native build requirements:

- Android: Android Studio/SDK, a JDK and Gradle version supported by the host Capacitor 8 project. Build the plugin through a consuming Capacitor Android project so `:capacitor-android` is available.
- iOS: Xcode and the iOS SDK. The Swift package is in `ios/Package.swift`; the CocoaPods spec is `WifiManager.podspec`.
- Physical device: required to verify Wi-Fi prompts, real scan freshness, permissions, and association behavior.

The standalone package checks do not replace a host-app build or device test. Before release, validate the consuming app on representative Android and iOS versions and document device-specific results.