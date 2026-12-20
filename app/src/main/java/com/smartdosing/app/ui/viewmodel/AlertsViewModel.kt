package com.smartdosing.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.local.db.ErrorRecordEntity
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.ErrorStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AlertFilterTab(val label: String) {
    ACTIVE("Active"),
    HISTORY("Error History")
}

data class AlertsUiState(
    val selectedTab: AlertFilterTab = AlertFilterTab.ACTIVE,
    val errors: List<ErrorRecordEntity> = emptyList(),
    val activeCount: Int = 0,
    val connectionUiState: DeviceConnectionUiState = DeviceConnectionUiState.DISCONNECTED
)

class AlertsViewModel(private val container: AppContainer) : ViewModel() {

    private val _selectedTab = MutableStateFlow(AlertFilterTab.ACTIVE)

    val uiState: StateFlow<AlertsUiState> = combine(
        _selectedTab,
        container.errorRepository.allErrorsFlow,
        container.connectionManager.uiState
    ) { tab, all, connState ->
        val activeCount = all.count { it.status == ErrorStatus.ACTIVE }
        val filtered = when (tab) {
            AlertFilterTab.ACTIVE -> all.filter { it.status == ErrorStatus.ACTIVE }
            AlertFilterTab.HISTORY -> all
        }
        AlertsUiState(
            selectedTab = tab,
            errors = filtered,
            activeCount = activeCount,
            connectionUiState = connState
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlertsUiState())

    fun selectTab(tab: AlertFilterTab) {
        _selectedTab.value = tab
    }

    fun refreshStatusForAlerts() {
        viewModelScope.launch {
            container.statusRepository.refreshStatusOnce()
        }
    }
}
