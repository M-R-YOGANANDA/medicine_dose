#ifndef DEVICE_MODELS_H
#define DEVICE_MODELS_H

#include <Arduino.h>

enum TankShapeType {
    TANK_SHAPE_NONE = 0,
    TANK_SHAPE_CYLINDRICAL = 1,
    TANK_SHAPE_SQUARE = 2
};

struct TankConfiguration {
    bool configured = false;
    TankShapeType shape = TANK_SHAPE_NONE;
    double heightCm = 0.0;
    double radiusCm = 0.0;
    double sideLengthCm = 0.0;
    double referenceDistanceCm = 0.0;
    bool referenceVerified = false;
    double capacityLiters = 0.0;
};

struct MedicineConfiguration {
    bool configured = false;
    double dosageMlPerLiter = 0.0;
    double capacityMl = 0.0;
    double remainingMl = 0.0;
    double totalConsumedMl = 0.0;
    double lastRefillAmountMl = 0.0;
    unsigned long lastRefillUptimeSec = 0;
};

struct PumpCalibrationData {
    bool calibrated = false;
    int lastTestDurationSec = 0;
    double lastMeasuredMl = 0.0;
    double flowRateMlPerSec = 0.0;
};

struct AutoDosingConfiguration {
    bool enabled = false;
    int intervalMinutes = 30;
    unsigned long lastDosingUptimeSec = 0;
    bool hasLastDosing = false;
};

struct DosingCycleState {
    uint32_t cycleId = 1;
    double dispensedThisCycleMl = 0.0;
    bool pumpWasRunningOnBoot = false;
};

struct WifiRouterConfig {
    String ssid = "";
    String password = "";
};

struct LiveSensorReading {
    bool hasAttempted = false;
    bool sensorConnected = false;
    bool valid = false;
    double rawDistanceCm = 0.0;
    double waterDepthCm = 0.0;
    double waterVolumeLiters = 0.0;
    unsigned long lastMeasurementUptimeSec = 0;
    int consecutiveFailures = 0;
    String errorCode = "";
    String errorMessage = "";
};

struct ActiveSystemError {
    bool active = false;
    bool dosingBlocked = false;
    String code = "";
    String message = "";
};

struct PumpRuntimeState {
    bool isRunning = false;
    bool isManualTest = false;
    unsigned long startedAtMs = 0;
    unsigned long stopAtMs = 0;
    int requestedDurationSec = 0;
    double pendingDoseMl = 0.0;
};

#endif // DEVICE_MODELS_H
