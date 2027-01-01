import AppKit
import ServiceManagement
import SwiftUI

struct SettingsView: View {
    @ObservedObject var settings = AppSettings.shared
    @State private var selectedProfileId: String?
    @State private var testOutput: String = ""
    @State private var triggerStatus: String = ""
    @State private var usbPickerDevices: [MacUsbDevice] = []
    @State private var showUsbPicker: Bool = false
    @State private var usbPickerTargetIndex: Int = 0
    @State private var triggerDrafts: [String: [String: String]] = [:] // profileId -> (triggerType -> value)
    @State private var launchAtLogin: Bool = (SMAppService.mainApp.status == .enabled)

    private let providers = RustBridge.providers()
    private let pollOptions = [2, 3, 5, 10, 15, 30, 60]
    private let triggerOptions: [(String, String)] = [
        ("auto", "Auto / Fallback"),
        ("gateway", "Gateway IP"),
        ("ssid", "Wi-Fi SSID"),
        ("bssid", "Wi-Fi BSSID"),
        ("usb", "USB Device (VID[:PID])"),
    ]

    var body: some View {
        TabView {
            profilesTab
                .tabItem { Label("Profiles", systemImage: "antenna.radiowaves.left.and.right") }
            generalTab
                .tabItem { Label("Settings", systemImage: "gearshape") }
        }
        .padding(14)
        .frame(width: 620, height: 460)
        .onAppear {
            if selectedProfileId == nil {
                selectedProfileId = settings.profiles.first?.id
            }
        }
        .sheet(isPresented: $showUsbPicker) {
            VStack(alignment: .leading, spacing: 10) {
                Text("Select USB Device").font(.headline)
                List(usbPickerDevices) { dev in
                    Button(dev.label) {
                        if usbPickerTargetIndex < settings.profiles.count {
                            settings.profiles[usbPickerTargetIndex].triggerValue = dev.id
                        }
                        showUsbPicker = false
                    }
                    .buttonStyle(.plain)
                }
                .listStyle(.bordered)
                HStack {
                    Spacer()
                    Button("Cancel") { showUsbPicker = false }
                }
            }
            .padding(16)
            .frame(width: 360, height: 260)
        }
    }

    private var profilesTab: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 6) {
                List(selection: $selectedProfileId) {
                    ForEach(settings.profiles) { p in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(p.name.isEmpty ? "Unnamed" : p.name)
                                .fontWeight(.medium)
                                .opacity(p.enabled ? 1.0 : 0.5)
                            Text(p.triggerType.uppercased() + (p.triggerValue.isEmpty ? "" : ": \(p.triggerValue)"))
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        .tag(p.id)
                    }
                    .onMove { from, to in
                        settings.profiles.move(fromOffsets: from, toOffset: to)
                    }
                }
                .listStyle(.bordered)

                HStack {
                    ProfileActionBar(
                        canRemove: settings.profiles.count > 1 && selectedProfileId != nil,
                        canDuplicate: selectedProfileId != nil,
                        onAdd: addProfile,
                        onRemove: deleteSelected,
                        onDuplicate: duplicateSelected
                    )
                    .fixedSize()
                    Spacer()
                }
            }
            .frame(width: 210)

            if let idx = settings.profiles.firstIndex(where: { $0.id == selectedProfileId }) {
                profileEditor(index: idx)
            } else {
                Text("Select a profile to edit")
                    .foregroundColor(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
    }

    private func profileEditor(index: Int) -> some View {
        let prov = providers.first(where: { $0.id == settings.profiles[index].providerId }) ?? providers.first
        return Form {
            TextField("Profile name", text: $settings.profiles[index].name)
            Toggle("Enabled", isOn: $settings.profiles[index].enabled)

            Picker("Trigger", selection: Binding<String>(
                get: { settings.profiles[index].triggerType },
                set: { newType in
                    let pid = settings.profiles[index].id
                    let oldType = settings.profiles[index].triggerType
                    if oldType != newType {
                        var map = triggerDrafts[pid] ?? [:]
                        map[oldType] = settings.profiles[index].triggerValue
                        triggerDrafts[pid] = map
                        settings.profiles[index].triggerType = newType
                        settings.profiles[index].triggerValue = map[newType] ?? ""
                        triggerStatus = ""
                        if newType == "ssid" || newType == "bssid" {
                            MacEnv.requestLocationForWifi()
                        }
                    }
                }
            )) {
                ForEach(triggerOptions, id: \.0) { id, label in
                    Text(label).tag(id)
                }
            }
            if settings.profiles[index].triggerType != "auto" {
                HStack {
                    TextField("Trigger value", text: $settings.profiles[index].triggerValue)
                    Button("Use current") {
                        fillCurrentTrigger(index: index)
                    }
                }
                if !triggerStatus.isEmpty {
                    Text(triggerStatus)
                        .font(.caption)
                        .foregroundColor(.orange)
                }
            }

            Picker("Provider", selection: $settings.profiles[index].providerId) {
                ForEach(providers, id: \.id) { p in
                    Text(p.name + (p.tested ? "" : " (untested)")).tag(p.id)
                }
            }

            if let p = prov {
                ForEach(p.fields, id: \.key) { field in
                    let binding = Binding<String>(
                        get: { settings.profiles[index].config[field.key] ?? field.defaultValue },
                        set: { settings.profiles[index].config[field.key] = $0 }
                    )
                    if field.fieldType == "PASSWORD" {
                        SecureField(field.label, text: binding, prompt: Text(field.hint))
                    } else {
                        TextField(field.label, text: binding, prompt: Text(field.hint))
                    }
                }
            }

            HStack {
                Button("Test profile now") {
                    let prof = settings.profiles[index]
                    testOutput = "Polling…"
                    DispatchQueue.global(qos: .userInitiated).async {
                        let snap = RustBridge.pollProfile(profile: prof, env: MacEnv.capture())
                        DispatchQueue.main.async {
                            if let s = snap {
                                testOutput = "\(s.title)\n\(s.details)"
                            } else {
                                testOutput = "No response"
                            }
                        }
                    }
                }
                Spacer()
            }
            if !testOutput.isEmpty {
                Text(testOutput)
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .textSelection(.enabled)
            }
        }
        .formStyle(.grouped)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var generalTab: some View {
        Form {
            Picker("Primary menu-bar icon", selection: $settings.primaryStyle) {
                ForEach(IconStyle.allCases, id: \.self) { st in
                    Text(st.label).tag(st)
                }
            }

            Picker("Secondary menu-bar icon", selection: Binding<String>(
                get: { settings.secondaryStyle?.rawValue ?? "off" },
                set: { settings.secondaryStyle = ($0 == "off") ? nil : IconStyle(rawValue: $0) }
            )) {
                Text("Off").tag("off")
                ForEach(IconStyle.allCases, id: \.self) { st in
                    Text(st.label).tag(st.rawValue)
                }
            }

            Picker("Poll interval", selection: $settings.pollSeconds) {
                ForEach(pollOptions, id: \.self) { sec in
                    Text("\(sec) seconds").tag(sec)
                }
            }

            Toggle("Hide menu-bar icon when no modem matches", isOn: $settings.hideWhenIdle)

            Toggle("Launch at login", isOn: $launchAtLogin)
                .onChange(of: launchAtLogin) { newVal in
                    do {
                        if newVal { try SMAppService.mainApp.register() }
                        else { try SMAppService.mainApp.unregister() }
                    } catch {
                        launchAtLogin = (SMAppService.mainApp.status == .enabled)
                    }
                }
        }
        .formStyle(.grouped)
    }

    private func addProfile() {
        let id = "p\(Int(Date().timeIntervalSince1970 * 1000))"
        let p = Profile(
            id: id,
            name: "Profile \(settings.profiles.count + 1)",
            providerId: "netgear_aircard",
            enabled: true,
            triggerType: "gateway",
            triggerValue: "",
            config: [:]
        )
        settings.profiles.append(p)
        selectedProfileId = id
    }

    private func duplicateSelected() {
        guard let idx = settings.profiles.firstIndex(where: { $0.id == selectedProfileId }) else { return }
        var copy = settings.profiles[idx]
        copy.id = "p\(Int(Date().timeIntervalSince1970 * 1000))"
        copy.name += " (copy)"
        settings.profiles.insert(copy, at: idx + 1)
        selectedProfileId = copy.id
    }

    private func deleteSelected() {
        guard settings.profiles.count > 1,
              let idx = settings.profiles.firstIndex(where: { $0.id == selectedProfileId }) else { return }
        settings.profiles.remove(at: idx)
        selectedProfileId = settings.profiles.first?.id
    }

    private func fillCurrentTrigger(index: Int) {
        let tt = settings.profiles[index].triggerType
        triggerStatus = ""
        if tt == "ssid" || tt == "bssid" {
            MacEnv.requestLocationForWifi()
        }
        let env = MacEnv.capture()
        switch tt {
        case "gateway":
            if let gw = env.gateways.first {
                settings.profiles[index].triggerValue = gw
            } else {
                triggerStatus = "No active LAN gateway detected."
            }
        case "ssid":
            if let s = env.wifiSsid, !s.isEmpty {
                settings.profiles[index].triggerValue = s
            } else {
                triggerStatus = "macOS requires Location Services to read Wi-Fi SSID (System Settings → Privacy & Security → Location Services → Modem Status)."
            }
        case "bssid":
            if let b = env.wifiBssid, !b.isEmpty {
                settings.profiles[index].triggerValue = b
            } else {
                triggerStatus = "macOS requires Location Services to read Wi-Fi BSSID (System Settings → Privacy & Security → Location Services → Modem Status)."
            }
        case "usb":
            let devs = MacEnv.listUsbDevices()
            if devs.isEmpty {
                triggerStatus = "No external USB device detected."
            } else if devs.count == 1 {
                settings.profiles[index].triggerValue = devs[0].id
            } else {
                usbPickerDevices = devs
                usbPickerTargetIndex = index
                showUsbPicker = true
            }
        default: break
        }
    }
}

/// Native macOS connected bottom-of-list segmented bar: [+][-][copy].
private struct ProfileActionBar: NSViewRepresentable {
    let canRemove: Bool
    let canDuplicate: Bool
    let onAdd: () -> Void
    let onRemove: () -> Void
    let onDuplicate: () -> Void

    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }

    func makeNSView(context: Context) -> NSSegmentedControl {
        let images = [
            NSImage(systemSymbolName: "plus", accessibilityDescription: "Add profile")!,
            NSImage(systemSymbolName: "minus", accessibilityDescription: "Delete profile")!,
            NSImage(systemSymbolName: "doc.on.doc", accessibilityDescription: "Duplicate profile")!,
        ]
        let ctrl = NSSegmentedControl(images: images, trackingMode: .momentary, target: context.coordinator, action: #selector(Coordinator.clicked(_:)))
        ctrl.segmentStyle = .smallSquare
        ctrl.setWidth(28, forSegment: 0)
        ctrl.setWidth(28, forSegment: 1)
        ctrl.setWidth(28, forSegment: 2)
        ctrl.setToolTip("Add profile", forSegment: 0)
        ctrl.setToolTip("Delete profile", forSegment: 1)
        ctrl.setToolTip("Duplicate profile", forSegment: 2)
        return ctrl
    }

    func updateNSView(_ ctrl: NSSegmentedControl, context: Context) {
        context.coordinator.parent = self
        ctrl.setEnabled(canRemove, forSegment: 1)
        ctrl.setEnabled(canDuplicate, forSegment: 2)
    }

    final class Coordinator: NSObject {
        var parent: ProfileActionBar
        init(parent: ProfileActionBar) { self.parent = parent }

        @objc func clicked(_ sender: NSSegmentedControl) {
            switch sender.selectedSegment {
            case 0: parent.onAdd()
            case 1: parent.onRemove()
            case 2: parent.onDuplicate()
            default: break
            }
        }
    }
}
