package com.smartdosing.app.device.repository

import com.smartdosing.app.data.local.db.ErrorRecordDao
import com.smartdosing.app.data.local.db.ErrorRecordEntity
import com.smartdosing.app.data.model.ErrorSeverity
import com.smartdosing.app.data.model.ErrorStatus
import com.smartdosing.app.data.model.LogSource
import com.smartdosing.app.data.model.NotificationCategory
import com.smartdosing.app.device.network.mapErrorCategory
import kotlinx.coroutines.flow.Flow

class DeviceErrorRepository(
    private val errorDao: ErrorRecordDao
) {
    val allErrorsFlow: Flow<List<ErrorRecordEntity>> = errorDao.observeAll()
    val activeErrorsFlow: Flow<List<ErrorRecordEntity>> = errorDao.observeByStatus(ErrorStatus.ACTIVE)
    val activeErrorCountFlow: Flow<Int> = errorDao.observeActiveCount()

    suspend fun recordHardwareReportedError(
        errorCode: String?,
        errorMessage: String
    ) {
        val now = System.currentTimeMillis()
        val key = "ESP_${errorCode?.takeIf { it.isNotBlank() } ?: errorMessage.hashCode().toString()}"
        val existing = errorDao.getByKey(key)
        val entity = if (existing == null) {
            ErrorRecordEntity(
                errorKey = key,
                errorCode = errorCode,
                title = errorCode?.let { "Device Error ($it)" } ?: "ESP8266 Device Error",
                description = errorMessage,
                category = mapErrorCategory(errorCode, errorMessage),
                severity = ErrorSeverity.CRITICAL,
                source = LogSource.ESP8266_SD_CARD,
                firstOccurrenceEpochMs = now,
                lastOccurrenceEpochMs = now,
                occurrenceCount = 1,
                status = ErrorStatus.ACTIVE,
                recommendedAction = recommendedActionFor(errorCode, errorMessage)
            )
        } else {
            existing.copy(
                description = errorMessage,
                lastOccurrenceEpochMs = now,
                occurrenceCount = if (existing.status == ErrorStatus.RESOLVED) existing.occurrenceCount + 1 else existing.occurrenceCount,
                status = ErrorStatus.ACTIVE,
                recommendedAction = recommendedActionFor(errorCode, errorMessage)
            )
        }
        errorDao.upsert(entity)
    }

    suspend fun markHardwareErrorsResolvedExcept(activeErrorKey: String?) {
        val all = errorDao.getAllOnce()
        val now = System.currentTimeMillis()
        for (err in all) {
            if (err.source == LogSource.ESP8266_SD_CARD &&
                err.status == ErrorStatus.ACTIVE &&
                err.errorKey != activeErrorKey
            ) {
                errorDao.upsert(err.copy(status = ErrorStatus.RESOLVED, lastOccurrenceEpochMs = now))
            }
        }
    }

    suspend fun recordVerifiedAppError(
        key: String,
        title: String,
        description: String,
        category: NotificationCategory,
        severity: ErrorSeverity,
        recommendedAction: String
    ) {
        val now = System.currentTimeMillis()
        val existing = errorDao.getByKey(key)
        errorDao.upsert(
            if (existing == null) {
                ErrorRecordEntity(
                    errorKey = key,
                    errorCode = null,
                    title = title,
                    description = description,
                    category = category,
                    severity = severity,
                    source = LogSource.ANDROID_CLIENT,
                    firstOccurrenceEpochMs = now,
                    lastOccurrenceEpochMs = now,
                    occurrenceCount = 1,
                    status = ErrorStatus.ACTIVE,
                    recommendedAction = recommendedAction
                )
            } else {
                existing.copy(
                    title = title,
                    description = description,
                    severity = severity,
                    lastOccurrenceEpochMs = now,
                    occurrenceCount = if (existing.status == ErrorStatus.RESOLVED) existing.occurrenceCount + 1 else existing.occurrenceCount,
                    status = ErrorStatus.ACTIVE,
                    recommendedAction = recommendedAction
                )
            }
        )
    }

    suspend fun resolveAppErrorByKey(key: String) {
        val existing = errorDao.getByKey(key) ?: return
        if (existing.status == ErrorStatus.ACTIVE) {
            errorDao.upsert(
                existing.copy(
                    status = ErrorStatus.RESOLVED,
                    lastOccurrenceEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun recommendedActionFor(code: String?, message: String): String {
        val combined = "${code.orEmpty()} $message".lowercase()
        return when {
            "sensor" in combined || "ultrasonic" in combined ->
                "Inspect JSN-SR04T wiring, 5V power supply, and clear obstructions above water surface."
            "med" in combined || "stock" in combined || "empty" in combined ->
                "Refill medicine container via Settings -> Medicine Configuration."
            "cal" in combined ->
                "Complete Pump Calibration under Settings -> Pump Calibration."
            "pump" in combined || "relay" in combined ->
                "Check relay module wiring, 5V DC-DC supply, and pump tubing before retrying."
            "sd" in combined ->
                "Verify FAT32 microSD card insertion and SPI wiring on ESP8266."
            "tank" in combined || "config" in combined ->
                "Open Settings -> Configuration Status to complete missing tank parameters."
            else ->
                "Inspect ESP8266 hardware status and run Refresh after resolving the fault."
        }
    }
}
