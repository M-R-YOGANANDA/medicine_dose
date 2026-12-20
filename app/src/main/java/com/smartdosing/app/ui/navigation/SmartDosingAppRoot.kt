package com.smartdosing.app.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.model.ConfigShortcutTarget
import com.smartdosing.app.ui.components.DeviceStatePill
import com.smartdosing.app.ui.screens.AlertsScreen
import com.smartdosing.app.ui.screens.ConfigurationStatusScreen
import com.smartdosing.app.ui.screens.DashboardScreen
import com.smartdosing.app.ui.screens.DeviceConnectionScreen
import com.smartdosing.app.ui.screens.OperationLogsScreen
import com.smartdosing.app.ui.screens.PumpCalibrationScreen
import com.smartdosing.app.ui.screens.SettingsScreen
import com.smartdosing.app.ui.theme.SmartMedicineDosingTheme
import com.smartdosing.app.ui.viewmodel.AlertsViewModel
import com.smartdosing.app.ui.viewmodel.AppShellViewModel
import com.smartdosing.app.ui.viewmodel.AppViewModelFactory
import com.smartdosing.app.ui.viewmodel.ConnectionViewModel
import com.smartdosing.app.ui.viewmodel.DashboardViewModel
import com.smartdosing.app.ui.viewmodel.LogsViewModel
import com.smartdosing.app.ui.viewmodel.PumpCalibrationViewModel
import com.smartdosing.app.ui.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartDosingAppRoot(container: AppContainer) {
    val factory = remember(container) { AppViewModelFactory(container) }
    val shellVm: AppShellViewModel = viewModel(factory = factory)
    val shellState by shellVm.uiState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRouteName = backStackEntry?.destination?.route ?: AppRoute.DASHBOARD.route
    val currentRoute = AppRoute.entries.find { it.route == currentRouteName } ?: AppRoute.DASHBOARD

    fun navigateToTab(route: AppRoute) {
        navController.navigate(route.route) {
            popUpTo(AppRoute.DASHBOARD.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun navigateToDetail(route: AppRoute) {
        navController.navigate(route.route) {
            launchSingleTop = true
        }
    }

    SmartMedicineDosingTheme(themePreference = shellState.preferences.themePreference) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = currentRoute.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                    },
                    navigationIcon = {
                        if (!currentRoute.isTopLevelTab) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        DeviceStatePill(
                            state = shellState.connectionUiState,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                NavigationBar {
                    BottomTabRoutes.forEach { tab ->
                        val isSelected = currentRoute == tab ||
                            (tab == AppRoute.SETTINGS && !currentRoute.isTopLevelTab)
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { navigateToTab(tab) },
                            icon = {
                                if (tab == AppRoute.ALERTS && shellState.activeErrorCount > 0) {
                                    BadgedBox(badge = { Badge { Text("${shellState.activeErrorCount}") } }) {
                                        Icon(tab.icon, contentDescription = tab.shortLabel)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.shortLabel)
                                }
                            },
                            label = { Text(tab.shortLabel) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = AppRoute.DASHBOARD.route,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                composable(AppRoute.DASHBOARD.route) {
                    val vm: DashboardViewModel = viewModel(factory = factory)
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    val msg by vm.actionMessage.collectAsStateWithLifecycle()
                    DashboardScreen(
                        state = state,
                        actionMessage = msg,
                        onRefresh = vm::refresh,
                        onMeasureWater = vm::measureWater,
                        onRetryConnection = vm::retryConnection,
                        onNavigate = { target ->
                            if (target.isTopLevelTab) navigateToTab(target) else navigateToDetail(target)
                        }
                    )
                }

                composable(AppRoute.SETTINGS.route) {
                    val vm: SettingsViewModel = viewModel(factory = factory)
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    SettingsScreen(
                        state = state,
                        viewModel = vm,
                        onNavigate = { target ->
                            if (target.isTopLevelTab) navigateToTab(target) else navigateToDetail(target)
                        }
                    )
                }

                composable(AppRoute.DEVICE_CONNECTION.route) {
                    val vm: ConnectionViewModel = viewModel(factory = factory)
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    DeviceConnectionScreen(state = state, viewModel = vm)
                }

                composable(AppRoute.CONFIGURATION_STATUS.route) {
                    val vm: SettingsViewModel = viewModel(factory = factory)
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    ConfigurationStatusScreen(
                        state = state,
                        onRefreshVerification = vm::refreshFromDevice,
                        onNavigateShortcut = { shortcut ->
                            when (shortcut) {
                                ConfigShortcutTarget.CONNECTION -> navigateToDetail(AppRoute.DEVICE_CONNECTION)
                                ConfigShortcutTarget.PUMP_CALIBRATION -> navigateToDetail(AppRoute.PUMP_CALIBRATION)
                                ConfigShortcutTarget.TANK,
                                ConfigShortcutTarget.SENSOR,
                                ConfigShortcutTarget.MEDICINE,
                                ConfigShortcutTarget.AUTO_DOSING -> navigateToTab(AppRoute.SETTINGS)
                            }
                        }
                    )
                }

                composable(AppRoute.PUMP_CALIBRATION.route) {
                    val vm: PumpCalibrationViewModel = viewModel(factory = factory)
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    PumpCalibrationScreen(state = state, viewModel = vm)
                }

                composable(AppRoute.ALERTS.route) {
                    val vm: AlertsViewModel = viewModel(factory = factory)
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    AlertsScreen(state = state, viewModel = vm)
                }

                composable(AppRoute.LOGS.route) {
                    val vm: LogsViewModel = viewModel(factory = factory)
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    OperationLogsScreen(state = state, viewModel = vm)
                }
            }
        }
    }
}
