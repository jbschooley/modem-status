import AppKit
import Network
import SwiftUI

final class AppDelegate: NSObject, NSApplicationDelegate {
    private var statusItem: NSStatusItem!
    private var pollTimer: Timer?
    private var pathMonitor: NWPathMonitor?
    private var settingsWindow: NSWindow?
    private var lastOutcome: PollOutcome?
    private let pollQueue = DispatchQueue(label: "tech.bitzero.modemstatus.poll", qos: .utility)

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.accessory)
        statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        updateStatusBar(outcome: nil)

        NotificationCenter.default.addObserver(
            self,
            selector: #selector(settingsChanged),
            name: .modemSettingsChanged,
            object: nil
        )

        startNetworkMonitor()
        restartTimer()
        pollNow()
    }

    /// Re-launching ModemStatus from Spotlight or /Applications while already running opens Settings
    /// (essential when the menu-bar icon is hidden in idle mode), while boot/login stays silent.
    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool {
        openSettings()
        return true
    }

    private func startNetworkMonitor() {
        let mon = NWPathMonitor()
        mon.pathUpdateHandler = { [weak self] _ in
            self?.pollNow()
        }
        mon.start(queue: pollQueue)
        pathMonitor = mon
    }

    @objc private func settingsChanged() {
        restartTimer()
        pollNow()
    }

    private func restartTimer() {
        pollTimer?.invalidate()
        let interval = TimeInterval(AppSettings.shared.pollSeconds)
        pollTimer = Timer.scheduledTimer(withTimeInterval: interval, repeats: true) { [weak self] _ in
            self?.pollNow()
        }
    }

    @objc private func pollNow() {
        let profiles = AppSettings.shared.profiles
        pollQueue.async { [weak self] in
            let env = MacEnv.capture(polling: profiles)
            let outcome = RustBridge.pollBest(profiles: profiles, env: env)
            DispatchQueue.main.async {
                self?.lastOutcome = outcome
                self?.updateStatusBar(outcome: outcome)
            }
        }
    }

    private func updateStatusBar(outcome: PollOutcome?) {
        let settings = AppSettings.shared
        let snap = outcome?.snapshot ?? ModemSnapshot(
            connected: false,
            serviceType: "NONE",
            tech: "",
            bars: -1,
            maxBars: 5,
            rsrp: nil,
            rsrq: nil,
            sinr: nil,
            primaryBand: nil,
            caBands: [],
            carrier: nil,
            simLabel: nil,
            batteryPct: nil,
            charging: nil,
            deviceName: "Modem Status",
            error: "Connecting…",
            title: "Modem Status: Connecting…",
            details: "Waiting for modem…"
        )

        let isActive = snap.connected && snap.error == nil
        statusItem.isVisible = isActive || !settings.hideWhenIdle
        if let btn = statusItem.button {
            btn.image = TrayIcon.render(
                snapshot: snap,
                primary: settings.primaryStyle,
                secondary: settings.secondaryStyle
            )
            btn.toolTip = snap.title
        }

        let menu = NSMenu()
        let titleItem = NSMenuItem(title: snap.title, action: nil, keyEquivalent: "")
        titleItem.isEnabled = false
        menu.addItem(titleItem)

        let detailsText = !snap.error.nullOrEmpty ? (outcome?.envSummary ?? snap.details) : snap.details
        let detailsItem = NSMenuItem(title: detailsText, action: nil, keyEquivalent: "")
        detailsItem.isEnabled = false
        menu.addItem(detailsItem)

        if let pName = outcome?.profileName {
            let profItem = NSMenuItem(title: "Profile: \(pName)", action: nil, keyEquivalent: "")
            profItem.isEnabled = false
            menu.addItem(profItem)
        }

        menu.addItem(.separator())
        let refresh = NSMenuItem(title: "Refresh now", action: #selector(pollNow), keyEquivalent: "r")
        refresh.target = self
        menu.addItem(refresh)

        let prefs = NSMenuItem(title: "Settings…", action: #selector(openSettings), keyEquivalent: ",")
        prefs.target = self
        menu.addItem(prefs)

        menu.addItem(.separator())
        let quit = NSMenuItem(title: "Quit Modem Status", action: #selector(quitApp), keyEquivalent: "q")
        quit.target = self
        menu.addItem(quit)

        statusItem.menu = menu
    }

    @objc private func openSettings() {
        if settingsWindow == nil {
            let hosting = NSHostingController(rootView: SettingsView())
            let win = NSWindow(contentViewController: hosting)
            win.title = "Modem Status Settings"
            win.styleMask = [.titled, .closable, .miniaturizable]
            win.isReleasedWhenClosed = false
            win.center()
            settingsWindow = win
        }
        settingsWindow?.makeKeyAndOrderFront(nil)
        NSApp.activate(ignoringOtherApps: true)
    }

    @objc private func quitApp() {
        NSApp.terminate(nil)
    }
}

private extension Optional where Wrapped == String {
    var nullOrEmpty: Bool { self == nil || self == "" }
}

let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.run()
