package com.smartdosing.app.device.repository

import com.smartdosing.app.data.local.db.ConfirmedAutoDosingConfigDao
import com.smartdosing.app.data.local.db.ConfirmedAutoDosingConfigEntity
import com.smartdosing.app.data.local.db.ConfirmedMedicineConfigDao
import com.smartdosing.app.data.local.db.ConfirmedMedicineConfigEntity
import com.smartdosing.app.data.local.db.ConfirmedPumpCalibrationDao
import com.smartdosing.app.data.local.db.ConfirmedPumpCalibrationEntity
import com.smartdosing.app.data.local.db.ConfirmedTankConfigDao
import com.smartdosing.app.data.local.db.ConfirmedTankConfigEntity
import com.smartdosing.app.data.local.db.PendingLocalSettingsDao
import com.smartdosing.app.data.local.db.PendingLocalSettingsEntity
import com.smartdosing.app.data.local.db.SynchronizationRecordDao
import com.smartdosing.app.data.local.db.SynchronizationRecordEntity
import com.smartdosing.app.data.model.ConfigurationSafetyEvaluator
import com.smartdosing.app.data.model.ConfigurationSafetyReport
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.DosingCalculator
import com.smartdosing.app.data.model.ErrorSeverity
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.NotificationCategory
import com.smartdosing.app.data.model.PumpCalibrationStatus
import com.smartdosing.app.data.model.SyncStatus
import com.smartdosing.app.data.model.TankCalculations
import com.smartdosing.app.data.model.TankShape
import com.smartdosing.app.data.model.Validators
import com.smartdosing.app.device.manager.DeviceConnectionManager
import com.smartdosing.app.device.network.CalibrationSaveRequest
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.network.EspPumpTestPayload
import com.smartdosing.app.device.network.EspReferencePayload
import com.smartdosing.app.device.network.MedicineUpdateRequest
import com.smartdosing.app.device.network.NetworkFailureType
import com.smartdosing.app.device.network.TankUpdateRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlin.math.abs

sealed class ConfigSyncOutcome {
    data class Verified(val message: String) : ConfigSyncOutcome()
    data class Failed(val reason: String, val preservedConfirmedValues: Boolean = true) : ConfigSyncOutcome()
}

/**
 * Manages ESP8266 configuration synchronization with mandatory read-back verification (Section 10).
 * Keeps last ESP8266-confirmed values strictly separate from unverified local edits.
 */
class DeviceConfigurationRepository(
    private val tankDao: ConfirmedTankConfigDao,
    private val medicineDao: ConfirmedMedicineConfigDao,
    private val calibrationDao: ConfirmedPumpCalibrationDao,
    private val autoDosingDao: ConfirmedAutoDosingConfigDao,
    private val pendingDao: PendingLocalSettingsDao,
    private val syncDao: SynchronizationRecordDao,
    private val connectionManager: DeviceConnectionManager,
    private val espRepository: Esp8266Repository,
    private val errorRepository: DeviceErrorRepository,
    private val logRepository: DeviceLogRepository
) {
    val confirmedTankFlow: Flow<ConfirmedTankConfigEntity?> = tankDao.observe()
    val confirmedMedicineFlow: Flow<ConfirmedMedicineConfigEntity?> = medicineDao.observe()
    val confirmedCalibrationFlow: Flow<ConfirmedPumpCalibrationEntity?> = calibrationDao.observe()
    val confirmedAutoDosingFlow: Flow<ConfirmedAutoDosingConfigEntity?> = autoDosingDao.observe()
    val pendingSettingsFlow: Flow<PendingLocalSettingsEntity?> = pendingDao.observe()
    val syncHistoryFlow: Flow<List<SynchronizationRecordEntity>> = syncDao.observeRecent()

    /**
     * Reads back confirmed device settings from /api/tank, /api/medicine, /api/pump-test, /api/auto.
     */
    suspend fun syncConfirmedConfigsFromDevice() {
        val endpoint = connectionManager.getSavedEndpointOrNull() ?: return
        try {
            val now = System.currentTimeMillis()
            when (val tankRes = espRepository.getTankConfig(endpoint)) {
                is Esp8266CallResult.Success -> {
                    val t = tankRes.data
                    val computedCap = if (t.tankShape != null && t.heightCm != null) {
                        TankCalculations.calculateTankCapacityLiters(
                            t.tankShape,
                            t.heightCm,
                            t.radiusCm ?: 0.0,
                            t.sideLengthCm ?: 0.0
                        ).takeIf { it > 0.0 }
                    } else null
                    tankDao.upsert(
                        ConfirmedTankConfigEntity(
                            tankShape = t.tankShape,
                            tankHeightCm = t.heightCm,
                            tankRadiusCm = t.radiusCm,
                            tankSideLengthCm = t.sideLengthCm,
                            sensorReferenceDistanceCm = t.referenceDistanceCm,
                            sensorReferenceVerified = t.referenceVerified,
                            calculatedCapacityLiters = t.capacityLiters ?: computedCap,
                            syncStatus = SyncStatus.SYNCHRONIZED,
                            lastVerifiedEpochMs = now
                        )
                    )
                }
                else -> Unit
            }

            when (val medRes = espRepository.getMedicineConfig(endpoint)) {
                is Esp8266CallResult.Success -> {
                    val m = medRes.data
                    medicineDao.upsert(
                        ConfirmedMedicineConfigEntity(
                            dosageMlPerLiter = m.dosageMlPerLiter,
                            storageCapacityMl = m.capacityMl,
                            estimatedRemainingMl = m.remainingMl,
                            totalConsumedMl = m.totalConsumedMl,
                            syncStatus = SyncStatus.SYNCHRONIZED,
                            lastVerifiedEpochMs = now
                        )
                    )
                }
                else -> Unit
            }

            when (val pumpRes = espRepository.getPumpTestStatus(endpoint)) {
                is Esp8266CallResult.Success -> {
                    val p = pumpRes.data
                    val prev = calibrationDao.getOnce() ?: ConfirmedPumpCalibrationEntity()
                    calibrationDao.upsert(
                        prev.copy(
                            testDurationSeconds = p.lastTestDurationSec ?: prev.testDurationSeconds,
                            estimatedFlowRateMlPerSec = p.flowRateMlPerSec ?: prev.estimatedFlowRateMlPerSec,
                            calibrationStatus = if (p.calibrated && (p.flowRateMlPerSec ?: 0.0) > 0.0) {
                                PumpCalibrationStatus.CALIBRATED
                            } else {
                                PumpCalibrationStatus.UNCALIBRATED
                            },
                            syncStatus = SyncStatus.SYNCHRONIZED
                        )
                    )
                }
                else -> Unit
            }

            when (val autoRes = espRepository.getAutoDosing(endpoint)) {
                is Esp8266CallResult.Success -> {
                    val a = autoRes.data
                    autoDosingDao.upsert(
                        ConfirmedAutoDosingConfigEntity(
                            enabled = a.enabled,
                            measurementIntervalMinutes = a.intervalMinutes,
                            lastDosingEpochMs = a.lastDosingEpochMs,
                            nextScheduledMeasurementEpochMs = a.nextScheduledEpochMs,
                            syncStatus = SyncStatus.SYNCHRONIZED,
                            lastVerifiedEpochMs = now
                        )
                    )
                }
                else -> Unit
            }
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun saveAndVerifyTankConfig(
        shape: TankShape,
        heightCm: Double,
        radiusCm: Double?,
        sideLengthCm: Double?,
        referenceDistanceCm: Double?,
        referenceVerified: Boolean
    ): ConfigSyncOutcome {
        val dimCheck = Validators.validateTankDimensions(shape, heightCm, radiusCm, sideLengthCm)
        if (!dimCheck.isValid) return ConfigSyncOutcome.Failed(dimCheck.errorMessage!!)
        if (referenceDistanceCm != null) {
            val refCheck = Validators.validateSensorReferenceDistance(referenceDistanceCm, heightCm)
            if (!refCheck.isValid) return ConfigSyncOutcome.Failed(refCheck.errorMessage!!)
        }

        val pending = pendingDao.getOnce() ?: PendingLocalSettingsEntity()
        val endpoint = connectionManager.getSavedEndpointOrNull() ?: run {
            val msg = "ESP8266 not connected. Tank configuration not synchronized."
            pendingDao.upsert(
                pending.copy(
                    hasPendingTank = true,
                    pendingTankShape = shape,
                    pendingHeightCm = heightCm,
                    pendingRadiusCm = radiusCm,
                    pendingSideLengthCm = sideLengthCm,
                    pendingReferenceCm = referenceDistanceCm,
                    tankSyncError = msg,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
            return ConfigSyncOutcome.Failed(msg)
        }

        return try {
            val req = TankUpdateRequest(
                tankShape = shape,
                heightCm = heightCm,
                radiusCm = if (shape == TankShape.CYLINDRICAL) radiusCm else null,
                sideLengthCm = if (shape == TankShape.SQUARE) sideLengthCm else null,
                referenceDistanceCm = referenceDistanceCm,
                referenceVerified = referenceVerified
            )
            when (val postRes = espRepository.updateTankConfig(endpoint, req)) {
                is Esp8266CallResult.Success -> {
                    // Mandatory read-back verification (Section 10)
                    when (val readBack = espRepository.getTankConfig(endpoint)) {
                        is Esp8266CallResult.Success -> {
                            val rb = readBack.data
                            val shapeOk = rb.tankShape == shape
                            val heightOk = rb.heightCm != null && abs(rb.heightCm - heightCm) < 0.5
                            val refOk = referenceDistanceCm == null ||
                                (rb.referenceDistanceCm != null && abs(rb.referenceDistanceCm - referenceDistanceCm) < 0.5)

                            if (!shapeOk || !heightOk || !refOk) {
                                val mismatch = "Read-back mismatch from ESP8266 /api/tank: returned values did not match submitted settings."
                                recordSyncFailure("Tank Configuration", mismatch)
                                pendingDao.upsert(pending.copy(hasPendingTank = true, tankSyncError = mismatch))
                                return ConfigSyncOutcome.Failed(mismatch)
                            }

                            val cap = rb.capacityLiters ?: TankCalculations.calculateTankCapacityLiters(
                                shape, heightCm, radiusCm ?: 0.0, sideLengthCm ?: 0.0
                            )
                            val now = System.currentTimeMillis()
                            tankDao.upsert(
                                ConfirmedTankConfigEntity(
                                    tankShape = rb.tankShape,
                                    tankHeightCm = rb.heightCm,
                                    tankRadiusCm = rb.radiusCm,
                                    tankSideLengthCm = rb.sideLengthCm,
                                    sensorReferenceDistanceCm = rb.referenceDistanceCm,
                                    sensorReferenceVerified = rb.referenceVerified,
                                    calculatedCapacityLiters = cap,
                                    syncStatus = SyncStatus.SYNCHRONIZED,
                                    lastVerifiedEpochMs = now
                                )
                            )
                            pendingDao.upsert(pending.copy(hasPendingTank = false, tankSyncError = null))
                            recordSyncSuccess("Tank Configuration", "Verified tank (${shape.displayName}, %.1f L)".format(cap))
                            ConfigSyncOutcome.Verified("Tank configuration saved and read-back verified on ESP8266.")
                        }
                        else -> handleReadBackFailure("Tank Configuration", postRes.toString(), readBack)
                    }
                }
                else -> handleWriteFailure("Tank Configuration", postRes) { msg ->
                    pendingDao.upsert(
                        pending.copy(
                            hasPendingTank = true,
                            pendingTankShape = shape,
                            pendingHeightCm = heightCm,
                            pendingRadiusCm = radiusCm,
                            pendingSideLengthCm = sideLengthCm,
                            pendingReferenceCm = referenceDistanceCm,
                            tankSyncError = msg,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun requestDeviceReferenceMeasurement(): Esp8266CallResult<EspReferencePayload> {
        val endpoint = connectionManager.getSavedEndpointOrNull()
            ?: return Esp8266CallResult.InvalidResponse("DEVICE NOT CONNECTED")
        return try {
            espRepository.measureReferenceDistance(endpoint)
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun saveAndVerifyMedicineConfig(
        dosageMlPerLiter: Double,
        capacityMl: Double,
        currentQuantityMl: Double
    ): ConfigSyncOutcome {
        val check = Validators.validateMedicineSettings(dosageMlPerLiter, capacityMl, currentQuantityMl)
        if (!check.isValid) return ConfigSyncOutcome.Failed(check.errorMessage!!)

        val pending = pendingDao.getOnce() ?: PendingLocalSettingsEntity()
        val endpoint = connectionManager.getSavedEndpointOrNull() ?: run {
            val msg = "ESP8266 not connected. Medicine settings not synchronized."
            pendingDao.upsert(
                pending.copy(
                    hasPendingMedicine = true,
                    pendingDosageMlPerLiter = dosageMlPerLiter,
                    pendingCapacityMl = capacityMl,
                    pendingCurrentQuantityMl = currentQuantityMl,
                    medicineSyncError = msg,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
            return ConfigSyncOutcome.Failed(msg)
        }

        return try {
            val req = MedicineUpdateRequest(dosageMlPerLiter, capacityMl, currentQuantityMl)
            when (val postRes = espRepository.updateMedicineConfig(endpoint, req)) {
                is Esp8266CallResult.Success -> {
                    when (val readBack = espRepository.getMedicineConfig(endpoint)) {
                        is Esp8266CallResult.Success -> {
                            val rb = readBack.data
                            val dosageOk = rb.dosageMlPerLiter != null && abs(rb.dosageMlPerLiter - dosageMlPerLiter) < 0.05
                            val capOk = rb.capacityMl != null && abs(rb.capacityMl - capacityMl) < 1.0
                            if (!dosageOk || !capOk) {
                                val mismatch = "Read-back mismatch from ESP8266 /api/medicine."
                                recordSyncFailure("Medicine Configuration", mismatch)
                                pendingDao.upsert(pending.copy(hasPendingMedicine = true, medicineSyncError = mismatch))
                                return ConfigSyncOutcome.Failed(mismatch)
                            }
                            medicineDao.upsert(
                                ConfirmedMedicineConfigEntity(
                                    dosageMlPerLiter = rb.dosageMlPerLiter,
                                    storageCapacityMl = rb.capacityMl,
                                    estimatedRemainingMl = rb.remainingMl,
                                    totalConsumedMl = rb.totalConsumedMl,
                                    syncStatus = SyncStatus.SYNCHRONIZED,
                                    lastVerifiedEpochMs = System.currentTimeMillis()
                                )
                            )
                            pendingDao.upsert(pending.copy(hasPendingMedicine = false, medicineSyncError = null))
                            recordSyncSuccess("Medicine Configuration", "Verified %.2f ml/L, %.0f ml capacity".format(dosageMlPerLiter, capacityMl))
                            ConfigSyncOutcome.Verified("Medicine settings saved and read-back verified on ESP8266.")
                        }
                        else -> handleReadBackFailure("Medicine Configuration", "", readBack)
                    }
                }
                else -> handleWriteFailure("Medicine Configuration", postRes) { msg ->
                    pendingDao.upsert(
                        pending.copy(
                            hasPendingMedicine = true,
                            pendingDosageMlPerLiter = dosageMlPerLiter,
                            pendingCapacityMl = capacityMl,
                            pendingCurrentQuantityMl = currentQuantityMl,
                            medicineSyncError = msg,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun refillAndVerifyMedicine(addedQuantityMl: Double): ConfigSyncOutcome {
        val confirmed = medicineDao.getOnce()
        val check = Validators.validateRefill(
            existingMl = confirmed?.estimatedRemainingMl,
            addedMl = addedQuantityMl,
            capacityMl = confirmed?.storageCapacityMl
        )
        if (!check.isValid) return ConfigSyncOutcome.Failed(check.errorMessage!!)

        val endpoint = connectionManager.getSavedEndpointOrNull()
            ?: return ConfigSyncOutcome.Failed("ESP8266 not connected. Cannot send refill.")

        return try {
            when (val res = espRepository.postRefill(endpoint, addedQuantityMl)) {
                is Esp8266CallResult.Success -> {
                    when (val readBack = espRepository.getMedicineConfig(endpoint)) {
                        is Esp8266CallResult.Success -> {
                            val rb = readBack.data
                            medicineDao.upsert(
                                ConfirmedMedicineConfigEntity(
                                    dosageMlPerLiter = rb.dosageMlPerLiter ?: confirmed?.dosageMlPerLiter,
                                    storageCapacityMl = rb.capacityMl ?: confirmed?.storageCapacityMl,
                                    estimatedRemainingMl = rb.remainingMl,
                                    totalConsumedMl = rb.totalConsumedMl,
                                    syncStatus = SyncStatus.SYNCHRONIZED,
                                    lastVerifiedEpochMs = System.currentTimeMillis()
                                )
                            )
                            recordSyncSuccess("Medicine Refill", "Refilled +%.0f ml; device reports %.0f ml".format(addedQuantityMl, rb.remainingMl ?: 0.0))
                            ConfigSyncOutcome.Verified("Refill confirmed by ESP8266.")
                        }
                        else -> handleReadBackFailure("Medicine Refill", "", readBack)
                    }
                }
                else -> handleWriteFailure("Medicine Refill", res) {}
            }
        } finally {
            endpoint.clearSecrets()
        }
    }

    /**
     * Triggers timed pump test on ESP8266. On timeout, NEVER retries blindly;
     * queries GET /api/pump-test to retrieve actual device state (Section 9).
     */
    suspend fun runPumpTest(durationSeconds: Int): Esp8266CallResult<EspPumpTestPayload> {
        val endpoint = connectionManager.getSavedEndpointOrNull()
            ?: return Esp8266CallResult.InvalidResponse("DEVICE NOT CONNECTED")
        return try {
            val res = espRepository.triggerPumpTest(endpoint, durationSeconds)
            if (res is Esp8266CallResult.NetworkFailure && res.type == NetworkFailureType.TIMEOUT) {
                logRepository.recordAndroidEvent(
                    category = LogCategory.PUMP_OPERATION,
                    operationType = "Pump Test Timeout Check",
                    relevantValues = "Duration=${durationSeconds}s",
                    resultSummary = "Timeout occurred; querying GET /api/pump-test instead of blind retry",
                    status = LogResultStatus.WARNING
                )
                return espRepository.getPumpTestStatus(endpoint)
            }
            res
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun saveAndVerifyPumpCalibration(
        durationSeconds: Int,
        measuredMl: Double
    ): ConfigSyncOutcome {
        val durCheck = Validators.validateCalibrationDuration(durationSeconds)
        if (!durCheck.isValid) return ConfigSyncOutcome.Failed(durCheck.errorMessage!!)
        val qtyCheck = Validators.validateCalibrationMeasuredQuantity(measuredMl)
        if (!qtyCheck.isValid) return ConfigSyncOutcome.Failed(qtyCheck.errorMessage!!)

        val flowRate = DosingCalculator.calculateFlowRate(measuredMl, durationSeconds)
        val pending = pendingDao.getOnce() ?: PendingLocalSettingsEntity()
        val endpoint = connectionManager.getSavedEndpointOrNull() ?: run {
            val msg = "ESP8266 not connected. Calibration not saved to device."
            pendingDao.upsert(
                pending.copy(
                    hasPendingCalibration = true,
                    pendingTestDurationSec = durationSeconds,
                    pendingMeasuredMl = measuredMl,
                    pendingFlowRateMlPerSec = flowRate,
                    calibrationSyncError = msg
                )
            )
            return ConfigSyncOutcome.Failed(msg)
        }

        return try {
            val req = CalibrationSaveRequest(durationSeconds, measuredMl, flowRate)
            when (val postRes = espRepository.savePumpCalibration(endpoint, req)) {
                is Esp8266CallResult.Success -> {
                    when (val readBack = espRepository.getPumpTestStatus(endpoint)) {
                        is Esp8266CallResult.Success -> {
                            val rb = readBack.data
                            val flowOk = rb.calibrated && rb.flowRateMlPerSec != null &&
                                abs(rb.flowRateMlPerSec - flowRate) < 0.25
                            if (!flowOk) {
                                val msg = "Firmware did not confirm saved pump calibration flow rate on read-back (GET /api/pump-test)."
                                recordSyncFailure("Pump Calibration", msg)
                                pendingDao.upsert(pending.copy(hasPendingCalibration = true, calibrationSyncError = msg))
                                return ConfigSyncOutcome.Failed(msg)
                            }
                            calibrationDao.upsert(
                                ConfirmedPumpCalibrationEntity(
                                    testDurationSeconds = durationSeconds,
                                    measuredQuantityMl = measuredMl,
                                    estimatedFlowRateMlPerSec = rb.flowRateMlPerSec,
                                    calibrationStatus = PumpCalibrationStatus.CALIBRATED,
                                    lastCalibratedEpochMs = System.currentTimeMillis(),
                                    syncStatus = SyncStatus.SYNCHRONIZED
                                )
                            )
                            pendingDao.upsert(pending.copy(hasPendingCalibration = false, calibrationSyncError = null))
                            recordSyncSuccess("Pump Calibration", "Verified est. flow rate %.2f ml/s".format(rb.flowRateMlPerSec))
                            ConfigSyncOutcome.Verified("Pump calibration saved and confirmed by ESP8266 (%.2f ml/s).".format(rb.flowRateMlPerSec))
                        }
                        else -> handleReadBackFailure("Pump Calibration", "", readBack)
                    }
                }
                else -> handleWriteFailure("Pump Calibration", postRes) { msg ->
                    pendingDao.upsert(
                        pending.copy(
                            hasPendingCalibration = true,
                            pendingTestDurationSec = durationSeconds,
                            pendingMeasuredMl = measuredMl,
                            pendingFlowRateMlPerSec = flowRate,
                            calibrationSyncError = msg
                        )
                    )
                }
            }
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun setAndVerifyAutoDosing(
        enabled: Boolean,
        intervalMinutes: Int?,
        safetyReport: ConfigurationSafetyReport
    ): ConfigSyncOutcome {
        if (enabled && !safetyReport.isReadyForAutoDosing) {
            return ConfigSyncOutcome.Failed(
                "CONFIGURATION INCOMPLETE: Cannot enable automatic dosing. Missing: " +
                    safetyReport.blockingReasons.firstOrNull().orEmpty()
            )
        }

        val endpoint = connectionManager.getSavedEndpointOrNull()
            ?: return ConfigSyncOutcome.Failed("ESP8266 not connected.")

        return try {
            when (val postRes = espRepository.updateAutoDosing(endpoint, enabled, intervalMinutes)) {
                is Esp8266CallResult.Success -> {
                    when (val readBack = espRepository.getAutoDosing(endpoint)) {
                        is Esp8266CallResult.Success -> {
                            val rb = readBack.data
                            if (rb.enabled != enabled) {
                                val msg = "ESP8266 read-back reported auto-dosing=${rb.enabled} instead of $enabled."
                                recordSyncFailure("Automatic Dosing", msg)
                                return ConfigSyncOutcome.Failed(msg)
                            }
                            autoDosingDao.upsert(
                                ConfirmedAutoDosingConfigEntity(
                                    enabled = rb.enabled,
                                    measurementIntervalMinutes = rb.intervalMinutes ?: intervalMinutes,
                                    lastDosingEpochMs = rb.lastDosingEpochMs,
                                    nextScheduledMeasurementEpochMs = rb.nextScheduledEpochMs,
                                    syncStatus = SyncStatus.SYNCHRONIZED,
                                    lastVerifiedEpochMs = System.currentTimeMillis()
                                )
                            )
                            recordSyncSuccess("Automatic Dosing", "Verified enabled=${rb.enabled}")
                            ConfigSyncOutcome.Verified(
                                if (rb.enabled) "Automatic dosing ENABLED and verified on ESP8266."
                                else "Automatic dosing DISABLED and verified on ESP8266."
                            )
                        }
                        else -> handleReadBackFailure("Automatic Dosing", "", readBack)
                    }
                }
                else -> handleWriteFailure("Automatic Dosing", postRes) {}
            }
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun evaluateCurrentSafetyReport(
        liveTelemetry: LiveDeviceTelemetry?,
        activeCriticalErrorCount: Int
    ): ConfigurationSafetyReport {
        val connState = connectionManager.uiState.value
        val isAuthedAndConnected = connState == DeviceConnectionUiState.CONNECTED ||
            connState == DeviceConnectionUiState.CONFIGURATION_INCOMPLETE ||
            connState == DeviceConnectionUiState.DEVICE_ERROR
        val now = System.currentTimeMillis()
        val hasFreshStatus = liveTelemetry != null && !liveTelemetry.isStale(now)

        val tank = tankDao.getOnce()
        val med = medicineDao.getOnce()
        val cal = calibrationDao.getOnce()

        val statusPayload = liveTelemetry?.status
        val effectiveRemaining = statusPayload?.medicineRemainingMl ?: med?.estimatedRemainingMl
        val effectiveCap = statusPayload?.medicineCapacityMl ?: med?.storageCapacityMl
        val effectiveDosage = statusPayload?.dosageMlPerLiter ?: med?.dosageMlPerLiter
        val effectiveFlow = statusPayload?.flowRateMlPerSec ?: cal?.estimatedFlowRateMlPerSec
        val effectiveCalStatus = when {
            statusPayload?.pumpCalibrated == true && (effectiveFlow ?: 0.0) > 0.0 -> PumpCalibrationStatus.CALIBRATED
            cal?.calibrationStatus == PumpCalibrationStatus.CALIBRATED && (effectiveFlow ?: 0.0) > 0.0 -> PumpCalibrationStatus.CALIBRATED
            else -> PumpCalibrationStatus.UNCALIBRATED
        }

        val configSynced = tank?.syncStatus == SyncStatus.SYNCHRONIZED &&
            med?.syncStatus == SyncStatus.SYNCHRONIZED &&
            cal?.syncStatus == SyncStatus.SYNCHRONIZED

        return ConfigurationSafetyEvaluator.evaluate(
            isConnectedAndAuthenticated = isAuthedAndConnected,
            hasFreshStatus = hasFreshStatus,
            isStatusValid = statusPayload != null,
            tankShape = tank?.tankShape,
            tankHeightCm = tank?.tankHeightCm,
            tankRadiusCm = tank?.tankRadiusCm,
            tankSideLengthCm = tank?.tankSideLengthCm,
            sensorReferenceCm = tank?.sensorReferenceDistanceCm,
            sensorReferenceVerified = tank?.sensorReferenceVerified ?: false,
            sensorConnected = statusPayload?.sensorConnected,
            rawSensorDistanceCm = statusPayload?.rawDistanceCm,
            waterCalculation = liveTelemetry?.verifiedWaterCalculation,
            dosageMlPerLiter = effectiveDosage,
            medicineCapacityMl = effectiveCap,
            medicineRemainingMl = effectiveRemaining,
            pumpFlowRateMlPerSec = effectiveFlow,
            pumpCalibrationStatus = effectiveCalStatus,
            activeCriticalErrorCount = activeCriticalErrorCount,
            configSynchronizedAndReadBackVerified = configSynced
        )
    }

    private suspend fun handleReadBackFailure(
        section: String,
        @Suppress("UNUSED_PARAMETER") unused: String,
        readBack: Esp8266CallResult<*>
    ): ConfigSyncOutcome {
        val reason = when (readBack) {
            is Esp8266CallResult.AuthFailure -> readBack.detail
            is Esp8266CallResult.NetworkFailure -> readBack.detail
            is Esp8266CallResult.InvalidResponse -> readBack.detail
            is Esp8266CallResult.DeviceRejected -> readBack.detail
            is Esp8266CallResult.Success -> "Unknown read-back error"
        }
        val msg = "$section update sent, but read-back verification failed: $reason"
        recordSyncFailure(section, msg)
        return ConfigSyncOutcome.Failed(msg)
    }

    private suspend fun handleWriteFailure(
        section: String,
        failure: Esp8266CallResult<*>,
        onStorePending: suspend (String) -> Unit
    ): ConfigSyncOutcome {
        val msg = when (failure) {
            is Esp8266CallResult.AuthFailure -> failure.detail
            is Esp8266CallResult.NetworkFailure -> failure.detail
            is Esp8266CallResult.InvalidResponse -> failure.detail
            is Esp8266CallResult.DeviceRejected -> failure.detail
            is Esp8266CallResult.Success -> "Unexpected state"
        }
        onStorePending(msg)
        recordSyncFailure(section, msg)
        return ConfigSyncOutcome.Failed(msg)
    }

    private suspend fun recordSyncSuccess(section: String, details: String) {
        syncDao.insert(
            SynchronizationRecordEntity(
                timestampEpochMs = System.currentTimeMillis(),
                section = section,
                direction = "PHONE <-> ESP8266",
                summary = "Verified via read-back",
                status = SyncStatus.SYNCHRONIZED,
                details = details
            )
        )
        errorRepository.resolveAppErrorByKey("APP_SYNC_$section")
    }

    private suspend fun recordSyncFailure(section: String, details: String) {
        syncDao.insert(
            SynchronizationRecordEntity(
                timestampEpochMs = System.currentTimeMillis(),
                section = section,
                direction = "PHONE -> ESP8266",
                summary = "Synchronization failed",
                status = SyncStatus.SYNC_FAILED,
                details = details
            )
        )
        errorRepository.recordVerifiedAppError(
            key = "APP_SYNC_$section",
            title = "$section Sync Failed",
            description = details,
            category = NotificationCategory.SETTINGS_SYNCHRONIZATION,
            severity = ErrorSeverity.WARNING,
            recommendedAction = "Check ESP8266 connection and retry synchronization."
        )
    }
}
