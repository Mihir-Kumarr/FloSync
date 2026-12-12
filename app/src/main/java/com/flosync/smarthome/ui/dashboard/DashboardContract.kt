package com.flosync.smarthome.ui.dashboard

sealed interface DashboardEvent {
    object ToggleMotorState : DashboardEvent
    data class SetAutoMode(val isEnabled: Boolean) : DashboardEvent
    object CancelTimer : DashboardEvent
    object ClearFault : DashboardEvent
    object ResetDevice : DashboardEvent
    object ToggleWifiSheet : DashboardEvent
    object ScanForWifiNetworks : DashboardEvent
    data class SubmitWifiCredentials(val ssid: String, val pass: String) : DashboardEvent
    object Logout : DashboardEvent
}

data class DashboardUiState(
    val hubStatus: String = "Offline",
    val sensorStatus: String = "Offline",
    val waterLevel: Int = 0,
    val isMotorOn: Boolean = false,
    val isAutoMode: Boolean = false,
    val ownerName: String = "",
    val isWifiSheetVisible: Boolean = false,
    val isScanningWifi: Boolean = false,
    val wifiNetworks: List<String> = emptyList(),
    val lastRunDuration: Long = 0,
    val hubWifiSsid: String = "Not Connected",
    val tankCapacity: Int = 1000,
    val minWaterLevel: Int = 30,
    val maxWaterLevel: Int = 90,
    val estimatedMinutesToFull: Int? = null,
    val fault: Boolean = false,
    val faultReason: String = "NONE",
    val dryRunEnabled: Boolean = true,
    val dryRunState: String = "IDLE",
    val dryRunCooldownRemaining: Int = 0,
    val autoResumeMinutes: Int = 120,
    val autoResumeRemainingMin: Int = 0,
    val timerActive: Boolean = false,
    val timerRemainingSec: Int = 0,
    val installedFirmwareVersion: String = "",
    val latestFirmwareVersion: String = "",
    val isFirmwareUpdateAvailable: Boolean = false
)