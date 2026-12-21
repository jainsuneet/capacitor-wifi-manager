package com.wifimanager.capacitor;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.URL;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@CapacitorPlugin(
    name = "WifiManager",
    permissions = {
        @Permission(
            alias = "wifi",
            strings = {Manifest.permission.ACCESS_FINE_LOCATION}
        ),
        @Permission(alias = "nearby", strings = {"android.permission.NEARBY_WIFI_DEVICES"})
    }
)
public class WifiManagerPlugin extends Plugin {
    private ConnectivityManager connectivityManager;
    private WifiManager wifiManager;
    private ConnectivityManager.NetworkCallback activeNetworkCallback;
    private ConnectivityManager.NetworkCallback wifiNetworkCallback;
    private volatile Network activeNetwork;
    private String activeSsid;
    private Boolean lastWifiConnected;
    private final Set<Network> observedWifiNetworks = ConcurrentHashMap.newKeySet();
    private final ExecutorService networkExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean scanInProgress = new AtomicBoolean(false);
    private BroadcastReceiver activeScanReceiver;
    private Runnable activeScanTimeout;
    private AtomicBoolean activeScanFinished;
    private PluginCall activeScanCall;

    @Override
    public void load() {
        Context context = getContext().getApplicationContext();
        connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);

        Network active = connectivityManager.getActiveNetwork();
        NetworkCapabilities capabilities = active == null ? null : connectivityManager.getNetworkCapabilities(active);
        if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            observedWifiNetworks.add(active);
        }
        lastWifiConnected = !observedWifiNetworks.isEmpty();

        NetworkRequest request = new NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build();
        wifiNetworkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                observedWifiNetworks.add(network);
                setWifiConnectionState(true);
            }

            @Override
            public void onLost(Network network) {
                observedWifiNetworks.remove(network);
                Network current = connectivityManager.getActiveNetwork();
                NetworkCapabilities currentCapabilities = current == null ? null : connectivityManager.getNetworkCapabilities(current);
                boolean connected = !observedWifiNetworks.isEmpty() ||
                    (currentCapabilities != null && currentCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI));
                setWifiConnectionState(connected);
            }
        };
        connectivityManager.registerNetworkCallback(request, wifiNetworkCallback);
    }

    private void setWifiConnectionState(boolean connected) {
        if (lastWifiConnected != null && lastWifiConnected == connected) return;
        lastWifiConnected = connected;
        JSObject event = new JSObject();
        event.put("connected", connected);
        notifyListeners("wifiConnectionChange", event);
    }

    @PluginMethod
    public void connect(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            getPermissionState("nearby") != com.getcapacitor.PermissionState.GRANTED) {
            requestPermissionForAlias("nearby", call, "connectPermissionCallback");
            return;
        }
        connectToNetwork(call);
    }

    @PermissionCallback
    private void connectPermissionCallback(PluginCall call) {
        if (getPermissionState("nearby") == com.getcapacitor.PermissionState.GRANTED) {
            connectToNetwork(call);
        } else {
            call.reject("Nearby Wi-Fi permission was not granted", "PERMISSION_DENIED");
        }
    }

    private void connectToNetwork(PluginCall call) {
        String ssid = call.getString("ssid");
        if (ssid == null || ssid.trim().isEmpty()) {
            call.reject("SSID is required", "SSID_REQUIRED");
            return;
        }

        String password = call.getString("password");
        boolean wpa3 = Boolean.TRUE.equals(call.getBoolean("isWPA3", false));
        boolean wep = Boolean.TRUE.equals(call.getBoolean("isWEP", false));
        boolean hidden = Boolean.TRUE.equals(call.getBoolean("isHiddenSSID", false));
        if (wpa3 && (wep || password == null || password.isEmpty())) {
            call.reject("WPA3 requires a passphrase and cannot be combined with WEP", "INVALID_AUTH_TYPE");
            return;
        }
        if (wpa3 && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            call.reject("WPA3 is not supported by this Android version", "UNSUPPORTED_AUTH_TYPE");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (wep) {
                call.reject("WEP networks are not supported by Android's modern Wi-Fi request API", "UNSUPPORTED_AUTH_TYPE");
                return;
            }
            connectWithSpecifier(call, ssid, password, hidden, wpa3);
            return;
        }

        connectWithLegacyConfiguration(call, ssid, password);
    }

    private void connectWithSpecifier(PluginCall call, String ssid, String password, boolean hidden, boolean wpa3) {
        WifiNetworkSpecifier.Builder specifierBuilder = new WifiNetworkSpecifier.Builder().setSsid(ssid);
        specifierBuilder.setIsHiddenSsid(hidden);
        if (password != null && !password.isEmpty()) {
            if (password.length() < 8 || password.length() > 63) {
                call.reject("WPA2 password must be between 8 and 63 characters", "INVALID_PASSWORD");
                return;
            }
            if (wpa3) {
                specifierBuilder.setWpa3Passphrase(password);
            } else {
                specifierBuilder.setWpa2Passphrase(password);
            }
        }

        disconnectActiveRequest();
        NetworkRequest request = new NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifierBuilder.build())
            .build();

        activeSsid = ssid;
        activeNetworkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                activeNetwork = network;
                JSObject result = new JSObject();
                result.put("ssid", ssid);
                call.resolve(result);
            }

            @Override
            public void onUnavailable() {
                call.reject("Android could not connect to the requested Wi-Fi network", "CONNECT_FAILED");
                disconnectActiveRequest();
            }

            @Override
            public void onLost(Network network) {
                if (network.equals(activeNetwork)) activeNetwork = null;
            }
        };

        try {
            connectivityManager.requestNetwork(request, activeNetworkCallback);
        } catch (RuntimeException exception) {
            disconnectActiveRequest();
            call.reject(exception.getLocalizedMessage(), "CONNECT_FAILED");
        }
    }

    @SuppressWarnings("deprecation")
    private void connectWithLegacyConfiguration(PluginCall call, String ssid, String password) {
        WifiConfiguration configuration = new WifiConfiguration();
        configuration.SSID = quote(ssid);
        configuration.hiddenSSID = Boolean.TRUE.equals(call.getBoolean("isHiddenSSID", false));
        if (password == null || password.isEmpty()) {
            configuration.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
        } else if (Boolean.TRUE.equals(call.getBoolean("isWEP", false))) {
            configuration.wepKeys[0] = quote(password);
            configuration.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            configuration.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
            configuration.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
        } else {
            configuration.preSharedKey = quote(password);
            configuration.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
        }

        int networkId = wifiManager.addNetwork(configuration);
        if (networkId < 0 || !wifiManager.enableNetwork(networkId, true)) {
            call.reject("Android could not configure the requested Wi-Fi network", "CONNECT_FAILED");
            return;
        }

        JSObject result = new JSObject();
        result.put("ssid", ssid);
        call.resolve(result);
    }

    @PluginMethod
    public void disconnect(PluginCall call) {
        disconnectActiveRequest();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) wifiManager.disconnect();
        JSObject result = new JSObject();
        String ssid = call.getString("ssid");
        if (ssid != null) result.put("ssid", ssid);
        call.resolve(result);
    }

    private void disconnectActiveRequest() {
        if (activeNetworkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(activeNetworkCallback);
            } catch (IllegalArgumentException ignored) {
                // The system may already have removed the callback.
            }
            activeNetworkCallback = null;
            activeSsid = null;
        }
        activeNetwork = null;
    }

    @PluginMethod
    public void getConnectedSSID(PluginCall call) {
        WifiInfo info = getCurrentWifiInfo();
        if (info == null || info.getSSID() == null) {
            call.reject("No Wi-Fi SSID is available; check location and nearby-device permissions", "SSID_UNAVAILABLE");
            return;
        }
        JSObject result = new JSObject();
        result.put("ssid", unquote(info.getSSID()));
        call.resolve(result);
    }

    @PluginMethod
    public void getConnectedBSSID(PluginCall call) {
        WifiInfo info = getCurrentWifiInfo();
        if (info == null || info.getBSSID() == null || "02:00:00:00:00:00".equals(info.getBSSID())) {
            call.reject("No Wi-Fi BSSID is available; check location and nearby-device permissions", "BSSID_UNAVAILABLE");
            return;
        }
        JSObject result = new JSObject();
        result.put("bssid", info.getBSSID());
        call.resolve(result);
    }

    @PluginMethod
    public void getWifiInfo(PluginCall call) {
        Network network = activeNetwork;
        if (network == null) {
            Network current = connectivityManager.getActiveNetwork();
            NetworkCapabilities capabilities = current == null ? null : connectivityManager.getNetworkCapabilities(current);
            if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) network = current;
        }
        LinkProperties properties = network == null ? null : connectivityManager.getLinkProperties(network);
        if (properties != null) {
            for (LinkAddress linkAddress : properties.getLinkAddresses()) {
                if (!(linkAddress.getAddress() instanceof Inet4Address)) continue;
                int prefix = linkAddress.getPrefixLength();
                int mask = prefix == 0 ? 0 : 0xffffffff << (32 - prefix);
                String subnet = String.format(
                    java.util.Locale.US,
                    "%d.%d.%d.%d",
                    (mask >>> 24) & 255,
                    (mask >>> 16) & 255,
                    (mask >>> 8) & 255,
                    mask & 255
                );
                JSObject result = new JSObject();
                result.put("ip", linkAddress.getAddress().getHostAddress());
                result.put("subnet", subnet);
                call.resolve(result);
                return;
            }
        }
        call.reject("No IPv4 information is available for Wi-Fi", "NETWORK_INFO_UNAVAILABLE");
    }

    @PluginMethod
    public void getCapabilities(PluginCall call) {
        JSArray supportedOperations = new JSArray();
        supportedOperations.put("connect");
        supportedOperations.put("disconnect");
        supportedOperations.put("getConnectedSSID");
        supportedOperations.put("getConnectedBSSID");
        supportedOperations.put("getWifiInfo");
        supportedOperations.put("isWifiEnabled");
        supportedOperations.put("scan");
        supportedOperations.put("checkInternetAccess");
        supportedOperations.put("wifiConnectionChange");

        JSArray unsupportedOperations = new JSArray();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            supportedOperations.put("wpa3");
        } else {
            unsupportedOperations.put("wpa3");
        }

        JSObject permissions = new JSObject();
        permissions.put("location", getPermissionStateName("wifi"));
        permissions.put(
            "nearbyWifi",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? getPermissionStateName("nearby") : "not-required"
        );

        JSObject result = new JSObject();
        result.put("platform", "android");
        result.put("supportedOperations", supportedOperations);
        result.put("unsupportedOperations", unsupportedOperations);
        result.put("permissions", permissions);
        result.put("requiredAppCapabilities", new JSArray());
        result.put("appCapabilitiesVerifiable", true);
        call.resolve(result);
    }

    private String getPermissionStateName(String alias) {
        PermissionState state = getPermissionState(alias);
        if (state == PermissionState.GRANTED) return "granted";
        if (state == PermissionState.DENIED) return "denied";
        if (state == PermissionState.PROMPT_WITH_RATIONALE) return "prompt-with-rationale";
        if (state == PermissionState.PROMPT) return "prompt";
        return "unknown";
    }

    @PluginMethod
    public void checkInternetAccess(PluginCall call) {
        String value = call.getString("url");
        final URL url;
        try {
            url = new URL(value);
            if (!("http".equalsIgnoreCase(url.getProtocol()) || "https".equalsIgnoreCase(url.getProtocol())) || url.getHost().isEmpty()) {
                call.reject("A valid HTTP or HTTPS URL is required", "INVALID_URL");
                return;
            }
        } catch (Exception exception) {
            call.reject("A valid HTTP or HTTPS URL is required", "INVALID_URL");
            return;
        }

        int timeoutMs = Math.max(100, Math.min(call.getInt("timeoutMs", 5000), 30000));
        networkExecutor.execute(() -> {
            long startedAt = SystemClock.elapsedRealtime();
            HttpURLConnection connection = null;
            try {
                Network network = activeNetwork;
                if (network == null) {
                    Network current = connectivityManager.getActiveNetwork();
                    NetworkCapabilities capabilities = current == null ? null : connectivityManager.getNetworkCapabilities(current);
                    if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) network = current;
                }
                connection = (HttpURLConnection) (network == null ? url.openConnection() : network.openConnection(url));
                connection.setRequestMethod("HEAD");
                connection.setConnectTimeout(timeoutMs);
                connection.setReadTimeout(timeoutMs);
                connection.setInstanceFollowRedirects(true);
                connection.setUseCaches(false);
                int statusCode = connection.getResponseCode();
                JSObject result = new JSObject();
                result.put("reachable", statusCode >= 200 && statusCode < 600);
                result.put("statusCode", statusCode);
                result.put("durationMs", SystemClock.elapsedRealtime() - startedAt);
                call.resolve(result);
            } catch (IOException exception) {
                JSObject result = new JSObject();
                result.put("reachable", false);
                result.put("durationMs", SystemClock.elapsedRealtime() - startedAt);
                call.resolve(result);
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private WifiInfo getCurrentWifiInfo() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Network network = connectivityManager.getActiveNetwork();
            NetworkCapabilities capabilities = network == null ? null : connectivityManager.getNetworkCapabilities(network);
            if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                Object transportInfo = capabilities.getTransportInfo();
                if (transportInfo instanceof WifiInfo) return (WifiInfo) transportInfo;
            }
            return null;
        }
        return wifiManager.getConnectionInfo();
    }

    @PluginMethod
    public void isWifiEnabled(PluginCall call) {
        JSObject result = new JSObject();
        result.put("enabled", wifiManager.isWifiEnabled());
        call.resolve(result);
    }

    @PluginMethod
    public void scan(PluginCall call) {
        if (getPermissionState("wifi") != com.getcapacitor.PermissionState.GRANTED) {
            requestPermissionForAlias("wifi", call, "scanPermissionCallback");
            return;
        }
        resolveScanResults(call);
    }

    @PermissionCallback
    private void scanPermissionCallback(PluginCall call) {
        if (getPermissionState("wifi") == com.getcapacitor.PermissionState.GRANTED) {
            resolveScanResults(call);
        } else {
            call.reject("Wi-Fi scan permission was not granted", "PERMISSION_DENIED");
        }
    }

    @SuppressWarnings("deprecation")
    private void resolveScanResults(PluginCall call) {
        if (!scanInProgress.compareAndSet(false, true)) {
            call.reject("A Wi-Fi scan is already in progress", "SCAN_IN_PROGRESS");
            return;
        }

        int timeoutMs = Math.max(1000, Math.min(call.getInt("timeoutMs", 10000), 30000));
        Context context = getContext().getApplicationContext();
        long startedAt = SystemClock.elapsedRealtime();
        AtomicBoolean finished = new AtomicBoolean(false);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context receiverContext, Intent intent) {
                boolean resultsFresh = intent != null && intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false);
                completeScan(call, context, this, activeScanTimeout, finished, true, resultsFresh, false, null, startedAt);
            }
        };
        Runnable[] timeoutHolder = new Runnable[1];
        timeoutHolder[0] = () -> completeScan(
            call,
            context,
            receiver,
            timeoutHolder[0],
            finished,
            true,
            false,
            true,
            null,
            startedAt
        );
        activeScanReceiver = receiver;
        activeScanTimeout = timeoutHolder[0];
        activeScanFinished = finished;
        activeScanCall = call;

        try {
            IntentFilter filter = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                context.registerReceiver(receiver, filter);
            }
        } catch (RuntimeException exception) {
            scanInProgress.set(false);
            clearActiveScan(receiver, finished);
            call.reject("Unable to listen for Android Wi-Fi scan results", "SCAN_FAILED");
            return;
        }

        try {
            boolean scanRequested = wifiManager.startScan();
            if (!scanRequested) {
                completeScan(call, context, receiver, timeoutHolder[0], finished, false, false, false, null, startedAt);
                return;
            }
            mainHandler.postDelayed(timeoutHolder[0], timeoutMs);
        } catch (RuntimeException exception) {
            completeScan(
                call,
                context,
                receiver,
                timeoutHolder[0],
                finished,
                false,
                false,
                false,
                "Unable to start Android Wi-Fi scan",
                startedAt
            );
        }
    }

    @SuppressWarnings("deprecation")
    private void completeScan(
        PluginCall call,
        Context context,
        BroadcastReceiver receiver,
        Runnable timeout,
        AtomicBoolean finished,
        boolean scanRequested,
        boolean resultsFresh,
        boolean timedOut,
        String failure,
        long startedAt
    ) {
        if (!finished.compareAndSet(false, true)) return;
        if (timeout != null) mainHandler.removeCallbacks(timeout);
        try {
            context.unregisterReceiver(receiver);
        } catch (IllegalArgumentException ignored) {
            // The receiver may already have been unregistered during teardown.
        }
        clearActiveScan(receiver, finished);
        scanInProgress.set(false);

        if (failure != null) {
            call.reject(failure, "SCAN_FAILED");
            return;
        }

        try {
            List<ScanResult> scanResults = wifiManager.getScanResults();
            JSArray networks = new JSArray();
            long nowMicros = SystemClock.elapsedRealtimeNanos() / 1000;
            for (ScanResult scanResult : scanResults) {
                JSObject network = new JSObject();
                network.put("SSID", scanResult.SSID);
                network.put("BSSID", scanResult.BSSID);
                network.put("level", scanResult.level);
                network.put("frequency", scanResult.frequency);
                network.put("capabilities", scanResult.capabilities);
                network.put("ageMs", Math.max(0, (nowMicros - scanResult.timestamp) / 1000));
                networks.put(network);
            }
            String status = timedOut ? "timed-out" : !scanRequested ? "request-rejected" : resultsFresh ? "fresh" : "cached";
            JSObject result = new JSObject();
            result.put("networks", networks);
            result.put("scanRequested", scanRequested);
            result.put("resultsFresh", resultsFresh);
            result.put("timedOut", timedOut);
            result.put("status", status);
            result.put("durationMs", SystemClock.elapsedRealtime() - startedAt);
            call.resolve(result);
        } catch (SecurityException exception) {
            call.reject("Wi-Fi scan permission is no longer available", "PERMISSION_DENIED");
        }
    }

    private void clearActiveScan(BroadcastReceiver receiver, AtomicBoolean finished) {
        if (activeScanReceiver != receiver) return;
        activeScanReceiver = null;
        activeScanTimeout = null;
        activeScanCall = null;
        activeScanFinished = null;
    }

    private String quote(String value) {
        return "\"" + value.replace("\"", "\\\"") + "\"";
    }

    private String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    @Override
    protected void handleOnDestroy() {
        if (activeScanFinished != null && activeScanFinished.compareAndSet(false, true)) {
            if (activeScanTimeout != null) mainHandler.removeCallbacks(activeScanTimeout);
            if (activeScanReceiver != null) {
                try {
                    getContext().getApplicationContext().unregisterReceiver(activeScanReceiver);
                } catch (IllegalArgumentException ignored) {
                    // The receiver may already have been unregistered.
                }
            }
            if (activeScanCall != null) activeScanCall.reject("Plugin was destroyed during Wi-Fi scan", "SCAN_CANCELLED");
            activeScanReceiver = null;
            activeScanTimeout = null;
            activeScanFinished = null;
            activeScanCall = null;
            scanInProgress.set(false);
        }
        disconnectActiveRequest();
        if (wifiNetworkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiNetworkCallback);
            } catch (IllegalArgumentException ignored) {
                // The system may already have removed the callback.
            }
            wifiNetworkCallback = null;
        }
        networkExecutor.shutdownNow();
        super.handleOnDestroy();
    }
}