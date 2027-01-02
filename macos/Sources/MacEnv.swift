import CoreLocation
import CoreWLAN
import Foundation
import IOKit
import IOKit.usb

struct MacUsbDevice: Identifiable {
    let id: String      // vid:pid
    let label: String   // "Product Name (vid:pid)"
}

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

    /// `profiles` are the ones about to be polled; an iOS tethering profile on an iOS hotspot starts the browser.
    static func capture(polling profiles: [Profile]? = nil) -> PlatformEnv {
        let (ssid, bssid) = captureWifi()
        let gateways = captureLanGateways()
        let usbIds = captureUsbIds()
        if let profiles = profiles {
            HotspotBrowser.shared.update(
                active: gateways.contains("172.20.10.1")
                    && profiles.contains { $0.enabled && $0.providerId == "ios_tethering" }
            )
        }
        return PlatformEnv(
            wifiSsid: ssid,
            wifiBssid: bssid,
            gateways: gateways,
            usbIds: usbIds,
            hotspots: HotspotBrowser.shared.hotspots
        )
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

    static func listUsbDevices() -> [MacUsbDevice] {
        var seen = Set<String>()
        var result: [MacUsbDevice] = []
        for className in ["IOUSBHostDevice", kIOUSBDeviceClassName] {
            guard let matching = IOServiceMatching(className) else { continue }
            var iter: io_iterator_t = 0
            guard IOServiceGetMatchingServices(kIOMainPortDefault, matching, &iter) == KERN_SUCCESS else {
                continue
            }
            defer { IOObjectRelease(iter) }

            while case let dev = IOIteratorNext(iter), dev != 0 {
                defer { IOObjectRelease(dev) }
                guard let vid = intProp(dev, key: kUSBVendorID),
                      let pid = intProp(dev, key: kUSBProductID),
                      vid != 0x05ac else { continue }
                let vp = String(format: "%04x:%04x", vid, pid)
                if seen.contains(vp) { continue }
                seen.insert(vp)
                let mfg = strProp(dev, key: "USB Vendor Name") ?? strProp(dev, key: kUSBVendorString)
                let prod = strProp(dev, key: "USB Product Name") ?? strProp(dev, key: kUSBProductString)
                let name: String
                if let p = prod, !p.isEmpty {
                    if let m = mfg, !m.isEmpty, !p.hasPrefix(m) { name = "\(m) \(p)" }
                    else { name = p }
                } else {
                    name = "USB Device"
                }
                result.append(MacUsbDevice(id: vp, label: "\(name) (\(vp))"))
            }
        }
        result.sort { modemVendorRank($0.id) < modemVendorRank($1.id) }
        return result
    }

    private static func modemVendorRank(_ vidPid: String) -> Int {
        let prefixes = ["2c7c:", "0846:", "1410:", "1199:", "12d1:", "19d2:"]
        return prefixes.contains(where: { vidPid.hasPrefix($0) }) ? 0 : 1
    }

    private static func captureUsbIds() -> [String] {
        listUsbDevices().map { $0.id }
    }

    private static func strProp(_ service: io_registry_entry_t, key: String) -> String? {
        guard let cf = IORegistryEntryCreateCFProperty(service, key as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() else {
            return nil
        }
        return (cf as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func intProp(_ service: io_registry_entry_t, key: String) -> Int? {
        guard let cf = IORegistryEntryCreateCFProperty(service, key as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() else {
            return nil
        }
        return (cf as? NSNumber)?.intValue
    }
}
