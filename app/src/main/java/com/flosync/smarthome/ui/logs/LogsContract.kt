package com.flosync.smarthome.ui.logs

@androidx.annotation.Keep
data class LogEntry(
    val timestamp: String = "",
    val message: String = ""
)

data class LogsUiState(
    val logs: List<LogEntry> = emptyList(),
    val isLoading: Boolean = true
)
