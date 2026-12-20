package com.smartdosing.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.local.db.ConfirmedAutoDosingConfigEntity
import com.smartdosing.app.data.local.db.ConfirmedMedicineConfigEntity
import com.smartdosing.app.data.local.db.ConfirmedPumpCalibrationEntity
import com.smartdosing.app.data.local.db.ConfirmedTankConfigEntity
import com.smartdosing.app.data.local.db.DeviceConnectionConfigEntity
import com.smartdosing.app.data.local.db.ErrorRecordEntity
import com.smartdosing.app.data.local.db.PendingLocalSettingsEntity
import com.smartdosing.app.data.local.db.SynchronizationRecordEntity
import com.smartdosing.app.data.local.preferences.AppPreferences
import com.smartdosing.app.data.model.ConfigurationSafetyReport
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.LengthUnit
import com.smartdosing.app.data.model.SyncStatus
import com.smartdosing.app.data.model.TankCalculations
import com.smartdosing.app.data.model.TankShape
import com.smartdosing.app.data.model.ThemePreference
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.repository.ConfigSyncOutcome
import com.smartdosing.app.device.repository.LiveDeviceTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsFormUiState(
    val tankShape: TankShape = TankShape.CYLINDRICAL,
    val heightInput: String = "",
    val radiusInput: String = "",
    val sideLengthInput: String = "",
    val referenceInput: String = "",
    val pendingReferenceMeasurementCm: Double? = null,
    val referenceVerified: Boolean = false,
    val dosageInput: String = "",
    val capacityInput: String = "",
    val currentQuantityInput: String = "",
    val refillInput: String = "",
    val autoIntervalMinutesInput: String = "30"
)

data class SettingsScreenUiState(
    val connectionConfig: DeviceConnectionConfigEntity? = null,
    val connectionUiState: DeviceConnectionUiState = DeviceConnectionUiState.DISCONNECTED,
    val confirmedTank: ConfirmedTankConfigEntity? = null,
    val confirmedMedicine: ConfirmedMedicineConfigEntity? = null,
    val confirmedCalibration: ConfirmedPumpCalibrationEntity? = null,
    val confirmedAutoDosing: ConfirmedAutoDosingConfigEntity? = null,
    val pendingSettings: PendingLocalSettingsEntity? = null,
    val liveTelemetry: LiveDeviceTelemetry? = null,
    val safetyReport: ConfigurationSafetyReport? = null,
    val preferences: AppPreferences = AppPreferences(),
    val syncHistory: List<SynchronizationRecordEntity> = emptyList(),
    val form: SettingsFormUiState = SettingsFormUiState(),
    val isBusy: Boolean = false,
    val feedbackMessage: String? = null,
    val feedbackIsError: Boolean = false
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val _form = MutableStateFlow(SettingsFormUiState())
    private val _isBusy = MutableStateFlow(false)
    private val _feedback = MutableStateFlow<String?>(null)
    private val _feedbackErr = MutableStateFlow(false)
    private var formSeededFromConfirmed = false

    val uiState: StateFlow<SettingsScreenUiState> = combine(
        container.connectionManager.savedConfigFlow,
        container.connectionManager.uiState,
        container.configurationRepository.confirmedTankFlow,
        container.configurationRepository.confirmedMedicineFlow,
        container.configurationRepository.confirmedCalibrationFlow,
        container.configurationRepository.confirmedAutoDosingFlow,
        container.configurationRepository.pendingSettingsFlow,
        container.statusRepository.liveTelemetry,
        container.errorRepository.activeErrorsFlow,
        container.preferencesDataStore.preferences,
        container.configurationRepository.syncHistoryFlow,
        _form,
        _isBusy,
        _feedback,
        _feedbackErr
    ) { values ->
        val connCfg = values[0] as DeviceConnectionConfigEntity?
        val connState = values[1] as DeviceConnectionUiState
        val tank = values[2] as ConfirmedTankConfigEntity?
        val med = values[3] as ConfirmedMedicineConfigEntity?
        val cal = values[4] as ConfirmedPumpCalibrationEntity?
        val auto = values[5] as ConfirmedAutoDosingConfigEntity?
        val pending = values[6] as PendingLocalSettingsEntity?
        val telemetry = values[7] as LiveDeviceTelemetry?
        @Suppress("UNCHECKED_CAST")
        val errors = values[8] as List<ErrorRecordEntity>
        val prefs = values[9] as AppPreferences
        @Suppress("UNCHECKED_CAST")
        val syncHistory = values[10] as List<SynchronizationRecordEntity>
        val form = values[11] as SettingsFormUiState

        if (!formSeededFromConfirmed && (tank != null || med != null || auto != null)) {
            formSeededFromConfirmed = true
            _form.update { f ->
                f.copy(
                    tankShape = tank?.tankShape ?: f.tankShape,
                    heightInput = tank?.tankHeightCm?.let { formatLengthNum(it, prefs.preferredLengthUnit) } ?: f.heightInput,
                    radiusInput = tank?.tankRadiusCm?.let { formatLengthNum(it, prefs.preferredLengthUnit) } ?: f.radiusInput,
                    sideLengthInput = tank?.tankSideLengthCm?.let { formatLengthNum(it, prefs.preferredLengthUnit) } ?: f.sideLengthInput,
                    referenceInput = tank?.sensorReferenceDistanceCm?.let { formatLengthNum(it, prefs.preferredLengthUnit) } ?: f.referenceInput,
                    referenceVerified = tank?.sensorReferenceVerified ?: false,
                    dosageInput = med?.dosageMlPerLiter?.let { "%.2f".format(it) } ?: f.dosageInput,
                    capacityInput = med?.storageCapacityMl?.let { "%.0f".format(it) } ?: f.capacityInput,
                    currentQuantityInput = med?.estimatedRemainingMl?.let { "%.0f".format(it) } ?: f.currentQuantityInput,
                    autoIntervalMinutesInput = auto?.measurementIntervalMinutes?.toString() ?: f.autoIntervalMinutesInput
                )
            }
        }

        val criticalCount = errors.count { it.severity == com.smartdosing.app.data.model.ErrorSeverity.CRITICAL }
        val safety = container.configurationRepository.evaluateCurrentSafetyReport(telemetry, criticalCount)

        SettingsScreenUiState(
            connectionConfig = connCfg,
            connectionUiState = connState,
            confirmedTank = tank,
            confirmedMedicine = med,
            confirmedCalibration = cal,
            confirmedAutoDosing = auto,
            pendingSettings = pending,
            liveTelemetry = telemetry,
            safetyReport = safety,
            preferences = prefs,
            syncHistory = syncHistory,
            form = form,
            isBusy = values[12] as Boolean,
            feedbackMessage = values[13] as String?,
            feedbackIsError = values[14] as Boolean
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsScreenUiState())

    fun updateForm(transform: (SettingsFormUiState) -> SettingsFormUiState) {
        _form.update(transform)
        _feedback.value = null
    }

    fun switchLengthUnit(newUnit: LengthUnit) {
        viewModelScope.launch {
            val oldUnit = uiState.value.preferences.preferredLengthUnit
            if (oldUnit == newUnit) return@launch
            val hCm = toCm(_form.value.heightInput, oldUnit)
            val rCm = toCm(_form.value.radiusInput, oldUnit)
            val sCm = toCm(_form.value.sideLengthInput, oldUnit)
            val refCm = toCm(_form.value.referenceInput, oldUnit)
            container.preferencesDataStore.setPreferredLengthUnit(newUnit)
            _form.update {
                it.copy(
                    heightInput = hCm?.let { v -> formatLengthNum(v, newUnit) } ?: it.heightInput,
                    radiusInput = rCm?.let { v -> formatLengthNum(v, newUnit) } ?: it.radiusInput,
                    sideLengthInput = sCm?.let { v -> formatLengthNum(v, newUnit) } ?: it.sideLengthInput,
                    referenceInput = refCm?.let { v -> formatLengthNum(v, newUnit) } ?: it.referenceInput
                )
            }
        }
    }

    fun saveTankAndSensorConfig(markReferenceVerified: Boolean) {
        val unit = uiState.value.preferences.preferredLengthUnit
        val f = _form.value
        val heightCm = toCm(f.heightInput, unit) ?: -1.0
        val radiusCm = toCm(f.radiusInput, unit)
        val sideCm = toCm(f.sideLengthInput, unit)
        val refCm = toCm(f.referenceInput, unit)

        viewModelScope.launch {
            _isBusy.value = true
            _feedback.value = null
            when (
                val outcome = container.configurationRepository.saveAndVerifyTankConfig(
                    shape = f.tankShape,
                    heightCm = heightCm,
                    radiusCm = radiusCm,
                    sideLengthCm = sideCm,
                    referenceDistanceCm = refCm,
                    referenceVerified = markReferenceVerified && refCm != null
                )
            ) {
                is ConfigSyncOutcome.Verified -> {
                    _form.update { it.copy(referenceVerified = markReferenceVerified && refCm != null) }
                    _feedback.value = outcome.message
                    _feedbackErr.value = false
                }
                is ConfigSyncOutcome.Failed -> {
                    _feedback.value = outcome.reason
                    _feedbackErr.value = true
                }
            }
            _isBusy.value = false
        }
    }

    fun measureEmptyTankReference() {
        viewModelScope.launch {
            _isBusy.value = true
            _feedback.value = null
            when (val res = container.configurationRepository.requestDeviceReferenceMeasurement()) {
                is Esp8266CallResult.Success -> {
                    if (res.data.valid) {
                        _form.update { it.copy(pendingReferenceMeasurementCm = res.data.referenceDistanceCm) }
                        _feedback.value =
                            "ESP8266 measured %.1f cm. Confirm below ONLY if the tank was empty.".format(
                                res.data.referenceDistanceCm
                            )
                        _feedbackErr.value = false
                    } else {
                        _feedback.value = res.data.message ?: "Reference measurement invalid."
                        _feedbackErr.value = true
                    }
                }
                is Esp8266CallResult.AuthFailure -> { _feedback.value = res.detail; _feedbackErr.value = true }
                is Esp8266CallResult.NetworkFailure -> { _feedback.value = res.detail; _feedbackErr.value = true }
                is Esp8266CallResult.InvalidResponse -> { _feedback.value = res.detail; _feedbackErr.value = true }
                is Esp8266CallResult.DeviceRejected -> { _feedback.value = res.detail; _feedbackErr.value = true }
            }
            _isBusy.value = false
        }
    }

    fun confirmCapturedReference() {
        val measuredCm = _form.value.pendingReferenceMeasurementCm ?: return
        val unit = uiState.value.preferences.preferredLengthUnit
        _form.update {
            it.copy(
                referenceInput = formatLengthNum(measuredCm, unit),
                pendingReferenceMeasurementCm = null,
                referenceVerified = true
            )
        }
        saveTankAndSensorConfig(markReferenceVerified = true)
    }

    fun dismissCapturedReference() {
        _form.update { it.copy(pendingReferenceMeasurementCm = null) }
    }

    fun saveMedicineSettings() {
        val f = _form.value
        val dosage = f.dosageInput.trim().toDoubleOrNull() ?: -1.0
        val cap = f.capacityInput.trim().toDoubleOrNull() ?: -1.0
        val curr = f.currentQuantityInput.trim().toDoubleOrNull() ?: -1.0

        viewModelScope.launch {
            _isBusy.value = true
            _feedback.value = null
            when (val outcome = container.configurationRepository.saveAndVerifyMedicineConfig(dosage, cap, curr)) {
                is ConfigSyncOutcome.Verified -> {
                    _feedback.value = outcome.message
                    _feedbackErr.value = false
                }
                is ConfigSyncOutcome.Failed -> {
                    _feedback.value = outcome.reason
                    _feedbackErr.value = true
                }
            }
            _isBusy.value = false
        }
    }

    fun performRefill() {
        val added = _form.value.refillInput.trim().toDoubleOrNull() ?: -1.0
        viewModelScope.launch {
            _isBusy.value = true
            _feedback.value = null
            when (val outcome = container.configurationRepository.refillAndVerifyMedicine(added)) {
                is ConfigSyncOutcome.Verified -> {
                    _form.update { it.copy(refillInput = "") }
                    _feedback.value = outcome.message
                    _feedbackErr.value = false
                }
                is ConfigSyncOutcome.Failed -> {
                    _feedback.value = outcome.reason
                    _feedbackErr.value = true
                }
            }
            _isBusy.value = false
        }
    }

    fun setAutoDosingEnabled(enabled: Boolean) {
        val safety = uiState.value.safetyReport ?: return
        val interval = _form.value.autoIntervalMinutesInput.trim().toIntOrNull()
        viewModelScope.launch {
            _isBusy.value = true
            _feedback.value = null
            when (val outcome = container.configurationRepository.setAndVerifyAutoDosing(enabled, interval, safety)) {
                is ConfigSyncOutcome.Verified -> {
                    _feedback.value = outcome.message
                    _feedbackErr.value = false
                }
                is ConfigSyncOutcome.Failed -> {
                    _feedback.value = outcome.reason
                    _feedbackErr.value = true
                }
            }
            _isBusy.value = false
        }
    }

    fun refreshFromDevice() {
        viewModelScope.launch {
            _isBusy.value = true
            container.configurationRepository.syncConfirmedConfigsFromDevice()
            formSeededFromConfirmed = false
            _isBusy.value = false
            _feedback.value = "Read confirmed settings back from ESP8266."
            _feedbackErr.value = false
        }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { container.preferencesDataStore.setThemePreference(theme) }
    }

    fun setErrorAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesDataStore.setErrorAlertsEnabled(enabled) }
    }

    private fun toCm(input: String, unit: LengthUnit): Double? {
        val v = input.trim().toDoubleOrNull() ?: return null
        return if (unit == LengthUnit.CENTIMETERS) v else TankCalculations.metersToCm(v)
    }

    private fun formatLengthNum(cm: Double, unit: LengthUnit): String =
        if (unit == LengthUnit.CENTIMETERS) "%.1f".format(cm) else "%.2f".format(TankCalculations.cmToMeters(cm))
}
