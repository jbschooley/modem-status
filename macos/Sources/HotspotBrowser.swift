import Foundation

struct NearbyHotspot: Codable {
    let name: String
    let networkType: Int
    let bars: Int
    let batteryPct: Int?
}

/// Reads Instant Hotspot data (the Wi-Fi menu's bars/LTE/battery) for iPhones and iPads on this Apple Account.
/// Uses the private Sharing.framework, so every lookup is checked and failure means "no hotspots".
final class HotspotBrowser: NSObject {
    static let shared = HotspotBrowser()

    private let lock = NSLock()
    private var found: [NearbyHotspot] = []
    private var session: NSObject?
    private var startedAt = Date.distantPast

    var hotspots: [NearbyHotspot] {
        lock.lock()
        defer { lock.unlock() }
        return found
    }

    /// Call on every poll. Browsing makes the phone advertise, so only do it while `active`.
    func update(active: Bool) {
        lock.lock()
        defer { lock.unlock() }
        guard active else {
            if let s = session { send("stopBrowsing", to: s) }
            session = nil
            found = []
            return
        }
        // Updates dry up ~10 s into a browse; restarting keeps the bars fresh.
        guard session == nil || Date().timeIntervalSince(startedAt) >= 15 else { return }
        if session == nil {
            dlopen("/System/Library/PrivateFrameworks/Sharing.framework/Sharing", RTLD_LAZY)
            guard let cls = NSClassFromString("SFRemoteHotspotSession") as? NSObject.Type else { return }
            let s = cls.init()
            guard s.responds(to: NSSelectorFromString("setDelegate:")) else { return }
            s.perform(NSSelectorFromString("setDelegate:"), with: self)
            session = s
        } else if let s = session {
            send("stopBrowsing", to: s)
        }
        if let s = session { send("startBrowsing", to: s) }
        startedAt = Date()
    }

    private func send(_ name: String, to obj: NSObject) {
        let sel = Selector((name))
        if obj.responds(to: sel) { obj.perform(sel) }
    }

    /// SFRemoteHotspotSession delegate callback; arrives on a background queue.
    @objc(session:updatedFoundDevices:)
    func session(_ session: NSObject, updatedFoundDevices devices: NSObject) {
        let list = (devices as? [NSObject]) ?? (devices as? NSSet)?.allObjects.compactMap { $0 as? NSObject } ?? []
        let parsed = list.compactMap { d -> NearbyHotspot? in
            func value(_ key: String) -> Any? {
                d.responds(to: Selector((key))) ? d.value(forKey: key) : nil
            }
            guard let name = value("deviceName") as? String,
                  let type = value("networkType") as? NSNumber,
                  let bars = value("signalStrength") as? NSNumber else { return nil }
            return NearbyHotspot(
                name: name,
                networkType: type.intValue,
                bars: bars.intValue,
                batteryPct: (value("batteryLife") as? NSNumber)?.intValue
            )
        }
        lock.lock()
        defer { lock.unlock() }
        if self.session === session { found = parsed }
    }
}
