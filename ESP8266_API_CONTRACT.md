# ESP8266 HTTP API Contract (Android Client Alignment)

> **Security Notice**: ESP8266 communication uses HTTP Basic Authentication over plain HTTP on the local Wi-Fi network (Router LAN or direct ESP8266 AP). Keep this restricted to trusted local networks and never expose the ESP8266 web server to the public internet.

> **Important Verification Note**: No `.ino` / `.cpp` / `.h` firmware files were present in the Android workspace. Below is the documented HTTP contract implemented by `Esp8266ApiService`, `RealEsp8266Repository`, and `Esp8266ResponseParser` against the 14 endpoint paths listed in the specification. Confirm or adjust your Arduino sketch handlers if any field name or request format differs.

---

## Authentication

All requests send:
```http
Authorization: Basic <base64(username:password)>
Accept: application/json
```
- HTTP `401` / `403` maps to `AUTHENTICATION FAILED`.
- Network timeouts / refused / unreachable map to `DEVICE NOT CONNECTED`.

---

## Verified Endpoint Inventory & Expected Payloads

### 1. `GET /api/status`
Returns verified live hardware state. Response **must** be JSON and identify the ESP8266 dosing controller (`deviceId` / `device` containing `esp`/`dose`/`nodemcu` or operational fields):
```json
{
  "deviceId": "ESP8266-NODEMCU-01",
  "firmwareVersion": "1.0.0",
  "uptimeSeconds": 3600,
  "waterLevelCm": 85.0,
  "waterVolumeLiters": 807.8,
  "rawDistanceCm": 45.0,
  "tankCapacityLiters": 1140.4,
  "sensorConnected": true,
  "sensorValid": true,
  "medicineRemainingMl": 7500.0,
  "medicineCapacityMl": 10000.0,
  "dosageMlPerLiter": 10.0,
  "pumpRunning": false,
  "autoDosingEnabled": true,
  "pumpCalibrated": true,
  "flowRateMlPerSec": 25.0,
  "sdCardAvailable": true,
  "wifiMode": "router",
  "ipAddress": "192.168.1.50",
  "rssiDbm": -58,
  "errorCode": null,
  "errorMessage": null
}
```
Missing numeric fields remain `null` and render as `--` in the UI (never `0`).

### 2. `GET /api/measure`
Triggers an explicit ultrasonic measurement:
```json
{
  "distanceCm": 45.0,
  "waterDepthCm": 85.0,
  "waterVolumeLiters": 807.8,
  "sensorConnected": true,
  "valid": true,
  "errorCode": null,
  "errorMessage": null
}
```

### 3. `GET /api/reference`
Measures sensor-to-bottom reference distance (intended when tank is empty):
```json
{
  "referenceDistanceCm": 130.0,
  "valid": true,
  "message": "Reference reading captured"
}
```

### 4. `GET /api/tank` & `POST /api/tank`
- Request (`POST`, JSON):
```json
{
  "tankShape": "cylindrical",
  "heightCm": 120.0,
  "radiusCm": 55.0,
  "sideLengthCm": null,
  "referenceDistanceCm": 130.0,
  "referenceVerified": true
}
```
- Response (`GET` & `POST`): returns confirmed fields (`tankShape`, `heightCm`, `radiusCm`, `sideLengthCm`, `referenceDistanceCm`, `capacityLiters`, `referenceVerified`) for Android read-back verification.

### 5. `GET /api/medicine` & `POST /api/medicine`
- Request (`POST`, JSON): `dosageMlPerLiter`, `capacityMl`, `currentQuantityMl`
- Response (`GET` & `POST`): `dosageMlPerLiter`, `capacityMl`, `remainingMl`, `totalConsumedMl`.

### 6. `GET /api/refill` & `POST /api/refill`
- Request (`POST`, JSON): `addedQuantityMl`
- Response (`POST`): updated `MedicineConfig` JSON (followed by `GET /api/medicine` read-back verification).

### 7. `GET /api/pump-test` & `POST /api/pump-test`
- Start timed pump run (`POST`, JSON): `{"action": "start", "durationSec": 30}`
- Save calibration (`POST`, JSON): `{"action": "calibrate", "durationSec": 30, "measuredMl": 100.0, "flowRateMlPerSec": 3.33}`
- Response (`GET` & `POST`): `running`, `durationSec`, `calibrated`, `flowRateMlPerSec`, `message`.
- **Timeout Safety**: On HTTP timeout during `POST /api/pump-test`, the Android app never blindly retries; it queries `GET /api/pump-test` first.

### 8. `GET /api/auto` & `POST /api/auto`
- Request (`POST`, JSON): `{"enabled": true, "intervalMinutes": 30}`
- Response (`GET` & `POST`): `enabled`, `intervalMinutes`, `lastDosingMs`, `nextScheduledMs`, `message`.

### 9. `GET /api/logs`
Supports either JSON (`{ "logs": [ { "id": "...", "timestampMs": 1700000000000, "category": "...", "operation": "...", "values": "...", "result": "...", "status": "ok", "errorCode": null } ] }`) or plain-text/CSV lines from microSD.
