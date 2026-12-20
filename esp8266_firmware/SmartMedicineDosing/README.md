# Smart Medicine Dosing System — ESP8266 NodeMCU Firmware

Arduino IDE-compatible firmware (`v1.0.0`) engineered to match the native Android application's real-hardware HTTP JSON contract (`app/src/main/java/com/smartdosing/app/device/`), eliminating `DATA INVALID` errors with genuine hardware readings and explicit `null` values when data is unconfigured or unavailable.

## 1. Required Arduino Board Core & Libraries

- **Board Package**: `esp8266:esp8266` (`3.1.2` tested; select **NodeMCU 1.0 (ESP-12E Module)** / `esp8266:esp8266:nodemcuv2`).
- **Third-Party Libraries**: **None**. All JSON parsing (`FlatJsonObject`), RFC-8259 JSON serialization (`JsonBuild`), LittleFS persistence, and SD logging are implemented without external dependencies; only built-in ESP8266 core libraries (`ESP8266WiFi`, `ESP8266WebServer`, `LittleFS`, `SD`, `SPI`) are used.

## 2. NodeMCU GPIO Pin Mapping (`ConfigPinMap.h`)

Verify all GPIO pins and relay polarity against physical wiring before energizing pump power:

| Function | NodeMCU Pin | GPIO | Direction / Notes |
|---|---|---|---|
| Red Error LED | `D0` | `GPIO16` | Output, Active `HIGH` (`ERROR_LED_ACTIVE_HIGH = true`) |
| Pump Relay Control | `D1` | `GPIO5` | Output, Active `LOW` (`RELAY_ACTIVE_LOW = true`, initialized `HIGH`/OFF before `pinMode`) |
| JSN-SR04T `ECHO` | `D2` | `GPIO4` | Input — **MUST use 5V → 3.3V resistor divider** on ECHO |
| JSN-SR04T `TRIG` | `D8` | `GPIO15` | Output — idles `LOW` safely across NodeMCU boot |
| SPI microSD `CS` | `D4` | `GPIO2` | Output — idles `HIGH`, avoids `D8` pull-down boot conflict |
| SPI microSD `SCK` | `D5` | `GPIO14` | Hardware SPI SCK |
| SPI microSD `MISO` | `D6` | `GPIO12` | Hardware SPI MISO |
| SPI microSD `MOSI` | `D7` | `GPIO13` | Hardware SPI MOSI |
| Optional Float Switch | `D3` | `GPIO0` | Disabled by default (`FLOAT_SWITCH_ENABLED = false`), `INPUT_PULLUP` |

## 3. Wi-Fi & HTTP Basic Authentication

- **Access Point (always available as fallback in `WIFI_AP_STA` mode)**:
  - SSID: `MedicineDosing_ESP`
  - Password: `Medicine123`
  - Static AP IP: `192.168.4.1`, Port: `80`
- **Router Mode**: Configured via `POST /api/wifi` (`ssid`, `password`). Connects to 2.4 GHz Wi-Fi and prints the assigned IP to Serial Monitor (`115200` baud). If the router drops, AP mode remains active at `192.168.4.1`.
- **HTTP Basic Auth**: Every `/api/*` endpoint enforces `Authorization: Basic ...` (`admin` / `ESP8266_Admin_123`).
- **Security Warning**: Plain HTTP Basic Auth sends credentials unencrypted over the local Wi-Fi link. Keep strictly on trusted local networks / direct AP and never port-forward to the public internet.

## 4. Flashing & Verification Steps in Arduino IDE

1. Install **ESP8266 Boards** (`3.1.2`) via **Tools → Board → Boards Manager**.
2. Open `esp8266_firmware/SmartMedicineDosing/SmartMedicineDosing.ino`.
3. Choose **Tools → Board → ESP8266 Boards → NodeMCU 1.0 (ESP-12E Module)**.
4. Set **Tools → Flash Size → 4MB (FS:2MB OTA:~1019KB)** (LittleFS must be enabled so `/config.json` and `/cycle.json` persist).
5. Open Serial Monitor at `115200` baud, upload sketch, and confirm `[WiFi] AP MedicineDosing_ESP active at 192.168.4.1`.
6. Connect Android phone to `MedicineDosing_ESP` (or configure router Wi-Fi), enter `192.168.4.1` port `80` with `admin` / `ESP8266_Admin_123` in **Settings → Device Connection**, and verify **CONNECTED**.

## 5. Pump Calibration Workflow

1. Place outlet tube into a graduated measuring container.
2. In the Android app (**Settings → Pump Calibration**), enter a test duration (`3`–`300` seconds) and confirm.
3. The app calls `POST /api/pump-test` (`{"action":"start","durationSec":...}`).
4. Once the pump stops cleanly, enter the collected ml; the app calculates `flowRateMlPerSec = measuredMl / durationSec` and persists it via `POST /api/pump-test` (`action: "calibrate"`).
5. Because there is no inline flow sensor, dispensed medicine volumes are **estimated** from calibrated runtime (`estDispensed`) and only deducted after pump completion.

## 6. Persistent Files & SD Logging

- **LittleFS**: `/config.json` (tank, medicine, calibration, auto-dosing config, router Wi-Fi), `/cycle.json` (`cycleId`, `dispensedThisCycleMl`, `pumpActive` power-loss recovery flag), `/boot.txt` (monotonic boot counter).
- **microSD (FAT32)**: `/dosing_logs.jsonl` (rotated at `512 KB` to `/dosing_logs_prev.jsonl`), assigning unique IDs (`SD-<boot>-<seq>`) and uptime tags (`uptime=Xs`) since no RTC is attached.
