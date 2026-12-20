package com.smartdosing.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.PumpCalibrationStatus
import com.smartdosing.app.ui.components.AlertBanner
import com.smartdosing.app.ui.components.ConfirmActionDialog
import com.smartdosing.app.ui.components.IndustrialSectionCard
import com.smartdosing.app.ui.components.MetricKeyValueRow
import com.smartdosing.app.ui.components.SyncStatusBadge
import com.smartdosing.app.ui.components.UiFormatters
import com.smartdosing.app.ui.theme.IndustrialColors
import com.smartdosing.app.ui.viewmodel.PumpCalibrationUiState
import com.smartdosing.app.ui.viewmodel.PumpCalibrationViewModel

@Composable
fun PumpCalibrationScreen(
    state: PumpCalibrationUiState,
    viewModel: PumpCalibrationViewModel
) {
    var showConfirmRunDialog by remember { mutableStateOf(false) }
    val isConnected = state.connectionState == DeviceConnectionUiState.CONNECTED ||
        state.connectionState == DeviceConnectionUiState.DEVICE_ERROR ||
        state.connectionState == DeviceConnectionUiState.CONFIGURATION_INCOMPLETE

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.feedbackMessage != null) {
            item { AlertBanner(message = state.feedbackMessage, isError = state.feedbackIsError) }
        }

        item {
            val cal = state.confirmedCalibration
            IndustrialSectionCard(
                title = "Confirmed ESP8266 Pump Calibration",
                subtitle = "No inline flow sensor installed; flow rate is estimated from timed test.",
                icon = Icons.Default.Speed,
                trailing = {
                    if (cal != null) SyncStatusBadge(syncStatus = cal.syncStatus)
                }
            ) {
                MetricKeyValueRow(
                    label = "Calibration Status",
                    value = cal?.calibrationStatus?.label ?: PumpCalibrationStatus.UNCALIBRATED.label,
                    valueColor = if (cal?.calibrationStatus == PumpCalibrationStatus.CALIBRATED) {
                        IndustrialColors.StatusNormal
                    } else IndustrialColors.StatusWarning
                )
                MetricKeyValueRow(
                    label = "Estimated Pump Flow Rate",
                    value = cal?.estimatedFlowRateMlPerSec?.let { "%.2f ml/s".format(it) } ?: "--"
                )
                MetricKeyValueRow(
                    label = "Last Verified Calibration",
                    value = UiFormatters.formatTimestamp(cal?.lastCalibratedEpochMs)
                )
            }
        }

        item {
            IndustrialSectionCard(
                title = "Step 1–4: Run Timed Pump Test",
                subtitle = "Place a measuring container at the outlet before activating the relay."
            ) {
                OutlinedTextField(
                    value = state.durationInput,
                    onValueChange = viewModel::updateDuration,
                    label = { Text("Test Duration (seconds, 3..300)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    enabled = !state.isPumpTestRunning && !state.isSavingCalibration,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                if (state.isPumpTestRunning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                }
                state.pumpTestStatusMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = { showConfirmRunDialog = true },
                    enabled = isConnected && !state.isPumpTestRunning && !state.isSavingCalibration,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isConnected) "Run Pump Test" else "Connect ESP8266 to Run Test")
                }
            }
        }

        item {
            IndustrialSectionCard(
                title = "Step 5–9: Enter Discharge & Save",
                subtitle = "Flow rate = measured quantity (ml) / test duration (s)"
            ) {
                OutlinedTextField(
                    value = state.measuredQuantityInput,
                    onValueChange = viewModel::updateMeasuredQuantity,
                    label = { Text("Measured Discharged Quantity (ml)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    enabled = !state.isPumpTestRunning && !state.isSavingCalibration,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                MetricKeyValueRow(
                    label = "Calculated Estimated Flow Rate",
                    value = state.calculatedPreviewFlowRate?.let { "%.2f ml/s".format(it) } ?: "--"
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = viewModel::saveAndVerifyCalibration,
                    enabled = isConnected && state.measuredQuantityInput.isNotBlank() &&
                        !state.isPumpTestRunning && !state.isSavingCalibration,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (state.isSavingCalibration) "Saving & Verifying..." else "Save Calibration & Read-Back Verify")
                }
            }
        }
    }

    if (showConfirmRunDialog) {
        ConfirmActionDialog(
            title = "Confirm Pump Activation",
            message = "Confirm you are ready to collect the pump discharge. ESP8266 will run the pump for ${state.durationInput} seconds.",
            confirmText = "Start Pump Test",
            onConfirm = {
                showConfirmRunDialog = false
                viewModel.runPumpTest()
            },
            onDismiss = { showConfirmRunDialog = false }
        )
    }
}
