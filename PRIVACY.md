# Privacy Policy — Modem Status

**Effective Date:** January 1, 2027

Modem Status is an open-source utility developed by Bitzero (`tech.bitzero.modemstatus`) that displays live cellular signal telemetry from external hotspots, routers, and USB modems on your own local network or USB port.

## Data Collection & Sharing

- **No personal data is collected, transmitted, or shared** with the developer or any third party.
- **No analytics, telemetry, crash reporting, or advertising SDKs** are included in the app.
- All modem/hotspot requests (HTTP, HTTPS, or USB AT commands) are sent **exclusively** to the local device IP or USB modem you configure.
- Profile configurations (including optional router admin passwords) are stored **locally on your device** in private app storage and never leave your device except to authenticate directly with your own router/hotspot.

## Permissions Used

- **Internet / Network State (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`):** Used solely to detect your local LAN gateway IP and poll your configured local hotspot or router.
- **Precise Location (`ACCESS_FINE_LOCATION`, optional):** Requested only if you choose a Wi-Fi SSID or BSSID auto-switching trigger, as Android requires location permission to read the connected Wi-Fi network name. Location coordinates are never accessed, stored, or transmitted.
- **Notifications & Foreground Service (`POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`):** Used to display the live cellular signal icon in your Android status bar.
- **Run at Startup (`RECEIVE_BOOT_COMPLETED`):** Used only when you enable "Start automatically on boot".

## Contact

For privacy questions or support, open an issue at https://github.com/jbschooley/modem-status/issues.
