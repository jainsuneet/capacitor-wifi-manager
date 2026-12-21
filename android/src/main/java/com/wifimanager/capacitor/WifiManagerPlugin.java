package com.wifimanager.capacitor;

import android.Manifest;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;

import androidx.annotation.NonNull;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import org.json.JSONException;

import java.util.List;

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
    private String activeSsid;

    @Override
    public void load() {
        Context context = getContext().getApplicationContext();
        connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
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
        boolean hidden = Boolean.TRUE.equals(call.getBoolean("isHiddenSSID", false));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (Boolean.TRUE.equals(call.getBoolean("isWEP", false))) {
                call.reject("WEP networks are not supported by Android's modern Wi-Fi request API", "UNSUPPORTED_AUTH_TYPE");
                return;
            }
            connectWithSpecifier(call, ssid, password, hidden);
            return;
        }

        connectWithLegacyConfiguration(call, ssid, password);
    }

    private void connectWithSpecifier(PluginCall call, String ssid, String password, boolean hidden) {
        WifiNetworkSpecifier.Builder specifierBuilder = new WifiNetworkSpecifier.Builder().setSsid(ssid);
        specifierBuilder.setIsHiddenSsid(hidden);
        if (password != null && !password.isEmpty()) {
            if (password.length() < 8 || password.length() > 63) {
                call.reject("WPA2 password must be between 8 and 63 characters", "INVALID_PASSWORD");
                return;
            }
            specifierBuilder.setWpa2Passphrase(password);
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
            public void onAvailable(@NonNull Network network) {
                JSObject result = new JSObject();
                result.put("ssid", ssid);
                call.resolve(result);
            }

            @Override
            public void onUnavailable() {
                call.reject("Android could not connect to the requested Wi-Fi network", "CONNECT_FAILED");
                disconnectActiveRequest();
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
        wifiManager.startScan();
        List<ScanResult> scanResults = wifiManager.getScanResults();
        JSArray networks = new JSArray();
        for (ScanResult scanResult : scanResults) {
            JSObject network = new JSObject();
            network.put("SSID", scanResult.SSID);
            network.put("BSSID", scanResult.BSSID);
            network.put("level", scanResult.level);
            network.put("frequency", scanResult.frequency);
            network.put("capabilities", scanResult.capabilities);
            try {
                networks.put(network);
            } catch (JSONException exception) {
                call.reject("Unable to serialize Wi-Fi scan results", "SCAN_FAILED");
                return;
            }
        }
        JSObject result = new JSObject();
        result.put("networks", networks);
        call.resolve(result);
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
        disconnectActiveRequest();
        super.handleOnDestroy();
    }
}