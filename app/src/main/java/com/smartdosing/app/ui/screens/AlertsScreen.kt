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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.ErrorStatus
import com.smartdosing.app.ui.components.IndustrialSectionCard
import com.smartdosing.app.ui.components.MetricKeyValueRow
import com.smartdosing.app.ui.components.UiFormatters
import com.smartdosing.app.ui.theme.IndustrialColors
import com.smartdosing.app.ui.viewmodel.AlertFilterTab
import com.smartdosing.app.ui.viewmodel.AlertsUiState
import com.smartdosing.app.ui.viewmodel.AlertsViewModel

@Composable
fun AlertsScreen(
    state: AlertsUiState,
    viewModel: AlertsViewModel
) {
    val isConnected = state.connectionUiState == DeviceConnectionUiState.CONNECTED ||
        state.connectionUiState == DeviceConnectionUiState.DEVICE_ERROR ||
        state.connectionUiState == DeviceConnectionUiState.CONFIGURATION_INCOMPLETE

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            IndustrialSectionCard(
                title = "Device & Synchronization Alerts",
                subtitle = "Shows only verified ESP8266 hardware errors and real communication failures.",
                icon = Icons.Default.ErrorOutline
            ) {
                Text(
                    text = "Hardware error LED on ESP8266 is controlled directly by the device firmware.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::refreshStatusForAlerts,
                    enabled = isConnected,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isConnected) "Check ESP8266 Errors Now" else "Connect ESP8266 to Check Live Errors")
                }
            }
        }

        item {
            TabRow(selectedTabIndex = state.selectedTab.ordinal) {
                AlertFilterTab.entries.forEach { tab ->
                    Tab(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = {
                            Text(
                                if (tab == AlertFilterTab.ACTIVE && state.activeCount > 0) {
                                    "${tab.label} (${state.activeCount})"
                                } else tab.label
                            )
                        }
                    )
                }
            }
        }

        if (state.errors.isEmpty()) {
            item {
                IndustrialSectionCard(title = "No ${state.selectedTab.label} Alerts") {
                    Text(
                        text = "No verified device errors or synchronization failures recorded.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(state.errors, key = { it.errorKey }) { error ->
            val isActive = error.status == ErrorStatus.ACTIVE
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    1.dp,
                    if (isActive) IndustrialColors.StatusError.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = error.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = if (isActive) IndustrialColors.StatusErrorBg else IndustrialColors.StatusNormalBg,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = error.status.label,
                                color = if (isActive) IndustrialColors.StatusError else IndustrialColors.StatusNormal,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(error.description, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    if (!error.errorCode.isNullOrBlank()) {
                        MetricKeyValueRow("Error Code", error.errorCode)
                    }
                    MetricKeyValueRow("Source", error.source.label)
                    MetricKeyValueRow("Last Occurrence", UiFormatters.formatTimestamp(error.lastOccurrenceEpochMs))
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Recommended Action: ${error.recommendedAction}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}
