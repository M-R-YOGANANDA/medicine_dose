package com.smartdosing.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

enum class AppRoute(
    val route: String,
    val title: String,
    val shortLabel: String,
    val icon: ImageVector,
    val isTopLevelTab: Boolean
) {
    DASHBOARD("dashboard", "Smart Medicine Dosing System", "Dashboard", Icons.Default.Dashboard, true),
    SETTINGS("settings", "Settings", "Settings", Icons.Default.Settings, true),
    ALERTS("alerts", "Alerts", "Alerts", Icons.Default.Notifications, true),
    LOGS("logs", "Logs", "Logs", Icons.Default.History, true),

    DEVICE_CONNECTION("device_connection", "Device Connection", "Connect", Icons.Default.Wifi, false),
    CONFIGURATION_STATUS("configuration_status", "Configuration Status", "Checklist", Icons.Default.Checklist, false),
    PUMP_CALIBRATION("pump_calibration", "Pump Calibration", "Calibrate", Icons.Default.Speed, false)
}

val BottomTabRoutes = listOf(
    AppRoute.DASHBOARD,
    AppRoute.SETTINGS,
    AppRoute.ALERTS,
    AppRoute.LOGS
)
