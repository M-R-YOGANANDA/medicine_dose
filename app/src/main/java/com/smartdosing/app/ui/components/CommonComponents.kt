package com.smartdosing.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.SyncStatus
import com.smartdosing.app.ui.theme.IndustrialColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object UiFormatters {
    private val dateTimeFmt = SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault())
    private val shortTimeFmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())

    fun formatTimestamp(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return "Never"
        return dateTimeFmt.format(Date(epochMs))
    }

    fun formatShortTimestamp(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return "--"
        return shortTimeFmt.format(Date(epochMs))
    }
}

@Composable
fun DeviceStatePill(
    state: DeviceConnectionUiState,
    modifier: Modifier = Modifier
) {
    val (bg, fg, icon) = when (state) {
        DeviceConnectionUiState.CONNECTED -> Triple(
            IndustrialColors.StatusNormalBg,
            IndustrialColors.StatusNormal,
            Icons.Default.CloudDone
        )
        DeviceConnectionUiState.CONNECTING -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary,
            Icons.Default.Sync
        )
        DeviceConnectionUiState.CONFIGURATION_INCOMPLETE,
        DeviceConnectionUiState.DATA_STALE -> Triple(
            IndustrialColors.StatusWarningBg,
            IndustrialColors.StatusWarning,
            Icons.Default.Warning
        )
        DeviceConnectionUiState.AUTHENTICATION_FAILED,
        DeviceConnectionUiState.DEVICE_ERROR,
        DeviceConnectionUiState.DATA_INVALID -> Triple(
            IndustrialColors.StatusErrorBg,
            IndustrialColors.StatusError,
            Icons.Default.Error
        )
        DeviceConnectionUiState.DISCONNECTED -> Triple(
            IndustrialColors.StatusDisconnectedBg,
            IndustrialColors.StatusDisconnected,
            Icons.Default.CloudOff
        )
    }

    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(999.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Text(
                text = state.displayLabel,
                color = fg,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun SyncStatusBadge(
    syncStatus: SyncStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (syncStatus) {
        SyncStatus.SYNCHRONIZED -> IndustrialColors.StatusNormalBg to IndustrialColors.StatusNormal
        SyncStatus.NOT_SYNCED -> IndustrialColors.StatusWarningBg to IndustrialColors.StatusWarning
        SyncStatus.SYNCHRONIZING -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
        SyncStatus.SYNC_FAILED -> IndustrialColors.StatusErrorBg to IndustrialColors.StatusError
    }
    Surface(modifier = modifier, color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = syncStatus.label,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun IndustrialSectionCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (trailing != null) {
                    Spacer(Modifier.width(8.dp))
                    trailing()
                }
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
fun MetricKeyValueRow(
    label: String,
    value: String,
    helper: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (helper != null) {
                Text(
                    text = helper,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

@Composable
fun AlertBanner(
    message: String,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (isError) IndustrialColors.StatusErrorBg else IndustrialColors.StatusNormalBg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (isError) IndustrialColors.StatusError.copy(alpha = 0.4f)
            else IndustrialColors.StatusNormal.copy(alpha = 0.4f)
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.Error else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (isError) IndustrialColors.StatusError else IndustrialColors.StatusNormal
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) Color(0xFF7F1D1D) else Color(0xFF064E3B)
            )
        }
    }
}

@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmText: String = "Confirm",
    dismissText: String = "Cancel",
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (isDestructive) {
                    ButtonDefaults.buttonColors(containerColor = IndustrialColors.StatusError)
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(dismissText)
            }
        }
    )
}
