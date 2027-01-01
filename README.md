# Modem Status

Lightweight, zero-dependency Android utility that polls an external cellular hotspot, router, or USB modem and shows live signal bars, radio tech (`LTE` / `5G` / `5G+`), band/CA info, and RSRP in the Android status bar and notification drawer.

Designed for Android head units, tablets, and secondary devices tethered to an external cellular modem or hotspot.

## Features

- **Super lightweight**: Plain Java + Android framework APIs only. No Kotlin stdlib, no AndroidX, no Gradle, no third-party libraries.
- **Multi-profile auto-switching**: Save multiple modem/hotspot profiles in priority order with automatic triggers:
  - **USB Device (`VID` or `VID:PID`)** — zero extra permissions (e.g. `2c7c` for Quectel, `0846:68e1` for Netgear USB).
  - **Gateway IP** — zero location permission; works for both Wi-Fi and USB Ethernet/NCM tethering.
  - **Wi-Fi SSID / BSSID** — matches the connected hotspot network name or AP MAC (uses `ACCESS_FINE_LOCATION` on Android 10+).
  - **Auto / Fallback** — probes enabled fallback profiles in order and sticks to the active working modem.
  - Reacts immediately to network and USB attach/detach events.
- **Modular provider architecture**: Every modem/hotspot family implements a single [`ModemProvider`](src/tech/bitzero/modemstatus/ModemProvider.java) interface with declarative per-device config fields (including password/auth and session cookies).
- **Flexible status-bar display** (visual style picker in Settings with live previews):
  - `Bars + Tech (stacked)` / `Bars + Tech (wide bars)` / `Bars + RSRP` / `Signal dots + Tech` / `Signal bars only` / `RSRP number` / `Band` / `Tech badge only`
  - Optional **second status-bar icon** to show the primary band or radio tech alongside the signal bars.
- **Clean idle/disconnected behavior**: Defaults to switching to an `IMPORTANCE_MIN` channel when no modem is connected so the status-bar icon **disappears completely** while keeping instant USB/network wakeup (or optionally show a disconnected `bars + X` icon).
- **Low-noise notification**: Uses an `IMPORTANCE_LOW` foreground service channel when active so the status-bar icon stays visible with no sound, no heads-up popups, and a compact drawer entry.
- **Auto-start on boot**: Automatically resumes polling after reboot when enabled.

## Supported Devices

> **Testing notice:** Devices marked **Untested** below are implemented from documented/known APIs and AT command formats, but have **not yet been verified on physical hardware** with this app. Bug reports and PRs with real responses/captures are welcome!

| Provider | Target Devices | Connection | Auth / Config | Status |
| --- | --- | --- | --- | --- |
| **Demo (Simulator)** | Built-in test simulator | None | None | **Tested** (unit-tested & local simulator) |
| **Netgear AirCard / Nighthawk** | Nighthawk M8 Pro (MR8400), AC791L, AC815S, M1 (MR1100), M2 (MR2100), M6/M7, LM1200 | HTTP (`/api/model.json`) | Gateway IP/URL, admin password (required on M8 Pro) | **Tested on M8 Pro** (other models untested) |
| **Inseego MiFi** | MiFi 8800L, M2100, M3100 | HTTP (`/srv/status`) | Gateway IP/URL, optional admin password | **Untested** (parser unit-tested) |
| **GL.iNet 4.x** | Mudi 7 (GL-E5800), Mudi V2, Puli AX, Spitz AX | HTTP JSON-RPC 2.0 (`/rpc`, `modem.get_status`) | Router IP (default `192.168.8.1`), username, admin password | **Untested** (MD5-crypt & parser unit-tested) |
| **Quectel USB Modem** | EM12-G, EM160R-GL, RM502Q, RM520N, EG25-G (and compatible Quectel AT USB modems) | USB bulk AT interface (VID `0x2c7c`) | Auto-detected (zero-config), optional AT interface override | **Untested** (AT parser unit-tested) |

## Building

Requires JDK 17+ and Android SDK (`aapt2`, `d8`, `apksigner`, `android.jar` API 34/35).

```sh
./build.sh
```

This outputs `modem-status.apk` in the repository root (signed with a local debug keystore by default, or with `KEYSTORE`, `KEYSTORE_PASS`, and `KEY_ALIAS` environment variables if provided).

To run the plain-JVM parser unit tests:

```sh
./build.sh test
```

## Adding a New Modem or Hotspot (PR Guide)

1. Create a new class in `src/tech/bitzero/modemstatus/providers/` implementing [`ModemProvider`](src/tech/bitzero/modemstatus/ModemProvider.java):
   - `id()` — stable slug (e.g. `"glinet"`, `"huawei_hilink"`).
   - `name()` — shown in the device dropdown.
   - `summary()` — short hint shown below the selector.
   - `tested()` — return `false` until verified on physical hardware (the UI displays an **Untested** badge automatically).
   - `fields()` — declare any settings the user needs (`TEXT`, `PASSWORD`, `NUMBER`, `TOGGLE`). Return an empty array for zero-config USB devices.
   - `poll(Context, Map<String, String> config, Map<String, String> sessionState)` — fetch and return a normalized [`ModemSnapshot`](src/tech/bitzero/modemstatus/ModemSnapshot.java). Store login cookies/tokens in `sessionState` so you don't re-authenticate on every poll.
2. Register an instance in [`Providers.java`](src/tech/bitzero/modemstatus/providers/Providers.java).
3. Add a parser test case in [`ProviderTest.java`](test/tech/bitzero/modemstatus/ProviderTest.java) using a real (redacted) response payload.
4. Update the **Supported Devices** table in this README with the device models and test status.

## Roadmap

- Optional rooted `TelephonyRegistry` bridge so rooted devices with internal cellular disabled can render signal bars in the native system status-bar slot.
- Multi-SIM / dual-modem polling profiles.
- Additional providers (Netgear M6/M8 Pro, Huawei HiLink, GL.iNet, OpenWrt/ModemManager, Sierra Wireless USB).
