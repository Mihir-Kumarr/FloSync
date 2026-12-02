package com.flosync.smarthome.ui.logs

data class LogEntry(
    val timestamp: String = "",
    val message: String = ""
)

data class LogsUiState(
    val logs: List<LogEntry> = emptyList(),
    val isLoading: Boolean = true
)
