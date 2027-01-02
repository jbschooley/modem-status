# Modem Status

Lightweight, cross-platform utility that polls external cellular hotspots, routers, and USB modems and shows live signal bars, radio tech (`LTE` / `5G` / `5G+`), band/CA info, and RSRP in the **Android status bar** and **macOS menu bar** (architected for Windows tray support as well).

## Architecture

One shared Rust core ([`core/`](core/)) + thin C-ABI/JNI bridge ([`ffi/`](ffi/)) + thin native OS shells:

- **`core/`** — Pure Rust (`modem-status-core`): all modem/hotspot providers, HTTP + HTTPS (including self-signed router certificates), cookie/session handling, profile matching, `ServiceType` normalization, and unit tests. Adding a new modem once in Rust automatically enables it on every platform.
- **`ffi/`** — Thin `extern "C"` ABI (for macOS Swift & future Windows C#/Win32) and Android JNI (`libmodem_status_ffi.so`).
- **`android/`** — Native Android UI (`Theme.DeviceDefault` ActionBar, foreground service, dynamic monochrome status-bar icons, zero Gradle / zero Kotlin).
- **`macos/`** — Native Swift/AppKit menu-bar tray app (`NSStatusItem`, `LSUIElement`, SwiftUI Settings window, `NWPathMonitor`, `SMAppService` Launch at Login).

## Supported Devices

> **Testing notice:** Devices marked **Untested** below are implemented from documented/known APIs and AT command formats, but have **not yet been verified on physical hardware** with this app. Bug reports and PRs with real responses/captures are welcome!

| Provider | Target Devices | Connection | Auth / Config | Status |
| --- | --- | --- | --- | --- |
| **Netgear AirCard / Nighthawk** | Nighthawk M8 Pro (MR8400), AC791L, AC815S, M1 (MR1100), M2 (MR2100), M6/M7, LM1200 | HTTP/HTTPS (`/api/model.json`) | Auto gateway IP (overridable), admin password | **Tested on M8 Pro** (other models untested) |
| **Inseego MiFi** | MiFi 8800L, M2100, M3100 | HTTP/HTTPS (`/srv/status`) | Auto gateway IP (overridable), optional admin password | **Untested** (parser unit-tested) |
| **GL.iNet 4.x** | Mudi 7 (GL-E5800), Mudi V2, Puli AX, Spitz AX | HTTP/HTTPS JSON-RPC 2.0 (`/rpc`, `modem.get_status`) | Auto gateway IP (overridable), username, admin password | **Untested** (MD5-crypt & parser unit-tested) |
| **Modem Status Host** | Any Android phone running Modem Status in Host mode | HTTP (`GET /status`, default port `8765`) | Auto gateway IP (overridable), port, optional PIN | **Untested** (parser unit-tested) |
| **iPhone / iPad Tethering** | iPhone or cellular iPad sharing Personal Hotspot over Wi-Fi or Bluetooth. macOS: bars, `LTE`/`5G`, battery. Android: bars, carrier (iPhone only; iPads don't report signal over Bluetooth hands-free) | macOS: Instant Hotspot, via a private framework (same Apple Account). Android: Bluetooth hands-free (pair first) | Auto (connected hotspot), optional device name | **Tested with an iPhone on macOS 27**; Android **untested** |
| **Quectel USB Modem** | EM12-G, EM160R-GL, RM502Q, RM520N, EG25-G | USB bulk AT interface (VID `0x2c7c`) | Auto-detected (zero-config), optional AT interface override | **Untested** (AT parser unit-tested) |
| **Demo (Simulator)** | Built-in test simulator | None | None | **Tested** |

## Building

### Rust core unit tests
```sh
cargo test --workspace
```

### Android APK (`modem-status.apk`)
Requires Rust (`aarch64-linux-android` target), JDK 17+, Android SDK (`build-tools`, `android.jar`), and Android NDK:
```sh
./android/build.sh
```

### macOS Menu-Bar App (`ModemStatus.app`)
Requires Rust + Xcode Command Line Tools (`swiftc`):
```sh
./macos/build.sh
```

## Adding a New Modem or Hotspot (PR Guide)

1. Add a new provider in `core/src/providers/` implementing [`ModemProvider`](core/src/provider.rs) (`meta()` + `poll()`).
2. Register it in [`core/src/providers/mod.rs`](core/src/providers/mod.rs) — it immediately appears in both the Android and macOS UIs with zero platform-specific UI code.
3. Add a unit test in [`core/src/lib.rs`](core/src/lib.rs) using a real (redacted) response payload and run `cargo test --workspace`.
4. Update the **Supported Devices** table above.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
