#ifndef SENSOR_AND_TANK_H
#define SENSOR_AND_TANK_H

#include <Arduino.h>
#include "DeviceModels.h"

namespace SensorAndTank {
    void initPins();

    double calculateTankCapacityLiters(
        TankShapeType shape,
        double heightCm,
        double radiusCm,
        double sideLengthCm
    );

    bool measureFilteredDistanceCm(
        double& outDistanceCm,
        bool& outSensorConnected,
        String& outErrorCode,
        String& outErrorMsg
    );

    bool evaluateWaterReading(
        const TankConfiguration& tank,
        double rawDistanceCm,
        double& outDepthCm,
        double& outVolumeLiters,
        String& outErrorCode,
        String& outErrorMsg
    );
}

#endif // SENSOR_AND_TANK_H
