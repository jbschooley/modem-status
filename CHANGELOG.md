# Changelog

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
