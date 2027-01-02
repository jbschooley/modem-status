# Changelog

## 0.3.0
- Added an **iPhone / iPad Tethering** profile for Personal Hotspot over Wi-Fi or Bluetooth.
  - macOS: bars, LTE/5G and battery from Instant Hotspot. The iPhone or iPad must use the same Apple Account as the Mac.
  - Android (experimental, not yet tested on a device): iPhone bars and carrier over Bluetooth hands-free; pair with the iPhone first. No LTE/5G, and iPads don't report their signal this way.
- Android: Bluetooth tethering networks now count for gateway detection and Gateway IP triggers.
- Android: added **Host mode** (experimental), which shares the phone's own signal with tethered devices, and a **Modem Status Host** provider to read it on Android and macOS.

## 0.2.5
- Added `maxBars` support (3–5 bars) across Rust core, Android, and macOS so 4-bar devices display full bars accurately.
- Added cross-platform USB device picker when tapping/clicking **Use current** with multiple USB devices attached (known modem vendors sorted first).
- Remembered per-trigger draft values when switching trigger types on both Android and macOS.
- macOS: added `NSLocationUsageDescription` + `CoreLocation` authorization for Wi-Fi SSID/BSSID triggers and `IOUSBHostDevice` support for Apple Silicon USB detection.

## 0.2.4
- macOS: opening ModemStatus from Spotlight or `/Applications` while already running now opens the Settings window (so Settings remains accessible when the menu-bar icon is hidden in idle mode, while boot/login stays silent).

## 0.2.3
- macOS: added `AppIcon.icns` bundle icon and ad-hoc code signing (`codesign --force --deep --sign -`) to fix Apple Silicon launch errors.

## 0.2.2
- Added GNU GPL v3.0 `LICENSE`, Fastlane store metadata (`fastlane/metadata/android/en-US/`), and `SKIP_AAB=1` flag for F-Droid source builds.

## 0.2.1
- Added Play Store `.aab` build (`modem-status.aab`), 16 KB ELF page alignment for `libmodem_status_ffi.so`, `targetSdk 35`, `PRIVACY.md`, and Play Store graphics.
- macOS Settings UI polish (left-aligned connected `+ | - | copy` bar and renamed `Settings` tab).

## 0.2.0
- Migrated all modem providers, trigger matching, and HTTP/HTTPS client (with self-signed router certificate support) into a shared Rust core (`core/`) + thin C-ABI/JNI bridge (`ffi/`).
- Migrated the Android app (`android/`) to use the shared Rust core via `libmodem_status_ffi.so`.
- Added native macOS menu-bar tray app (`macos/`, Swift + AppKit/SwiftUI) sharing the exact same Rust core, providers, profiles, and icon styles.

## 0.1.3
- Fixed dual status-bar icons collapsing into a single icon by assigning distinct notification group keys (`modem_primary` / `modem_secondary`).
- Ignored VPN and internal cellular (`rmnet`) gateways in `TriggerMatcher` so LAN Wi-Fi/Ethernet/USB gateways are always selected first.
- Cached Wi-Fi SSID/BSSID per active `Network` handle so Wi-Fi triggers stay active in the background on Android 11+.
- Filtered `-32768` sentinel values in Nighthawk M8 Pro `nr5gRsrp`/`nr5gRsrq`/`nr5gSinr` to cleanly fall back to LTE signal metrics.

## 0.1.2
- Verified live support for Netgear Nighthawk 5G M8 Pro (`MR8400`) including `/sess_cd_tmp` cookie-redirect login, `5GPLUS` → `5G+`, `nr5gBandInfo` / `lteBandInfo` CA parsing, and tenths-of-dB SINR scaling.
- Standardized `ModemSnapshot.ServiceType` enum (`2G`, `3G`, `H`, `H+`, `LTE`, `LTE+`, `5G`, `5G+`) across all providers.
- All HTTP hotspot/router providers now default to auto-detecting the active network's gateway IP when Host is left blank.

## 0.1.1
- Added adaptive vector launcher icon (with Material You monochrome layer).

## 0.1.0
- Initial release of Modem Status.
- Pluggable `ModemProvider` architecture with Netgear AirCard/Nighthawk, Inseego MiFi, GL.iNet 4.x (Mudi 7 / Spitz AX / Puli AX), Quectel USB, and Demo Simulator providers.
- Multi-profile auto-switching with USB (`VID`/`VID:PID`), Gateway IP, Wi-Fi SSID/BSSID, and Auto/Fallback triggers.
- Two independently configurable status-bar icons (8 visual styles, with `Off` option on the secondary icon) and quiet idle icon hiding when disconnected.
