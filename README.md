# Smart Medicine Dosing System — Android Application

Native Kotlin + Jetpack Compose (Material 3) Android application for configuring, monitoring, and synchronizing an ESP8266 NodeMCU automatic medicine dosing controller over local Wi-Fi (Router mode or ESP8266 Hotspot mode).

## Key Principles

- **Real Hardware Data Only**: No mock repositories, demo dashboards, or fabricated sensor/medicine/pump values exist in production. Unreachable or unverified fields render `--`, `DEVICE NOT CONNECTED`, `SENSOR NOT AVAILABLE`, `INVALID SENSOR READING`, `CONFIGURATION REQUIRED`, `DATA NOT AVAILABLE`, `DATA STALE`, or `ACTUAL DEVICE ERROR`.
- **ESP8266 Communication (`device/network/`, `device/repository/`, `device/manager/`)**:
  - `Esp8266ApiService` (Retrofit + OkHttp + HTTP Basic Auth)
  - `RealEsp8266Repository` & `Esp8266ResponseParser`
  - `DeviceConnectionManager` (startup reconnect with controlled exponential backoff, IPv4/port/credential validation blocking `10.0.2.2`)
  - `DeviceStatusRepository` (lifecycle-aware 5s foreground polling, non-overlapping requests, separate on-demand `/api/measure`)
  - `DeviceConfigurationRepository` (write + mandatory read-back verification + 11-item safety gate before enabling automatic dosing)
  - `DeviceLogRepository` & `DeviceErrorRepository`
- **Local Persistence (`data/local/`)**:
  - Room (`SmartDosingDatabase` v3 with `MIGRATION_2_3`) storing encrypted connection settings, confirmed ESP8266 config, unsynced local errors, deduplicated SD card logs (`LogSource.ESP8266_SD_CARD` separate from `LogSource.ANDROID_CLIENT`), and real error history.
  - `SecureCredentialStore` using Android Keystore AES-GCM for stored device credentials.
- **Minimal 4-Tab Material 3 UI (`ui/`)**: `Dashboard`, `Settings` (with `Device Connection`, `Configuration Status`, `Pump Calibration`, `Tank`, `Sensor`, `Medicine`, `Automatic Dosing`), `Alerts`, and `Logs`.

See [ESP8266_API_CONTRACT.md](ESP8266_API_CONTRACT.md) for the verified endpoint schema contract.
