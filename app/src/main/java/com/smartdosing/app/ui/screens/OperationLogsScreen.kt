package com.smartdosing.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.LogSource
import com.smartdosing.app.ui.components.AlertBanner
import com.smartdosing.app.ui.components.IndustrialSectionCard
import com.smartdosing.app.ui.components.MetricKeyValueRow
import com.smartdosing.app.ui.components.UiFormatters
import com.smartdosing.app.ui.theme.IndustrialColors
import com.smartdosing.app.ui.viewmodel.DateRangeFilter
import com.smartdosing.app.ui.viewmodel.LogsUiState
import com.smartdosing.app.ui.viewmodel.LogsViewModel

@Composable
fun OperationLogsScreen(
    state: LogsUiState,
    viewModel: LogsViewModel
) {
    val context = LocalContext.current

    LaunchedEffect(state.lastExportedFile) {
        val exported = state.lastExportedFile ?: return@LaunchedEffect
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = exported.mimeType
            putExtra(Intent.EXTRA_STREAM, exported.contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share ${exported.file.name}"))
        }
        viewModel.clearLastExport()
    }

    val isConnected = state.connectionState == DeviceConnectionUiState.CONNECTED ||
        state.connectionState == DeviceConnectionUiState.DEVICE_ERROR ||
        state.connectionState == DeviceConnectionUiState.CONFIGURATION_INCOMPLETE

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            IndustrialSectionCard(
                title = "ESP8266 microSD Logs (Cached Locally)",
                subtitle = "Historical records retrieved from ESP8266 — not live telemetry.",
                icon = Icons.Default.CloudDownload
            ) {
                MetricKeyValueRow(
                    label = "Last Log Synchronization",
                    value = UiFormatters.formatTimestamp(state.lastLogSyncEpochMs)
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::loadLogsFromDevice,
                    enabled = isConnected && !state.isLoadingFromDevice,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            state.isLoadingFromDevice -> "Loading Logs from ESP8266..."
                            !isConnected -> "Connect ESP8266 to Load Logs"
                            else -> "Load Logs"
                        }
                    )
                }
                if (state.isLoadingFromDevice) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = viewModel::exportCsv, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export CSV")
                    }
                    OutlinedButton(onClick = viewModel::exportPdf, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export PDF")
                    }
                }
            }
        }

        if (state.firmwareLimitationNote != null) {
            item { AlertBanner(message = state.firmwareLimitationNote, isError = false) }
        }
        if (state.feedbackMessage != null) {
            item { AlertBanner(message = state.feedbackMessage, isError = state.feedbackIsError) }
        }

        // Source, Category, Date, Search filters
        item {
            IndustrialSectionCard(title = "Cached Log Filters (${state.filteredLogs.size} shown)") {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::updateSearch,
                    label = { Text("Search operation, values, or error code") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = state.selectedSource == LogSource.ESP8266_SD_CARD,
                        onClick = { viewModel.selectSource(LogSource.ESP8266_SD_CARD) },
                        label = { Text("ESP8266 SD Card") }
                    )
                    FilterChip(
                        selected = state.selectedSource == LogSource.ANDROID_CLIENT,
                        onClick = { viewModel.selectSource(LogSource.ANDROID_CLIENT) },
                        label = { Text("Android App Events") }
                    )
                    FilterChip(
                        selected = state.selectedSource == null,
                        onClick = { viewModel.selectSource(null) },
                        label = { Text("All Sources") }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DateRangeFilter.entries.forEach { d ->
                            FilterChip(
                                selected = state.dateRangeFilter == d,
                                onClick = { viewModel.selectDateFilter(d) },
                                label = { Text(d.label) }
                            )
                        }
                    }
                    OutlinedButton(onClick = viewModel::toggleSortOrder) {
                        Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.sortNewestFirst) "Newest" else "Oldest")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = state.selectedCategory == null,
                        onClick = { viewModel.selectCategory(null) },
                        label = { Text("All Categories") }
                    )
                    LogCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = state.selectedCategory == cat,
                            onClick = { viewModel.selectCategory(cat) },
                            label = { Text(cat.displayName) }
                        )
                    }
                }
            }
        }

        if (state.filteredLogs.isEmpty()) {
            item {
                IndustrialSectionCard(title = "No Cached Logs") {
                    Text(
                        text = if (state.allLogsCount == 0) {
                            "No ESP8266 logs have been downloaded yet. Connect to your ESP8266 and tap Load Logs."
                        } else {
                            "No cached logs match your active filters."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(state.filteredLogs, key = { it.deviceLogId }) { log ->
            val statusColor = when (log.status) {
                LogResultStatus.SUCCESS -> IndustrialColors.StatusNormal
                LogResultStatus.REJECTED, LogResultStatus.FAILED -> IndustrialColors.StatusError
                LogResultStatus.WARNING -> IndustrialColors.StatusWarning
                LogResultStatus.INFO -> MaterialTheme.colorScheme.primary
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = statusColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "${log.source.label} • ${log.status.label}",
                                color = statusColor,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                        Text(
                            text = "Cached",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(log.operationType, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "${log.category.displayName} • ${UiFormatters.formatTimestamp(log.timestampEpochMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (log.relevantValues.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(log.relevantValues, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (log.resultSummary.isNotBlank()) {
                        Text(log.resultSummary, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!log.errorCode.isNullOrBlank()) {
                        Text(
                            text = "Error Code: ${log.errorCode}",
                            style = MaterialTheme.typography.labelMedium,
                            color = IndustrialColors.StatusError
                        )
                    }
                }
            }
        }
    }
}
