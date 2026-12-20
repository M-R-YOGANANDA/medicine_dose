#include "DosingController.h"
#include "ConfigPinMap.h"
#include "SensorAndTank.h"
#include <math.h>

void DosingController::setPumpHardware(bool on) {
    digitalWrite(PIN_PUMP_RELAY, on ? RELAY_ON_LEVEL : RELAY_OFF_LEVEL);
}

void DosingController::updateErrorLed() {
    digitalWrite(PIN_ERROR_LED, activeError_.active ? ERROR_LED_ON_LEVEL : ERROR_LED_OFF_LEVEL);
}

bool DosingController::isFloatSwitchBlocking() const {
#if FLOAT_SWITCH_ENABLED
    int val = digitalRead(PIN_FLOAT_SWITCH);
    bool hasWater = FLOAT_SWITCH_ACTIVE_LOW ? (val == LOW) : (val == HIGH);
    return !hasWater;
#else
    return false;
#endif
}

void DosingController::raiseError(SdLogger& logger, const String& code, const String& message, bool blocking) {
    bool isNew = (!activeError_.active || activeError_.code != code || activeError_.message != message);
    activeError_.active = true;
    activeError_.dosingBlocked = activeError_.dosingBlocked || blocking;
    activeError_.code = code;
    activeError_.message = message;
    updateErrorLed();

    if (isNew) {
        Serial.print(F("[ERROR] "));
        Serial.print(code);
        Serial.print(F(": "));
        Serial.println(message);
        logger.appendEvent("error", "Error Raised", "code=" + code, message, "failed", code.c_str());
    }
}

void DosingController::clearSensorErrors() {
    if (!activeError_.active) return;
    if (activeError_.code == "SENSOR_NOT_CONNECTED" ||
        activeError_.code == "SENSOR_TIMEOUT" ||
        activeError_.code == "SENSOR_INVALID_READING") {
        activeError_.active = false;
        activeError_.dosingBlocked = false;
        activeError_.code = "";
        activeError_.message = "";
        updateErrorLed();
    }
}

void DosingController::clearMedicineErrors() {
    if (!activeError_.active) return;
    if (activeError_.code == "INSUFFICIENT_MEDICINE" || activeError_.code == "MEDICINE_EMPTY") {
        activeError_.active = false;
        activeError_.dosingBlocked = false;
        activeError_.code = "";
        activeError_.message = "";
        updateErrorLed();
    }
}

void DosingController::begin(StorageManager& storage, SdLogger& logger, uint32_t bootCount) {
    bootCount_ = bootCount;

    // Safe GPIO startup: set OFF state BEFORE setting OUTPUT mode so pump relay never glitches ON
    digitalWrite(PIN_PUMP_RELAY, RELAY_OFF_LEVEL);
    pinMode(PIN_PUMP_RELAY, OUTPUT);
    digitalWrite(PIN_PUMP_RELAY, RELAY_OFF_LEVEL);

    digitalWrite(PIN_ERROR_LED, ERROR_LED_OFF_LEVEL);
    pinMode(PIN_ERROR_LED, OUTPUT);

#if FLOAT_SWITCH_ENABLED
    pinMode(PIN_FLOAT_SWITCH, INPUT_PULLUP);
#endif

    SensorAndTank::initPins();

    String corruptWarn;
    storage.loadAll(tank_, medicine_, calibration_, autoCfg_, cycle_, wifiCfg_, bootCount_, corruptWarn);

    logger.begin(bootCount_);
    logger.appendEvent(
        "startup",
        "ESP8266 Booted",
        "boot=" + String(bootCount_) + ", cycle=" + String(cycle_.cycleId),
        corruptWarn.length() > 0 ? corruptWarn : "Persistent state loaded",
        corruptWarn.length() > 0 ? "warning" : "ok"
    );

    if (corruptWarn.length() > 0) {
        raiseError(logger, "CONFIGURATION_INVALID", corruptWarn, true);
    }

    if (cycle_.pumpWasRunningOnBoot) {
        // Power loss happened mid-pump run; ensure relay stays OFF and do NOT falsely deduct unverified medicine
        cycle_.pumpWasRunningOnBoot = false;
        storage.saveCycleState(cycle_);
        raiseError(
            logger,
            "DEVICE_RESTARTED",
            "Power interruption occurred while pump was running; pump halted safely.",
            false
        );
    }

    if (!logger.isAvailable()) {
        raiseError(
            logger,
            "SD_CARD_NOT_AVAILABLE",
            "SPI microSD card module unavailable or card missing.",
            false
        );
    }

    // Take an initial genuine sensor measurement at startup so /api/status has real data immediately
    performWaterMeasurement(storage, logger, false);
    lastAutoTickMs_ = millis();
}

void DosingController::loop(StorageManager& storage, SdLogger& logger) {
    unsigned long now = millis();

    // 1. Non-blocking pump timer management
    if (pumpState_.isRunning) {
        if ((long)(now - pumpState_.stopAtMs) >= 0) {
            setPumpHardware(false);
            pumpState_.isRunning = false;
            cycle_.pumpWasRunningOnBoot = false;
            storage.saveCycleState(cycle_);

            unsigned long actualSec = (now - pumpState_.startedAtMs + 500UL) / 1000UL;
            if (pumpState_.isManualTest) {
                logger.appendEvent(
                    "pump",
                    "Manual Pump Test Completed",
                    "duration=" + String(actualSec) + "s",
                    "Pump stopped safely; awaiting measured ml input",
                    "ok"
                );
            } else if (pumpState_.pendingDoseMl > 0.0) {
                double dosed = pumpState_.pendingDoseMl;
                pumpState_.pendingDoseMl = 0.0;
                medicine_.remainingMl = max(0.0, medicine_.remainingMl - dosed);
                medicine_.totalConsumedMl += dosed;
                cycle_.dispensedThisCycleMl += dosed;
                autoCfg_.lastDosingUptimeSec = now / 1000UL;
                autoCfg_.hasLastDosing = true;

                storage.saveConfig(tank_, medicine_, calibration_, autoCfg_, wifiCfg_);
                storage.saveCycleState(cycle_);

                logger.appendEvent(
                    "dosing",
                    "Automatic Dosing Completed",
                    "estDispensed=" + String(dosed, 1) + "ml, run=" + String(actualSec) + "s, rem=" + String(medicine_.remainingMl, 1) + "ml",
                    "Cycle " + String(cycle_.cycleId) + " updated",
                    "ok"
                );
            }
        }
        return; // Avoid starting new measurements while pump is actively running
    }

    // 2. Scheduled automatic measurement & dosing cycle
    if (autoCfg_.enabled) {
        unsigned long intervalMs = (unsigned long)autoCfg_.intervalMinutes * 60000UL;
        if ((now - lastAutoTickMs_) >= intervalMs) {
            lastAutoTickMs_ = now;
            performWaterMeasurement(storage, logger, true);
        }
    }
}

bool DosingController::performWaterMeasurement(StorageManager& storage, SdLogger& logger, bool evaluateAutoAfter) {
    double distCm = 0.0;
    bool sensorConn = false;
    String errCode;
    String errMsg;

    liveSensor_.hasAttempted = true;
    liveSensor_.lastMeasurementUptimeSec = millis() / 1000UL;

    if (!SensorAndTank::measureFilteredDistanceCm(distCm, sensorConn, errCode, errMsg)) {
        liveSensor_.sensorConnected = sensorConn;
        liveSensor_.valid = false;
        liveSensor_.consecutiveFailures++;
        liveSensor_.errorCode = errCode;
        liveSensor_.errorMessage = errMsg;

        if (!sensorConn || liveSensor_.consecutiveFailures >= SENSOR_FAIL_THRESHOLD) {
            raiseError(logger, errCode, errMsg, true);
        }
        logger.appendEvent("measurement", "Ultrasonic Read Failed", "connected=" + String(sensorConn ? "true" : "false"), errMsg, "failed", errCode.c_str());
        return false;
    }

    liveSensor_.sensorConnected = true;
    liveSensor_.rawDistanceCm = distCm;
    liveSensor_.consecutiveFailures = 0;

    if (!tank_.configured || !tank_.referenceVerified) {
        liveSensor_.valid = false;
        liveSensor_.errorCode = tank_.configured ? "CONFIGURATION_INVALID" : "TANK_NOT_CONFIGURED";
        liveSensor_.errorMessage = tank_.configured
            ? "Sensor reference distance not yet verified."
            : "Tank geometry not configured.";
        logger.appendEvent("measurement", "Raw Ultrasonic Read", "d=" + String(distCm, 1) + "cm", "Tank unconfigured; volume not computed", "info");
        return true;
    }

    double depthCm = 0.0;
    double volumeL = 0.0;
    if (!SensorAndTank::evaluateWaterReading(tank_, distCm, depthCm, volumeL, errCode, errMsg)) {
        liveSensor_.valid = false;
        liveSensor_.errorCode = errCode;
        liveSensor_.errorMessage = errMsg;
        raiseError(logger, errCode, errMsg, true);
        logger.appendEvent("measurement", "Invalid Tank Reading", "d=" + String(distCm, 1) + "cm", errMsg, "rejected", errCode.c_str());
        return false;
    }

    liveSensor_.valid = true;
    liveSensor_.waterDepthCm = depthCm;
    liveSensor_.waterVolumeLiters = volumeL;
    liveSensor_.errorCode = "";
    liveSensor_.errorMessage = "";
    clearSensorErrors();

    logger.appendEvent(
        "measurement",
        "Water Level Measured",
        "d=" + String(distCm, 1) + "cm, depth=" + String(depthCm, 1) + "cm, vol=" + String(volumeL, 1) + "L",
        "Valid measurement",
        "ok"
    );

    if (evaluateAutoAfter && autoCfg_.enabled) {
        evaluateAutomaticDosing(storage, logger);
    }
    return true;
}

void DosingController::evaluateAutomaticDosing(StorageManager& storage, SdLogger& logger) {
    String blockCode;
    String blockReason;
    if (!checkAutoDosingPrerequisites(blockCode, blockReason)) {
        raiseError(logger, blockCode, blockReason, true);
        logger.appendEvent("dosing", "Automatic Dosing Blocked", "cycle=" + String(cycle_.cycleId), blockReason, "rejected", blockCode.c_str());
        return;
    }

    if (isFloatSwitchBlocking()) {
        raiseError(logger, "DOSING_BLOCKED", "Float switch indicates insufficient water in tank.", true);
        logger.appendEvent("dosing", "Automatic Dosing Blocked", "float=LOW", "Float switch safety lock", "rejected", "DOSING_BLOCKED");
        return;
    }

    double requiredTotalMl = liveSensor_.waterVolumeLiters * medicine_.dosageMlPerLiter;
    double additionalMl = requiredTotalMl - cycle_.dispensedThisCycleMl;

    // If water decreased or dose already satisfied, never reverse or dispense negative quantities
    if (additionalMl <= DOSING_MIN_DELTA_ML) {
        logger.appendEvent(
            "dosing",
            "Dosing Check Skipped",
            "vol=" + String(liveSensor_.waterVolumeLiters, 1) + "L, req=" + String(requiredTotalMl, 1) + "ml, cycleDisp=" + String(cycle_.dispensedThisCycleMl, 1) + "ml",
            "No additional medicine required",
            "info"
        );
        return;
    }

    if (medicine_.remainingMl <= 0.0) {
        raiseError(logger, "MEDICINE_EMPTY", "Medicine storage is empty. Automatic dosing blocked.", true);
        logger.appendEvent("dosing", "Dosing Blocked", "req=" + String(additionalMl, 1) + "ml, rem=0ml", "Medicine exhausted", "rejected", "MEDICINE_EMPTY");
        return;
    }

    if (additionalMl > medicine_.remainingMl + 0.01) {
        String msg = "Required " + String(additionalMl, 1) + " ml exceeds available " + String(medicine_.remainingMl, 1) + " ml.";
        raiseError(logger, "INSUFFICIENT_MEDICINE", msg, true);
        logger.appendEvent("dosing", "Dosing Blocked", "req=" + String(additionalMl, 1) + "ml, rem=" + String(medicine_.remainingMl, 1) + "ml", msg, "rejected", "INSUFFICIENT_MEDICINE");
        return;
    }

    double durationSecD = additionalMl / calibration_.flowRateMlPerSec;
    if (durationSecD > (double)MAX_PUMP_RUN_SEC) {
        String msg = "Calculated pump runtime (" + String(durationSecD, 1) + "s) exceeds safety cap (" + String(MAX_PUMP_RUN_SEC) + "s).";
        raiseError(logger, "PUMP_ERROR", msg, true);
        logger.appendEvent("dosing", "Dosing Blocked", "dur=" + String(durationSecD, 1) + "s", msg, "rejected", "PUMP_ERROR");
        return;
    }

    unsigned long runMs = max(500UL, (unsigned long)lround(durationSecD * 1000.0));

    // Persist pump-active flag BEFORE energizing relay so power loss recovery works safely
    cycle_.pumpWasRunningOnBoot = true;
    storage.saveCycleState(cycle_);

    pumpState_.isRunning = true;
    pumpState_.isManualTest = false;
    pumpState_.startedAtMs = millis();
    pumpState_.stopAtMs = pumpState_.startedAtMs + runMs;
    pumpState_.requestedDurationSec = (int)lround(durationSecD);
    pumpState_.pendingDoseMl = additionalMl;
    setPumpHardware(true);

    logger.appendEvent(
        "dosing",
        "Automatic Dosing Started",
        "target=" + String(additionalMl, 1) + "ml, estRun=" + String(durationSecD, 1) + "s, flow=" + String(calibration_.flowRateMlPerSec, 2) + "ml/s",
        "Pump energized (estimated delivery)",
        "info"
    );
}

bool DosingController::captureEmptyTankReference(SdLogger& logger, double& outDistanceCm, String& outErrCode, String& outErrMsg) {
    if (pumpState_.isRunning) {
        outErrCode = "PUMP_BUSY";
        outErrMsg = "Wait for current pump operation to finish before reference measurement.";
        return false;
    }
    bool sensorConn = false;
    if (!SensorAndTank::measureFilteredDistanceCm(outDistanceCm, sensorConn, outErrCode, outErrMsg)) {
        liveSensor_.sensorConnected = sensorConn;
        liveSensor_.valid = false;
        raiseError(logger, outErrCode, outErrMsg, true);
        return false;
    }
    liveSensor_.sensorConnected = true;
    liveSensor_.rawDistanceCm = outDistanceCm;
    clearSensorErrors();
    logger.appendEvent("measurement", "Reference Measurement Captured", "refD=" + String(outDistanceCm, 1) + "cm", "Awaiting operator empty-tank confirmation", "info");
    return true;
}

bool DosingController::updateTankConfiguration(
    StorageManager& storage,
    SdLogger& logger,
    TankShapeType shape,
    double heightCm,
    double radiusCm,
    double sideLengthCm,
    bool hasRefDistance,
    double referenceDistanceCm,
    bool referenceVerified,
    String& outErrCode,
    String& outErrMsg
) {
    if (shape == TANK_SHAPE_NONE) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Tank shape must be 'cylindrical' or 'square'.";
        return false;
    }
    if (heightCm <= 0.0 || heightCm > 2000.0) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Tank height must be between 1 and 2000 cm.";
        return false;
    }
    if (shape == TANK_SHAPE_CYLINDRICAL && (radiusCm <= 0.0 || radiusCm > 1000.0)) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Cylindrical tank radius must be between 1 and 1000 cm.";
        return false;
    }
    if (shape == TANK_SHAPE_SQUARE && (sideLengthCm <= 0.0 || sideLengthCm > 2000.0)) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Square tank side length must be between 1 and 2000 cm.";
        return false;
    }

    double effRef = hasRefDistance ? referenceDistanceCm : tank_.referenceDistanceCm;
    bool effVerified = hasRefDistance ? referenceVerified : tank_.referenceVerified;
    if (effRef > 0.0 && effRef < heightCm) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Reference distance cannot be smaller than tank height.";
        return false;
    }

    double cap = SensorAndTank::calculateTankCapacityLiters(shape, heightCm, radiusCm, sideLengthCm);
    if (cap <= 0.0) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Calculated tank capacity is invalid.";
        return false;
    }

    tank_.shape = shape;
    tank_.heightCm = heightCm;
    tank_.radiusCm = (shape == TANK_SHAPE_CYLINDRICAL) ? radiusCm : 0.0;
    tank_.sideLengthCm = (shape == TANK_SHAPE_SQUARE) ? sideLengthCm : 0.0;
    tank_.referenceDistanceCm = effRef;
    tank_.referenceVerified = effVerified;
    tank_.capacityLiters = cap;
    tank_.configured = true;

    if (!storage.saveConfig(tank_, medicine_, calibration_, autoCfg_, wifiCfg_)) {
        outErrCode = "STORAGE_WRITE_FAILED";
        outErrMsg = "Failed saving tank configuration to LittleFS.";
        return false;
    }

    if (activeError_.active && (activeError_.code == "TANK_NOT_CONFIGURED" || activeError_.code == "CONFIGURATION_INVALID")) {
        activeError_.active = false;
        activeError_.dosingBlocked = false;
        activeError_.code = "";
        activeError_.message = "";
        updateErrorLed();
    }

    logger.appendEvent(
        "config",
        "Tank Configuration Updated",
        "shape=" + String(shape == TANK_SHAPE_CYLINDRICAL ? "cylindrical" : "square") + ", cap=" + String(cap, 1) + "L, ref=" + String(effRef, 1) + "cm",
        "Saved to persistent storage",
        "ok"
    );

    // Re-evaluate latest ultrasonic reading with updated geometry
    performWaterMeasurement(storage, logger, false);
    return true;
}

bool DosingController::updateMedicineConfiguration(
    StorageManager& storage,
    SdLogger& logger,
    double dosageMlPerLiter,
    double capacityMl,
    bool hasCurrentQuantity,
    double currentQuantityMl,
    String& outErrCode,
    String& outErrMsg
) {
    if (dosageMlPerLiter <= 0.0 || dosageMlPerLiter > 500.0) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Dosage must be between 0.01 and 500 ml/L.";
        return false;
    }
    if (capacityMl <= 0.0 || capacityMl > 1000000.0) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Storage capacity must be > 0 ml.";
        return false;
    }

    double effRemaining = hasCurrentQuantity ? currentQuantityMl : medicine_.remainingMl;
    if (effRemaining < 0.0 || effRemaining > capacityMl) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Current medicine quantity must be between 0 and capacityMl.";
        return false;
    }

    medicine_.dosageMlPerLiter = dosageMlPerLiter;
    medicine_.capacityMl = capacityMl;
    medicine_.remainingMl = effRemaining;
    medicine_.configured = true;

    if (!storage.saveConfig(tank_, medicine_, calibration_, autoCfg_, wifiCfg_)) {
        outErrCode = "STORAGE_WRITE_FAILED";
        outErrMsg = "Failed saving medicine settings.";
        return false;
    }

    if (effRemaining > 0.0) clearMedicineErrors();
    logger.appendEvent(
        "config",
        "Medicine Settings Updated",
        "dosage=" + String(dosageMlPerLiter, 2) + "ml/L, cap=" + String(capacityMl, 0) + "ml, rem=" + String(effRemaining, 0) + "ml",
        "Saved to persistent storage",
        "ok"
    );
    return true;
}

bool DosingController::applyMedicineRefill(
    StorageManager& storage,
    SdLogger& logger,
    double addedMl,
    String& outErrCode,
    String& outErrMsg
) {
    if (!medicine_.configured || medicine_.capacityMl <= 0.0) {
        outErrCode = "MEDICINE_NOT_CONFIGURED";
        outErrMsg = "Configure medicine capacity and dosage before refilling.";
        return false;
    }
    if (addedMl <= 0.0) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Refill quantity must be greater than 0 ml.";
        return false;
    }
    if ((medicine_.remainingMl + addedMl) > medicine_.capacityMl + 0.01) {
        outErrCode = "REFILL_EXCEEDS_CAPACITY";
        outErrMsg = "Refill total (" + String(medicine_.remainingMl + addedMl, 0) + " ml) exceeds capacity (" + String(medicine_.capacityMl, 0) + " ml).";
        return false;
    }

    medicine_.remainingMl += addedMl;
    medicine_.lastRefillAmountMl = addedMl;
    medicine_.lastRefillUptimeSec = millis() / 1000UL;

    if (!storage.saveConfig(tank_, medicine_, calibration_, autoCfg_, wifiCfg_)) {
        outErrCode = "STORAGE_WRITE_FAILED";
        outErrMsg = "Failed persisting medicine refill.";
        return false;
    }

    clearMedicineErrors();
    logger.appendEvent(
        "refill",
        "Medicine Refilled",
        "added=" + String(addedMl, 1) + "ml, newStock=" + String(medicine_.remainingMl, 1) + "ml",
        "Refill saved",
        "ok"
    );
    return true;
}

bool DosingController::startManualPumpTest(
    StorageManager& storage,
    SdLogger& logger,
    int durationSec,
    String& outErrCode,
    String& outErrMsg
) {
    if (durationSec < MIN_PUMP_TEST_SEC || durationSec > MAX_PUMP_RUN_SEC) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Pump test duration must be between 3 and 300 seconds.";
        return false;
    }
    if (pumpState_.isRunning) {
        outErrCode = "PUMP_BUSY";
        outErrMsg = "Pump is already running.";
        return false;
    }

    cycle_.pumpWasRunningOnBoot = true;
    storage.saveCycleState(cycle_);

    pumpState_.isRunning = true;
    pumpState_.isManualTest = true;
    pumpState_.startedAtMs = millis();
    pumpState_.stopAtMs = pumpState_.startedAtMs + ((unsigned long)durationSec * 1000UL);
    pumpState_.requestedDurationSec = durationSec;
    pumpState_.pendingDoseMl = 0.0;
    setPumpHardware(true);

    logger.appendEvent(
        "pump",
        "Manual Pump Test Started",
        "duration=" + String(durationSec) + "s",
        "Pump relay energized for calibration test",
        "info"
    );
    return true;
}

bool DosingController::savePumpCalibration(
    StorageManager& storage,
    SdLogger& logger,
    int durationSec,
    double measuredMl,
    String& outErrCode,
    String& outErrMsg
) {
    if (durationSec < MIN_PUMP_TEST_SEC || durationSec > MAX_PUMP_RUN_SEC || measuredMl <= 0.0 || measuredMl > 100000.0) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Valid test duration (3..300s) and measured output (>0 ml) required.";
        return false;
    }

    double flowRate = measuredMl / (double)durationSec;
    calibration_.calibrated = true;
    calibration_.lastTestDurationSec = durationSec;
    calibration_.lastMeasuredMl = measuredMl;
    calibration_.flowRateMlPerSec = flowRate;

    if (!storage.saveConfig(tank_, medicine_, calibration_, autoCfg_, wifiCfg_)) {
        outErrCode = "STORAGE_WRITE_FAILED";
        outErrMsg = "Failed saving pump calibration.";
        return false;
    }

    logger.appendEvent(
        "config",
        "Pump Calibration Saved",
        "measured=" + String(measuredMl, 1) + "ml, dur=" + String(durationSec) + "s, estFlow=" + String(flowRate, 3) + "ml/s",
        "Estimated calibration stored",
        "ok"
    );
    return true;
}

bool DosingController::setAutoDosing(
    StorageManager& storage,
    SdLogger& logger,
    bool enabled,
    bool hasInterval,
    int intervalMinutes,
    String& outErrCode,
    String& outErrMsg
) {
    int targetInterval = hasInterval ? intervalMinutes : autoCfg_.intervalMinutes;
    if (targetInterval < MIN_AUTO_INTERVAL_MIN || targetInterval > MAX_AUTO_INTERVAL_MIN) {
        outErrCode = "CONFIGURATION_INVALID";
        outErrMsg = "Measurement interval must be between 1 and 1440 minutes.";
        return false;
    }

    if (enabled) {
        if (!checkAutoDosingPrerequisites(outErrCode, outErrMsg)) {
            return false;
        }
    } else if (pumpState_.isRunning && !pumpState_.isManualTest) {
        setPumpHardware(false);
        pumpState_.isRunning = false;
        pumpState_.pendingDoseMl = 0.0;
        cycle_.pumpWasRunningOnBoot = false;
        storage.saveCycleState(cycle_);
    }

    autoCfg_.enabled = enabled;
    autoCfg_.intervalMinutes = targetInterval;
    if (!storage.saveConfig(tank_, medicine_, calibration_, autoCfg_, wifiCfg_)) {
        outErrCode = "STORAGE_WRITE_FAILED";
        outErrMsg = "Failed persisting automatic dosing state.";
        return false;
    }

    logger.appendEvent(
        "auto",
        enabled ? "Automatic Dosing Enabled" : "Automatic Dosing Disabled",
        "interval=" + String(targetInterval) + "min",
        "Persisted to flash",
        "ok"
    );

    if (enabled) {
        lastAutoTickMs_ = millis();
        evaluateAutomaticDosing(storage, logger);
    }
    return true;
}

bool DosingController::updateWifiRouterConfig(
    StorageManager& storage,
    SdLogger& logger,
    const String& ssid,
    const String& password,
    String& outErrCode,
    String& outErrMsg
) {
    wifiCfg_.ssid = ssid;
    wifiCfg_.password = password;
    if (!storage.saveConfig(tank_, medicine_, calibration_, autoCfg_, wifiCfg_)) {
        outErrCode = "STORAGE_WRITE_FAILED";
        outErrMsg = "Failed saving router credentials.";
        return false;
    }
    logger.appendEvent("wifi", "Router Credentials Updated", "SSID=" + ssid, "Credentials updated (password redacted)", "ok");
    return true;
}

bool DosingController::resetDosingCycle(StorageManager& storage, SdLogger& logger) {
    if (pumpState_.isRunning) return false;
    cycle_.cycleId++;
    cycle_.dispensedThisCycleMl = 0.0;
    cycle_.pumpWasRunningOnBoot = false;
    storage.saveCycleState(cycle_);
    logger.appendEvent("dosing", "Dosing Cycle Reset", "newCycle=" + String(cycle_.cycleId), "Dispensed cycle ledger reset to 0 ml", "info");
    return true;
}

bool DosingController::checkAutoDosingPrerequisites(String& outBlockingCode, String& outBlockingReason) const {
    if (!tank_.configured) {
        outBlockingCode = "TANK_NOT_CONFIGURED";
        outBlockingReason = "Tank shape and dimensions are not configured.";
        return false;
    }
    if (!tank_.referenceVerified || tank_.referenceDistanceCm <= 0.0) {
        outBlockingCode = "CONFIGURATION_INVALID";
        outBlockingReason = "Ultrasonic reference distance is not configured or verified.";
        return false;
    }
    if (!medicine_.configured || medicine_.dosageMlPerLiter <= 0.0 || medicine_.capacityMl <= 0.0) {
        outBlockingCode = "MEDICINE_NOT_CONFIGURED";
        outBlockingReason = "Medicine dosage and capacity are not configured.";
        return false;
    }
    if (medicine_.remainingMl <= 0.0) {
        outBlockingCode = "MEDICINE_EMPTY";
        outBlockingReason = "Medicine stock is empty.";
        return false;
    }
    if (!calibration_.calibrated || calibration_.flowRateMlPerSec <= 0.0) {
        outBlockingCode = "PUMP_NOT_CALIBRATED";
        outBlockingReason = "Pump flow rate has not been calibrated.";
        return false;
    }
    if (!liveSensor_.sensorConnected || !liveSensor_.valid) {
        outBlockingCode = liveSensor_.errorCode.length() > 0 ? liveSensor_.errorCode : "SENSOR_INVALID_READING";
        outBlockingReason = liveSensor_.errorMessage.length() > 0 ? liveSensor_.errorMessage : "Valid ultrasonic sensor reading unavailable.";
        return false;
    }
    if (activeError_.active && activeError_.dosingBlocked) {
        outBlockingCode = activeError_.code;
        outBlockingReason = activeError_.message;
        return false;
    }
    return true;
}

String DosingController::getMedicineStockStatus() const {
    if (!medicine_.configured) return "unconfigured";
    if (medicine_.remainingMl <= 0.0) return "empty";
    double pct = (medicine_.remainingMl / medicine_.capacityMl) * 100.0;
    if (pct <= MEDICINE_LOW_PERCENT) return "low";
    return "available";
}

String DosingController::getDeviceOperationalState() const {
    if (pumpState_.isRunning) return "dosing";
    if (activeError_.active && activeError_.dosingBlocked) return "error";
    String dummyCode, dummyMsg;
    if (!checkAutoDosingPrerequisites(dummyCode, dummyMsg)) return "configuration_incomplete";
    return "ready";
}

String DosingController::getDosingOperationalState() const {
    if (pumpState_.isRunning && !pumpState_.isManualTest) return "active";
    String code, msg;
    if (!checkAutoDosingPrerequisites(code, msg)) return "blocked";
    return autoCfg_.enabled ? "ready" : "disabled";
}
