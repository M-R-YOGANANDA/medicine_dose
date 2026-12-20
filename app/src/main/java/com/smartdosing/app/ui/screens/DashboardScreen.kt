package com.smartdosing.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.ui.components.AlertBanner
import com.smartdosing.app.ui.components.DeviceStatePill
import com.smartdosing.app.ui.components.IndustrialSectionCard
import com.smartdosing.app.ui.components.MetricKeyValueRow
import com.smartdosing.app.ui.components.UiFormatters
import com.smartdosing.app.ui.navigation.AppRoute
import com.smartdosing.app.ui.theme.IndustrialColors
import com.smartdosing.app.ui.viewmodel.DashboardUiState

@Composable
fun DashboardScreen(
    state: DashboardUiState,
    actionMessage: String?,
    onRefresh: () -> Unit,
    onMeasureWater: () -> Unit,
    onRetryConnection: () -> Unit,
    onNavigate: (AppRoute) -> Unit
) {
    val isDisconnected = state.effectiveDeviceState == DeviceConnectionUiState.DISCONNECTED ||
        state.effectiveDeviceState == DeviceConnectionUiState.AUTHENTICATION_FAILED ||
        state.effectiveDeviceState == DeviceConnectionUiState.DATA_INVALID ||
        state.effectiveDeviceState == DeviceConnectionUiState.DATA_STALE

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Status Card
        item {
            IndustrialSectionCard(
                title = "ESP8266 Status",
                subtitle = state.deviceHostLabel,
                trailing = { DeviceStatePill(state = state.effectiveDeviceState) }
            ) {
                Text(
                    text = state.statusBannerText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isDisconnected) IndustrialColors.StatusError
                    else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                MetricKeyValueRow(
                    label = "Last Successful Sync",
                    value = UiFormatters.formatTimestamp(state.lastSuccessfulSyncMs)
                )
                if (isDisconnected) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRetryConnection,
                        enabled = !state.isRetryingConnection && !state.isRefreshing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isRetryingConnection) "Retrying Connection..." else "Retry Connection")
                    }
                }
            }
        }

        if (actionMessage != null) {
            item {
                AlertBanner(
                    message = actionMessage,
                    isError = actionMessage.contains("fail", ignoreCase = true) ||
                        actionMessage.contains("invalid", ignoreCase = true) ||
                        actionMessage.contains("disconnected", ignoreCase = true) ||
                        actionMessage.contains("disabled", ignoreCase = true)
                )
            }
        }

        // Active Device Error Alert Summary (only shown when verified active error exists)
        if (!state.activeErrorSummary.isNullOrBlank()) {
            item {
                Card(
                    onClick = { onNavigate(AppRoute.ALERTS) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = IndustrialColors.StatusErrorBg),
                    border = BorderStroke(1.dp, IndustrialColors.StatusError.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = IndustrialColors.StatusError)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ACTUAL DEVICE ERROR",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = IndustrialColors.StatusError
                            )
                            Text(
                                text = state.activeErrorSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Configuration Incomplete Callout (when connected or missing items)
        if (state.configurationIncompleteCount > 0 && !isDisconnected) {
            item {
                Card(
                    onClick = { onNavigate(AppRoute.CONFIGURATION_STATUS) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = IndustrialColors.StatusWarningBg),
                    border = BorderStroke(1.dp, IndustrialColors.StatusWarning.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "CONFIGURATION REQUIRED (${state.configurationIncompleteCount} incomplete item(s))",
                            style = MaterialTheme.typography.titleSmall,
                            color = IndustrialColors.StatusWarning
                        )
                        Text(
                            text = "Tap to view missing or unverified setup items before enabling automatic dosing.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        // Main Operational Data Card 1: Water Monitoring
        item {
            IndustrialSectionCard(
                title = "Water Tank",
                icon = Icons.Default.WaterDrop
            ) {
                MetricKeyValueRow(
                    label = "Current Water Quantity",
                    value = state.waterQuantityText,
                    helper = state.waterQuantitySubtext,
                    valueColor = if (state.waterQuantityText == "--" || state.waterQuantityText.contains("INVALID") ||
                        state.waterQuantityText.contains("NOT AVAILABLE")
                    ) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                MetricKeyValueRow(
                    label = "Water Tank Capacity",
                    value = state.tankCapacityText,
                    helper = state.tankCapacitySubtext
                )
            }
        }

        // Main Operational Data Card 2: Medicine & Dosage
        item {
            IndustrialSectionCard(
                title = "Medicine Status",
                icon = Icons.Default.Medication
            ) {
                MetricKeyValueRow(
                    label = "Medicine Remaining",
                    value = state.medicineRemainingText,
                    helper = state.medicineRemainingSubtext
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                MetricKeyValueRow(
                    label = "Current Medicine Dosage",
                    value = state.dosageText,
                    helper = state.dosageSubtext
                )
            }
        }

        // Main Operational Data Card 3: Pump & Automatic Dosing
        item {
            IndustrialSectionCard(
                title = "Pump & Automatic Dosing",
                icon = Icons.Default.PowerSettingsNew
            ) {
                MetricKeyValueRow(
                    label = "Pump Status",
                    value = state.pumpStatusText,
                    valueColor = if (state.pumpStatusText.startsWith("ON")) IndustrialColors.StatusNormal
                    else MaterialTheme.colorScheme.onSurface
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                MetricKeyValueRow(
                    label = "Automatic Dosing",
                    value = state.autoDosingStatusText,
                    valueColor = when {
                        state.autoDosingStatusText == "ENABLED" -> IndustrialColors.StatusNormal
                        state.autoDosingStatusText.startsWith("BLOCKED") -> IndustrialColors.StatusWarning
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }

        // Dashboard Actions (ONLY: Refresh, Measure Water, Device Settings)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onRefresh,
                        enabled = !state.isRefreshing && !isDisconnected,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isRefreshing) "Refreshing..." else "Refresh")
                    }
                    Button(
                        onClick = onMeasureWater,
                        enabled = state.canMeasureWater && !state.isRefreshing,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.WaterDrop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Measure Water")
                    }
                }
                OutlinedButton(
                    onClick = { onNavigate(AppRoute.DEVICE_CONNECTION) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Device Settings")
                }
            }
        }
    }
}
