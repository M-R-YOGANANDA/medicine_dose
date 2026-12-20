#include "WebApiServer.h"
#include "ConfigPinMap.h"
#include "JsonHelper.h"

WebApiServer::WebApiServer(
    DosingController& controller,
    StorageManager& storage,
    SdLogger& logger,
    WifiManagerEsp& wifi
) : server_(HTTP_SERVER_PORT), ctrl_(controller), storage_(storage), logger_(logger), wifi_(wifi) {}

void WebApiServer::begin() {
    server_.on("/api/status", HTTP_GET, [this]() { handleGetStatus(); });
    server_.on("/api/measure", HTTP_GET, [this]() { handleMeasure(); });
    server_.on("/api/reference", HTTP_GET, [this]() { handleReference(); });
    server_.on("/api/tank", HTTP_GET, [this]() { handleGetTank(); });
    server_.on("/api/tank", HTTP_POST, [this]() { handlePostTank(); });
    server_.on("/api/medicine", HTTP_GET, [this]() { handleGetMedicine(); });
    server_.on("/api/medicine", HTTP_POST, [this]() { handlePostMedicine(); });
    server_.on("/api/refill", HTTP_GET, [this]() { handleGetRefill(); });
    server_.on("/api/refill", HTTP_POST, [this]() { handlePostRefill(); });
    server_.on("/api/pump-test", HTTP_GET, [this]() { handleGetPumpTest(); });
    server_.on("/api/pump-test", HTTP_POST, [this]() { handlePostPumpTest(); });
    server_.on("/api/auto", HTTP_GET, [this]() { handleGetAuto(); });
    server_.on("/api/auto", HTTP_POST, [this]() { handlePostAuto(); });
    server_.on("/api/logs", HTTP_GET, [this]() { handleGetLogs(); });
    server_.on("/api/wifi", HTTP_POST, [this]() { handlePostWifi(); });
    server_.on("/api/cycle-reset", HTTP_POST, [this]() { handlePostCycleReset(); });
    server_.onNotFound([this]() { handleNotFound(); });

    server_.begin();
    Serial.println(F("[HTTP] API Server started on port 80."));
}

void WebApiServer::handleClient() {
    server_.handleClient();
}

bool WebApiServer::ensureAuthenticated() {
    if (server_.authenticate(AUTH_DEFAULT_USER, AUTH_DEFAULT_PASS)) {
        return true;
    }
    server_.sendHeader("WWW-Authenticate", "Basic realm=\"SmartMedicineDosing\"");
    sendJsonError(401, "UNAUTHORIZED", "Authentication failed. Provide valid Basic Auth credentials.");
    logger_.appendEvent("auth", "Unauthorized API Request", "uri=" + server_.uri(), "Rejected HTTP 401", "rejected", "UNAUTHORIZED");
    return false;
}

void WebApiServer::sendJsonError(int httpCode, const String& errorCode, const String& message) {
    String json = "{";
    bool first = true;
    JsonBuild::addBool(json, first, "success", false);
    JsonBuild::addString(json, first, "errorCode", errorCode);
    JsonBuild::addString(json, first, "error", message);
    json += "}";
    server_.send(httpCode, "application/json", json);
}

String WebApiServer::buildTankJson() const {
    const TankConfiguration& t = ctrl_.tank();
    String shapeStr = (t.shape == TANK_SHAPE_CYLINDRICAL) ? "cylindrical"
                    : (t.shape == TANK_SHAPE_SQUARE) ? "square" : "";
    String json = "{";
    bool first = true;
    JsonBuild::addBool(json, first, "configured", t.configured);
    JsonBuild::addStringOrNull(json, first, "tankShape", shapeStr, t.shape != TANK_SHAPE_NONE);
    JsonBuild::addDoubleOrNull(json, first, "heightCm", t.heightCm, t.heightCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "radiusCm", t.radiusCm, t.shape == TANK_SHAPE_CYLINDRICAL && t.radiusCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "sideLengthCm", t.sideLengthCm, t.shape == TANK_SHAPE_SQUARE && t.sideLengthCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "referenceDistanceCm", t.referenceDistanceCm, t.referenceDistanceCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "capacityLiters", t.capacityLiters, t.capacityLiters > 0.0, 2);
    JsonBuild::addBool(json, first, "referenceVerified", t.referenceVerified);
    json += "}";
    return json;
}

String WebApiServer::buildMedicineJson() const {
    const MedicineConfiguration& m = ctrl_.medicine();
    String json = "{";
    bool first = true;
    JsonBuild::addBool(json, first, "configured", m.configured);
    JsonBuild::addDoubleOrNull(json, first, "dosageMlPerLiter", m.dosageMlPerLiter, m.configured && m.dosageMlPerLiter > 0.0, 3);
    JsonBuild::addDoubleOrNull(json, first, "capacityMl", m.capacityMl, m.configured && m.capacityMl > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "remainingMl", m.remainingMl, m.configured, 2);
    JsonBuild::addDoubleOrNull(json, first, "totalConsumedMl", m.totalConsumedMl, m.configured, 2);
    JsonBuild::addString(json, first, "stockStatus", ctrl_.getMedicineStockStatus());
    JsonBuild::addDoubleOrNull(json, first, "lastRefillAmountMl", m.lastRefillAmountMl, m.lastRefillAmountMl > 0.0, 2);
    JsonBuild::addIntOrNull(json, first, "lastRefillUptimeSec", (long)m.lastRefillUptimeSec, m.lastRefillAmountMl > 0.0);
    json += "}";
    return json;
}

String WebApiServer::buildPumpTestJson(const String& message) const {
    const PumpCalibrationData& cal = ctrl_.calibration();
    const PumpRuntimeState& p = ctrl_.pumpState();
    String json = "{";
    bool first = true;
    JsonBuild::addBool(json, first, "running", p.isRunning);
    JsonBuild::addIntOrNull(json, first, "durationSec", p.isRunning ? p.requestedDurationSec : cal.lastTestDurationSec,
                            p.isRunning || cal.lastTestDurationSec > 0);
    JsonBuild::addBool(json, first, "calibrated", cal.calibrated);
    JsonBuild::addDoubleOrNull(json, first, "flowRateMlPerSec", cal.flowRateMlPerSec, cal.calibrated && cal.flowRateMlPerSec > 0.0, 3);
    JsonBuild::addString(json, first, "flowRateNote", "Estimated from manual timed test (no inline flow sensor)");
    JsonBuild::addStringOrNull(json, first, "message", message, message.length() > 0);
    json += "}";
    return json;
}

String WebApiServer::buildAutoJson(const String& message) const {
    const AutoDosingConfiguration& a = ctrl_.autoConfig();
    String dummyCode, dummyMsg;
    bool configValid = ctrl_.checkAutoDosingPrerequisites(dummyCode, dummyMsg);

    String json = "{";
    bool first = true;
    JsonBuild::addBool(json, first, "enabled", a.enabled);
    JsonBuild::addInt(json, first, "intervalMinutes", a.intervalMinutes);
    JsonBuild::addBool(json, first, "configurationValid", configValid);
    JsonBuild::addString(json, first, "dosingState", ctrl_.getDosingOperationalState());
    JsonBuild::addIntOrNull(json, first, "lastDosingUptimeSec", (long)a.lastDosingUptimeSec, a.hasLastDosing);
    // Keep epoch millisecond fields null when no RTC/NTP clock is available
    JsonBuild::addIntOrNull(json, first, "lastDosingMs", 0, false);
    JsonBuild::addIntOrNull(json, first, "nextScheduledMs", 0, false);
    JsonBuild::addStringOrNull(json, first, "message", message, message.length() > 0);
    json += "}";
    return json;
}

void WebApiServer::handleGetStatus() {
    if (!ensureAuthenticated()) return;

    const TankConfiguration& t = ctrl_.tank();
    const MedicineConfiguration& m = ctrl_.medicine();
    const PumpCalibrationData& cal = ctrl_.calibration();
    const AutoDosingConfiguration& a = ctrl_.autoConfig();
    const LiveSensorReading& s = ctrl_.liveSensor();
    const ActiveSystemError& err = ctrl_.activeError();
    const PumpRuntimeState& p = ctrl_.pumpState();
    const DosingCycleState& cy = ctrl_.cycle();

    String dummyCode, dummyMsg;
    bool configValid = ctrl_.checkAutoDosingPrerequisites(dummyCode, dummyMsg);
    String shapeStr = (t.shape == TANK_SHAPE_CYLINDRICAL) ? "cylindrical"
                    : (t.shape == TANK_SHAPE_SQUARE) ? "square" : "";

    unsigned long uptimeSec = millis() / 1000UL;
    bool waterValid = t.configured && t.referenceVerified && s.sensorConnected && s.valid;

    String json = "{";
    bool first = true;

    // Device identity & operational state
    JsonBuild::addString(json, first, "deviceId", DEVICE_IDENTITY);
    JsonBuild::addString(json, first, "firmwareVersion", FIRMWARE_VERSION);
    JsonBuild::addInt(json, first, "uptimeSeconds", (long)uptimeSec);
    JsonBuild::addInt(json, first, "bootCount", (long)ctrl_.bootCount());
    JsonBuild::addString(json, first, "deviceState", ctrl_.getDeviceOperationalState());

    // Wi-Fi status
    JsonBuild::addBool(json, first, "wifiConnected", wifi_.isRouterConnected());
    JsonBuild::addString(json, first, "wifiMode", wifi_.wifiModeString());
    JsonBuild::addString(json, first, "ipAddress", wifi_.activeIpAddress());
    JsonBuild::addIntOrNull(json, first, "rssiDbm", wifi_.rssiDbm(), wifi_.hasRssi());

    // Ultrasonic sensor & tank state (strictly null when unavailable/invalid)
    JsonBuild::addBoolOrNull(json, first, "sensorConnected", s.sensorConnected, s.hasAttempted);
    JsonBuild::addBoolOrNull(json, first, "sensorValid", s.valid, s.hasAttempted);
    JsonBuild::addDoubleOrNull(json, first, "rawDistanceCm", s.rawDistanceCm, s.hasAttempted && s.sensorConnected, 2);
    JsonBuild::addDoubleOrNull(json, first, "waterLevelCm", s.waterDepthCm, waterValid, 2);
    JsonBuild::addDoubleOrNull(json, first, "waterVolumeLiters", s.waterVolumeLiters, waterValid, 2);

    JsonBuild::addBool(json, first, "tankConfigured", t.configured);
    JsonBuild::addStringOrNull(json, first, "tankShape", shapeStr, t.shape != TANK_SHAPE_NONE);
    JsonBuild::addDoubleOrNull(json, first, "tankCapacityLiters", t.capacityLiters, t.configured && t.capacityLiters > 0.0, 2);

    // Medicine & dosing state
    JsonBuild::addBool(json, first, "medicineConfigured", m.configured);
    JsonBuild::addDoubleOrNull(json, first, "medicineRemainingMl", m.remainingMl, m.configured, 2);
    JsonBuild::addDoubleOrNull(json, first, "medicineCapacityMl", m.capacityMl, m.configured && m.capacityMl > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "dosageMlPerLiter", m.dosageMlPerLiter, m.configured && m.dosageMlPerLiter > 0.0, 3);
    JsonBuild::addString(json, first, "medicineStockStatus", ctrl_.getMedicineStockStatus());

    // Pump & automatic dosing fields (satisfying Android Esp8266ResponseParser exact names)
    JsonBuild::addBool(json, first, "pumpRunning", p.isRunning);
    JsonBuild::addString(json, first, "pumpStatus", p.isRunning ? "on" : "off");
    JsonBuild::addBool(json, first, "autoDosing", a.enabled);
    JsonBuild::addBool(json, first, "autoDosingEnabled", a.enabled);
    JsonBuild::addString(json, first, "dosingState", ctrl_.getDosingOperationalState());
    JsonBuild::addInt(json, first, "cycleId", (long)cy.cycleId);
    JsonBuild::addDoubleOrNull(json, first, "dispensedThisCycleMl", cy.dispensedThisCycleMl, true, 2);

    JsonBuild::addBool(json, first, "pumpCalibrated", cal.calibrated);
    JsonBuild::addDoubleOrNull(json, first, "flowRateMlPerSec", cal.flowRateMlPerSec, cal.calibrated && cal.flowRateMlPerSec > 0.0, 3);

    // Storage, config validity & errors
    JsonBuild::addBool(json, first, "sdCardAvailable", logger_.isAvailable());
    JsonBuild::addBool(json, first, "configurationValid", configValid);
    JsonBuild::addBool(json, first, "errorActive", err.active);
    JsonBuild::addStringOrNull(json, first, "errorCode", err.code, err.active);
    JsonBuild::addStringOrNull(json, first, "errorMessage", err.message, err.active);

    // Uptime-based timestamps (no RTC/NTP; keep *Ms fields null so Android does not show 1970 dates)
    JsonBuild::addIntOrNull(json, first, "lastMeasurementUptimeSec", (long)s.lastMeasurementUptimeSec, s.hasAttempted);
    JsonBuild::addIntOrNull(json, first, "lastDosingUptimeSec", (long)a.lastDosingUptimeSec, a.hasLastDosing);
    JsonBuild::addIntOrNull(json, first, "lastMeasurementMs", 0, false);
    JsonBuild::addIntOrNull(json, first, "lastDosingMs", 0, false);
    JsonBuild::addIntOrNull(json, first, "nextMeasurementMs", 0, false);

    json += "}";
    server_.send(200, "application/json", json);
}

void WebApiServer::handleMeasure() {
    if (!ensureAuthenticated()) return;

    ctrl_.performWaterMeasurement(storage_, logger_, false);
    const LiveSensorReading& s = ctrl_.liveSensor();
    const TankConfiguration& t = ctrl_.tank();
    bool waterValid = t.configured && t.referenceVerified && s.sensorConnected && s.valid;

    String json = "{";
    bool first = true;
    JsonBuild::addDoubleOrNull(json, first, "distanceCm", s.rawDistanceCm, s.sensorConnected && s.rawDistanceCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "waterDepthCm", s.waterDepthCm, waterValid, 2);
    JsonBuild::addDoubleOrNull(json, first, "waterVolumeLiters", s.waterVolumeLiters, waterValid, 2);
    JsonBuild::addBool(json, first, "sensorConnected", s.sensorConnected);
    JsonBuild::addBool(json, first, "valid", waterValid);
    JsonBuild::addStringOrNull(json, first, "errorCode", s.errorCode, !waterValid && s.errorCode.length() > 0);
    JsonBuild::addStringOrNull(json, first, "errorMessage", s.errorMessage, !waterValid && s.errorMessage.length() > 0);
    JsonBuild::addInt(json, first, "uptimeSeconds", (long)s.lastMeasurementUptimeSec);
    json += "}";
    server_.send(200, "application/json", json);
}

void WebApiServer::handleReference() {
    if (!ensureAuthenticated()) return;

    double distCm = 0.0;
    String errCode, errMsg;
    if (!ctrl_.captureEmptyTankReference(logger_, distCm, errCode, errMsg)) {
        sendJsonError(503, errCode, errMsg);
        return;
    }

    String json = "{";
    bool first = true;
    JsonBuild::addDoubleOrNull(json, first, "referenceDistanceCm", distCm, true, 2);
    JsonBuild::addBool(json, first, "valid", true);
    JsonBuild::addString(json, first, "message", "Reference distance captured. Confirm empty tank before saving.");
    json += "}";
    server_.send(200, "application/json", json);
}

void WebApiServer::handleGetTank() {
    if (!ensureAuthenticated()) return;
    server_.send(200, "application/json", buildTankJson());
}

void WebApiServer::handlePostTank() {
    if (!ensureAuthenticated()) return;

    FlatJsonObject body;
    if (!body.parse(server_.arg("plain"))) {
        sendJsonError(400, "INVALID_JSON", "Request body must be valid JSON.");
        return;
    }

    String shapeStr;
    if (!body.getString("tankShape", shapeStr) && !body.getString("shape", shapeStr)) {
        sendJsonError(400, "MISSING_FIELD", "Missing tankShape ('cylindrical' or 'square').");
        return;
    }
    shapeStr.toLowerCase();
    TankShapeType shape = TANK_SHAPE_NONE;
    if (shapeStr == "cylindrical") shape = TANK_SHAPE_CYLINDRICAL;
    else if (shapeStr == "square") shape = TANK_SHAPE_SQUARE;

    double heightCm = 0.0, radiusCm = 0.0, sideCm = 0.0, refCm = 0.0;
    if (!body.getDouble("heightCm", heightCm)) {
        sendJsonError(400, "MISSING_FIELD", "Missing numeric heightCm.");
        return;
    }
    body.getDouble("radiusCm", radiusCm);
    body.getDouble("sideLengthCm", sideCm);
    bool hasRef = body.getDouble("referenceDistanceCm", refCm);
    bool refVerified = false;
    body.getBool("referenceVerified", refVerified);

    String errCode, errMsg;
    if (!ctrl_.updateTankConfiguration(storage_, logger_, shape, heightCm, radiusCm, sideCm, hasRef, refCm, refVerified, errCode, errMsg)) {
        sendJsonError(400, errCode, errMsg);
        return;
    }

    server_.send(200, "application/json", buildTankJson());
}

void WebApiServer::handleGetMedicine() {
    if (!ensureAuthenticated()) return;
    server_.send(200, "application/json", buildMedicineJson());
}

void WebApiServer::handlePostMedicine() {
    if (!ensureAuthenticated()) return;

    FlatJsonObject body;
    if (!body.parse(server_.arg("plain"))) {
        sendJsonError(400, "INVALID_JSON", "Request body must be valid JSON.");
        return;
    }

    double dosage = 0.0, capacity = 0.0, currQty = 0.0;
    if (!body.getDouble("dosageMlPerLiter", dosage) || !body.getDouble("capacityMl", capacity)) {
        sendJsonError(400, "MISSING_FIELD", "dosageMlPerLiter and capacityMl are required.");
        return;
    }
    bool hasCurr = body.getDouble("currentQuantityMl", currQty);

    String errCode, errMsg;
    if (!ctrl_.updateMedicineConfiguration(storage_, logger_, dosage, capacity, hasCurr, currQty, errCode, errMsg)) {
        sendJsonError(400, errCode, errMsg);
        return;
    }

    server_.send(200, "application/json", buildMedicineJson());
}

void WebApiServer::handleGetRefill() {
    if (!ensureAuthenticated()) return;
    server_.send(200, "application/json", buildMedicineJson());
}

void WebApiServer::handlePostRefill() {
    if (!ensureAuthenticated()) return;

    FlatJsonObject body;
    if (!body.parse(server_.arg("plain"))) {
        sendJsonError(400, "INVALID_JSON", "Request body must be valid JSON.");
        return;
    }

    double added = 0.0;
    if (!body.getDouble("addedQuantityMl", added) && !body.getDouble("refillMl", added)) {
        sendJsonError(400, "MISSING_FIELD", "addedQuantityMl is required.");
        return;
    }

    String errCode, errMsg;
    if (!ctrl_.applyMedicineRefill(storage_, logger_, added, errCode, errMsg)) {
        sendJsonError(400, errCode, errMsg);
        return;
    }

    server_.send(200, "application/json", buildMedicineJson());
}

void WebApiServer::handleGetPumpTest() {
    if (!ensureAuthenticated()) return;
    String msg = ctrl_.pumpState().isRunning ? "Pump test currently active." : "Pump standby.";
    server_.send(200, "application/json", buildPumpTestJson(msg));
}

void WebApiServer::handlePostPumpTest() {
    if (!ensureAuthenticated()) return;

    FlatJsonObject body;
    if (!body.parse(server_.arg("plain"))) {
        sendJsonError(400, "INVALID_JSON", "Request body must be valid JSON.");
        return;
    }

    String action;
    if (!body.getString("action", action)) {
        sendJsonError(400, "MISSING_FIELD", "action ('start' or 'calibrate') is required.");
        return;
    }
    action.toLowerCase();

    int durationSec = 0;
    if (!body.getInt("durationSec", durationSec) && !body.getInt("testDurationSeconds", durationSec)) {
        sendJsonError(400, "MISSING_FIELD", "durationSec is required.");
        return;
    }

    String errCode, errMsg;
    if (action == "start") {
        if (!ctrl_.startManualPumpTest(storage_, logger_, durationSec, errCode, errMsg)) {
            int status = (errCode == "PUMP_BUSY") ? 409 : 400;
            sendJsonError(status, errCode, errMsg);
            return;
        }
        server_.send(200, "application/json",
                     buildPumpTestJson("Pump test started for " + String(durationSec) + "s. Measure discharge once pump stops."));
        return;
    }

    if (action == "calibrate") {
        double measuredMl = 0.0;
        if (!body.getDouble("measuredMl", measuredMl) && !body.getDouble("measuredQuantityMl", measuredMl)) {
            sendJsonError(400, "MISSING_FIELD", "measuredMl is required for calibration.");
            return;
        }
        if (!ctrl_.savePumpCalibration(storage_, logger_, durationSec, measuredMl, errCode, errMsg)) {
            sendJsonError(400, errCode, errMsg);
            return;
        }
        server_.send(200, "application/json", buildPumpTestJson("Pump calibration saved (estimated flow rate)."));
        return;
    }

    sendJsonError(400, "INVALID_ACTION", "Unsupported pump-test action '" + action + "'.");
}

void WebApiServer::handleGetAuto() {
    if (!ensureAuthenticated()) return;
    server_.send(200, "application/json", buildAutoJson(""));
}

void WebApiServer::handlePostAuto() {
    if (!ensureAuthenticated()) return;

    FlatJsonObject body;
    if (!body.parse(server_.arg("plain"))) {
        sendJsonError(400, "INVALID_JSON", "Request body must be valid JSON.");
        return;
    }

    bool enabled = false;
    if (!body.getBool("enabled", enabled)) {
        sendJsonError(400, "MISSING_FIELD", "boolean 'enabled' field is required.");
        return;
    }

    int intervalMin = DEFAULT_AUTO_INTERVAL_MIN;
    bool hasInterval = body.getInt("intervalMinutes", intervalMin);

    String errCode, errMsg;
    if (!ctrl_.setAutoDosing(storage_, logger_, enabled, hasInterval, intervalMin, errCode, errMsg)) {
        sendJsonError(400, errCode, errMsg);
        return;
    }

    server_.send(200, "application/json",
                 buildAutoJson(enabled ? "Automatic dosing enabled." : "Automatic dosing disabled."));
}

void WebApiServer::handleGetLogs() {
    if (!ensureAuthenticated()) return;
    logger_.streamLogsJson(server_, 40);
}

void WebApiServer::handlePostWifi() {
    if (!ensureAuthenticated()) return;

    FlatJsonObject body;
    if (!body.parse(server_.arg("plain"))) {
        sendJsonError(400, "INVALID_JSON", "Request body must be valid JSON.");
        return;
    }

    String ssid, pass;
    body.getString("ssid", ssid);
    body.getString("password", pass);

    String errCode, errMsg;
    if (!ctrl_.updateWifiRouterConfig(storage_, logger_, ssid, pass, errCode, errMsg)) {
        sendJsonError(500, errCode, errMsg);
        return;
    }
    wifi_.applyRouterCredentials(ctrl_.wifiConfig(), logger_);

    String json = "{";
    bool first = true;
    JsonBuild::addBool(json, first, "success", true);
    JsonBuild::addString(json, first, "wifiMode", wifi_.wifiModeString());
    JsonBuild::addString(json, first, "apIp", "192.168.4.1");
    JsonBuild::addString(json, first, "message", ssid.length() > 0 ? "Router connection initiated; AP fallback stays active." : "Router cleared; AP mode active.");
    json += "}";
    server_.send(200, "application/json", json);
}

void WebApiServer::handlePostCycleReset() {
    if (!ensureAuthenticated()) return;
    if (!ctrl_.resetDosingCycle(storage_, logger_)) {
        sendJsonError(409, "PUMP_BUSY", "Cannot reset dosing cycle while pump is running.");
        return;
    }
    String json = "{";
    bool first = true;
    JsonBuild::addBool(json, first, "success", true);
    JsonBuild::addInt(json, first, "cycleId", (long)ctrl_.cycle().cycleId);
    json += "}";
    server_.send(200, "application/json", json);
}

void WebApiServer::handleNotFound() {
    sendJsonError(404, "ENDPOINT_NOT_FOUND", "Endpoint not found on ESP8266 dosing controller.");
}
