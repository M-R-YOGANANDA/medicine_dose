package com.smartdosing.app.device.repository

import com.smartdosing.app.data.local.db.DeviceConnectionConfigDao
import com.smartdosing.app.data.local.db.DeviceConnectionConfigEntity
import com.smartdosing.app.data.local.db.OperationLogDao
import com.smartdosing.app.data.local.db.OperationLogEntity
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.LogSource
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.network.Esp8266ConnectionEndpoint
import kotlinx.coroutines.flow.Flow

data class LogSyncSummary(
    val fetchedFromDevice: Int,
    val newlyInserted: Int,
    val duplicatesSkipped: Int,
    val firmwareProvidesStableIds: Boolean,
    val paginationSupported: Boolean,
    val syncedAtEpochMs: Long
)

class DeviceLogRepository(
    private val logDao: OperationLogDao,
    private val connectionDao: DeviceConnectionConfigDao,
    private val espRepository: Esp8266Repository
) {
    val allLogsFlow: Flow<List<OperationLogEntity>> = logDao.observeAllDesc()

    suspend fun fetchAndCacheDeviceLogs(
        endpoint: Esp8266ConnectionEndpoint
    ): Esp8266CallResult<LogSyncSummary> {
        return when (val res = espRepository.fetchLogs(endpoint)) {
            is Esp8266CallResult.Success -> {
                val now = res.receivedAtEpochMs
                val existingIds = logDao.getExistingDeviceLogIds().toHashSet()
                val entities = res.data.entries.map { entry ->
                    OperationLogEntity(
                        deviceLogId = entry.deviceLogId,
                        source = LogSource.ESP8266_SD_CARD,
                        timestampEpochMs = entry.timestampEpochMs,
                        category = entry.category,
                        operationType = entry.operationType,
                        relevantValues = entry.relevantValues,
                        resultSummary = entry.resultSummary,
                        status = entry.status,
                        errorCode = entry.errorCode,
                        syncedAtEpochMs = now
                    )
                }

                val insertResults = logDao.insertIgnoringDuplicates(entities)
                val insertedCount = entities.indices.count { idx ->
                    insertResults.getOrNull(idx) != -1L && entities[idx].deviceLogId !in existingIds
                }

                val connCfg = connectionDao.getOnce() ?: DeviceConnectionConfigEntity()
                connectionDao.upsert(connCfg.copy(lastLogSyncEpochMs = now))

                recordAndroidEvent(
                    category = LogCategory.SYNCHRONIZATION,
                    operationType = "SD Card Log Synchronization",
                    relevantValues = "Fetched=${entities.size}, New=$insertedCount",
                    resultSummary = "Cached locally in Room",
                    status = LogResultStatus.SUCCESS
                )

                Esp8266CallResult.Success(
                    data = LogSyncSummary(
                        fetchedFromDevice = entities.size,
                        newlyInserted = insertedCount,
                        duplicatesSkipped = entities.size - insertedCount,
                        firmwareProvidesStableIds = res.data.firmwareProvidesStableIds,
                        paginationSupported = res.data.paginationSupported,
                        syncedAtEpochMs = now
                    ),
                    receivedAtEpochMs = now
                )
            }
            is Esp8266CallResult.AuthFailure -> res
            is Esp8266CallResult.NetworkFailure -> res
            is Esp8266CallResult.InvalidResponse -> res
            is Esp8266CallResult.DeviceRejected -> res
        }
    }

    /**
     * Records Android client events separately under LogSource.ANDROID_CLIENT
     * (never mixed into ESP8266 SD card records and never containing passwords).
     */
    suspend fun recordAndroidEvent(
        category: LogCategory,
        operationType: String,
        relevantValues: String,
        resultSummary: String,
        status: LogResultStatus,
        errorCode: String? = null
    ) {
        val now = System.currentTimeMillis()
        val id = "APP-$now-${operationType.hashCode()}"
        logDao.insertIgnoringDuplicates(
            listOf(
                OperationLogEntity(
                    deviceLogId = id,
                    source = LogSource.ANDROID_CLIENT,
                    timestampEpochMs = now,
                    category = category,
                    operationType = operationType,
                    relevantValues = relevantValues,
                    resultSummary = resultSummary,
                    status = status,
                    errorCode = errorCode,
                    syncedAtEpochMs = now
                )
            )
        )
    }
}
