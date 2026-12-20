package com.smartdosing.app.device.manager

import com.smartdosing.app.data.local.db.DeviceConnectionConfigDao
import com.smartdosing.app.data.local.db.DeviceConnectionConfigEntity
import com.smartdosing.app.data.local.security.SecureCredentialStore
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.ErrorSeverity
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.NotificationCategory
import com.smartdosing.app.data.model.Validators
import com.smartdosing.app.data.model.WifiConnectionMethod
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.network.Esp8266ConnectionEndpoint
import com.smartdosing.app.device.network.EspStatusPayload
import com.smartdosing.app.device.repository.DeviceErrorRepository
import com.smartdosing.app.device.repository.DeviceLogRepository
import com.smartdosing.app.device.repository.Esp8266Repository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ConnectionVerificationResult(
    val uiState: DeviceConnectionUiState,
    val statusPayload: EspStatusPayload?,
    val message: String
)

/**
 * Manages ESP8266 connection lifecycle, encrypted credential persistence,
 * startup auto-connection with controlled exponential backoff, and strict state validation.
 */
class DeviceConnectionManager(
    private val connectionDao: DeviceConnectionConfigDao,
    private val espRepository: Esp8266Repository,
    private val errorRepository: DeviceErrorRepository,
    private val logRepository: DeviceLogRepository
) {
    private val connectMutex = Mutex()

    val savedConfigFlow: Flow<DeviceConnectionConfigEntity?> = connectionDao.observe()

    private val _uiState = MutableStateFlow(DeviceConnectionUiState.DISCONNECTED)
    val uiState: StateFlow<DeviceConnectionUiState> = _uiState.asStateFlow()

    private val _statusMessage = MutableStateFlow(
        "DEVICE NOT CONNECTED — Configure ESP8266 IP and credentials in Settings."
    )
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _isRetrying = MutableStateFlow(false)
    val isRetrying: StateFlow<Boolean> = _isRetrying.asStateFlow()

    suspend fun getSavedEndpointOrNull(): Esp8266ConnectionEndpoint? {
        val cfg = connectionDao.getOnce() ?: return null
        if (cfg.ipAddress.isBlank() || cfg.username.isBlank()) return null
        val pwdChars = SecureCredentialStore.decryptPendingSync(cfg.encryptedPassword) ?: return null
        return Esp8266ConnectionEndpoint(
            ipAddress = cfg.ipAddress,
            port = cfg.port,
            username = cfg.username,
            passwordChars = pwdChars
        )
    }

    /**
     * Controlled auto-reconnect on app startup using saved credentials.
     * Uses increasing delays (2s, 4s, 8s) with a bounded retry limit so the ESP8266 is never flooded.
     * Stops immediately on AuthFailure or missing configuration.
     */
    suspend fun autoConnectOnStartup(
        onVerifiedConnected: suspend (Esp8266ConnectionEndpoint, EspStatusPayload) -> Unit
    ) {
        val endpoint = getSavedEndpointOrNull() ?: run {
            _uiState.value = DeviceConnectionUiState.DISCONNECTED
            _statusMessage.value = "DEVICE NOT CONNECTED — Enter ESP8266 IP and credentials in Settings."
            return
        }

        try {
            val delaysMs = longArrayOf(0L, 2_000L, 4_000L, 8_000L)
            for (attemptIndex in delaysMs.indices) {
                val waitMs = delaysMs[attemptIndex]
                if (waitMs > 0L) {
                    _isRetrying.value = true
                    _statusMessage.value =
                        "Retrying ESP8266 connection (attempt ${attemptIndex + 1}/${delaysMs.size})..."
                    delay(waitMs)
                }

                val result = verifyEndpointConnection(endpoint, persistMetadata = true)
                if (result.uiState == DeviceConnectionUiState.CONNECTED && result.statusPayload != null) {
                    _isRetrying.value = false
                    onVerifiedConnected(endpoint, result.statusPayload)
                    return
                }
                if (result.uiState == DeviceConnectionUiState.AUTHENTICATION_FAILED ||
                    result.uiState == DeviceConnectionUiState.DATA_INVALID
                ) {
                    _isRetrying.value = false
                    return
                }
            }
            _isRetrying.value = false
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun saveAndConnect(
        ipAddress: String,
        port: Int,
        username: String,
        newPasswordChars: CharArray,
        connectionMethod: WifiConnectionMethod,
        onVerifiedConnected: suspend (Esp8266ConnectionEndpoint, EspStatusPayload) -> Unit
    ): ConnectionVerificationResult {
        val existing = connectionDao.getOnce() ?: DeviceConnectionConfigEntity()
        val effectivePasswordChars = if (newPasswordChars.isNotEmpty()) {
            newPasswordChars
        } else {
            SecureCredentialStore.decryptPendingSync(existing.encryptedPassword) ?: CharArray(0)
        }

        val check = Validators.validateConnectionConfig(
            ipAddress = ipAddress,
            port = port,
            username = username,
            passwordChars = effectivePasswordChars,
            requirePassword = true
        )
        if (!check.isValid) {
            effectivePasswordChars.fill('\u0000')
            newPasswordChars.fill('\u0000')
            return ConnectionVerificationResult(
                uiState = DeviceConnectionUiState.DISCONNECTED,
                statusPayload = null,
                message = check.errorMessage ?: "Invalid connection settings."
            )
        }

        val encrypted = if (newPasswordChars.isNotEmpty()) {
            SecureCredentialStore.encryptForPendingSync(newPasswordChars)
        } else {
            existing.encryptedPassword
        }

        val cleanIp = ipAddress.trim()
        connectionDao.upsert(
            existing.copy(
                ipAddress = cleanIp,
                port = port,
                username = username.trim(),
                encryptedPassword = encrypted,
                connectionMethod = connectionMethod,
                routerIpAddress = if (connectionMethod == WifiConnectionMethod.ROUTER_MODE) cleanIp else existing.routerIpAddress,
                hotspotIpAddress = if (connectionMethod == WifiConnectionMethod.ESP8266_HOTSPOT) cleanIp else existing.hotspotIpAddress
            )
        )

        val endpoint = Esp8266ConnectionEndpoint(
            ipAddress = cleanIp,
            port = port,
            username = username.trim(),
            passwordChars = effectivePasswordChars
        )
        return try {
            val res = verifyEndpointConnection(endpoint, persistMetadata = true)
            if (res.uiState == DeviceConnectionUiState.CONNECTED && res.statusPayload != null) {
                onVerifiedConnected(endpoint, res.statusPayload)
            }
            res
        } finally {
            endpoint.clearSecrets()
            newPasswordChars.fill('\u0000')
        }
    }

    suspend fun testConnection(
        ipAddress: String,
        port: Int,
        username: String,
        passwordChars: CharArray
    ): ConnectionVerificationResult {
        val existing = connectionDao.getOnce()
        val effectivePwd = if (passwordChars.isNotEmpty()) {
            passwordChars
        } else {
            SecureCredentialStore.decryptPendingSync(existing?.encryptedPassword) ?: CharArray(0)
        }

        val check = Validators.validateConnectionConfig(
            ipAddress = ipAddress,
            port = port,
            username = username,
            passwordChars = effectivePwd,
            requirePassword = true
        )
        if (!check.isValid) {
            effectivePwd.fill('\u0000')
            return ConnectionVerificationResult(
                uiState = DeviceConnectionUiState.DISCONNECTED,
                statusPayload = null,
                message = check.errorMessage ?: "Invalid connection details."
            )
        }

        val endpoint = Esp8266ConnectionEndpoint(
            ipAddress = ipAddress.trim(),
            port = port,
            username = username.trim(),
            passwordChars = effectivePwd
        )
        return try {
            verifyEndpointConnection(endpoint, persistMetadata = false)
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun retrySavedConnection(
        onVerifiedConnected: suspend (Esp8266ConnectionEndpoint, EspStatusPayload) -> Unit
    ): ConnectionVerificationResult {
        val endpoint = getSavedEndpointOrNull() ?: return ConnectionVerificationResult(
            uiState = DeviceConnectionUiState.DISCONNECTED,
            statusPayload = null,
            message = "No saved ESP8266 credentials. Enter IP, username, and password in Device Connection."
        ).also {
            _uiState.value = it.uiState
            _statusMessage.value = it.message
        }
        return try {
            val res = verifyEndpointConnection(endpoint, persistMetadata = true)
            if (res.uiState == DeviceConnectionUiState.CONNECTED && res.statusPayload != null) {
                onVerifiedConnected(endpoint, res.statusPayload)
            }
            res
        } finally {
            endpoint.clearSecrets()
        }
    }

    suspend fun disconnect() {
        connectMutex.withLock {
            _uiState.value = DeviceConnectionUiState.DISCONNECTED
            _statusMessage.value = "DEVICE NOT CONNECTED — Disconnected by operator."
            logRepository.recordAndroidEvent(
                category = LogCategory.WIFI_CONNECTION,
                operationType = "Disconnected from ESP8266",
                relevantValues = "",
                resultSummary = "Manual disconnect",
                status = LogResultStatus.INFO
            )
        }
    }

    fun updateConnectionStateFromPolling(newState: DeviceConnectionUiState, message: String) {
        _uiState.value = newState
        _statusMessage.value = message
    }

    private suspend fun verifyEndpointConnection(
        endpoint: Esp8266ConnectionEndpoint,
        persistMetadata: Boolean
    ): ConnectionVerificationResult = connectMutex.withLock {
        if (persistMetadata) {
            _uiState.value = DeviceConnectionUiState.CONNECTING
            _statusMessage.value = "Connecting to ${endpoint.ipAddress}:${endpoint.port}..."
        }

        return when (val result = espRepository.fetchStatus(endpoint)) {
            is Esp8266CallResult.Success -> {
                val payload = result.data
                if (persistMetadata) {
                    val cfg = connectionDao.getOnce() ?: DeviceConnectionConfigEntity()
                    connectionDao.upsert(
                        cfg.copy(
                            deviceId = payload.deviceId,
                            firmwareVersion = payload.firmwareVersion ?: cfg.firmwareVersion,
                            sdCardMounted = payload.sdCardAvailable ?: cfg.sdCardMounted,
                            lastConnectedEpochMs = result.receivedAtEpochMs,
                            lastSuccessfulSyncEpochMs = result.receivedAtEpochMs
                        )
                    )
                    errorRepository.resolveAppErrorByKey("APP_CONN_OFFLINE")
                    errorRepository.resolveAppErrorByKey("APP_AUTH_FAIL")
                    errorRepository.resolveAppErrorByKey("APP_INVALID_DATA")
                    logRepository.recordAndroidEvent(
                        category = LogCategory.WIFI_CONNECTION,
                        operationType = "Connected & Verified ESP8266",
                        relevantValues = "Host=${endpoint.ipAddress}:${endpoint.port}, ID=${payload.deviceId}",
                        resultSummary = "Authenticated and status validated",
                        status = LogResultStatus.SUCCESS
                    )
                    _uiState.value = DeviceConnectionUiState.CONNECTED
                    _statusMessage.value = "Connected to ${payload.deviceId} (${endpoint.ipAddress})"
                }
                ConnectionVerificationResult(
                    uiState = DeviceConnectionUiState.CONNECTED,
                    statusPayload = payload,
                    message = "Verified ESP8266 (${payload.deviceId}) at ${endpoint.ipAddress}:${endpoint.port}."
                )
            }

            is Esp8266CallResult.AuthFailure -> {
                if (persistMetadata) {
                    _uiState.value = DeviceConnectionUiState.AUTHENTICATION_FAILED
                    _statusMessage.value = result.detail
                    errorRepository.recordVerifiedAppError(
                        key = "APP_AUTH_FAIL",
                        title = "ESP8266 Authentication Failed",
                        description = result.detail,
                        category = NotificationCategory.DEVICE_CONNECTION,
                        severity = ErrorSeverity.CRITICAL,
                        recommendedAction = "Re-enter the ESP8266 username and password in Device Connection."
                    )
                    logRepository.recordAndroidEvent(
                        category = LogCategory.AUTHENTICATION,
                        operationType = "ESP8266 Authentication Failed",
                        relevantValues = "Host=${endpoint.ipAddress}:${endpoint.port}, HTTP=${result.httpCode}",
                        resultSummary = result.detail,
                        status = LogResultStatus.FAILED
                    )
                }
                ConnectionVerificationResult(
                    uiState = DeviceConnectionUiState.AUTHENTICATION_FAILED,
                    statusPayload = null,
                    message = result.detail
                )
            }

            is Esp8266CallResult.InvalidResponse -> {
                if (persistMetadata) {
                    _uiState.value = DeviceConnectionUiState.DATA_INVALID
                    _statusMessage.value = result.detail
                    errorRepository.recordVerifiedAppError(
                        key = "APP_INVALID_DATA",
                        title = "Invalid ESP8266 Response",
                        description = result.detail,
                        category = NotificationCategory.DEVICE_CONNECTION,
                        severity = ErrorSeverity.WARNING,
                        recommendedAction = "Verify the IP belongs to the ESP8266 dosing controller and firmware API matches."
                    )
                }
                ConnectionVerificationResult(
                    uiState = DeviceConnectionUiState.DATA_INVALID,
                    statusPayload = null,
                    message = result.detail
                )
            }

            is Esp8266CallResult.DeviceRejected -> {
                if (persistMetadata) {
                    _uiState.value = DeviceConnectionUiState.DEVICE_ERROR
                    _statusMessage.value = result.detail
                }
                ConnectionVerificationResult(
                    uiState = DeviceConnectionUiState.DEVICE_ERROR,
                    statusPayload = null,
                    message = result.detail
                )
            }

            is Esp8266CallResult.NetworkFailure -> {
                if (persistMetadata) {
                    _uiState.value = DeviceConnectionUiState.DISCONNECTED
                    _statusMessage.value = "DEVICE NOT CONNECTED — ${result.detail}"
                    errorRepository.recordVerifiedAppError(
                        key = "APP_CONN_OFFLINE",
                        title = "ESP8266 Unreachable",
                        description = result.detail,
                        category = NotificationCategory.DEVICE_CONNECTION,
                        severity = ErrorSeverity.WARNING,
                        recommendedAction = "Ensure phone/emulator and ESP8266 are on the same Wi-Fi network and verify IP."
                    )
                }
                ConnectionVerificationResult(
                    uiState = DeviceConnectionUiState.DISCONNECTED,
                    statusPayload = null,
                    message = result.detail
                )
            }
        }
    }
}
