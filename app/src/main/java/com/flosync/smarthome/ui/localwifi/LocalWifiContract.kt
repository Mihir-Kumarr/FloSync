package com.flosync.smarthome.ui.localwifi

/**
 * Represents the state of the local device configuration screen.
 */
data class LocalWifiUiState(
    val isLoading: Boolean = false,
    val networks: List<String> = emptyList(),
    val error: String? = null,
    val successMessage: String? = null
)

/**
 * Represents user actions on the local device configuration screen.
 */
sealed interface LocalWifiEvent {
    object ScanForNetworks : LocalWifiEvent
    data class ConnectToNetwork(val ssid: String, val pass: String) : LocalWifiEvent
    object ClearMessages : LocalWifiEvent
}
