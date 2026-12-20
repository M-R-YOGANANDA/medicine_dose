package com.smartdosing.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.local.db.ConfirmedAutoDosingConfigEntity
import com.smartdosing.app.data.local.db.ConfirmedMedicineConfigEntity
import com.smartdosing.app.data.local.db.ConfirmedTankConfigEntity
import com.smartdosing.app.data.local.db.DeviceConnectionConfigEntity
import com.smartdosing.app.data.local.db.ErrorRecordEntity
import com.smartdosing.app.data.local.preferences.AppPreferences
import com.smartdosing.app.data.model.ConfigurationSafetyReport
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.repository.LiveDeviceTelemetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val effectiveDeviceState: DeviceConnectionUiState = DeviceConnectionUiState.DISCONNECTED,
    val statusBannerText: String = "DEVICE NOT CONNECTED",
    val lastSuccessfulSyncMs: Long? = null,
    val deviceHostLabel: String = "Not Configured",
    val isRefreshing: Boolean = false,
    val isRetryingConnection: Boolean = false,
    val canMeasureWater: Boolean = false,

    // Strictly real or verified values; "--" when disconnected, stale, or missing
    val waterQuantityText: String = "--",
    val waterQuantitySubtext: String = "DEVICE NOT CONNECTED",
    val tankCapacityText: String = "--",
    val tankCapacitySubtext: String = "CONFIGURATION REQUIRED",
    val medicineRemainingText: String = "--",
    val medicineRemainingSubtext: String = "DEVICE NOT CONNECTED",
    val dosageText: String = "--",
    val dosageSubtext: String = "CONFIGURATION REQUIRED",
    val pumpStatusText: String = "--",
    val autoDosingStatusText: String = "--",
    val activeErrorSummary: String? = null,
    val configurationIncompleteCount: Int = 0,
    val safetyReport: ConfigurationSafetyReport? = null
)

class DashboardViewModel(private val container: AppContainer) : ViewModel() {

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private val stalenessTicker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(5_000L)
        }
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        container.connectionManager.uiState,
        container.connectionManager.statusMessage,
        container.connectionManager.isRetrying,
        container.connectionManager.savedConfigFlow,
        container.statusRepository.liveTelemetry,
        container.statusRepository.isRefreshing,
        container.configurationRepository.confirmedTankFlow,
        container.configurationRepository.confirmedMedicineFlow,
        container.configurationRepository.confirmedAutoDosingFlow,
        container.errorRepository.activeErrorsFlow,
        container.preferencesDataStore.preferences,
        stalenessTicker
    ) { values ->
        val rawConnState = values[0] as DeviceConnectionUiState
        val statusMessage = values[1] as String
        val isRetrying = values[2] as Boolean
        val savedConn = values[3] as DeviceConnectionConfigEntity?
        val telemetry = values[4] as LiveDeviceTelemetry?
        val isRefreshing = values[5] as Boolean
        val confirmedTank = values[6] as ConfirmedTankConfigEntity?
        val confirmedMed = values[7] as ConfirmedMedicineConfigEntity?
        val confirmedAuto = values[8] as ConfirmedAutoDosingConfigEntity?
        @Suppress("UNCHECKED_CAST")
        val activeErrors = values[9] as List<ErrorRecordEntity>
        @Suppress("UNUSED_VARIABLE")
        val prefs = values[10] as AppPreferences
        val nowMs = values[11] as Long

        val isStale = telemetry != null && telemetry.isStale(nowMs) &&
            (rawConnState == DeviceConnectionUiState.CONNECTED || rawConnState == DeviceConnectionUiState.DEVICE_ERROR)

        val liveAllowed = telemetry != null && !isStale &&
            (rawConnState == DeviceConnectionUiState.CONNECTED || rawConnState == DeviceConnectionUiState.DEVICE_ERROR)

        val criticalErrorCount = activeErrors.count {
            it.severity == com.smartdosing.app.data.model.ErrorSeverity.CRITICAL
        }

        val safetyReport = container.configurationRepository.evaluateCurrentSafetyReport(
            liveTelemetry = telemetry,
            activeCriticalErrorCount = criticalErrorCount
        )

        val effectiveState = when {
            rawConnState == DeviceConnectionUiState.DISCONNECTED -> DeviceConnectionUiState.DISCONNECTED
            rawConnState == DeviceConnectionUiState.CONNECTING -> DeviceConnectionUiState.CONNECTING
            rawConnState == DeviceConnectionUiState.AUTHENTICATION_FAILED -> DeviceConnectionUiState.AUTHENTICATION_FAILED
            rawConnState == DeviceConnectionUiState.DATA_INVALID -> DeviceConnectionUiState.DATA_INVALID
            isStale -> DeviceConnectionUiState.DATA_STALE
            rawConnState == DeviceConnectionUiState.DEVICE_ERROR -> DeviceConnectionUiState.DEVICE_ERROR
            !safetyReport.isReadyForAutoDosing -> DeviceConnectionUiState.CONFIGURATION_INCOMPLETE
            else -> DeviceConnectionUiState.CONNECTED
        }

        val statusPayload = if (liveAllowed) telemetry.status else null
        val latestMeas = if (liveAllowed) telemetry.latestMeasurement else null
        val verifiedWater = if (liveAllowed) telemetry.verifiedWaterCalculation else null

        val tankConfigured = confirmedTank?.tankShape != null &&
            confirmedTank.tankHeightCm != null &&
            confirmedTank.sensorReferenceDistanceCm != null

        val configuredCapacityL = statusPayload?.tankCapacityLiters ?: confirmedTank?.calculatedCapacityLiters
        val configuredDosage = statusPayload?.dosageMlPerLiter ?: confirmedMed?.dosageMlPerLiter

        // Water quantity display rules (Section 5 & 16)
        val (waterQtyStr, waterSubStr) = when {
            !liveAllowed -> "--" to effectiveState.displayLabel
            !tankConfigured -> "CONFIGURATION REQUIRED" to "Configure tank & sensor reference in Settings"
            statusPayload?.sensorConnected == false -> "SENSOR NOT AVAILABLE" to "ESP8266 reports ultrasonic sensor disconnected"
            latestMeas != null && !latestMeas.valid -> "INVALID SENSOR READING" to (latestMeas.errorMessage ?: "Invalid distance reading")
            statusPayload?.sensorValid == false -> "INVALID SENSOR READING" to "Sensor reading failed firmware validation"
            verifiedWater != null && !verifiedWater.isValid -> "INVALID SENSOR READING" to (verifiedWater.validationIssue?.message ?: "Invalid depth")
            verifiedWater != null && verifiedWater.isValid ->
                "%.1f L".format(verifiedWater.waterVolumeLiters) to
                    "Depth %.1f cm (raw %.1f cm)".format(verifiedWater.waterDepthCm, verifiedWater.rawDistanceCm ?: 0.0)
            statusPayload?.waterVolumeLiters != null ->
                "%.1f L".format(statusPayload.waterVolumeLiters) to "Reported by ESP8266"
            else -> "--" to "DATA NOT AVAILABLE"
        }

        // Configured capacity (saved confirmed config or device-reported config, clearly labeled)
        val (capStr, capSubStr) = if (configuredCapacityL != null && configuredCapacityL > 0.0) {
            "%.1f L".format(configuredCapacityL) to "Configured tank capacity (${confirmedTank?.tankShape?.displayName ?: "Verified"})"
        } else {
            "--" to "CONFIGURATION REQUIRED"
        }

        // Medicine remaining (ONLY live from ESP8266, clearly labeled as estimated)
        val medRem = statusPayload?.medicineRemainingMl
        val (medStr, medSubStr) = when {
            !liveAllowed -> "--" to effectiveState.displayLabel
            medRem == null -> "--" to "DATA NOT AVAILABLE"
            else -> "%.0f ml".format(medRem) to "Estimated stock from ESP8266 (no flow sensor)"
        }

        // Configured dosage
        val (dosageStr, dosageSubStr) = if (configuredDosage != null && configuredDosage > 0.0) {
            "%.2f ml/L".format(configuredDosage) to "Configured dosage"
        } else {
            "--" to "CONFIGURATION REQUIRED"
        }

        // Pump status (ONLY live)
        val pumpStr = when {
            !liveAllowed -> "--"
            statusPayload?.pumpRunning == true -> "ON (Running)"
            statusPayload?.pumpRunning == false -> "OFF (Standby)"
            else -> "--"
        }

        // Auto dosing status
        val autoStr = when {
            !liveAllowed -> "--"
            !safetyReport.isReadyForAutoDosing && statusPayload?.autoDosingEnabled != true ->
                "BLOCKED — CONFIGURATION INCOMPLETE"
            statusPayload?.autoDosingEnabled == true -> "ENABLED"
            statusPayload?.autoDosingEnabled == false -> "DISABLED"
            confirmedAuto?.enabled == true -> "ENABLED (Verify live)"
            else -> "--"
        }

        val liveErrorMsg = statusPayload?.activeErrorMessage
        val errorSummary = when {
            liveAllowed && !liveErrorMsg.isNullOrBlank() -> liveErrorMsg
            activeErrors.isNotEmpty() ->
                "${activeErrors.first().title}: ${activeErrors.first().description}"
            else -> null
        }

        val incompleteCount = safetyReport.items.count {
            it.state != com.smartdosing.app.data.model.ConfigItemState.COMPLETED
        }

        val canMeasure = (rawConnState == DeviceConnectionUiState.CONNECTED ||
            rawConnState == DeviceConnectionUiState.DEVICE_ERROR) && tankConfigured

        DashboardUiState(
            effectiveDeviceState = effectiveState,
            statusBannerText = if (effectiveState == DeviceConnectionUiState.CONNECTED) {
                "Connected to ${statusPayload?.deviceId ?: "ESP8266"}"
            } else {
                statusMessage
            },
            lastSuccessfulSyncMs = savedConn?.lastSuccessfulSyncEpochMs,
            deviceHostLabel = if (savedConn?.ipAddress?.isNotBlank() == true) {
                "${savedConn.ipAddress}:${savedConn.port} (${savedConn.connectionMethod.displayName})"
            } else {
                "No ESP8266 IP configured"
            },
            isRefreshing = isRefreshing,
            isRetryingConnection = isRetrying,
            canMeasureWater = canMeasure,
            waterQuantityText = waterQtyStr,
            waterQuantitySubtext = waterSubStr,
            tankCapacityText = capStr,
            tankCapacitySubtext = capSubStr,
            medicineRemainingText = medStr,
            medicineRemainingSubtext = medSubStr,
            dosageText = dosageStr,
            dosageSubtext = dosageSubStr,
            pumpStatusText = pumpStr,
            autoDosingStatusText = autoStr,
            activeErrorSummary = errorSummary,
            configurationIncompleteCount = incompleteCount,
            safetyReport = safetyReport
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState()
    )

    fun refresh() {
        viewModelScope.launch {
            val res = container.statusRepository.refreshStatusOnce()
            if (res !is Esp8266CallResult.Success) {
                val msg = when (res) {
                    is Esp8266CallResult.AuthFailure -> res.detail
                    is Esp8266CallResult.NetworkFailure -> res.detail
                    is Esp8266CallResult.InvalidResponse -> res.detail
                    is Esp8266CallResult.DeviceRejected -> res.detail
                    is Esp8266CallResult.Success -> ""
                }
                _actionMessage.value = msg
            } else {
                container.configurationRepository.syncConfirmedConfigsFromDevice()
                _actionMessage.value = "Verified status refreshed from ESP8266."
            }
        }
    }

    fun measureWater() {
        if (!uiState.value.canMeasureWater) {
            _actionMessage.value = "Measure Water disabled: connect to ESP8266 and complete tank/sensor configuration first."
            return
        }
        viewModelScope.launch {
            when (val res = container.statusRepository.measureWaterNow()) {
                is Esp8266CallResult.Success -> {
                    val m = res.data
                    _actionMessage.value = if (m.valid) {
                        "Water measured: distance %.1f cm".format(m.rawDistanceCm ?: 0.0)
                    } else {
                        "Measurement failed: ${m.errorMessage ?: "Invalid ultrasonic reading"}"
                    }
                }
                is Esp8266CallResult.AuthFailure -> _actionMessage.value = res.detail
                is Esp8266CallResult.NetworkFailure -> _actionMessage.value = res.detail
                is Esp8266CallResult.InvalidResponse -> _actionMessage.value = res.detail
                is Esp8266CallResult.DeviceRejected -> _actionMessage.value = res.detail
            }
        }
    }

    fun retryConnection() {
        viewModelScope.launch {
            val res = container.connectionManager.retrySavedConnection { _, payload ->
                container.statusRepository.onVerifiedConnected(payload)
            }
            _actionMessage.value = res.message
        }
    }

    fun clearMessage() {
        _actionMessage.value = null
    }
}
