package com.flosync.smarthome.ui.calibration

data class CalibrationUiState(
    val minDist: String = "25",
    val maxDist: String = "123",
    // --- NEW: Tank Capacity State ---
    val tankCapacity: String = "1000",

    val minWaterLevel: Float = 25f,
    val maxWaterLevel: Float = 95f,

    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null
)

sealed interface CalibrationEvent {
    data class OnMinDistChange(val value: String) : CalibrationEvent
    data class OnMaxDistChange(val value: String) : CalibrationEvent
    // --- NEW: Event for capacity change ---
    data class OnTankCapacityChange(val value: String) : CalibrationEvent

    data class OnMinLevelChange(val value: Float) : CalibrationEvent
    data class OnMaxLevelChange(val value: Float) : CalibrationEvent
    object SaveChanges : CalibrationEvent
    object ClearMessages : CalibrationEvent
}