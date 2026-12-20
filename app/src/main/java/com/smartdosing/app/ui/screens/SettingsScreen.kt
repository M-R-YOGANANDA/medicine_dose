package com.smartdosing.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.LengthUnit
import com.smartdosing.app.data.model.TankCalculations
import com.smartdosing.app.data.model.TankShape
import com.smartdosing.app.data.model.ThemePreference
import com.smartdosing.app.ui.components.AlertBanner
import com.smartdosing.app.ui.components.ConfirmActionDialog
import com.smartdosing.app.ui.components.DeviceStatePill
import com.smartdosing.app.ui.components.IndustrialSectionCard
import com.smartdosing.app.ui.components.MetricKeyValueRow
import com.smartdosing.app.ui.components.SyncStatusBadge
import com.smartdosing.app.ui.components.UiFormatters
import com.smartdosing.app.ui.navigation.AppRoute
import com.smartdosing.app.ui.theme.IndustrialColors
import com.smartdosing.app.ui.viewmodel.SettingsScreenUiState
import com.smartdosing.app.ui.viewmodel.SettingsViewModel

@Composable
fun SettingsScreen(
    state: SettingsScreenUiState,
    viewModel: SettingsViewModel,
    onNavigate: (AppRoute) -> Unit
) {
    var expandTank by remember { mutableStateOf(false) }
    var expandSensor by remember { mutableStateOf(false) }
    var expandMedicine by remember { mutableStateOf(false) }
    var expandAuto by remember { mutableStateOf(false) }
    var expandPrefs by remember { mutableStateOf(false) }

    var showEnableAutoDialog by remember { mutableStateOf(false) }
    var showConfirmRefDialog by remember { mutableStateOf(false) }

    val unit = state.preferences.preferredLengthUnit
    val isConnected = state.connectionUiState == DeviceConnectionUiState.CONNECTED ||
        state.connectionUiState == DeviceConnectionUiState.DEVICE_ERROR ||
        state.connectionUiState == DeviceConnectionUiState.CONFIGURATION_INCOMPLETE

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.feedbackMessage != null) {
            item { AlertBanner(message = state.feedbackMessage, isError = state.feedbackIsError) }
        }

        // Shortcut 1: Device Connection
        item {
            SettingsNavCard(
                title = "Device Connection",
                subtitle = if (state.connectionConfig?.ipAddress?.isNotBlank() == true) {
                    "${state.connectionConfig.ipAddress}:${state.connectionConfig.port} (${state.connectionConfig.connectionMethod.displayName})"
                } else {
                    "Configure ESP8266 IP, port, username & password"
                },
                icon = Icons.Default.Wifi,
                trailing = { DeviceStatePill(state = state.connectionUiState) },
                onClick = { onNavigate(AppRoute.DEVICE_CONNECTION) }
            )
        }

        // Shortcut 2: Configuration Status (Screen 6)
        item {
            val report = state.safetyReport
            SettingsNavCard(
                title = "Configuration Status",
                subtitle = if (report?.isReadyForAutoDosing == true) {
                    "All ${report.totalCount} safety checks completed"
                } else {
                    "${report?.completedCount ?: 0}/${report?.totalCount ?: 11} safety prerequisites verified"
                },
                icon = Icons.Default.Checklist,
                onClick = { onNavigate(AppRoute.CONFIGURATION_STATUS) }
            )
        }

        // Shortcut 3: Pump Calibration
        item {
            val cal = state.confirmedCalibration
            SettingsNavCard(
                title = "Pump Calibration",
                subtitle = cal?.estimatedFlowRateMlPerSec?.let {
                    "${cal.calibrationStatus.label} — Est. %.2f ml/s".format(it)
                } ?: "Not calibrated — required before automatic dosing",
                icon = Icons.Default.Speed,
                onClick = { onNavigate(AppRoute.PUMP_CALIBRATION) }
            )
        }

        // Category: Tank Configuration
        item {
            val confirmed = state.confirmedTank
            ExpandableSettingsCard(
                title = "Tank Configuration",
                subtitle = confirmed?.calculatedCapacityLiters?.let {
                    "Confirmed: ${confirmed.tankShape?.displayName ?: ""} (%.1f L)".format(it)
                } ?: "CONFIGURATION REQUIRED",
                icon = Icons.Default.WaterDrop,
                expanded = expandTank,
                onToggle = { expandTank = !expandTank }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TankShape.entries.forEach { shape ->
                        FilterChip(
                            selected = state.form.tankShape == shape,
                            onClick = { viewModel.updateForm { it.copy(tankShape = shape) } },
                            label = { Text(shape.displayName) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LengthUnit.entries.forEach { u ->
                        FilterChip(
                            selected = unit == u,
                            onClick = { viewModel.switchLengthUnit(u) },
                            label = { Text(u.symbol) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = state.form.heightInput,
                    onValueChange = { v -> viewModel.updateForm { it.copy(heightInput = v) } },
                    label = { Text("Internal Tank Height (${unit.symbol})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (state.form.tankShape == TankShape.CYLINDRICAL) {
                    OutlinedTextField(
                        value = state.form.radiusInput,
                        onValueChange = { v -> viewModel.updateForm { it.copy(radiusInput = v) } },
                        label = { Text("Internal Tank Radius (${unit.symbol})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = state.form.sideLengthInput,
                        onValueChange = { v -> viewModel.updateForm { it.copy(sideLengthInput = v) } },
                        label = { Text("Internal Tank Side Length (${unit.symbol})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                val hCm = state.form.heightInput.toDoubleOrNull()?.let {
                    if (unit == LengthUnit.METERS) TankCalculations.metersToCm(it) else it
                } ?: 0.0
                val rCm = state.form.radiusInput.toDoubleOrNull()?.let {
                    if (unit == LengthUnit.METERS) TankCalculations.metersToCm(it) else it
                } ?: 0.0
                val sCm = state.form.sideLengthInput.toDoubleOrNull()?.let {
                    if (unit == LengthUnit.METERS) TankCalculations.metersToCm(it) else it
                } ?: 0.0
                val previewCap = TankCalculations.calculateTankCapacityLiters(state.form.tankShape, hCm, rCm, sCm)
                MetricKeyValueRow(
                    label = "Calculated Capacity Preview",
                    value = if (previewCap > 0.0) "%.1f L".format(previewCap) else "--"
                )
                if (confirmed != null) {
                    MetricKeyValueRow("Confirmed on ESP8266", confirmed.syncStatus.label)
                }
                if (state.pendingSettings?.tankSyncError != null) {
                    Text(
                        text = "Last sync error: ${state.pendingSettings.tankSyncError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndustrialColors.StatusError
                    )
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { viewModel.saveTankAndSensorConfig(markReferenceVerified = state.form.referenceVerified) },
                    enabled = isConnected && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (state.isBusy) "Syncing..." else "Save & Verify Tank on ESP8266")
                }
            }
        }

        // Category: Sensor Configuration
        item {
            val status = state.liveTelemetry?.status
            val confirmedTank = state.confirmedTank
            ExpandableSettingsCard(
                title = "Sensor Configuration",
                subtitle = confirmedTank?.sensorReferenceDistanceCm?.let {
                    "Ref: %.1f cm (%s)".format(it, if (confirmedTank.sensorReferenceVerified) "Verified" else "Unverified")
                } ?: "Empty-tank reference verification required",
                icon = Icons.Default.Sensors,
                expanded = expandSensor,
                onToggle = { expandSensor = !expandSensor }
            ) {
                MetricKeyValueRow(
                    label = "Sensor Connection",
                    value = when {
                        !isConnected -> "--"
                        status?.sensorConnected == true -> "Connected"
                        status?.sensorConnected == false -> "SENSOR NOT AVAILABLE"
                        else -> "--"
                    }
                )
                MetricKeyValueRow(
                    label = "Latest Valid Distance",
                    value = if (isConnected && status?.sensorValid != false && status?.rawDistanceCm != null) {
                        "%.1f cm".format(status.rawDistanceCm)
                    } else "--"
                )
                MetricKeyValueRow(
                    label = "Confirmed Reference Distance",
                    value = confirmedTank?.sensorReferenceDistanceCm?.let { "%.1f cm".format(it) } ?: "--"
                )
                MetricKeyValueRow(
                    label = "Last Measurement",
                    value = UiFormatters.formatTimestamp(status?.lastMeasurementEpochMs)
                )
                val statusErrMsg = status?.activeErrorMessage
                if (!statusErrMsg.isNullOrBlank()) {
                    MetricKeyValueRow("Sensor / Device Error", statusErrMsg, valueColor = IndustrialColors.StatusError)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = viewModel::measureEmptyTankReference,
                    enabled = isConnected && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Measure Empty-Tank Reference (ESP8266)")
                }
                state.form.pendingReferenceMeasurementCm?.let { captured ->
                    Spacer(Modifier.height(8.dp))
                    AlertBanner(
                        message = "Measured %.1f cm. Confirm ONLY if tank was empty.".format(captured),
                        isError = false
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showConfirmRefDialog = true },
                            modifier = Modifier.weight(1f)
                        ) { Text("Verify & Save") }
                        OutlinedButton(
                            onClick = viewModel::dismissCapturedReference,
                            modifier = Modifier.weight(1f)
                        ) { Text("Discard") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.form.referenceInput,
                    onValueChange = { v -> viewModel.updateForm { it.copy(referenceInput = v, referenceVerified = false) } },
                    label = { Text("Manual Verified Reference Distance (${unit.symbol})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showConfirmRefDialog = true },
                    enabled = isConnected && !state.isBusy && state.form.referenceInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Verify & Save Manual Reference")
                }
            }
        }

        // Category: Medicine Configuration
        item {
            val med = state.confirmedMedicine
            ExpandableSettingsCard(
                title = "Medicine Configuration",
                subtitle = med?.dosageMlPerLiter?.let { "%.2f ml/L | Cap %.0f ml".format(it, med.storageCapacityMl ?: 0.0) }
                    ?: "Configure dosage & storage capacity",
                icon = Icons.Default.Medication,
                expanded = expandMedicine,
                onToggle = { expandMedicine = !expandMedicine }
            ) {
                MetricKeyValueRow(
                    label = "Configured Capacity",
                    value = med?.storageCapacityMl?.let { "%.0f ml".format(it) } ?: "--"
                )
                MetricKeyValueRow(
                    label = "ESP8266 Estimated Remaining",
                    value = (state.liveTelemetry?.status?.medicineRemainingMl ?: med?.estimatedRemainingMl)?.let { "%.0f ml".format(it) } ?: "--",
                    helper = "Estimated by firmware from calibrated pump runtime (no flow sensor)"
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.form.dosageInput,
                    onValueChange = { v -> viewModel.updateForm { it.copy(dosageInput = v) } },
                    label = { Text("Medicine Dosage (ml/L)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.form.capacityInput,
                    onValueChange = { v -> viewModel.updateForm { it.copy(capacityInput = v) } },
                    label = { Text("Medicine Storage Capacity (ml)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.form.currentQuantityInput,
                    onValueChange = { v -> viewModel.updateForm { it.copy(currentQuantityInput = v) } },
                    label = { Text("Current Medicine Quantity (ml)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::saveMedicineSettings,
                    enabled = isConnected && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save & Verify Medicine Settings")
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                OutlinedTextField(
                    value = state.form.refillInput,
                    onValueChange = { v -> viewModel.updateForm { it.copy(refillInput = v) } },
                    label = { Text("Refill Quantity Added (ml)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = viewModel::performRefill,
                    enabled = isConnected && !state.isBusy && state.form.refillInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Send Refill & Read-Back Verify")
                }
            }
        }

        // Category: Automatic Dosing Settings
        item {
            val auto = state.confirmedAutoDosing
            val safety = state.safetyReport
            ExpandableSettingsCard(
                title = "Automatic Dosing Settings",
                subtitle = if (auto?.enabled == true) "Enabled on ESP8266" else "Disabled",
                icon = Icons.Default.Autorenew,
                expanded = expandAuto,
                onToggle = { expandAuto = !expandAuto }
            ) {
                MetricKeyValueRow(
                    label = "ESP8266 Auto Dosing",
                    value = if (auto?.enabled == true) "ENABLED" else "DISABLED"
                )
                MetricKeyValueRow(
                    label = "Safety Verification",
                    value = if (safety?.isReadyForAutoDosing == true) "READY" else "CONFIGURATION INCOMPLETE",
                    valueColor = if (safety?.isReadyForAutoDosing == true) IndustrialColors.StatusNormal else IndustrialColors.StatusWarning
                )
                MetricKeyValueRow(
                    label = "Measurement Interval",
                    value = auto?.measurementIntervalMinutes?.let { "$it min" } ?: "--"
                )
                MetricKeyValueRow(
                    label = "Last Dosing Operation",
                    value = UiFormatters.formatTimestamp(auto?.lastDosingEpochMs)
                )
                MetricKeyValueRow(
                    label = "Next Scheduled Check",
                    value = UiFormatters.formatTimestamp(auto?.nextScheduledMeasurementEpochMs)
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.form.autoIntervalMinutesInput,
                    onValueChange = { v -> viewModel.updateForm { it.copy(autoIntervalMinutesInput = v) } },
                    label = { Text("Measurement Interval (minutes)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (safety?.isReadyForAutoDosing == false) {
                    Text(
                        text = "Blocked until complete: ${safety.blockingReasons.firstOrNull().orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = IndustrialColors.StatusWarning
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onNavigate(AppRoute.CONFIGURATION_STATUS) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Inspect Missing Configuration Items")
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { showEnableAutoDialog = true },
                        enabled = isConnected && !state.isBusy && (safety?.isReadyForAutoDosing == true),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Enable Auto")
                    }
                    OutlinedButton(
                        onClick = { viewModel.setAutoDosingEnabled(false) },
                        enabled = isConnected && !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Disable Auto")
                    }
                }
            }
        }

        // Category: App Preferences & Sync History
        item {
            ExpandableSettingsCard(
                title = "Preferences & Sync History",
                subtitle = "Theme, units, alerts & verification audit",
                icon = Icons.Default.Palette,
                expanded = expandPrefs,
                onToggle = { expandPrefs = !expandPrefs }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { theme ->
                        FilterChip(
                            selected = state.preferences.themePreference == theme,
                            onClick = { viewModel.setThemePreference(theme) },
                            label = { Text(theme.label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Background Device Error Alerts", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.preferences.errorAlertsEnabled,
                        onCheckedChange = viewModel::setErrorAlertsEnabled
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = viewModel::refreshFromDevice,
                    enabled = isConnected && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Pull Confirmed Config from ESP8266")
                }
                if (state.syncHistory.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Recent Sync Verification History", style = MaterialTheme.typography.titleSmall)
                    state.syncHistory.take(5).forEach { rec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rec.section, style = MaterialTheme.typography.bodySmall)
                                Text(rec.details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            SyncStatusBadge(syncStatus = rec.status)
                        }
                    }
                }
            }
        }
    }

    if (showConfirmRefDialog) {
        ConfirmActionDialog(
            title = "Confirm Sensor Reference Distance",
            message = "Confirm that this reference distance represents the verified empty-tank distance from the ultrasonic sensor to the tank floor.",
            confirmText = "Confirm & Save",
            onConfirm = {
                showConfirmRefDialog = false
                if (state.form.pendingReferenceMeasurementCm != null) {
                    viewModel.confirmCapturedReference()
                } else {
                    viewModel.saveTankAndSensorConfig(markReferenceVerified = true)
                }
            },
            onDismiss = { showConfirmRefDialog = false }
        )
    }

    if (showEnableAutoDialog) {
        ConfirmActionDialog(
            title = "Enable Automatic Medicine Dosing?",
            message = "All 11 hardware and configuration checks passed. Confirm enabling autonomous dosing on the ESP8266 controller.",
            confirmText = "Enable & Verify",
            onConfirm = {
                showEnableAutoDialog = false
                viewModel.setAutoDosingEnabled(true)
            },
            onDismiss = { showEnableAutoDialog = false }
        )
    }
}

@Composable
private fun SettingsNavCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (trailing != null) trailing()
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun ExpandableSettingsCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    IndustrialSectionCard(
        title = title,
        subtitle = subtitle,
        icon = icon,
        trailing = {
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                modifier = Modifier.clickable(onClick = onToggle)
            )
        }
    ) {
        OutlinedButton(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
            Text(if (expanded) "Hide Parameters" else "Edit / View Parameters")
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 12.dp), content = content)
        }
    }
}
