#include "StorageManager.h"
#include "JsonHelper.h"
#include "ConfigPinMap.h"
#include <LittleFS.h>
#include <math.h>

static const char* FILE_CONFIG     = "/config.json";
static const char* FILE_CONFIG_TMP = "/config.tmp";
static const char* FILE_CYCLE      = "/cycle.json";
static const char* FILE_CYCLE_TMP  = "/cycle.tmp";
static const char* FILE_BOOT       = "/boot.txt";

bool StorageManager::begin() {
    fsReady_ = LittleFS.begin();
    return fsReady_;
}

bool StorageManager::atomicWriteFile(const char* finalPath, const char* tempPath, const String& content) {
    if (!fsReady_) return false;
    File f = LittleFS.open(tempPath, "w");
    if (!f) return false;
    size_t written = f.print(content);
    f.flush();
    f.close();
    if (written != content.length()) {
        LittleFS.remove(tempPath);
        return false;
    }
    if (LittleFS.exists(finalPath)) {
        LittleFS.remove(finalPath);
    }
    return LittleFS.rename(tempPath, finalPath);
}

bool StorageManager::loadAll(
    TankConfiguration& tank,
    MedicineConfiguration& medicine,
    PumpCalibrationData& calibration,
    AutoDosingConfiguration& autoCfg,
    DosingCycleState& cycle,
    WifiRouterConfig& wifiCfg,
    uint32_t& outBootCount,
    String& outCorruptWarning
) {
    outCorruptWarning = "";
    outBootCount = 1;
    if (!fsReady_) {
        outCorruptWarning = "LittleFS initialization failed.";
        return false;
    }

    // Track boot counter for unique SD log IDs across restarts
    if (LittleFS.exists(FILE_BOOT)) {
        File bf = LittleFS.open(FILE_BOOT, "r");
        if (bf) {
            String rawBoot = bf.readString();
            bf.close();
            long prev = rawBoot.toInt();
            if (prev > 0) outBootCount = (uint32_t)(prev + 1);
        }
    }
    {
        File bfW = LittleFS.open(FILE_BOOT, "w");
        if (bfW) {
            bfW.print(String(outBootCount));
            bfW.close();
        }
    }

    // Load config.json cleanly without overwriting missing/unconfigured fields with fake defaults
    if (LittleFS.exists(FILE_CONFIG)) {
        File cf = LittleFS.open(FILE_CONFIG, "r");
        if (cf) {
            String raw = cf.readString();
            cf.close();
            FlatJsonObject obj;
            if (!obj.parse(raw)) {
                outCorruptWarning = "Stored configuration file was corrupted; unconfigured safe defaults active.";
            } else {
                String shapeStr;
                if (obj.getString("tankShape", shapeStr)) {
                    if (shapeStr == "cylindrical") tank.shape = TANK_SHAPE_CYLINDRICAL;
                    else if (shapeStr == "square") tank.shape = TANK_SHAPE_SQUARE;
                }
                obj.getDouble("heightCm", tank.heightCm);
                obj.getDouble("radiusCm", tank.radiusCm);
                obj.getDouble("sideLengthCm", tank.sideLengthCm);
                obj.getDouble("referenceDistanceCm", tank.referenceDistanceCm);
                obj.getBool("referenceVerified", tank.referenceVerified);
                obj.getDouble("capacityLiters", tank.capacityLiters);

                bool tankShapeValid = (tank.shape == TANK_SHAPE_CYLINDRICAL && tank.radiusCm > 0.0) ||
                                      (tank.shape == TANK_SHAPE_SQUARE && tank.sideLengthCm > 0.0);
                tank.configured = tankShapeValid && tank.heightCm > 0.0 && tank.capacityLiters > 0.0;

                obj.getDouble("dosageMlPerLiter", medicine.dosageMlPerLiter);
                obj.getDouble("medCapacityMl", medicine.capacityMl);
                obj.getDouble("medRemainingMl", medicine.remainingMl);
                obj.getDouble("medTotalConsumedMl", medicine.totalConsumedMl);
                obj.getDouble("lastRefillAmountMl", medicine.lastRefillAmountMl);
                medicine.configured = (medicine.dosageMlPerLiter > 0.0 && medicine.capacityMl > 0.0 &&
                                       medicine.remainingMl >= 0.0 && medicine.remainingMl <= medicine.capacityMl);

                obj.getBool("pumpCalibrated", calibration.calibrated);
                obj.getInt("lastTestDurationSec", calibration.lastTestDurationSec);
                obj.getDouble("lastMeasuredMl", calibration.lastMeasuredMl);
                obj.getDouble("flowRateMlPerSec", calibration.flowRateMlPerSec);
                if (calibration.flowRateMlPerSec <= 0.0) calibration.calibrated = false;

                obj.getBool("autoEnabled", autoCfg.enabled);
                obj.getInt("autoIntervalMin", autoCfg.intervalMinutes);
                if (autoCfg.intervalMinutes < MIN_AUTO_INTERVAL_MIN || autoCfg.intervalMinutes > MAX_AUTO_INTERVAL_MIN) {
                    autoCfg.intervalMinutes = DEFAULT_AUTO_INTERVAL_MIN;
                }

                obj.getString("routerSsid", wifiCfg.ssid);
                obj.getString("routerPass", wifiCfg.password);
            }
        }
    }

    // Load dosing cycle persistence
    if (LittleFS.exists(FILE_CYCLE)) {
        File cyf = LittleFS.open(FILE_CYCLE, "r");
        if (cyf) {
            String raw = cyf.readString();
            cyf.close();
            FlatJsonObject obj;
            if (obj.parse(raw)) {
                int cid = 1;
                if (obj.getInt("cycleId", cid) && cid > 0) cycle.cycleId = (uint32_t)cid;
                double disp = 0.0;
                if (obj.getDouble("dispensedThisCycleMl", disp) && disp >= 0.0) {
                    cycle.dispensedThisCycleMl = disp;
                }
                obj.getBool("pumpActive", cycle.pumpWasRunningOnBoot);
            }
        }
    }

    return true;
}

bool StorageManager::saveConfig(
    const TankConfiguration& tank,
    const MedicineConfiguration& medicine,
    const PumpCalibrationData& calibration,
    const AutoDosingConfiguration& autoCfg,
    const WifiRouterConfig& wifiCfg
) {
    String json = "{";
    bool first = true;
    String shapeStr = (tank.shape == TANK_SHAPE_CYLINDRICAL) ? "cylindrical"
                    : (tank.shape == TANK_SHAPE_SQUARE) ? "square" : "";
    JsonBuild::addStringOrNull(json, first, "tankShape", shapeStr, tank.shape != TANK_SHAPE_NONE);
    JsonBuild::addDoubleOrNull(json, first, "heightCm", tank.heightCm, tank.heightCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "radiusCm", tank.radiusCm, tank.radiusCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "sideLengthCm", tank.sideLengthCm, tank.sideLengthCm > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "referenceDistanceCm", tank.referenceDistanceCm, tank.referenceDistanceCm > 0.0, 2);
    JsonBuild::addBool(json, first, "referenceVerified", tank.referenceVerified);
    JsonBuild::addDoubleOrNull(json, first, "capacityLiters", tank.capacityLiters, tank.capacityLiters > 0.0, 2);

    JsonBuild::addDoubleOrNull(json, first, "dosageMlPerLiter", medicine.dosageMlPerLiter, medicine.dosageMlPerLiter > 0.0, 3);
    JsonBuild::addDoubleOrNull(json, first, "medCapacityMl", medicine.capacityMl, medicine.capacityMl > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "medRemainingMl", medicine.remainingMl, medicine.configured, 2);
    JsonBuild::addDoubleOrNull(json, first, "medTotalConsumedMl", medicine.totalConsumedMl, medicine.configured, 2);
    JsonBuild::addDoubleOrNull(json, first, "lastRefillAmountMl", medicine.lastRefillAmountMl, medicine.lastRefillAmountMl > 0.0, 2);

    JsonBuild::addBool(json, first, "pumpCalibrated", calibration.calibrated);
    JsonBuild::addIntOrNull(json, first, "lastTestDurationSec", calibration.lastTestDurationSec, calibration.lastTestDurationSec > 0);
    JsonBuild::addDoubleOrNull(json, first, "lastMeasuredMl", calibration.lastMeasuredMl, calibration.lastMeasuredMl > 0.0, 2);
    JsonBuild::addDoubleOrNull(json, first, "flowRateMlPerSec", calibration.flowRateMlPerSec, calibration.flowRateMlPerSec > 0.0, 3);

    JsonBuild::addBool(json, first, "autoEnabled", autoCfg.enabled);
    JsonBuild::addInt(json, first, "autoIntervalMin", autoCfg.intervalMinutes);

    JsonBuild::addString(json, first, "routerSsid", wifiCfg.ssid);
    JsonBuild::addString(json, first, "routerPass", wifiCfg.password);
    json += "}";

    return atomicWriteFile(FILE_CONFIG, FILE_CONFIG_TMP, json);
}

bool StorageManager::saveCycleState(const DosingCycleState& cycle) {
    String json = "{";
    bool first = true;
    JsonBuild::addInt(json, first, "cycleId", (long)cycle.cycleId);
    JsonBuild::addDoubleOrNull(json, first, "dispensedThisCycleMl", cycle.dispensedThisCycleMl, true, 2);
    JsonBuild::addBool(json, first, "pumpActive", cycle.pumpWasRunningOnBoot);
    json += "}";
    return atomicWriteFile(FILE_CYCLE, FILE_CYCLE_TMP, json);
}
