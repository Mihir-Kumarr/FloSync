package com.flosync.smarthome.ui.dashboard

sealed interface DashboardEvent {
    object ToggleMotorState : DashboardEvent
    data class SetAutoMode(val isEnabled: Boolean) : DashboardEvent
    object ResetDevice : DashboardEvent
    object ToggleWifiSheet : DashboardEvent
    object ScanForWifiNetworks : DashboardEvent
    data class SubmitWifiCredentials(val ssid: String, val pass: String) : DashboardEvent
    object Logout : DashboardEvent
}

data class DashboardUiState(
    val hubStatus: String = "Offline",
    val sonarStatus: String = "Offline",
    val waterLevel: Int = 0,
    val isMotorOn: Boolean = false,
    val isAutoMode: Boolean = false,
    val ownerName: String = "",
    val isWifiSheetVisible: Boolean = false,
    val isScanningWifi: Boolean = false,
    val wifiNetworks: List<String> = emptyList(),
    val isSonarPaired: Boolean = false,
    val lastRunDuration: Long = 0,
    val hubWifiSsid: String = "Not Connected",
    // --- NEW: Tank Capacity State ---
    val tankCapacity: Int = 1000 // Default to 1000L if not set
)