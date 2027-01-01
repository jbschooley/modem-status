import Foundation
import Combine

final class AppSettings: ObservableObject {
    static let shared = AppSettings()

    @Published var profiles: [Profile] { didSet { save() } }
    @Published var primaryStyle: IconStyle { didSet { save() } }
    @Published var secondaryStyle: IconStyle? { didSet { save() } }
    @Published var pollSeconds: Int { didSet { save() } }
    @Published var hideWhenIdle: Bool { didSet { save() } }

    private struct Stored: Codable {
        var profiles: [Profile]
        var primaryStyle: String
        var secondaryStyle: String
        var pollSeconds: Int
        var hideWhenIdle: Bool
    }

    private let fileURL: URL

    private init() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        let dir = support.appendingPathComponent("ModemStatus", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        fileURL = dir.appendingPathComponent("settings.json")

        if let data = try? Data(contentsOf: fileURL),
           let stored = try? JSONDecoder().decode(Stored.self, from: data),
           !stored.profiles.isEmpty {
            self.profiles = stored.profiles
            self.primaryStyle = IconStyle(rawValue: stored.primaryStyle) ?? .barsTech
            self.secondaryStyle = stored.secondaryStyle == "off" ? nil : IconStyle(rawValue: stored.secondaryStyle)
            self.pollSeconds = max(2, min(300, stored.pollSeconds))
            self.hideWhenIdle = stored.hideWhenIdle
        } else {
            self.profiles = [
                Profile(
                    id: "p1",
                    name: "Netgear Hotspot",
                    providerId: "netgear_aircard",
                    enabled: true,
                    triggerType: "auto",
                    triggerValue: "",
                    config: [:]
                )
            ]
            self.primaryStyle = .barsTech
            self.secondaryStyle = .band
            self.pollSeconds = 5
            self.hideWhenIdle = false
        }
    }

    func save() {
        let s = Stored(
            profiles: profiles,
            primaryStyle: primaryStyle.rawValue,
            secondaryStyle: secondaryStyle?.rawValue ?? "off",
            pollSeconds: pollSeconds,
            hideWhenIdle: hideWhenIdle
        )
        if let data = try? JSONEncoder().encode(s) {
            try? data.write(to: fileURL, options: .atomic)
        }
        NotificationCenter.default.post(name: .modemSettingsChanged, object: nil)
    }
}

extension Notification.Name {
    static let modemSettingsChanged = Notification.Name("modemSettingsChanged")
}
