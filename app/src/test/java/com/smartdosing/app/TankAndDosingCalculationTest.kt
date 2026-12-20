package com.smartdosing.app

import com.smartdosing.app.data.model.DosingCalculator
import com.smartdosing.app.data.model.DosingDecisionStatus
import com.smartdosing.app.data.model.PumpCalibrationStatus
import com.smartdosing.app.data.model.TankCalculations
import com.smartdosing.app.data.model.TankShape
import com.smartdosing.app.data.model.WaterValidationIssue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class TankAndDosingCalculationTest {

    @Test
    fun cylindricalTankCapacityAndVolumeMatchFormula() {
        val capacity = TankCalculations.calculateTankCapacityLiters(
            shape = TankShape.CYLINDRICAL,
            heightCm = 100.0,
            radiusCm = 50.0,
            sideLengthCm = 0.0
        )
        val expectedLiters = (PI * 50.0 * 50.0 * 100.0) / 1000.0
        assertEquals(expectedLiters, capacity, 0.01)

        val water = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.CYLINDRICAL,
            heightCm = 100.0,
            radiusCm = 50.0,
            sideLengthCm = 0.0,
            sensorRefDistanceCm = 110.0,
            measuredDistanceCm = 60.0, // depth = 50 cm (half tank)
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )
        assertTrue(water.isValid)
        assertEquals(50.0, water.waterDepthCm, 0.01)
        assertEquals(expectedLiters / 2.0, water.waterVolumeLiters, 0.01)
        assertEquals(50.0, water.fillPercentage, 0.1)
        assertFalse(water.isTankFull)
    }

    @Test
    fun squareTankFullDetectionAndValidationWork() {
        val water = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.SQUARE,
            heightCm = 100.0,
            radiusCm = 0.0,
            sideLengthCm = 100.0,
            sensorRefDistanceCm = 120.0,
            measuredDistanceCm = 22.0, // depth = 98 cm -> within 5 cm full tolerance!
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )
        assertTrue(water.isValid)
        assertTrue(water.isTankFull)
        assertEquals(980.0, water.waterVolumeLiters, 0.1)
    }

    @Test
    fun negativeWaterDepthAndMissingReadingsAreRejected() {
        val neg = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.SQUARE,
            heightCm = 100.0,
            radiusCm = 0.0,
            sideLengthCm = 100.0,
            sensorRefDistanceCm = 120.0,
            measuredDistanceCm = 135.0,
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )
        assertFalse(neg.isValid)
        assertEquals(WaterValidationIssue.NEGATIVE_WATER_DEPTH, neg.validationIssue)

        val missing = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.SQUARE,
            heightCm = 100.0,
            radiusCm = 0.0,
            sideLengthCm = 100.0,
            sensorRefDistanceCm = 120.0,
            measuredDistanceCm = null,
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )
        assertFalse(missing.isValid)
        assertEquals(WaterValidationIssue.MISSING_SENSOR_READING, missing.validationIssue)
    }

    @Test
    fun incrementalWaterAdditionAndWaterDecreaseFollowSection12() {
        // 500 L water, 10 ml/L = 5000 ml required. Already dispensed 2000 ml -> additional = 3000 ml.
        val water500 = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.SQUARE,
            heightCm = 100.0,
            radiusCm = 0.0,
            sideLengthCm = 100.0,
            sensorRefDistanceCm = 120.0,
            measuredDistanceCm = 70.0, // depth = 50 cm = 500 L
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )
        val addEval = DosingCalculator.evaluateDosingPlan(
            waterResult = water500,
            dosageMlPerLiter = 10.0,
            flowRateMlPerSec = 100.0,
            calibrationStatus = PumpCalibrationStatus.CALIBRATED,
            currentMedicineMl = 8000.0,
            dispensedThisCycleMl = 2000.0,
            maxPumpDurationSec = 300,
            fullTankIntervalHours = 24,
            partialTankIntervalMinutes = 30,
            sensorHealthy = true
        )
        assertEquals(DosingDecisionStatus.READY_TO_DOSE, addEval.decisionStatus)
        assertEquals(3000.0, addEval.additionalMedicineRequiredMl, 0.1)
        assertEquals(30.0, addEval.estimatedPumpDurationSeconds, 0.1)

        // Now water decreases to 200 L while 5000 ml already dispensed -> MUST NOT reverse or dispense negative!
        val water200 = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.SQUARE,
            heightCm = 100.0,
            radiusCm = 0.0,
            sideLengthCm = 100.0,
            sensorRefDistanceCm = 120.0,
            measuredDistanceCm = 100.0, // depth = 20 cm = 200 L
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )
        val decEval = DosingCalculator.evaluateDosingPlan(
            waterResult = water200,
            dosageMlPerLiter = 10.0,
            flowRateMlPerSec = 100.0,
            calibrationStatus = PumpCalibrationStatus.CALIBRATED,
            currentMedicineMl = 5000.0,
            dispensedThisCycleMl = 5000.0,
            maxPumpDurationSec = 300,
            fullTankIntervalHours = 24,
            partialTankIntervalMinutes = 30,
            sensorHealthy = true
        )
        assertEquals(DosingDecisionStatus.NO_ACTION_REQUIRED, decEval.decisionStatus)
        assertEquals(0.0, decEval.additionalMedicineRequiredMl, 0.01)
    }

    @Test
    fun dosingBlockedWhenUncalibratedOrInsufficientMedicine() {
        val water = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.SQUARE,
            heightCm = 100.0,
            radiusCm = 0.0,
            sideLengthCm = 100.0,
            sensorRefDistanceCm = 120.0,
            measuredDistanceCm = 70.0,
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )

        val uncalibrated = DosingCalculator.evaluateDosingPlan(
            waterResult = water,
            dosageMlPerLiter = 10.0,
            flowRateMlPerSec = 0.0,
            calibrationStatus = PumpCalibrationStatus.UNCALIBRATED,
            currentMedicineMl = 8000.0,
            dispensedThisCycleMl = 0.0,
            maxPumpDurationSec = 300,
            fullTankIntervalHours = 24,
            partialTankIntervalMinutes = 30,
            sensorHealthy = true
        )
        assertEquals(DosingDecisionStatus.REJECTED_UNCALIBRATED, uncalibrated.decisionStatus)

        val lowMed = DosingCalculator.evaluateDosingPlan(
            waterResult = water,
            dosageMlPerLiter = 10.0,
            flowRateMlPerSec = 50.0,
            calibrationStatus = PumpCalibrationStatus.CALIBRATED,
            currentMedicineMl = 400.0,
            dispensedThisCycleMl = 0.0,
            maxPumpDurationSec = 300,
            fullTankIntervalHours = 24,
            partialTankIntervalMinutes = 30,
            sensorHealthy = true
        )
        assertEquals(DosingDecisionStatus.REJECTED_INSUFFICIENT_MEDICINE, lowMed.decisionStatus)
    }
}
