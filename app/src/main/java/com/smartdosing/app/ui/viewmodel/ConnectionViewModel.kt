package com.smartdosing.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.local.db.DeviceConnectionConfigEntity
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.WifiConnectionMethod
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ConnectionScreenUiState(
    val ipInput: String = "",
    val portInput: String = "80",
    val usernameInput: String = "",
    val passwordInput: String = "",
    val hasSavedEncryptedPassword: Boolean = false,
    val connectionMethod: WifiConnectionMethod = WifiConnectionMethod.ROUTER_MODE,
    val uiState: DeviceConnectionUiState = DeviceConnectionUiState.DISCONNECTED,
    val statusMessage: String = "DEVICE NOT CONNECTED",
    val lastSuccessfulSyncMs: Long? = null,
    val verifiedDeviceId: String? = null,
    val isBusy: Boolean = false,
    val actionFeedback: String? = null,
    val actionIsError: Boolean = false
)

class ConnectionViewModel(private val container: AppContainer) : ViewModel() {

    private val _ipInput = MutableStateFlow("")
    private val _portInput = MutableStateFlow("80")
    private val _usernameInput = MutableStateFlow("")
    private val _passwordInput = MutableStateFlow("")
    private val _method = MutableStateFlow(WifiConnectionMethod.ROUTER_MODE)
    private val _isBusy = MutableStateFlow(false)
    private val _feedback = MutableStateFlow<String?>(null)
    private val _feedbackError = MutableStateFlow(false)
    private var loadedInitial = false

    init {
        viewModelScope.launch {
            val saved = container.connectionManager.savedConfigFlow.first()
            if (saved != null && !loadedInitial) {
                loadedInitial = true
                _ipInput.value = saved.ipAddress
                _portInput.value = saved.port.toString()
                _usernameInput.value = saved.username
                _method.value = saved.connectionMethod
            }
        }
    }

    val uiState: StateFlow<ConnectionScreenUiState> = combine(
        _ipInput,
        _portInput,
        _usernameInput,
        _passwordInput,
        _method,
        container.connectionManager.savedConfigFlow,
        container.connectionManager.uiState,
        container.connectionManager.statusMessage,
        _isBusy,
        _feedback,
        _feedbackError
    ) { values ->
        val saved = values[5] as DeviceConnectionConfigEntity?
        ConnectionScreenUiState(
            ipInput = values[0] as String,
            portInput = values[1] as String,
            usernameInput = values[2] as String,
            passwordInput = values[3] as String,
            hasSavedEncryptedPassword = !saved?.encryptedPassword.isNullOrBlank(),
            connectionMethod = values[4] as WifiConnectionMethod,
            uiState = values[6] as DeviceConnectionUiState,
            statusMessage = values[7] as String,
            lastSuccessfulSyncMs = saved?.lastSuccessfulSyncEpochMs,
            verifiedDeviceId = saved?.deviceId,
            isBusy = values[8] as Boolean,
            actionFeedback = values[9] as String?,
            actionIsError = values[10] as Boolean
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConnectionScreenUiState())

    fun updateIp(v: String) {
        _ipInput.value = v
        _feedback.value = null
    }

    fun updatePort(v: String) {
        _portInput.value = v
        _feedback.value = null
    }

    fun updateUsername(v: String) {
        _usernameInput.value = v
        _feedback.value = null
    }

    fun updatePassword(v: String) {
        _passwordInput.value = v
        _feedback.value = null
    }

    fun selectConnectionMethod(method: WifiConnectionMethod) {
        _method.value = method
        viewModelScope.launch {
            val saved = container.connectionManager.savedConfigFlow.first()
            when (method) {
                WifiConnectionMethod.ROUTER_MODE -> {
                    if (saved != null && saved.routerIpAddress.isNotBlank()) {
                        _ipInput.value = saved.routerIpAddress
                    } else if (_ipInput.value == "192.168.4.1") {
                        _ipInput.value = ""
                    }
                }
                WifiConnectionMethod.ESP8266_HOTSPOT -> {
                    val hotspotIp = saved?.hotspotIpAddress?.takeIf { it.isNotBlank() } ?: "192.168.4.1"
                    _ipInput.value = hotspotIp
                }
            }
        }
        _feedback.value = null
    }

    fun saveAndConnect() {
        val port = _portInput.value.trim().toIntOrNull() ?: -1
        val pwdChars = _passwordInput.value.toCharArray()
        _passwordInput.value = "" // Clear UI string buffer immediately (never expose plaintext)

        viewModelScope.launch {
            _isBusy.value = true
            _feedback.value = null
            val res = container.connectionManager.saveAndConnect(
                ipAddress = _ipInput.value,
                port = port,
                username = _usernameInput.value,
                newPasswordChars = pwdChars,
                connectionMethod = _method.value,
                onVerifiedConnected = { _, statusPayload ->
                    container.statusRepository.onVerifiedConnected(statusPayload)
                }
            )
            pwdChars.fill('\u0000')
            _isBusy.value = false
            _feedback.value = res.message
            _feedbackError.value = res.uiState != DeviceConnectionUiState.CONNECTED
        }
    }

    fun testConnection() {
        val port = _portInput.value.trim().toIntOrNull() ?: -1
        val pwdChars = _passwordInput.value.toCharArray()

        viewModelScope.launch {
            _isBusy.value = true
            _feedback.value = null
            val res = container.connectionManager.testConnection(
                ipAddress = _ipInput.value,
                port = port,
                username = _usernameInput.value,
                passwordChars = pwdChars
            )
            pwdChars.fill('\u0000')
            _isBusy.value = false
            _feedback.value = "Test Result (${res.uiState.displayLabel}): ${res.message}"
            _feedbackError.value = res.uiState != DeviceConnectionUiState.CONNECTED
        }
    }

    fun retryConnection() {
        viewModelScope.launch {
            _isBusy.value = true
            val res = container.connectionManager.retrySavedConnection { _, payload ->
                container.statusRepository.onVerifiedConnected(payload)
            }
            _isBusy.value = false
            _feedback.value = res.message
            _feedbackError.value = res.uiState != DeviceConnectionUiState.CONNECTED
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            container.statusRepository.clearLiveTelemetry()
            container.connectionManager.disconnect()
            _feedback.value = "Disconnected from ESP8266."
            _feedbackError.value = false
        }
    }
}
