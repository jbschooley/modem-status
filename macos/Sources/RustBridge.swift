import Foundation

struct FieldMeta: Codable {
    let key: String
    let label: String
    let defaultValue: String
    let fieldType: String
    let hint: String
}

struct ProviderMeta: Codable {
    let id: String
    let name: String
    let summary: String
    let tested: Bool
    let fields: [FieldMeta]
}

struct ModemSnapshot: Codable {
    let connected: Bool
    let serviceType: String
    let tech: String
    let bars: Int
    let maxBars: Int
    let rsrp: Int?
    let rsrq: Int?
    let sinr: Double?
    let primaryBand: String?
    let caBands: [String]
    let carrier: String?
    let simLabel: String?
    let batteryPct: Int?
    let charging: Bool?
    let deviceName: String?
    let error: String?
    let title: String
    let details: String
}

struct PollOutcome: Codable {
    let profileId: String?
    let profileName: String?
    let envSummary: String
    let snapshot: ModemSnapshot
}

struct PlatformEnv: Codable {
    let wifiSsid: String?
    let wifiBssid: String?
    let gateways: [String]
    let usbIds: [String]
    let hotspots: [NearbyHotspot]
}

struct Profile: Codable, Identifiable {
    var id: String
    var name: String
    var providerId: String
    var enabled: Bool
    var triggerType: String   // "auto", "usb", "gateway", "ssid", "bssid"
    var triggerValue: String
    var config: [String: String]
}

struct ProfileStore: Codable {
    var profiles: [Profile]
}

enum RustBridge {
    private static func takeString(_ ptr: UnsafeMutablePointer<CChar>?) -> String {
        guard let ptr = ptr else { return "" }
        defer { ms_string_free(ptr) }
        return String(cString: ptr)
    }

    static func providers() -> [ProviderMeta] {
        let json = takeString(ms_providers_json())
        guard let data = json.data(using: .utf8),
              let list = try? JSONDecoder().decode([ProviderMeta].self, from: data) else {
            return []
        }
        return list
    }

    static func pollBest(profiles: [Profile], env: PlatformEnv) -> PollOutcome? {
        let enc = JSONEncoder()
        guard let pData = try? enc.encode(ProfileStore(profiles: profiles)),
              let eData = try? enc.encode(env),
              let pStr = String(data: pData, encoding: .utf8),
              let eStr = String(data: eData, encoding: .utf8) else { return nil }
        let out = pStr.withCString { ps in
            eStr.withCString { es in
                takeString(ms_poll_best_json(ps, es))
            }
        }
        guard let data = out.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(PollOutcome.self, from: data)
    }

    static func pollProfile(profile: Profile, env: PlatformEnv) -> ModemSnapshot? {
        let enc = JSONEncoder()
        guard let pData = try? enc.encode(profile),
              let eData = try? enc.encode(env),
              let pStr = String(data: pData, encoding: .utf8),
              let eStr = String(data: eData, encoding: .utf8) else { return nil }
        let out = pStr.withCString { ps in
            eStr.withCString { es in
                takeString(ms_poll_profile_json(ps, es))
            }
        }
        guard let data = out.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(ModemSnapshot.self, from: data)
    }
}
