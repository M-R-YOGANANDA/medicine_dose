#ifndef STORAGE_MANAGER_H
#define STORAGE_MANAGER_H

#include <Arduino.h>
#include "DeviceModels.h"

class StorageManager {
public:
    bool begin();

    bool loadAll(
        TankConfiguration& tank,
        MedicineConfiguration& medicine,
        PumpCalibrationData& calibration,
        AutoDosingConfiguration& autoCfg,
        DosingCycleState& cycle,
        WifiRouterConfig& wifiCfg,
        uint32_t& outBootCount,
        String& outCorruptWarning
    );

    bool saveConfig(
        const TankConfiguration& tank,
        const MedicineConfiguration& medicine,
        const PumpCalibrationData& calibration,
        const AutoDosingConfiguration& autoCfg,
        const WifiRouterConfig& wifiCfg
    );

    bool saveCycleState(const DosingCycleState& cycle);

private:
    bool fsReady_ = false;
    bool atomicWriteFile(const char* finalPath, const char* tempPath, const String& content);
};

#endif // STORAGE_MANAGER_H
