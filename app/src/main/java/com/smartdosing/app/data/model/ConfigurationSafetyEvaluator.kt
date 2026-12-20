package com.smartdosing.app.data.model

enum class ConfigItemState(val label: String) {
    COMPLETED("Completed"),
    MISSING("Missing"),
    INVALID("Invalid"),
    UNVERIFIED("Unverified")
}

enum class ConfigShortcutTarget {
    CONNECTION,
    TANK,
    SENSOR,
    MEDICINE,
    PUMP_CALIBRATION,
    AUTO_DOSING
}

data class ConfigurationCheckItem(
    val id: String,
    val title: String,
    val state: ConfigItemState,
    val detail: String,
    val shortcut: ConfigShortcutTarget
)

data class ConfigurationSafetyReport(
    val isReadyForAutoDosing: Boolean,
    val completedCount: Int,
    val totalCount: Int,
    val blockingReasons: List<String>,
    val items: List<ConfigurationCheckItem>
)

/**
 * Evaluates all 11 mandatory safety prerequisites from Section 9 before allowing
 * automatic medicine dosing or declaring configuration complete.
 */
object ConfigurationSafetyEvaluator {

    fun evaluate(
        isConnectedAndAuthenticated: Boolean,
        hasFreshStatus: Boolean,
        isStatusValid: Boolean,
        tankShape: TankShape?,
        tankHeightCm: Double?,
        tankRadiusCm: Double?,
        tankSideLengthCm: Double?,
        sensorReferenceCm: Double?,
        sensorReferenceVerified: Boolean,
        sensorConnected: Boolean?,
        rawSensorDistanceCm: Double?,
        waterCalculation: WaterCalculationResult?,
        dosageMlPerLiter: Double?,
        medicineCapacityMl: Double?,
        medicineRemainingMl: Double?,
        pumpFlowRateMlPerSec: Double?,
        pumpCalibrationStatus: PumpCalibrationStatus,
        activeCriticalErrorCount: Int,
        configSynchronizedAndReadBackVerified: Boolean
    ): ConfigurationSafetyReport {
        val items = mutableListOf<ConfigurationCheckItem>()

        // 1. Device connected & authenticated
        items += ConfigurationCheckItem(
            id = "device_conn",
            title = "ESP8266 Connected & Authenticated",
            state = if (isConnectedAndAuthenticated) ConfigItemState.COMPLETED else ConfigItemState.MISSING,
            detail = if (isConnectedAndAuthenticated) "HTTP Basic Auth session verified."
            else "Connect to ESP8266 and authenticate before modifying or enabling dosing.",
            shortcut = ConfigShortcutTarget.CONNECTION
        )

        // 2. Tank shape configured
        items += ConfigurationCheckItem(
            id = "tank_shape",
            title = "Tank Shape Configured",
            state = if (tankShape != null) ConfigItemState.COMPLETED else ConfigItemState.MISSING,
            detail = tankShape?.displayName ?: "Select Cylindrical or Square tank.",
            shortcut = ConfigShortcutTarget.TANK
        )

        // 3. Tank dimensions valid
        val dimValidation = Validators.validateTankDimensions(tankShape, tankHeightCm, tankRadiusCm, tankSideLengthCm)
        items += ConfigurationCheckItem(
            id = "tank_dims",
            title = "Tank Dimensions Valid",
            state = when {
                tankHeightCm == null || (tankShape == TankShape.CYLINDRICAL && tankRadiusCm == null) ||
                    (tankShape == TankShape.SQUARE && tankSideLengthCm == null) -> ConfigItemState.MISSING
                dimValidation.isValid -> ConfigItemState.COMPLETED
                else -> ConfigItemState.INVALID
            },
            detail = if (dimValidation.isValid) {
                "Height: %.1f cm".format(tankHeightCm)
            } else {
                dimValidation.errorMessage ?: "Tank dimensions incomplete."
            },
            shortcut = ConfigShortcutTarget.TANK
        )

        // 4. Sensor reference distance configured and verified
        val refValidation = Validators.validateSensorReferenceDistance(sensorReferenceCm, tankHeightCm)
        items += ConfigurationCheckItem(
            id = "sensor_ref",
            title = "Sensor Reference Distance Verified",
            state = when {
                sensorReferenceCm == null -> ConfigItemState.MISSING
                !refValidation.isValid -> ConfigItemState.INVALID
                !sensorReferenceVerified -> ConfigItemState.UNVERIFIED
                else -> ConfigItemState.COMPLETED
            },
            detail = when {
                sensorReferenceCm == null -> "Measure empty tank or verify manual sensor-to-bottom distance."
                !refValidation.isValid -> refValidation.errorMessage ?: "Reference distance invalid."
                !sensorReferenceVerified -> "Reference %.1f cm not yet verified on ESP8266.".format(sensorReferenceCm)
                else -> "Verified at %.1f cm".format(sensorReferenceCm)
            },
            shortcut = ConfigShortcutTarget.SENSOR
        )

        // 5. Sensor reading valid
        val sensorState = when {
            !isConnectedAndAuthenticated || !hasFreshStatus -> ConfigItemState.UNVERIFIED
            sensorConnected == false || rawSensorDistanceCm == null -> ConfigItemState.MISSING
            waterCalculation == null || !waterCalculation.isValid -> ConfigItemState.INVALID
            else -> ConfigItemState.COMPLETED
        }
        items += ConfigurationCheckItem(
            id = "sensor_reading",
            title = "Live Sensor Reading Valid",
            state = sensorState,
            detail = when (sensorState) {
                ConfigItemState.COMPLETED -> "Distance %.1f cm (Depth %.1f cm)".format(
                    rawSensorDistanceCm,
                    waterCalculation?.waterDepthCm ?: 0.0
                )
                ConfigItemState.UNVERIFIED -> "Connect to ESP8266 to verify sensor reading."
                ConfigItemState.MISSING -> "Sensor unavailable or not reporting distance."
                ConfigItemState.INVALID -> waterCalculation?.validationIssue?.message ?: "Invalid ultrasonic reading."
            },
            shortcut = ConfigShortcutTarget.SENSOR
        )

        // 6. Medicine dosage configured
        val dosageValid = dosageMlPerLiter != null && dosageMlPerLiter > 0.0
        items += ConfigurationCheckItem(
            id = "med_dosage",
            title = "Medicine Dosage Configured",
            state = when {
                dosageMlPerLiter == null -> ConfigItemState.MISSING
                dosageValid -> ConfigItemState.COMPLETED
                else -> ConfigItemState.INVALID
            },
            detail = if (dosageValid) "%.2f ml/L".format(dosageMlPerLiter) else "Configure required dosage (ml/L).",
            shortcut = ConfigShortcutTarget.MEDICINE
        )

        // 7. Medicine stock available
        val stockState = when {
            medicineCapacityMl == null || medicineRemainingMl == null -> ConfigItemState.MISSING
            medicineCapacityMl <= 0.0 -> ConfigItemState.INVALID
            medicineRemainingMl <= 0.0 -> ConfigItemState.INVALID
            else -> ConfigItemState.COMPLETED
        }
        items += ConfigurationCheckItem(
            id = "med_stock",
            title = "Medicine Stock Available",
            state = stockState,
            detail = when (stockState) {
                ConfigItemState.COMPLETED -> "Est. %.0f ml / %.0f ml capacity".format(medicineRemainingMl, medicineCapacityMl)
                ConfigItemState.MISSING -> "Medicine storage capacity/quantity not configured on device."
                ConfigItemState.INVALID -> "Medicine stock exhausted or capacity invalid. Refill required."
                ConfigItemState.UNVERIFIED -> "Unverified medicine stock."
            },
            shortcut = ConfigShortcutTarget.MEDICINE
        )

        // 8. Pump calibration completed & verified
        val calState = when {
            pumpCalibrationStatus == PumpCalibrationStatus.CALIBRATED &&
                (pumpFlowRateMlPerSec ?: 0.0) > 0.0 -> ConfigItemState.COMPLETED
            pumpCalibrationStatus == PumpCalibrationStatus.UNVERIFIED -> ConfigItemState.UNVERIFIED
            else -> ConfigItemState.MISSING
        }
        items += ConfigurationCheckItem(
            id = "pump_cal",
            title = "Pump Calibration Completed & Verified",
            state = calState,
            detail = if (calState == ConfigItemState.COMPLETED) {
                "Est. flow rate %.2f ml/s".format(pumpFlowRateMlPerSec)
            } else {
                "Run timed pump test and verify calculated flow rate on ESP8266."
            },
            shortcut = ConfigShortcutTarget.PUMP_CALIBRATION
        )

        // 9. Required hardware status available
        items += ConfigurationCheckItem(
            id = "hw_status",
            title = "Hardware Status Valid & Fresh",
            state = if (isConnectedAndAuthenticated && hasFreshStatus && isStatusValid) {
                ConfigItemState.COMPLETED
            } else {
                ConfigItemState.UNVERIFIED
            },
            detail = if (isConnectedAndAuthenticated && hasFreshStatus && isStatusValid) {
                "Live ESP8266 telemetry verified."
            } else {
                "Fresh verified status response required from ESP8266."
            },
            shortcut = ConfigShortcutTarget.CONNECTION
        )

        // 10. No active critical device error
        items += ConfigurationCheckItem(
            id = "no_errors",
            title = "No Active Critical Device Errors",
            state = if (activeCriticalErrorCount == 0) ConfigItemState.COMPLETED else ConfigItemState.INVALID,
            detail = if (activeCriticalErrorCount == 0) "No critical hardware errors reported."
            else "$activeCriticalErrorCount active critical device error(s) must be resolved.",
            shortcut = ConfigShortcutTarget.CONNECTION
        )

        // 11. Device configuration read-back verified
        items += ConfigurationCheckItem(
            id = "readback_verified",
            title = "Device Configuration Saved & Verified",
            state = if (configSynchronizedAndReadBackVerified) ConfigItemState.COMPLETED else ConfigItemState.UNVERIFIED,
            detail = if (configSynchronizedAndReadBackVerified) {
                "ESP8266 configuration read back and matched."
            } else {
                "Save and verify configuration read-back from ESP8266."
            },
            shortcut = ConfigShortcutTarget.AUTO_DOSING
        )

        val blocking = items.filter { it.state != ConfigItemState.COMPLETED }.map { "${it.title}: ${it.detail}" }
        return ConfigurationSafetyReport(
            isReadyForAutoDosing = blocking.isEmpty(),
            completedCount = items.count { it.state == ConfigItemState.COMPLETED },
            totalCount = items.size,
            blockingReasons = blocking,
            items = items
        )
    }
}
