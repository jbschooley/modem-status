import CoreLocation
import CoreWLAN
import Foundation
import IOKit
import IOKit.usb

/// Captures macOS LAN gateways (excluding utun/VPN), Wi-Fi SSID/BSSID, and attached USB VID:PIDs.
enum MacEnv {
    private static let locationManager = CLLocationManager()

    static func requestLocationForWifi() {
        locationManager.requestWhenInUseAuthorization()
    }

    static func isLocationAuthorized() -> Bool {
        let st = locationManager.authorizationStatus
        return st == .authorizedAlways || st == .authorized
    }

    static func capture() -> PlatformEnv {
        let (ssid, bssid) = captureWifi()
        let gateways = captureLanGateways()
        let usbIds = captureUsbIds()
        return PlatformEnv(wifiSsid: ssid, wifiBssid: bssid, gateways: gateways, usbIds: usbIds)
    }

    private static func captureWifi() -> (String?, String?) {
        guard let iface = CWWiFiClient.shared().interface() else { return (nil, nil) }
        return (iface.ssid(), iface.bssid()?.lowercased())
    }

    private static func captureLanGateways() -> [String] {
        let proc = Process()
        proc.executableURL = URL(fileURLWithPath: "/usr/sbin/netstat")
        proc.arguments = ["-rn", "-f", "inet"]
        let pipe = Pipe()
        proc.standardOutput = pipe
        proc.standardError = FileHandle.nullDevice
        guard (try? proc.run()) != nil else { return [] }
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        proc.waitUntilExit()
        guard let text = String(data: data, encoding: .utf8) else { return [] }

        var out: [String] = []
        for line in text.split(separator: "\n") {
            let cols = line.split(whereSeparator: { $0 == " " || $0 == "\t" })
            guard cols.count >= 4, cols[0] == "default" else { continue }
            let gw = String(cols[1])
            let iface = String(cols[3])
            if iface.hasPrefix("utun") || iface.hasPrefix("lo") || iface.hasPrefix("ipsec") {
                continue
            }
            if gw.contains("."), !gw.hasPrefix("127."), !out.contains(gw) {
                out.append(gw)
            }
        }
        return out
    }

    private static func captureUsbIds() -> [String] {
        var result: [String] = []
        // Check both IOUSBHostDevice (Apple Silicon) and IOUSBDevice (Intel)
        for className in ["IOUSBHostDevice", kIOUSBDeviceClassName] {
            guard let matching = IOServiceMatching(className) else { continue }
            var iter: io_iterator_t = 0
            guard IOServiceGetMatchingServices(kIOMainPortDefault, matching, &iter) == KERN_SUCCESS else {
                continue
            }
            defer { IOObjectRelease(iter) }

            while case let dev = IOIteratorNext(iter), dev != 0 {
                defer { IOObjectRelease(dev) }
                if let vid = intProp(dev, key: kUSBVendorID),
                   let pid = intProp(dev, key: kUSBProductID) {
                    // Skip Apple internal hubs/controllers (0x05ac) when looking for external USB modems
                    if vid == 0x05ac { continue }
                    let s = String(format: "%04x:%04x", vid, pid)
                    if !result.contains(s) { result.append(s) }
                }
            }
        }
        return result
    }

    private static func intProp(_ service: io_registry_entry_t, key: String) -> Int? {
        guard let cf = IORegistryEntryCreateCFProperty(service, key as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() else {
            return nil
        }
        return (cf as? NSNumber)?.intValue
    }
}
