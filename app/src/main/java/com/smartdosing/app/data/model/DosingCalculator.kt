package com.smartdosing.app.data.model

import kotlin.math.max

enum class DosingDecisionStatus(val label: String) {
    READY_TO_DOSE("Dosing Required"),
    NO_ACTION_REQUIRED("Target Dose Already Satisfied"),
    REJECTED_INVALID_SENSOR("Blocked: Invalid Sensor Reading"),
    REJECTED_UNCALIBRATED("Blocked: Pump Calibration Missing"),
    REJECTED_INSUFFICIENT_MEDICINE("Blocked: Insufficient Medicine Stock"),
    REJECTED_EXCEEDS_MAX_DURATION("Blocked: Exceeds Max Pump Duration")
}

data class DosingEvaluationResult(
    val waterVolumeLiters: Double,
    val dosageMlPerLiter: Double,
    val totalRequiredMedicineMl: Double,
    val alreadyDispensedThisCycleMl: Double,
    val additionalMedicineRequiredMl: Double,
    val pumpFlowRateMlPerSec: Double,
    val estimatedPumpDurationSeconds: Double,
    val decisionStatus: DosingDecisionStatus,
    val rejectionReason: String?,
    val nextMeasurementIntervalMinutes: Int
)

object DosingCalculator {

    private const val MIN_DOSING_EPSILON_ML = 1.0

    fun evaluateDosingPlan(
        waterResult: WaterCalculationResult,
        dosageMlPerLiter: Double,
        flowRateMlPerSec: Double,
        calibrationStatus: PumpCalibrationStatus,
        currentMedicineMl: Double,
        dispensedThisCycleMl: Double,
        maxPumpDurationSec: Int,
        fullTankIntervalHours: Int,
        partialTankIntervalMinutes: Int,
        sensorHealthy: Boolean
    ): DosingEvaluationResult {
        val totalRequired = max(0.0, waterResult.waterVolumeLiters * max(0.0, dosageMlPerLiter))
        // If water decreases, required medicine drops below already-dispensed -> never dispense negative!
        val additionalRequired = max(0.0, totalRequired - max(0.0, dispensedThisCycleMl))
        val estimatedDuration = if (flowRateMlPerSec > 0.0) {
            additionalRequired / flowRateMlPerSec
        } else {
            0.0
        }
        val nextIntervalMin = if (waterResult.isTankFull) {
            max(1, fullTankIntervalHours) * 60
        } else {
            max(1, partialTankIntervalMinutes)
        }

        if (!waterResult.isValid || !sensorHealthy) {
            return DosingEvaluationResult(
                waterVolumeLiters = waterResult.waterVolumeLiters,
                dosageMlPerLiter = dosageMlPerLiter,
                totalRequiredMedicineMl = totalRequired,
                alreadyDispensedThisCycleMl = dispensedThisCycleMl,
                additionalMedicineRequiredMl = additionalRequired,
                pumpFlowRateMlPerSec = flowRateMlPerSec,
                estimatedPumpDurationSeconds = estimatedDuration,
                decisionStatus = DosingDecisionStatus.REJECTED_INVALID_SENSOR,
                rejectionReason = waterResult.validationIssue?.message
                    ?: "Ultrasonic sensor reported a fault. Automatic dosing is blocked.",
                nextMeasurementIntervalMinutes = nextIntervalMin
            )
        }

        if (calibrationStatus == PumpCalibrationStatus.UNCALIBRATED || flowRateMlPerSec <= 0.0) {
            return DosingEvaluationResult(
                waterVolumeLiters = waterResult.waterVolumeLiters,
                dosageMlPerLiter = dosageMlPerLiter,
                totalRequiredMedicineMl = totalRequired,
                alreadyDispensedThisCycleMl = dispensedThisCycleMl,
                additionalMedicineRequiredMl = additionalRequired,
                pumpFlowRateMlPerSec = flowRateMlPerSec,
                estimatedPumpDurationSeconds = 0.0,
                decisionStatus = DosingDecisionStatus.REJECTED_UNCALIBRATED,
                rejectionReason = "Pump flow rate is not calibrated. Complete Pump Calibration before dosing.",
                nextMeasurementIntervalMinutes = nextIntervalMin
            )
        }

        if (additionalRequired < MIN_DOSING_EPSILON_ML) {
            return DosingEvaluationResult(
                waterVolumeLiters = waterResult.waterVolumeLiters,
                dosageMlPerLiter = dosageMlPerLiter,
                totalRequiredMedicineMl = totalRequired,
                alreadyDispensedThisCycleMl = dispensedThisCycleMl,
                additionalMedicineRequiredMl = 0.0,
                pumpFlowRateMlPerSec = flowRateMlPerSec,
                estimatedPumpDurationSeconds = 0.0,
                decisionStatus = DosingDecisionStatus.NO_ACTION_REQUIRED,
                rejectionReason = null,
                nextMeasurementIntervalMinutes = nextIntervalMin
            )
        }

        if (currentMedicineMl <= 0.0 || currentMedicineMl + 0.01 < additionalRequired) {
            return DosingEvaluationResult(
                waterVolumeLiters = waterResult.waterVolumeLiters,
                dosageMlPerLiter = dosageMlPerLiter,
                totalRequiredMedicineMl = totalRequired,
                alreadyDispensedThisCycleMl = dispensedThisCycleMl,
                additionalMedicineRequiredMl = additionalRequired,
                pumpFlowRateMlPerSec = flowRateMlPerSec,
                estimatedPumpDurationSeconds = estimatedDuration,
                decisionStatus = DosingDecisionStatus.REJECTED_INSUFFICIENT_MEDICINE,
                rejectionReason = if (currentMedicineMl <= 0.0) {
                    "Medicine container is empty (0 ml). Refill container to resume dosing."
                } else {
                    "Required %.0f ml exceeds available %.0f ml in container.".format(
                        additionalRequired,
                        currentMedicineMl
                    )
                },
                nextMeasurementIntervalMinutes = nextIntervalMin
            )
        }

        if (estimatedDuration > maxPumpDurationSec.toDouble()) {
            return DosingEvaluationResult(
                waterVolumeLiters = waterResult.waterVolumeLiters,
                dosageMlPerLiter = dosageMlPerLiter,
                totalRequiredMedicineMl = totalRequired,
                alreadyDispensedThisCycleMl = dispensedThisCycleMl,
                additionalMedicineRequiredMl = additionalRequired,
                pumpFlowRateMlPerSec = flowRateMlPerSec,
                estimatedPumpDurationSeconds = estimatedDuration,
                decisionStatus = DosingDecisionStatus.REJECTED_EXCEEDS_MAX_DURATION,
                rejectionReason = "Calculated pump runtime (%.1fs) exceeds configured maximum (%ds). Review dosage or safety limit.".format(
                    estimatedDuration,
                    maxPumpDurationSec
                ),
                nextMeasurementIntervalMinutes = nextIntervalMin
            )
        }

        return DosingEvaluationResult(
            waterVolumeLiters = waterResult.waterVolumeLiters,
            dosageMlPerLiter = dosageMlPerLiter,
            totalRequiredMedicineMl = totalRequired,
            alreadyDispensedThisCycleMl = dispensedThisCycleMl,
            additionalMedicineRequiredMl = additionalRequired,
            pumpFlowRateMlPerSec = flowRateMlPerSec,
            estimatedPumpDurationSeconds = estimatedDuration,
            decisionStatus = DosingDecisionStatus.READY_TO_DOSE,
            rejectionReason = null,
            nextMeasurementIntervalMinutes = nextIntervalMin
        )
    }

    fun calculateFlowRate(measuredMedicineMl: Double, testDurationSeconds: Int): Double {
        if (measuredMedicineMl <= 0.0 || testDurationSeconds <= 0) return 0.0
        return measuredMedicineMl / testDurationSeconds.toDouble()
    }
}
