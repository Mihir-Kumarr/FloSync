package com.flosync.smarthome.ui.settings

import com.flosync.smarthome.ui.common.MotorUnitType

data class SettingsUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val successMessage: String? = null,
    val hubSerial: String = "",
    val deviceId: String = "Pending sync",
    val hardwareRevision: String = "REV-A",
    val firmwareVersion: String = "Pending sync",
    val apSsid: String = "FloSync-AP",
    val wifiSsid: String = "Not Connected",
    val sensorStatus: String = "Offline",
    val waterLevel: Int = 0,
    val tankCapacity: Int = 1000,
    val fault: Boolean = false,
    val faultReason: String = "NONE",
    val dryRunEnabled: Boolean = true,
    val dryRunState: String = "IDLE",
    val dryRunCooldownRemaining: Int = 0,
    val autoResumeMinutes: Int = 120,
    val autoResumeRemainingMin: Int = 0,
    val motorType: MotorUnitType = MotorUnitType.SUBMERSIBLE,
    val otaEnabled: Boolean = false,
    val latestReleaseVersion: String = "",
    val latestReleaseUrl: String = "",
    val latestReleaseNotes: String = "",
    val isUpdateAvailable: Boolean = false,
    val otaStatus: String = "IDLE",
    val isOtaUpdating: Boolean = false
)

sealed interface SettingsEvent {
    data class ToggleOta(val enabled: Boolean) : SettingsEvent
    data class UpdateAutoResumeMinutes(val minutes: Int) : SettingsEvent
    data class UpdateMotorType(val motorType: MotorUnitType) : SettingsEvent
    object InstallLatestUpdate : SettingsEvent
    object ClearFault : SettingsEvent
    object RebootHub : SettingsEvent
    object ClearMessages : SettingsEvent
}
