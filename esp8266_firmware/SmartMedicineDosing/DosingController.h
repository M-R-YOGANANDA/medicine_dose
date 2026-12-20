#ifndef DOSING_CONTROLLER_H
#define DOSING_CONTROLLER_H

#include <Arduino.h>
#include "DeviceModels.h"
#include "StorageManager.h"
#include "SdLogger.h"

class DosingController {
public:
    void begin(StorageManager& storage, SdLogger& logger, uint32_t bootCount);
    void loop(StorageManager& storage, SdLogger& logger);

    // Sensor & Tank actions
    bool performWaterMeasurement(StorageManager& storage, SdLogger& logger, bool evaluateAutoAfter);
    bool captureEmptyTankReference(SdLogger& logger, double& outDistanceCm, String& outErrCode, String& outErrMsg);

    // Config updates (validated & persisted)
    bool updateTankConfiguration(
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
    );

    bool updateMedicineConfiguration(
        StorageManager& storage,
        SdLogger& logger,
        double dosageMlPerLiter,
        double capacityMl,
        bool hasCurrentQuantity,
        double currentQuantityMl,
        String& outErrCode,
        String& outErrMsg
    );

    bool applyMedicineRefill(
        StorageManager& storage,
        SdLogger& logger,
        double addedMl,
        String& outErrCode,
        String& outErrMsg
    );

    bool startManualPumpTest(
        StorageManager& storage,
        SdLogger& logger,
        int durationSec,
        String& outErrCode,
        String& outErrMsg
    );

    bool savePumpCalibration(
        StorageManager& storage,
        SdLogger& logger,
        int durationSec,
        double measuredMl,
        String& outErrCode,
        String& outErrMsg
    );

    bool setAutoDosing(
        StorageManager& storage,
        SdLogger& logger,
        bool enabled,
        bool hasInterval,
        int intervalMinutes,
        String& outErrCode,
        String& outErrMsg
    );

    bool updateWifiRouterConfig(
        StorageManager& storage,
        SdLogger& logger,
        const String& ssid,
        const String& password,
        String& outErrCode,
        String& outErrMsg
    );

    bool resetDosingCycle(StorageManager& storage, SdLogger& logger);

    // Safety & state inspection
    bool checkAutoDosingPrerequisites(String& outBlockingCode, String& outBlockingReason) const;
    String getMedicineStockStatus() const;
    String getDeviceOperationalState() const;
    String getDosingOperationalState() const;

    const TankConfiguration& tank() const { return tank_; }
    const MedicineConfiguration& medicine() const { return medicine_; }
    const PumpCalibrationData& calibration() const { return calibration_; }
    const AutoDosingConfiguration& autoConfig() const { return autoCfg_; }
    const DosingCycleState& cycle() const { return cycle_; }
    const WifiRouterConfig& wifiConfig() const { return wifiCfg_; }
    const LiveSensorReading& liveSensor() const { return liveSensor_; }
    const ActiveSystemError& activeError() const { return activeError_; }
    const PumpRuntimeState& pumpState() const { return pumpState_; }
    uint32_t bootCount() const { return bootCount_; }

private:
    TankConfiguration tank_;
    MedicineConfiguration medicine_;
    PumpCalibrationData calibration_;
    AutoDosingConfiguration autoCfg_;
    DosingCycleState cycle_;
    WifiRouterConfig wifiCfg_;
    LiveSensorReading liveSensor_;
    ActiveSystemError activeError_;
    PumpRuntimeState pumpState_;

    uint32_t bootCount_ = 1;
    unsigned long lastAutoTickMs_ = 0;

    void setPumpHardware(bool on);
    void updateErrorLed();
    void raiseError(SdLogger& logger, const String& code, const String& message, bool blocking);
    void clearSensorErrors();
    void clearMedicineErrors();
    void evaluateAutomaticDosing(StorageManager& storage, SdLogger& logger);
    bool isFloatSwitchBlocking() const;
};

#endif // DOSING_CONTROLLER_H
