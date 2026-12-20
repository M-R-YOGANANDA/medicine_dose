package com.smartdosing.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smartdosing.app.data.model.ErrorSeverity
import com.smartdosing.app.data.model.ErrorStatus
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.LogSource
import com.smartdosing.app.data.model.NotificationCategory
import com.smartdosing.app.data.model.PumpCalibrationStatus
import com.smartdosing.app.data.model.SyncStatus
import com.smartdosing.app.data.model.TankShape
import com.smartdosing.app.data.model.WifiConnectionMethod

/**
 * Last saved ESP8266 connection details & confirmed hardware metadata.
 * Passwords are stored encrypted via Android Keystore AES-GCM (never plain text).
 */
@Entity(tableName = "device_connection_config")
data class DeviceConnectionConfigEntity(
    @PrimaryKey val id: Int = 1,
    val deviceId: String? = null,
    val ipAddress: String = "",
    val port: Int = 80,
    val username: String = "",
    val encryptedPassword: String? = null,
    val connectionMethod: WifiConnectionMethod = WifiConnectionMethod.ROUTER_MODE,
    val routerIpAddress: String = "",
    val hotspotIpAddress: String = "192.168.4.1",
    val firmwareVersion: String? = null,
    val sdCardMounted: Boolean? = null,
    val lastConnectedEpochMs: Long? = null,
    val lastSuccessfulSyncEpochMs: Long? = null,
    val lastLogSyncEpochMs: Long? = null
)

/**
 * Last ESP8266-confirmed tank & ultrasonic reference configuration.
 * Starts completely unconfigured (null values) until verified from the device.
 */
@Entity(tableName = "confirmed_tank_config")
data class ConfirmedTankConfigEntity(
    @PrimaryKey val id: Int = 1,
    val tankShape: TankShape? = null,
    val tankHeightCm: Double? = null,
    val tankRadiusCm: Double? = null,
    val tankSideLengthCm: Double? = null,
    val sensorReferenceDistanceCm: Double? = null,
    val sensorReferenceVerified: Boolean = false,
    val calculatedCapacityLiters: Double? = null,
    val syncStatus: SyncStatus = SyncStatus.NOT_SYNCED,
    val lastVerifiedEpochMs: Long? = null
)

/**
 * Last ESP8266-confirmed medicine dosage and device-estimated stock values.
 */
@Entity(tableName = "confirmed_medicine_config")
data class ConfirmedMedicineConfigEntity(
    @PrimaryKey val id: Int = 1,
    val dosageMlPerLiter: Double? = null,
    val storageCapacityMl: Double? = null,
    val estimatedRemainingMl: Double? = null,
    val totalConsumedMl: Double? = null,
    val syncStatus: SyncStatus = SyncStatus.NOT_SYNCED,
    val lastVerifiedEpochMs: Long? = null
)

/**
 * Last ESP8266-confirmed pump calibration parameters.
 * Note: hardware has no flow sensor, so flow rate is an estimate derived from timed tests.
 */
@Entity(tableName = "confirmed_pump_calibration")
data class ConfirmedPumpCalibrationEntity(
    @PrimaryKey val id: Int = 1,
    val testDurationSeconds: Int? = null,
    val measuredQuantityMl: Double? = null,
    val estimatedFlowRateMlPerSec: Double? = null,
    val calibrationStatus: PumpCalibrationStatus = PumpCalibrationStatus.UNCALIBRATED,
    val lastCalibratedEpochMs: Long? = null,
    val syncStatus: SyncStatus = SyncStatus.NOT_SYNCED
)

/**
 * Last ESP8266-confirmed automatic dosing state.
 */
@Entity(tableName = "confirmed_auto_dosing_config")
data class ConfirmedAutoDosingConfigEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean = false,
    val measurementIntervalMinutes: Int? = null,
    val lastDosingEpochMs: Long? = null,
    val nextScheduledMeasurementEpochMs: Long? = null,
    val syncStatus: SyncStatus = SyncStatus.NOT_SYNCED,
    val lastVerifiedEpochMs: Long? = null
)

/**
 * Pending unsynchronized user edits kept strictly separate from confirmed device settings
 * so a failed sync never silently overwrites confirmed ESP8266 values.
 */
@Entity(tableName = "pending_local_settings")
data class PendingLocalSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val hasPendingTank: Boolean = false,
    val pendingTankShape: TankShape? = null,
    val pendingHeightCm: Double? = null,
    val pendingRadiusCm: Double? = null,
    val pendingSideLengthCm: Double? = null,
    val pendingReferenceCm: Double? = null,
    val tankSyncError: String? = null,

    val hasPendingMedicine: Boolean = false,
    val pendingDosageMlPerLiter: Double? = null,
    val pendingCapacityMl: Double? = null,
    val pendingCurrentQuantityMl: Double? = null,
    val medicineSyncError: String? = null,

    val hasPendingCalibration: Boolean = false,
    val pendingTestDurationSec: Int? = null,
    val pendingMeasuredMl: Double? = null,
    val pendingFlowRateMlPerSec: Double? = null,
    val calibrationSyncError: String? = null,

    val hasPendingAutoDosing: Boolean = false,
    val pendingAutoEnabled: Boolean? = null,
    val pendingIntervalMinutes: Int? = null,
    val autoSyncError: String? = null,

    val updatedAtEpochMs: Long = 0L
)

/**
 * Cached historical logs downloaded from ESP8266 SPI microSD card (or explicitly tagged Android app events).
 */
@Entity(
    tableName = "operation_logs",
    indices = [
        Index(value = ["deviceLogId"], unique = true),
        Index(value = ["timestampEpochMs"]),
        Index(value = ["source"]),
        Index(value = ["category"])
    ]
)
data class OperationLogEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0L,
    val deviceLogId: String,
    val source: LogSource,
    val timestampEpochMs: Long,
    val category: LogCategory,
    val operationType: String,
    val relevantValues: String,
    val resultSummary: String,
    val status: LogResultStatus,
    val errorCode: String? = null,
    val syncedAtEpochMs: Long
)

/**
 * Verified hardware errors reported by ESP8266 or verified communication/auth/sync failures.
 */
@Entity(
    tableName = "error_records",
    indices = [Index(value = ["errorKey"], unique = true)]
)
data class ErrorRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val errorKey: String,
    val errorCode: String?,
    val title: String,
    val description: String,
    val category: NotificationCategory,
    val severity: ErrorSeverity,
    val source: LogSource,
    val firstOccurrenceEpochMs: Long,
    val lastOccurrenceEpochMs: Long,
    val occurrenceCount: Int,
    val status: ErrorStatus,
    val recommendedAction: String
)

/**
 * Audit trail of real configuration synchronization & read-back verification requests.
 */
@Entity(
    tableName = "synchronization_records",
    indices = [Index(value = ["timestampEpochMs"])]
)
data class SynchronizationRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long,
    val section: String,
    val direction: String,
    val summary: String,
    val status: SyncStatus,
    val details: String
)
