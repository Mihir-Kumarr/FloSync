package com.flosync.smarthome.ui.smartconfig

/**
 * Represents the state of the SmartConfig screen.
 */
data class SmartConfigUiState(
    val currentSsid: String = "No Wi-Fi Connected",
    val manualSsid: String = "", // New state for manual SSID input
    val password: String = "",
    val isProvisioning: Boolean = false,
    val successMessage: String? = null,
    val error: String? = null
)

/**
 * Represents user actions on the SmartConfig screen.
 */
sealed interface SmartConfigEvent {
    data class OnManualSsidChange(val value: String) : SmartConfigEvent // New event
    data class OnPasswordChange(val value: String) : SmartConfigEvent
    object SendCredentials : SmartConfigEvent
    object ClearMessages : SmartConfigEvent
}
