# Barograph Android

Android client for the ESP32 Barograph firmware.

**ESP32 firmware:** https://github.com/mikenilsonforeva-ux/Esp32-barograph

## Features

- Live pressure, temperature and humidity.
- Current trend and local pressure forecast.
- History chart for 30 minutes, 3, 6, 12, 24 and 72 hours.
- Full history range query (including SD-card archive).
- Device diagnostics: Wi-Fi, IP, SD, sensor, storage, time sync, heap and uptime.
- Manual measurement, optional history storage.
- Wi-Fi scanning and network settings.
- Measurement/recording interval settings.
- Set device clock from phone.
- CSV export from RAM history and SD archive.
- Configurable ESP32 URL (default `http://192.168.1.79`).

## Build

Open the project in Android Studio, install Android SDK Platform 36, sync Gradle, then run the `app` configuration.

- Kotlin
- minSdk 23 (Android 6.0)
- targetSdk 28 (for local-network HTTP compatibility in this initial version)
- Gradle Android plugin 8.10.1

## Firmware API mapping

The client targets the JSON schema documented by the ESP32 firmware:

| Endpoint | Data used |
|---|---|
| `GET /api/current` | `state`, `pressure`, `pressure_hpa`, `temperature`, `humidity`, `timestamp`, `datetime`, `age_s`, `trend_mmhg_h` |
| `GET /api/history?hours=3&max=400` | `data[]` with `timestamp`, `pressure`, `temperature`, `humidity` |
| `GET /api/history?from=...&to=...&max=...` | same `data[]`, plus `source`, `sampled`, `raw_count`, `count` |
| `GET /api/range` | `has_data`, `first`, `last`, `source` |
| `GET /api/status` | Wi-Fi, SD, sensor, storage, uptime, heap, history and time fields |
| `GET /api/forecast` | `valid`, `trend_label`, `rate_mmhg_h`, `summary`, `details`, `icon`, probabilities |
| `GET/POST /api/settings` | SSID, password write-only, measurement and record intervals |
| `GET /api/wifi/scan` | `status`, `networks[]` |
| `GET/POST /api/time` | Unix epoch seconds |
| `GET/POST /api/measure` | immediate sample; `store=1` saves it |
| `GET /api/export.csv` | in-memory CSV |
| `GET /api/export/full.csv` | full SD CSV |

All pressure values are in mmHg. Epoch timestamps are UTC seconds.

## Notes

This is an initial source project, not a prebuilt APK. The application uses cleartext HTTP because the ESP32 serves its REST API on the local network without TLS. Use it on a trusted LAN. The current network scan screen exposes the scan result as JSON; a selectable SSID list can be added in a follow-up iteration.

CSV export uses Android's share sheet and FileProvider.
