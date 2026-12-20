package com.smartdosing.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartdosing.app.AppContainer
import com.smartdosing.app.data.local.db.DeviceConnectionConfigEntity
import com.smartdosing.app.data.local.db.OperationLogEntity
import com.smartdosing.app.data.model.DeviceConnectionUiState
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogSource
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.domain.export.ExportedFileResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DateRangeFilter(val label: String) {
    ALL("All Dates"),
    LAST_24_HOURS("Last 24h"),
    LAST_7_DAYS("Last 7 Days"),
    LAST_30_DAYS("Last 30 Days")
}

data class LogsUiState(
    val allLogsCount: Int = 0,
    val filteredLogs: List<OperationLogEntity> = emptyList(),
    val selectedSource: LogSource? = LogSource.ESP8266_SD_CARD,
    val selectedCategory: LogCategory? = null,
    val dateRangeFilter: DateRangeFilter = DateRangeFilter.ALL,
    val searchQuery: String = "",
    val sortNewestFirst: Boolean = true,
    val isLoadingFromDevice: Boolean = false,
    val lastLogSyncEpochMs: Long? = null,
    val connectionState: DeviceConnectionUiState = DeviceConnectionUiState.DISCONNECTED,
    val firmwareLimitationNote: String? = null,
    val feedbackMessage: String? = null,
    val feedbackIsError: Boolean = false,
    val lastExportedFile: ExportedFileResult? = null
)

class LogsViewModel(private val container: AppContainer) : ViewModel() {

    private val _selectedSource = MutableStateFlow<LogSource?>(LogSource.ESP8266_SD_CARD)
    private val _selectedCategory = MutableStateFlow<LogCategory?>(null)
    private val _dateFilter = MutableStateFlow(DateRangeFilter.ALL)
    private val _searchQuery = MutableStateFlow("")
    private val _sortNewestFirst = MutableStateFlow(true)
    private val _isLoading = MutableStateFlow(false)
    private val _limitationNote = MutableStateFlow<String?>(null)
    private val _feedback = MutableStateFlow<String?>(null)
    private val _feedbackErr = MutableStateFlow(false)
    private val _lastExport = MutableStateFlow<ExportedFileResult?>(null)

    val uiState: StateFlow<LogsUiState> = combine(
        container.logRepository.allLogsFlow,
        container.connectionManager.savedConfigFlow,
        container.connectionManager.uiState,
        _selectedSource,
        _selectedCategory,
        _dateFilter,
        _searchQuery,
        _sortNewestFirst,
        _isLoading,
        _limitationNote,
        _feedback,
        _feedbackErr,
        _lastExport
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val allLogs = values[0] as List<OperationLogEntity>
        val savedConn = values[1] as DeviceConnectionConfigEntity?
        val connState = values[2] as DeviceConnectionUiState
        val src = values[3] as LogSource?
        val cat = values[4] as LogCategory?
        val dateFilter = values[5] as DateRangeFilter
        val query = values[6] as String
        val newest = values[7] as Boolean

        val now = System.currentTimeMillis()
        val cutoff = when (dateFilter) {
            DateRangeFilter.ALL -> 0L
            DateRangeFilter.LAST_24_HOURS -> now - 86_400_000L
            DateRangeFilter.LAST_7_DAYS -> now - 7L * 86_400_000L
            DateRangeFilter.LAST_30_DAYS -> now - 30L * 86_400_000L
        }

        val filtered = allLogs
            .filter { log ->
                (src == null || log.source == src) &&
                    (cat == null || log.category == cat) &&
                    log.timestampEpochMs >= cutoff &&
                    (query.isBlank() ||
                        log.operationType.contains(query, ignoreCase = true) ||
                        log.relevantValues.contains(query, ignoreCase = true) ||
                        log.resultSummary.contains(query, ignoreCase = true) ||
                        (log.errorCode?.contains(query, ignoreCase = true) == true))
            }
            .let { list ->
                if (newest) list.sortedByDescending { it.timestampEpochMs }
                else list.sortedBy { it.timestampEpochMs }
            }

        LogsUiState(
            allLogsCount = allLogs.size,
            filteredLogs = filtered,
            selectedSource = src,
            selectedCategory = cat,
            dateRangeFilter = dateFilter,
            searchQuery = query,
            sortNewestFirst = newest,
            isLoadingFromDevice = values[8] as Boolean,
            lastLogSyncEpochMs = savedConn?.lastLogSyncEpochMs,
            connectionState = connState,
            firmwareLimitationNote = values[9] as String?,
            feedbackMessage = values[10] as String?,
            feedbackIsError = values[11] as Boolean,
            lastExportedFile = values[12] as ExportedFileResult?
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogsUiState())

    fun selectSource(src: LogSource?) { _selectedSource.value = src }
    fun selectCategory(cat: LogCategory?) { _selectedCategory.value = cat }
    fun selectDateFilter(d: DateRangeFilter) { _dateFilter.value = d }
    fun updateSearch(q: String) { _searchQuery.value = q }
    fun toggleSortOrder() { _sortNewestFirst.value = !_sortNewestFirst.value }

    fun loadLogsFromDevice() {
        viewModelScope.launch {
            val endpoint = container.connectionManager.getSavedEndpointOrNull() ?: run {
                _feedback.value = "DEVICE NOT CONNECTED — Configure and connect ESP8266 before loading SD logs."
                _feedbackErr.value = true
                return@launch
            }
            _isLoading.value = true
            _feedback.value = null
            try {
                when (val res = container.logRepository.fetchAndCacheDeviceLogs(endpoint)) {
                    is Esp8266CallResult.Success -> {
                        val s = res.data
                        _feedback.value = "Loaded ${s.fetchedFromDevice} SD record(s): ${s.newlyInserted} new cached, ${s.duplicatesSkipped} duplicate(s) skipped."
                        _feedbackErr.value = false
                        val notes = buildList {
                            if (!s.firmwareProvidesStableIds && s.fetchedFromDevice > 0) {
                                add("Firmware /api/logs did not include unique log IDs; deduplicating by content hash.")
                            }
                            if (!s.paginationSupported && s.fetchedFromDevice > 0) {
                                add("Firmware /api/logs returned a single batch without pagination parameters.")
                            }
                        }
                        _limitationNote.value = notes.takeIf { it.isNotEmpty() }?.joinToString(" ")
                    }
                    is Esp8266CallResult.AuthFailure -> { _feedback.value = res.detail; _feedbackErr.value = true }
                    is Esp8266CallResult.NetworkFailure -> { _feedback.value = res.detail; _feedbackErr.value = true }
                    is Esp8266CallResult.InvalidResponse -> { _feedback.value = res.detail; _feedbackErr.value = true }
                    is Esp8266CallResult.DeviceRejected -> { _feedback.value = res.detail; _feedbackErr.value = true }
                }
            } finally {
                endpoint.clearSecrets()
                _isLoading.value = false
            }
        }
    }

    fun exportCsv() {
        val logs = uiState.value.filteredLogs
        if (logs.isEmpty()) {
            _feedback.value = "No cached logs match current filters."
            _feedbackErr.value = true
            return
        }
        viewModelScope.launch {
            container.logExporter.exportCsv(logs).fold(
                onSuccess = {
                    _lastExport.value = it
                    _feedback.value = "CSV exported (${it.recordCount} records): ${it.file.name}"
                    _feedbackErr.value = false
                },
                onFailure = {
                    _feedback.value = "CSV export failed: ${it.message}"
                    _feedbackErr.value = true
                }
            )
        }
    }

    fun exportPdf() {
        val logs = uiState.value.filteredLogs
        if (logs.isEmpty()) {
            _feedback.value = "No cached logs match current filters."
            _feedbackErr.value = true
            return
        }
        viewModelScope.launch {
            container.logExporter.exportPdf(logs).fold(
                onSuccess = {
                    _lastExport.value = it
                    _feedback.value = "PDF exported (${it.recordCount} records): ${it.file.name}"
                    _feedbackErr.value = false
                },
                onFailure = {
                    _feedback.value = "PDF export failed: ${it.message}"
                    _feedbackErr.value = true
                }
            )
        }
    }

    fun clearLastExport() {
        _lastExport.value = null
    }
}
