package com.smartdosing.app.data.model

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

data class WaterCalculationResult(
    val rawDistanceCm: Double?,
    val referenceDistanceCm: Double,
    val waterDepthCm: Double,
    val waterVolumeLiters: Double,
    val tankCapacityLiters: Double,
    val fillPercentage: Double,
    val isTankFull: Boolean,
    val isValid: Boolean,
    val validationIssue: WaterValidationIssue? = null
)

enum class WaterValidationIssue(val message: String) {
    MISSING_SENSOR_READING("Ultrasonic sensor reading is missing or unavailable."),
    OUT_OF_SENSOR_RANGE("Ultrasonic distance is outside configured min/max sensor range."),
    NEGATIVE_WATER_DEPTH("Measured distance exceeds sensor-to-bottom reference (negative water depth)."),
    DEPTH_EXCEEDS_TANK_HEIGHT("Calculated water depth exceeds configured internal tank height."),
    INVALID_TANK_CONFIGURATION("Tank dimensions are incomplete or invalid.")
}

object TankCalculations {

    fun cmToMeters(cm: Double): Double = cm / 100.0

    fun metersToCm(meters: Double): Double = meters * 100.0

    fun formatLength(cm: Double, unit: LengthUnit): String {
        return when (unit) {
            LengthUnit.CENTIMETERS -> "%.1f cm".format(cm)
            LengthUnit.METERS -> "%.2f m".format(cmToMeters(cm))
        }
    }

    /**
     * Cylindrical tank capacity in litres = pi * r^2 * h / 1000.
     * Square tank capacity in litres = side^2 * h / 1000.
     */
    fun calculateTankCapacityLiters(
        shape: TankShape,
        heightCm: Double,
        radiusCm: Double,
        sideLengthCm: Double
    ): Double {
        if (heightCm <= 0.0) return 0.0
        val volumeCm3 = when (shape) {
            TankShape.CYLINDRICAL -> {
                if (radiusCm <= 0.0) return 0.0
                PI * radiusCm * radiusCm * heightCm
            }
            TankShape.SQUARE -> {
                if (sideLengthCm <= 0.0) return 0.0
                sideLengthCm * sideLengthCm * heightCm
            }
        }
        return volumeCm3 / 1000.0
    }

    /**
     * Independently verifies water depth and volume using Section 11 formulas:
     * Water depth = D - d
     * Cylindrical volume = pi * r^2 * water depth
     * Square volume = side^2 * water depth
     */
    fun calculateWaterMeasurement(
        shape: TankShape,
        heightCm: Double,
        radiusCm: Double,
        sideLengthCm: Double,
        sensorRefDistanceCm: Double,
        measuredDistanceCm: Double?,
        minValidDistanceCm: Double,
        maxValidDistanceCm: Double,
        fullTankToleranceCm: Double
    ): WaterCalculationResult {
        val capacityLiters = calculateTankCapacityLiters(shape, heightCm, radiusCm, sideLengthCm)
        if (capacityLiters <= 0.0 || sensorRefDistanceCm <= 0.0) {
            return WaterCalculationResult(
                rawDistanceCm = measuredDistanceCm,
                referenceDistanceCm = sensorRefDistanceCm,
                waterDepthCm = 0.0,
                waterVolumeLiters = 0.0,
                tankCapacityLiters = capacityLiters,
                fillPercentage = 0.0,
                isTankFull = false,
                isValid = false,
                validationIssue = WaterValidationIssue.INVALID_TANK_CONFIGURATION
            )
        }

        if (measuredDistanceCm == null || measuredDistanceCm.isNaN() || measuredDistanceCm.isInfinite()) {
            return WaterCalculationResult(
                rawDistanceCm = null,
                referenceDistanceCm = sensorRefDistanceCm,
                waterDepthCm = 0.0,
                waterVolumeLiters = 0.0,
                tankCapacityLiters = capacityLiters,
                fillPercentage = 0.0,
                isTankFull = false,
                isValid = false,
                validationIssue = WaterValidationIssue.MISSING_SENSOR_READING
            )
        }

        if (measuredDistanceCm < minValidDistanceCm || measuredDistanceCm > maxValidDistanceCm) {
            return WaterCalculationResult(
                rawDistanceCm = measuredDistanceCm,
                referenceDistanceCm = sensorRefDistanceCm,
                waterDepthCm = 0.0,
                waterVolumeLiters = 0.0,
                tankCapacityLiters = capacityLiters,
                fillPercentage = 0.0,
                isTankFull = false,
                isValid = false,
                validationIssue = WaterValidationIssue.OUT_OF_SENSOR_RANGE
            )
        }

        val waterDepthCm = sensorRefDistanceCm - measuredDistanceCm
        if (waterDepthCm < -0.1) {
            return WaterCalculationResult(
                rawDistanceCm = measuredDistanceCm,
                referenceDistanceCm = sensorRefDistanceCm,
                waterDepthCm = waterDepthCm,
                waterVolumeLiters = 0.0,
                tankCapacityLiters = capacityLiters,
                fillPercentage = 0.0,
                isTankFull = false,
                isValid = false,
                validationIssue = WaterValidationIssue.NEGATIVE_WATER_DEPTH
            )
        }

        val normalizedDepthCm = max(0.0, waterDepthCm)
        if (normalizedDepthCm > heightCm + 0.5) {
            return WaterCalculationResult(
                rawDistanceCm = measuredDistanceCm,
                referenceDistanceCm = sensorRefDistanceCm,
                waterDepthCm = normalizedDepthCm,
                waterVolumeLiters = 0.0,
                tankCapacityLiters = capacityLiters,
                fillPercentage = 100.0,
                isTankFull = false,
                isValid = false,
                validationIssue = WaterValidationIssue.DEPTH_EXCEEDS_TANK_HEIGHT
            )
        }

        val clampedDepthCm = min(normalizedDepthCm, heightCm)
        val waterVolumeLiters = calculateTankCapacityLiters(
            shape = shape,
            heightCm = clampedDepthCm,
            radiusCm = radiusCm,
            sideLengthCm = sideLengthCm
        )
        val fillPercentage = ((clampedDepthCm / heightCm) * 100.0).coerceIn(0.0, 100.0)
        val isFull = (heightCm - clampedDepthCm) <= max(0.0, fullTankToleranceCm)

        return WaterCalculationResult(
            rawDistanceCm = measuredDistanceCm,
            referenceDistanceCm = sensorRefDistanceCm,
            waterDepthCm = clampedDepthCm,
            waterVolumeLiters = waterVolumeLiters,
            tankCapacityLiters = capacityLiters,
            fillPercentage = fillPercentage,
            isTankFull = isFull,
            isValid = true,
            validationIssue = null
        )
    }
}
