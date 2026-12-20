#include "SensorAndTank.h"
#include "ConfigPinMap.h"
#include <math.h>

void SensorAndTank::initPins() {
    pinMode(PIN_ULTRASONIC_TRIG, OUTPUT);
    digitalWrite(PIN_ULTRASONIC_TRIG, LOW);
    pinMode(PIN_ULTRASONIC_ECHO, INPUT);
}

double SensorAndTank::calculateTankCapacityLiters(
    TankShapeType shape,
    double heightCm,
    double radiusCm,
    double sideLengthCm
) {
    if (heightCm <= 0.0) return 0.0;
    double volumeCm3 = 0.0;
    if (shape == TANK_SHAPE_CYLINDRICAL) {
        if (radiusCm <= 0.0) return 0.0;
        volumeCm3 = PI * radiusCm * radiusCm * heightCm;
    } else if (shape == TANK_SHAPE_SQUARE) {
        if (sideLengthCm <= 0.0) return 0.0;
        volumeCm3 = sideLengthCm * sideLengthCm * heightCm;
    }
    return volumeCm3 / 1000.0;
}

static void sortDoubles(double* arr, int n) {
    for (int i = 0; i < n - 1; i++) {
        for (int j = i + 1; j < n; j++) {
            if (arr[j] < arr[i]) {
                double tmp = arr[i];
                arr[i] = arr[j];
                arr[j] = tmp;
            }
        }
    }
}

bool SensorAndTank::measureFilteredDistanceCm(
    double& outDistanceCm,
    bool& outSensorConnected,
    String& outErrorCode,
    String& outErrorMsg
) {
    double samples[ULTRASONIC_SAMPLE_COUNT];
    int validCount = 0;
    int timeoutCount = 0;

    for (int i = 0; i < ULTRASONIC_SAMPLE_COUNT; i++) {
        digitalWrite(PIN_ULTRASONIC_TRIG, LOW);
        delayMicroseconds(4);
        digitalWrite(PIN_ULTRASONIC_TRIG, HIGH);
        delayMicroseconds(12);
        digitalWrite(PIN_ULTRASONIC_TRIG, LOW);

        unsigned long durationUs = pulseIn(PIN_ULTRASONIC_ECHO, HIGH, ULTRASONIC_PING_TIMEOUT_US);
        if (durationUs == 0) {
            timeoutCount++;
        } else {
            double distCm = ((double)durationUs * 0.0343) / 2.0;
            if (distCm >= ULTRASONIC_MIN_VALID_CM && distCm <= ULTRASONIC_MAX_VALID_CM) {
                samples[validCount++] = distCm;
            }
        }
        delay(35);
        yield();
    }

    if (timeoutCount == ULTRASONIC_SAMPLE_COUNT) {
        outSensorConnected = false;
        outErrorCode = "SENSOR_NOT_CONNECTED";
        outErrorMsg = "JSN-SR04T ultrasonic sensor echo timeout on all pings.";
        return false;
    }

    outSensorConnected = true;

    if (validCount < 3) {
        outErrorCode = "SENSOR_TIMEOUT";
        outErrorMsg = "Insufficient valid ultrasonic echoes (" + String(validCount) + "/5).";
        return false;
    }

    sortDoubles(samples, validCount);
    double spread = samples[validCount - 1] - samples[0];
    if (spread > ULTRASONIC_MAX_SPREAD_CM) {
        // Still inspect inner 3 trimmed readings if 5 samples exist
        if (validCount >= 4 && (samples[validCount - 2] - samples[1]) <= ULTRASONIC_MAX_SPREAD_CM) {
            outDistanceCm = samples[validCount / 2];
            outErrorCode = "";
            outErrorMsg = "";
            return true;
        }
        outErrorCode = "SENSOR_INVALID_READING";
        outErrorMsg = "Unstable ultrasonic readings (spread " + String(spread, 1) + " cm).";
        return false;
    }

    outDistanceCm = samples[validCount / 2];
    outErrorCode = "";
    outErrorMsg = "";
    return true;
}

bool SensorAndTank::evaluateWaterReading(
    const TankConfiguration& tank,
    double rawDistanceCm,
    double& outDepthCm,
    double& outVolumeLiters,
    String& outErrorCode,
    String& outErrorMsg
) {
    if (!tank.configured || tank.heightCm <= 0.0 || tank.referenceDistanceCm <= 0.0) {
        outErrorCode = "TANK_NOT_CONFIGURED";
        outErrorMsg = "Tank dimensions and reference distance are not configured.";
        return false;
    }
    if (!tank.referenceVerified) {
        outErrorCode = "CONFIGURATION_INVALID";
        outErrorMsg = "Sensor reference distance has not been verified.";
        return false;
    }

    double depth = tank.referenceDistanceCm - rawDistanceCm;
    if (depth < -0.5) {
        outErrorCode = "SENSOR_INVALID_READING";
        outErrorMsg = "Measured distance (" + String(rawDistanceCm, 1) +
                      " cm) exceeds reference (" + String(tank.referenceDistanceCm, 1) + " cm).";
        return false;
    }
    if (depth < 0.0) depth = 0.0;

    if (depth > tank.heightCm + 1.0) {
        outErrorCode = "SENSOR_INVALID_READING";
        outErrorMsg = "Computed water depth (" + String(depth, 1) +
                      " cm) exceeds tank height (" + String(tank.heightCm, 1) + " cm).";
        return false;
    }
    if (depth > tank.heightCm) depth = tank.heightCm;

    double volL = calculateTankCapacityLiters(tank.shape, depth, tank.radiusCm, tank.sideLengthCm);
    if (volL > tank.capacityLiters) volL = tank.capacityLiters;
    if (volL < 0.0) volL = 0.0;

    outDepthCm = depth;
    outVolumeLiters = volL;
    outErrorCode = "";
    outErrorMsg = "";
    return true;
}
