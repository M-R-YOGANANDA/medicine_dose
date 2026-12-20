package com.smartdosing.app.device.network

import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.NotificationCategory
import com.smartdosing.app.data.model.PumpCalibrationStatus
import com.smartdosing.app.data.model.TankShape

data class Esp8266ConnectionEndpoint(
    val ipAddress: String,
    val port: Int,
    val username: String,
    val passwordChars: CharArray
) {
    fun baseUrl(): String = "http://${ipAddress.trim()}:$port/"

    fun clearSecrets() {
        passwordChars.fill('\u0000')
    }
}

enum class NetworkFailureType {
    TIMEOUT,
    UNREACHABLE,
    CONNECTION_REFUSED,
    INVALID_HOST
}

sealed class Esp8266CallResult<out T> {
    data class Success<T>(val data: T, val receivedAtEpochMs: Long) : Esp8266CallResult<T>()
    data class AuthFailure(val httpCode: Int, val detail: String) : Esp8266CallResult<Nothing>()
    data class NetworkFailure(val type: NetworkFailureType, val detail: String) : Esp8266CallResult<Nothing>()
    data class InvalidResponse(val detail: String) : Esp8266CallResult<Nothing>()
    data class DeviceRejected(
        val httpCode: Int,
        val errorCode: String?,
        val detail: String
    ) : Esp8266CallResult<Nothing>()
}

data class EspStatusPayload(
    val deviceId: String,
    val firmwareVersion: String?,
    val uptimeSeconds: Long?,
    val waterLevelCm: Double?,
    val waterVolumeLiters: Double?,
    val rawDistanceCm: Double?,
    val tankCapacityLiters: Double?,
    val sensorConnected: Boolean?,
    val sensorValid: Boolean?,
    val medicineRemainingMl: Double?,
    val medicineCapacityMl: Double?,
    val dosageMlPerLiter: Double?,
    val pumpRunning: Boolean?,
    val autoDosingEnabled: Boolean?,
    val pumpCalibrated: Boolean?,
    val flowRateMlPerSec: Double?,
    val sdCardAvailable: Boolean?,
    val wifiMode: String?,
    val ipAddress: String?,
    val rssiDbm: Int?,
    val activeErrorCode: String?,
    val activeErrorMessage: String?,
    val lastMeasurementEpochMs: Long?,
    val lastDosingEpochMs: Long?,
    val nextMeasurementEpochMs: Long?,
    val receivedAtEpochMs: Long
)

data class EspMeasurementPayload(
    val rawDistanceCm: Double?,
    val waterDepthCm: Double?,
    val waterVolumeLiters: Double?,
    val sensorConnected: Boolean,
    val valid: Boolean,
    val errorCode: String?,
    val errorMessage: String?,
    val measuredAtEpochMs: Long
)

data class EspReferencePayload(
    val referenceDistanceCm: Double,
    val valid: Boolean,
    val message: String?
)

data class EspTankConfigPayload(
    val tankShape: TankShape?,
    val heightCm: Double?,
    val radiusCm: Double?,
    val sideLengthCm: Double?,
    val referenceDistanceCm: Double?,
    val capacityLiters: Double?,
    val referenceVerified: Boolean
)

data class EspMedicineConfigPayload(
    val dosageMlPerLiter: Double?,
    val capacityMl: Double?,
    val remainingMl: Double?,
    val totalConsumedMl: Double?
)

data class EspPumpTestPayload(
    val isRunning: Boolean,
    val lastTestDurationSec: Int?,
    val calibrated: Boolean,
    val flowRateMlPerSec: Double?,
    val message: String?
)

data class EspAutoDosingPayload(
    val enabled: Boolean,
    val intervalMinutes: Int?,
    val lastDosingEpochMs: Long?,
    val nextScheduledEpochMs: Long?,
    val message: String?
)

data class EspLogEntryPayload(
    val deviceLogId: String,
    val timestampEpochMs: Long,
    val category: LogCategory,
    val operationType: String,
    val relevantValues: String,
    val resultSummary: String,
    val status: LogResultStatus,
    val errorCode: String?
)

data class EspLogsBatchPayload(
    val entries: List<EspLogEntryPayload>,
    val firmwareProvidesStableIds: Boolean,
    val paginationSupported: Boolean
)

data class TankUpdateRequest(
    val tankShape: TankShape,
    val heightCm: Double,
    val radiusCm: Double?,
    val sideLengthCm: Double?,
    val referenceDistanceCm: Double?,
    val referenceVerified: Boolean
)

data class MedicineUpdateRequest(
    val dosageMlPerLiter: Double,
    val capacityMl: Double,
    val currentQuantityMl: Double?
)

data class CalibrationSaveRequest(
    val testDurationSeconds: Int,
    val measuredQuantityMl: Double,
    val flowRateMlPerSec: Double
)

fun mapErrorCategory(code: String?, message: String?): NotificationCategory {
    val combined = "${code.orEmpty()} ${message.orEmpty()}".lowercase()
    return when {
        "sensor" in combined || "ultrasonic" in combined || "echo" in combined ->
            NotificationCategory.SENSOR_ERRORS
        "med" in combined || "stock" in combined || "refill" in combined ->
            NotificationCategory.MEDICINE_STOCK
        "pump" in combined || "relay" in combined || "cal" in combined ->
            NotificationCategory.PUMP_ERRORS
        "sd" in combined || "storage" in combined || "fat32" in combined ->
            NotificationCategory.STORAGE_AND_SD_CARD
        "wifi" in combined || "ssid" in combined ->
            NotificationCategory.WIFI_CONNECTION
        "auth" in combined ->
            NotificationCategory.DEVICE_CONNECTION
        else -> NotificationCategory.WATER_LEVEL
    }
}
