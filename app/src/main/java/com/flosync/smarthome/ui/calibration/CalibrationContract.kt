package com.flosync.smarthome.ui.calibration

data class CalibrationUiState(
    val sensorToBottom: String = "100",
    val usableHeight: String = "90",
    val tankCapacity: String = "1000",

    val minWaterLevel: Float = 30f,
    val maxWaterLevel: Float = 90f,

    // Configurable Dry Run Protection (Stop -> Cooldown -> 1x Auto-Retry -> Fault Lock)
    val dryRunEnabled: Boolean = true,
    val dryRunTimeoutSec: String = "60",
    val dryRunMinRisePct: String = "2",
    val dryRunRetryCooldownSec: String = "300",

    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null
)

sealed interface CalibrationEvent {
    data class OnSensorToBottomChange(val value: String) : CalibrationEvent
    data class OnUsableHeightChange(val value: String) : CalibrationEvent
    data class OnTankCapacityChange(val value: String) : CalibrationEvent
    data class OnMinLevelChange(val value: Float) : CalibrationEvent
    data class OnMaxLevelChange(val value: Float) : CalibrationEvent
    data class OnDryRunEnabledChange(val enabled: Boolean) : CalibrationEvent
    data class OnDryRunTimeoutChange(val value: String) : CalibrationEvent
    data class OnDryRunMinRiseChange(val value: String) : CalibrationEvent
    data class OnDryRunCooldownChange(val value: String) : CalibrationEvent
    object SaveChanges : CalibrationEvent
    object ClearMessages : CalibrationEvent
}