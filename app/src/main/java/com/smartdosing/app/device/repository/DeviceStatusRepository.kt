package com.smartdosing.app.device.repository

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.smartdosing.app.data.local.db.DeviceConnectionConfigDao
import com.smartdosing.app.data.local.preferences.AppPreferencesDataStore
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.TankCalculations
import com.smartdosing.app.data.model.WaterCalculationResult
import com.smartdosing.app.device.manager.DeviceConnectionManager
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.network.EspMeasurementPayload
import com.smartdosing.app.device.network.EspStatusPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LiveDeviceTelemetry(
    val status: EspStatusPayload,
    val latestMeasurement: EspMeasurementPayload?,
    val verifiedWaterCalculation: WaterCalculationResult?,
    val receivedAtEpochMs: Long
) {
    fun isStale(nowMs: Long, thresholdMs: Long = 20_000L): Boolean =
        (nowMs - receivedAtEpochMs) > thresholdMs
}

/**
 * Manages live ESP8266 status telemetry with:
 * - Sequential non-overlapping polling (default 5s) while app is in foreground and connected
 * - Automatic pause on background & immediate refresh on foreground resume
 * - Immediate clearing of live values when disconnected (never showing cached values as live)
 * - Separate on-demand /api/measure call decoupled from status polling
 */
class DeviceStatusRepository(
    private val connectionManager: DeviceConnectionManager,
    private val connectionDao: DeviceConnectionConfigDao,
    private val espRepository: Esp8266Repository,
    private val configurationRepository: DeviceConfigurationRepository,
    private val errorRepository: DeviceErrorRepository,
    private val logRepository: DeviceLogRepository,
    private val preferencesDataStore: AppPreferencesDataStore
) : DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requestMutex = Mutex()
    private var pollingJob: Job? = null
    private var isInForeground = true

    private val _liveTelemetry = MutableStateFlow<LiveDeviceTelemetry?>(null)
    val liveTelemetry: StateFlow<LiveDeviceTelemetry?> = _liveTelemetry.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun attachLifecycleObserver() {
        scope.launch(Dispatchers.Main) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(this@DeviceStatusRepository)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        isInForeground = true
        startForegroundPolling()
        scope.launch {
            if (connectionManager.uiState.value != DeviceConnectionUiState.DISCONNECTED) {
                refreshStatusOnce()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        isInForeground = false
        pollingJob?.cancel()
        pollingJob = null
    }

    fun startForegroundPolling() {
        if (!isInForeground || pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive && isInForeground) {
                val intervalSec = preferencesDataStore.preferences.first().pollingIntervalSeconds
                delay(intervalSec * 1000L)
                val connState = connectionManager.uiState.value
                if (connState == DeviceConnectionUiState.CONNECTED ||
                    connState == DeviceConnectionUiState.DEVICE_ERROR ||
                    connState == DeviceConnectionUiState.DATA_STALE ||
                    connState == DeviceConnectionUiState.CONFIGURATION_INCOMPLETE
                ) {
                    refreshStatusOnce()
                }
            }
        }
    }

    suspend fun onVerifiedConnected(payload: EspStatusPayload) {
        applyVerifiedStatus(payload)
        configurationRepository.syncConfirmedConfigsFromDevice()
        startForegroundPolling()
    }

    fun clearLiveTelemetry() {
        _liveTelemetry.value = null
    }

    suspend fun refreshStatusOnce(): Esp8266CallResult<EspStatusPayload> = requestMutex.withLock {
        val endpoint = connectionManager.getSavedEndpointOrNull()
            ?: run {
                _liveTelemetry.value = null
                connectionManager.updateConnectionStateFromPolling(
                    DeviceConnectionUiState.DISCONNECTED,
                    "DEVICE NOT CONNECTED — Connection settings not configured."
                )
                return Esp8266CallResult.InvalidResponse("Connection settings not configured.")
            }

        _isRefreshing.value = true
        return try {
            val result = espRepository.fetchStatus(endpoint)
            when (result) {
                is Esp8266CallResult.Success -> {
                    applyVerifiedStatus(result.data)
                    result
                }
                is Esp8266CallResult.AuthFailure -> {
                    _liveTelemetry.value = null
                    connectionManager.updateConnectionStateFromPolling(
                        DeviceConnectionUiState.AUTHENTICATION_FAILED,
                        result.detail
                    )
                    result
                }
                is Esp8266CallResult.InvalidResponse -> {
                    _liveTelemetry.value = null
                    connectionManager.updateConnectionStateFromPolling(
                        DeviceConnectionUiState.DATA_INVALID,
                        result.detail
                    )
                    result
                }
                is Esp8266CallResult.DeviceRejected -> {
                    _liveTelemetry.value = null
                    connectionManager.updateConnectionStateFromPolling(
                        DeviceConnectionUiState.DEVICE_ERROR,
                        result.detail
                    )
                    result
                }
                is Esp8266CallResult.NetworkFailure -> {
                    _liveTelemetry.value = null
                    connectionManager.updateConnectionStateFromPolling(
                        DeviceConnectionUiState.DISCONNECTED,
                        "DEVICE NOT CONNECTED — ${result.detail}"
                    )
                    result
                }
            }
        } finally {
            endpoint.clearSecrets()
            _isRefreshing.value = false
        }
    }

    /**
     * Explicitly triggers GET /api/measure on demand (never run on UI recomposition or polling).
     */
    suspend fun measureWaterNow(): Esp8266CallResult<EspMeasurementPayload> = requestMutex.withLock {
        val endpoint = connectionManager.getSavedEndpointOrNull()
            ?: return Esp8266CallResult.InvalidResponse("DEVICE NOT CONNECTED")

        _isRefreshing.value = true
        return try {
            val res = espRepository.triggerWaterMeasurement(endpoint)
            when (res) {
                is Esp8266CallResult.Success -> {
                    val m = res.data
                    val tank = configurationRepository.confirmedTankFlow.first()
                    val calc = if (m.valid && m.sensorConnected && tank?.tankShape != null &&
                        tank.tankHeightCm != null && tank.sensorReferenceDistanceCm != null
                    ) {
                        TankCalculations.calculateWaterMeasurement(
                            shape = tank.tankShape,
                            heightCm = tank.tankHeightCm,
                            radiusCm = tank.tankRadiusCm ?: 0.0,
                            sideLengthCm = tank.tankSideLengthCm ?: 0.0,
                            sensorRefDistanceCm = tank.sensorReferenceDistanceCm,
                            measuredDistanceCm = m.rawDistanceCm,
                            minValidDistanceCm = 2.0,
                            maxValidDistanceCm = 1000.0,
                            fullTankToleranceCm = 5.0
                        )
                    } else null

                    val prev = _liveTelemetry.value
                    if (prev != null) {
                        _liveTelemetry.value = prev.copy(
                            latestMeasurement = m,
                            verifiedWaterCalculation = calc,
                            receivedAtEpochMs = res.receivedAtEpochMs
                        )
                    }
                    if (!m.valid && !m.errorMessage.isNullOrBlank()) {
                        errorRepository.recordHardwareReportedError(m.errorCode, m.errorMessage)
                    }
                    logRepository.recordAndroidEvent(
                        category = LogCategory.SENSOR_MEASUREMENT,
                        operationType = "Manual Measure Water Request",
                        relevantValues = "dist=${m.rawDistanceCm ?: "--"} cm, valid=${m.valid}",
                        resultSummary = if (m.valid) "Verified measurement received" else (m.errorMessage ?: "Invalid sensor reading"),
                        status = if (m.valid) LogResultStatus.SUCCESS else LogResultStatus.FAILED,
                        errorCode = m.errorCode
                    )
                    res
                }
                is Esp8266CallResult.AuthFailure -> {
                    _liveTelemetry.value = null
                    connectionManager.updateConnectionStateFromPolling(DeviceConnectionUiState.AUTHENTICATION_FAILED, res.detail)
                    res
                }
                is Esp8266CallResult.NetworkFailure -> {
                    _liveTelemetry.value = null
                    connectionManager.updateConnectionStateFromPolling(DeviceConnectionUiState.DISCONNECTED, res.detail)
                    res
                }
                is Esp8266CallResult.InvalidResponse -> {
                    connectionManager.updateConnectionStateFromPolling(DeviceConnectionUiState.DATA_INVALID, res.detail)
                    res
                }
                is Esp8266CallResult.DeviceRejected -> res
            }
        } finally {
            endpoint.clearSecrets()
            _isRefreshing.value = false
        }
    }

    private suspend fun applyVerifiedStatus(payload: EspStatusPayload) {
        val cfg = connectionDao.getOnce()
        if (cfg != null) {
            connectionDao.upsert(
                cfg.copy(
                    deviceId = payload.deviceId,
                    firmwareVersion = payload.firmwareVersion ?: cfg.firmwareVersion,
                    sdCardMounted = payload.sdCardAvailable ?: cfg.sdCardMounted,
                    lastConnectedEpochMs = payload.receivedAtEpochMs,
                    lastSuccessfulSyncEpochMs = payload.receivedAtEpochMs
                )
            )
        }

        // Reconcile hardware-reported errors strictly from payload
        if (!payload.activeErrorMessage.isNullOrBlank() || !payload.activeErrorCode.isNullOrBlank()) {
            val errMsg = payload.activeErrorMessage ?: "ESP8266 reported error ${payload.activeErrorCode}"
            errorRepository.recordHardwareReportedError(payload.activeErrorCode, errMsg)
            connectionManager.updateConnectionStateFromPolling(
                DeviceConnectionUiState.DEVICE_ERROR,
                "ACTUAL DEVICE ERROR — $errMsg"
            )
        } else {
            errorRepository.markHardwareErrorsResolvedExcept(null)
            connectionManager.updateConnectionStateFromPolling(
                DeviceConnectionUiState.CONNECTED,
                "Connected to ${payload.deviceId}"
            )
        }

        // Verify water calculation locally when tank config & raw sensor distance are both valid
        val tank = configurationRepository.confirmedTankFlow.first()
        val calc = if (payload.sensorConnected == true && payload.sensorValid != false &&
            payload.rawDistanceCm != null &&
            tank?.tankShape != null && tank.tankHeightCm != null && tank.sensorReferenceDistanceCm != null
        ) {
            TankCalculations.calculateWaterMeasurement(
                shape = tank.tankShape,
                heightCm = tank.tankHeightCm,
                radiusCm = tank.tankRadiusCm ?: 0.0,
                sideLengthCm = tank.tankSideLengthCm ?: 0.0,
                sensorRefDistanceCm = tank.sensorReferenceDistanceCm,
                measuredDistanceCm = payload.rawDistanceCm,
                minValidDistanceCm = 2.0,
                maxValidDistanceCm = 1000.0,
                fullTankToleranceCm = 5.0
            )
        } else null

        _liveTelemetry.value = LiveDeviceTelemetry(
            status = payload,
            latestMeasurement = null,
            verifiedWaterCalculation = calc,
            receivedAtEpochMs = payload.receivedAtEpochMs
        )
    }
}
