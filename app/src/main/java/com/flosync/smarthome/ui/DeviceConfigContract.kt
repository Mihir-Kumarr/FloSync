package com.flosync.smarthome.ui.localwifi

/**
 * Represents the state of the device configuration screen.
 */
data class DeviceConfigUiState(
    // Values are floats for slider compatibility
    val minDist: Float = 25f,
    val maxDist: Float = 123f,
    val minWaterLevel: Float = 25f,
    val maxWaterLevel: Float = 95f,

    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null
)

/**
 * Represents user actions on the device configuration screen.
 */
sealed interface DeviceConfigEvent {
    data class OnMinDistChange(val value: Float) : DeviceConfigEvent
    data class OnMaxDistChange(val value: Float) : DeviceConfigEvent
    data class OnMinLevelChange(val value: Float) : DeviceConfigEvent
    data class OnMaxLevelChange(val value: Float) : DeviceConfigEvent
    object SaveChanges : DeviceConfigEvent
    object ClearMessages : DeviceConfigEvent
}
