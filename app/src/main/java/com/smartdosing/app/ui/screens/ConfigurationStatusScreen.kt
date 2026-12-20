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
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.ConfigItemState
import com.smartdosing.app.data.model.ConfigShortcutTarget
import com.smartdosing.app.ui.components.IndustrialSectionCard
import com.smartdosing.app.ui.theme.IndustrialColors
import com.smartdosing.app.ui.viewmodel.SettingsScreenUiState

@Composable
fun ConfigurationStatusScreen(
    state: SettingsScreenUiState,
    onRefreshVerification: () -> Unit,
    onNavigateShortcut: (ConfigShortcutTarget) -> Unit
) {
    val report = state.safetyReport

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            IndustrialSectionCard(
                title = "Dosing Safety & Configuration Status",
                subtitle = if (report?.isReadyForAutoDosing == true) {
                    "All ${report.totalCount} safety prerequisites verified."
                } else {
                    "CONFIGURATION INCOMPLETE — ${report?.completedCount ?: 0} of ${report?.totalCount ?: 11} completed."
                },
                icon = Icons.Default.Checklist
            ) {
                Button(
                    onClick = onRefreshVerification,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (state.isBusy) "Verifying..." else "Re-Verify from ESP8266")
                }
            }
        }

        if (report != null) {
            items(report.items, key = { it.id }) { item ->
                val (bg, fg) = when (item.state) {
                    ConfigItemState.COMPLETED -> IndustrialColors.StatusNormalBg to IndustrialColors.StatusNormal
                    ConfigItemState.MISSING -> IndustrialColors.StatusWarningBg to IndustrialColors.StatusWarning
                    ConfigItemState.UNVERIFIED -> IndustrialColors.StatusWarningBg to IndustrialColors.StatusWarning
                    ConfigItemState.INVALID -> IndustrialColors.StatusErrorBg to IndustrialColors.StatusError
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
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = item.state.label,
                                    color = fg,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (item.state != ConfigItemState.COMPLETED) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { onNavigateShortcut(item.shortcut) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Configure / Fix")
                            }
                        }
                    }
                }
            }
        }
    }
}
