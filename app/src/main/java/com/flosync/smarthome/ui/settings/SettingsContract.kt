package com.flosync.smarthome.ui.settings

/**
 * Represents the state of the settings screen.
 */
data class SettingsUiState(
    val sonarSerialNumber: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null,
    val currentHubSerial: String = "",
    val currentSonarSerial: String = ""
)

/**
 * Represents user actions on the settings screen.
 */
sealed interface SettingsEvent {
    data class OnSonarSerialChange(val value: String) : SettingsEvent
    object PairNewSonar : SettingsEvent
    object UnpairSonar : SettingsEvent // New event for unpairing
    object ClearMessages : SettingsEvent
}
