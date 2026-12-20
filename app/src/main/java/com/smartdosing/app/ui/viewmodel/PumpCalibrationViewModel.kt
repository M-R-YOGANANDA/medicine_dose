package com.smartdosing.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.local.db.ConfirmedPumpCalibrationEntity
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.DosingCalculator
import com.smartdosing.app.data.model.Validators
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.repository.ConfigSyncOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PumpCalibrationUiState(
    val confirmedCalibration: ConfirmedPumpCalibrationEntity? = null,
    val connectionState: DeviceConnectionUiState = DeviceConnectionUiState.DISCONNECTED,
    val durationInput: String = "30",
    val measuredQuantityInput: String = "",
    val isPumpTestRunning: Boolean = false,
    val pumpTestStatusMessage: String? = null,
    val isSavingCalibration: Boolean = false,
    val feedbackMessage: String? = null,
    val feedbackIsError: Boolean = false
) {
    val calculatedPreviewFlowRate: Double?
        get() {
            val dur = durationInput.trim().toIntOrNull() ?: return null
            val qty = measuredQuantityInput.trim().toDoubleOrNull() ?: return null
            return DosingCalculator.calculateFlowRate(qty, dur).takeIf { it > 0.0 }
        }
}

class PumpCalibrationViewModel(private val container: AppContainer) : ViewModel() {

    private val _duration = MutableStateFlow("30")
    private val _measured = MutableStateFlow("")
    private val _isRunning = MutableStateFlow(false)
    private val _testStatus = MutableStateFlow<String?>(null)
    private val _isSaving = MutableStateFlow(false)
    private val _feedback = MutableStateFlow<String?>(null)
    private val _feedbackErr = MutableStateFlow(false)

    val uiState: StateFlow<PumpCalibrationUiState> = combine(
        container.configurationRepository.confirmedCalibrationFlow,
        container.connectionManager.uiState,
        _duration,
        _measured,
        _isRunning,
        _testStatus,
        _isSaving,
        _feedback,
        _feedbackErr
    ) { values ->
        PumpCalibrationUiState(
            confirmedCalibration = values[0] as ConfirmedPumpCalibrationEntity?,
            connectionState = values[1] as DeviceConnectionUiState,
            durationInput = values[2] as String,
            measuredQuantityInput = values[3] as String,
            isPumpTestRunning = values[4] as Boolean,
            pumpTestStatusMessage = values[5] as String?,
            isSavingCalibration = values[6] as Boolean,
            feedbackMessage = values[7] as String?,
            feedbackIsError = values[8] as Boolean
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PumpCalibrationUiState())

    fun updateDuration(v: String) {
        _duration.value = v
        _feedback.value = null
    }

    fun updateMeasuredQuantity(v: String) {
        _measured.value = v
        _feedback.value = null
    }

    fun runPumpTest() {
        val dur = _duration.value.trim().toIntOrNull()
        val check = Validators.validateCalibrationDuration(dur)
        if (!check.isValid) {
            _feedback.value = check.errorMessage
            _feedbackErr.value = true
            return
        }

        viewModelScope.launch {
            _isRunning.value = true
            _feedback.value = null
            _testStatus.value = "Sending pump test request (${dur}s) to ESP8266..."
            when (val res = container.configurationRepository.runPumpTest(dur!!)) {
                is Esp8266CallResult.Success -> {
                    _testStatus.value = res.data.message
                        ?: if (res.data.isRunning) "Pump test active on ESP8266."
                        else "Pump test finished. Enter measured quantity in ml below."
                    _feedbackErr.value = false
                }
                is Esp8266CallResult.AuthFailure -> { _feedback.value = res.detail; _feedbackErr.value = true; _testStatus.value = null }
                is Esp8266CallResult.NetworkFailure -> { _feedback.value = res.detail; _feedbackErr.value = true; _testStatus.value = null }
                is Esp8266CallResult.InvalidResponse -> { _feedback.value = res.detail; _feedbackErr.value = true; _testStatus.value = null }
                is Esp8266CallResult.DeviceRejected -> { _feedback.value = res.detail; _feedbackErr.value = true; _testStatus.value = null }
            }
            _isRunning.value = false
        }
    }

    fun saveAndVerifyCalibration() {
        val dur = _duration.value.trim().toIntOrNull() ?: -1
        val qty = _measured.value.trim().toDoubleOrNull() ?: -1.0

        viewModelScope.launch {
            _isSaving.value = true
            _feedback.value = null
            when (val outcome = container.configurationRepository.saveAndVerifyPumpCalibration(dur, qty)) {
                is ConfigSyncOutcome.Verified -> {
                    _measured.value = ""
                    _feedback.value = outcome.message
                    _feedbackErr.value = false
                }
                is ConfigSyncOutcome.Failed -> {
                    _feedback.value = outcome.reason
                    _feedbackErr.value = true
                }
            }
            _isSaving.value = false
        }
    }
}
