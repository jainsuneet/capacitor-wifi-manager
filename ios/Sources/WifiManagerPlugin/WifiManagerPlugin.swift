import Capacitor
import NetworkExtension

@objc(WifiManagerPlugin)
public class WifiManagerPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "WifiManagerPlugin"
    public let jsName = "WifiManager"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "connect", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "disconnect", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getConnectedSSID", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getConnectedBSSID", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isWifiEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "scan", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "iOSConnectNetwork", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "iOSDisconnectNetwork", returnType: CAPPluginReturnPromise)
    ]

    @objc func connect(_ call: CAPPluginCall) {
        applyConfiguration(call)
    }

    @objc func iOSConnectNetwork(_ call: CAPPluginCall) {
        applyConfiguration(call)
    }

    private func applyConfiguration(_ call: CAPPluginCall) {
        guard let ssid = call.getString("ssid"), !ssid.isEmpty else {
            call.reject("SSID is required", "SSID_REQUIRED")
            return
        }

        let password = call.getString("password")
        let configuration: NEHotspotConfiguration
        if let password, !password.isEmpty {
            let isWEP = call.getBool("isWEP") ?? false
            guard isWEP || password.count >= 8 else {
                call.reject("WPA/WPA2 password must be at least 8 characters", "INVALID_PASSWORD")
                return
            }
            configuration = NEHotspotConfiguration(
                ssid: ssid,
                passphrase: password,
                isWEP: isWEP
            )
        } else {
            configuration = NEHotspotConfiguration(ssid: ssid)
        }
        configuration.joinOnce = call.getBool("joinOnce") ?? false

        NEHotspotConfigurationManager.shared.apply(configuration) { error in
            if let error {
                let nsError = error as NSError
                if nsError.code == NEHotspotConfigurationError.alreadyAssociated.rawValue {
                    call.resolve(["ssid": ssid])
                } else {
                    call.reject(error.localizedDescription, "CONNECT_FAILED")
                }
                return
            }
            call.resolve(["ssid": ssid])
        }
    }

    @objc func disconnect(_ call: CAPPluginCall) {
        removeConfiguration(call)
    }

    @objc func iOSDisconnectNetwork(_ call: CAPPluginCall) {
        removeConfiguration(call)
    }

    private func removeConfiguration(_ call: CAPPluginCall) {
        guard let ssid = call.getString("ssid"), !ssid.isEmpty else {
            call.reject("SSID is required", "SSID_REQUIRED")
            return
        }
        NEHotspotConfigurationManager.shared.removeConfiguration(forSSID: ssid)
        call.resolve(["ssid": ssid])
    }

    @objc func getConnectedSSID(_ call: CAPPluginCall) {
        fetchCurrentNetwork(call, key: "ssid")
    }

    @objc func getConnectedBSSID(_ call: CAPPluginCall) {
        fetchCurrentNetwork(call, key: "bssid")
    }

    private func fetchCurrentNetwork(_ call: CAPPluginCall, key: String) {
        if #available(iOS 14.0, *) {
            NEHotspotNetwork.fetchCurrent { network in
                guard let network else {
                    call.reject("Wi-Fi information is unavailable; enable Access Wi-Fi Information capability", "NETWORK_INFO_UNAVAILABLE")
                    return
                }
                let value = key == "ssid" ? network.ssid : network.bssid
                call.resolve([key: value])
            }
        } else {
            call.reject("Reading the current Wi-Fi network requires iOS 14 or later", "UNSUPPORTED_IOS_VERSION")
        }
    }

    @objc func isWifiEnabled(_ call: CAPPluginCall) {
        call.reject("iOS does not provide a public API to query or control Wi-Fi radio state", "UNSUPPORTED")
    }

    @objc func scan(_ call: CAPPluginCall) {
        call.reject("iOS does not provide a public API to scan for nearby Wi-Fi networks", "UNSUPPORTED")
    }
}