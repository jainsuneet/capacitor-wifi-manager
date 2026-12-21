import Capacitor
import CoreLocation
import Darwin
import Foundation
import Network
import NetworkExtension

@objc(WifiManagerPlugin)
public class WifiManagerPlugin: CAPPlugin, CAPBridgedPlugin {
    private let wifiPathMonitor = NWPathMonitor(requiredInterfaceType: .wifi)
    private let wifiPathQueue = DispatchQueue(label: "WifiManagerPlugin.path-monitor")
    private var lastWifiConnected: Bool?

    public let identifier = "WifiManagerPlugin"
    public let jsName = "WifiManager"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "connect", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "disconnect", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getConnectedSSID", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getConnectedBSSID", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getWifiInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getCapabilities", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isWifiEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "scan", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "checkInternetAccess", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "iOSConnectNetwork", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "iOSDisconnectNetwork", returnType: CAPPluginReturnPromise)
    ]

    public override func load() {
        super.load()
        wifiPathMonitor.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            let connected = path.status == .satisfied
            guard self.lastWifiConnected != connected else { return }
            self.lastWifiConnected = connected
            self.notifyListeners("wifiConnectionChange", data: ["connected": connected])
        }
        wifiPathMonitor.start(queue: wifiPathQueue)
    }

    deinit {
        wifiPathMonitor.cancel()
    }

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
        if call.getBool("isWPA3") == true {
            call.reject("Explicit WPA3 mode selection is only supported on Android", "UNSUPPORTED_AUTH_TYPE")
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

    @objc func getWifiInfo(_ call: CAPPluginCall) {
        var interfaces: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&interfaces) == 0, let firstInterface = interfaces else {
            call.reject("Unable to read Wi-Fi interface information", "NETWORK_INFO_UNAVAILABLE")
            return
        }
        defer { freeifaddrs(interfaces) }

        var currentInterface: UnsafeMutablePointer<ifaddrs>? = firstInterface
        while let interface = currentInterface {
            currentInterface = interface.pointee.ifa_next
            guard String(cString: interface.pointee.ifa_name) == "en0",
                  let address = interface.pointee.ifa_addr,
                  let netmask = interface.pointee.ifa_netmask,
                  address.pointee.sa_family == sa_family_t(AF_INET),
                  netmask.pointee.sa_family == sa_family_t(AF_INET) else {
                continue
            }

            let ip = ipv4String(address)
            let subnet = ipv4String(netmask)
            call.resolve(["ip": ip, "subnet": subnet])
            return
        }
        call.reject("No IPv4 information is available for Wi-Fi", "NETWORK_INFO_UNAVAILABLE")
    }

    @objc func getCapabilities(_ call: CAPPluginCall) {
        let locationPermission: String
        switch CLLocationManager().authorizationStatus {
        case .authorizedAlways, .authorizedWhenInUse:
            locationPermission = "granted"
        case .denied, .restricted:
            locationPermission = "denied"
        case .notDetermined:
            locationPermission = "prompt"
        @unknown default:
            locationPermission = "unknown"
        }

        call.resolve([
            "platform": "ios",
            "supportedOperations": [
                "connect",
                "disconnect",
                "getConnectedSSID",
                "getConnectedBSSID",
                "getWifiInfo",
                "checkInternetAccess",
                "wifiConnectionChange"
            ],
            "unsupportedOperations": ["scan", "isWifiEnabled", "wpa3"],
            "permissions": [
                "location": locationPermission,
                "nearbyWifi": "not-required"
            ],
            "requiredAppCapabilities": ["Hotspot Configuration", "Access Wi-Fi Information"],
            "appCapabilitiesVerifiable": false
        ])
    }

    private func ipv4String(_ address: UnsafeMutablePointer<sockaddr>) -> String {
        let value = address.withMemoryRebound(to: sockaddr_in.self, capacity: 1) {
            UInt32(bigEndian: $0.pointee.sin_addr.s_addr)
        }
        return "\((value >> 24) & 255).\((value >> 16) & 255).\((value >> 8) & 255).\(value & 255)"
    }

    @objc func checkInternetAccess(_ call: CAPPluginCall) {
        guard let value = call.getString("url"),
              let url = URL(string: value),
              let scheme = url.scheme?.lowercased(),
              ["http", "https"].contains(scheme),
              url.host != nil else {
            call.reject("A valid HTTP or HTTPS URL is required", "INVALID_URL")
            return
        }

        let timeoutMs = min(max(call.getInt("timeoutMs") ?? 5000, 100), 30000)
        var request = URLRequest(url: url)
        request.httpMethod = "HEAD"
        request.timeoutInterval = Double(timeoutMs) / 1000
        request.cachePolicy = .reloadIgnoringLocalCacheData
        let startedAt = ProcessInfo.processInfo.systemUptime

        URLSession.shared.dataTask(with: request) { _, response, _ in
            let statusCode = (response as? HTTPURLResponse)?.statusCode
            let durationMs = Int((ProcessInfo.processInfo.systemUptime - startedAt) * 1000)
            var result: [String: Any] = [
                "reachable": statusCode != nil,
                "durationMs": durationMs
            ]
            if let statusCode {
                result["statusCode"] = statusCode
            }
            call.resolve(result)
        }.resume()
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