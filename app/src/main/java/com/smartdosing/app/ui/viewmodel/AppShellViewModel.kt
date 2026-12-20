package com.smartdosing.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.local.preferences.AppPreferences
import com.smartdosing.app.data.model.DeviceConnectionUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class AppShellUiState(
    val preferences: AppPreferences = AppPreferences(),
    val connectionUiState: DeviceConnectionUiState = DeviceConnectionUiState.DISCONNECTED,
    val activeErrorCount: Int = 0
)

class AppShellViewModel(container: AppContainer) : ViewModel() {

    val uiState: StateFlow<AppShellUiState> = combine(
        container.preferencesDataStore.preferences,
        container.connectionManager.uiState,
        container.errorRepository.activeErrorCountFlow
    ) { prefs, connState, activeErrCount ->
        AppShellUiState(
            preferences = prefs,
            connectionUiState = connState,
            activeErrorCount = activeErrCount
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppShellUiState()
    )
}

class AppViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(AppShellViewModel::class.java) -> AppShellViewModel(container) as T
            modelClass.isAssignableFrom(DashboardViewModel::class.java) -> DashboardViewModel(container) as T
            modelClass.isAssignableFrom(ConnectionViewModel::class.java) -> ConnectionViewModel(container) as T
            modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(container) as T
            modelClass.isAssignableFrom(PumpCalibrationViewModel::class.java) -> PumpCalibrationViewModel(container) as T
            modelClass.isAssignableFrom(AlertsViewModel::class.java) -> AlertsViewModel(container) as T
            modelClass.isAssignableFrom(LogsViewModel::class.java) -> LogsViewModel(container) as T
            else -> throw IllegalArgumentException("Unknown ViewModel: ${modelClass.name}")
        }
    }
}
