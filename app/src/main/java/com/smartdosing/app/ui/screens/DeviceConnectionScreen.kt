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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.WifiConnectionMethod
import com.smartdosing.app.ui.components.AlertBanner
import com.smartdosing.app.ui.components.DeviceStatePill
import com.smartdosing.app.ui.components.IndustrialSectionCard
import com.smartdosing.app.ui.components.MetricKeyValueRow
import com.smartdosing.app.ui.components.UiFormatters
import com.smartdosing.app.ui.theme.IndustrialColors
import com.smartdosing.app.ui.viewmodel.ConnectionScreenUiState
import com.smartdosing.app.ui.viewmodel.ConnectionViewModel

@Composable
fun DeviceConnectionScreen(
    state: ConnectionScreenUiState,
    viewModel: ConnectionViewModel
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.actionFeedback != null) {
            item { AlertBanner(message = state.actionFeedback, isError = state.actionIsError) }
        }

        // Current Connection Status
        item {
            IndustrialSectionCard(
                title = "Connection Status",
                icon = Icons.Default.Wifi,
                trailing = { DeviceStatePill(state = state.uiState) }
            ) {
                Text(state.statusMessage, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                MetricKeyValueRow("Verified Device ID", state.verifiedDeviceId ?: "--")
                MetricKeyValueRow("Last Successful Sync", UiFormatters.formatTimestamp(state.lastSuccessfulSyncMs))
            }
        }

        // Wi-Fi Mode & Endpoint Configuration
        item {
            IndustrialSectionCard(
                title = "ESP8266 Endpoint & Credentials",
                subtitle = "Credentials are stored encrypted and never shown in plain text after saving.",
                icon = Icons.Default.Lock
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WifiConnectionMethod.entries.forEach { method ->
                        FilterChip(
                            selected = state.connectionMethod == method,
                            onClick = { viewModel.selectConnectionMethod(method) },
                            label = { Text(method.displayName) }
                        )
                    }
                }
                Text(
                    text = state.connectionMethod.helperText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = state.ipInput,
                    onValueChange = viewModel::updateIp,
                    label = { Text("ESP8266 IP Address") },
                    placeholder = {
                        Text(
                            if (state.connectionMethod == WifiConnectionMethod.ESP8266_HOTSPOT) "192.168.4.1"
                            else "e.g. 192.168.1.50"
                        )
                    },
                    supportingText = {
                        Text("Use actual ESP8266 IP on router or hotspot. Never use 10.0.2.2.")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = state.portInput,
                    onValueChange = viewModel::updatePort,
                    label = { Text("HTTP Port (default 80)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = state.usernameInput,
                    onValueChange = viewModel::updateUsername,
                    label = { Text("HTTP Basic Auth Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = state.passwordInput,
                    onValueChange = viewModel::updatePassword,
                    label = { Text("HTTP Basic Auth Password") },
                    placeholder = {
                        Text(
                            if (state.hasSavedEncryptedPassword) "Saved encrypted (enter to update)"
                            else "Enter ESP8266 password"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = viewModel::saveAndConnect,
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.isBusy) "Connecting..." else "Save & Connect")
                    }
                    OutlinedButton(
                        onClick = viewModel::testConnection,
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Test Connection")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = viewModel::retryConnection,
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Retry")
                    }
                    OutlinedButton(
                        onClick = viewModel::disconnect,
                        enabled = !state.isBusy && state.uiState != DeviceConnectionUiState.DISCONNECTED,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Disconnect")
                    }
                }
            }
        }

        // Local-network security disclaimer (Section 4)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = IndustrialColors.StatusWarningBg),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, IndustrialColors.StatusWarning.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = IndustrialColors.StatusWarning)
                    Text(
                        text = "Local Network Notice: ESP8266 firmware uses HTTP Basic Authentication over plain HTTP. Restrict usage to a trusted local Wi-Fi network and do not expose the device to the public internet.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
