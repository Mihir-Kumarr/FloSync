package com.flosync.smarthome.ui.localcontrol

import com.flosync.smarthome.ui.onboarding.HubApFullStatus

sealed interface LocalControlEvent {
    data class ApSsidChanged(val value: String) : LocalControlEvent
    data class ApPasswordChanged(val value: String) : LocalControlEvent
    data class QrScanned(val rawValue: String) : LocalControlEvent
    object WifiPanelResultReturned : LocalControlEvent
    object ConnectToHubAp : LocalControlEvent
    object ConnectAlreadyOnHubAp : LocalControlEvent
    object ToggleMotor : LocalControlEvent
    data class SetAutoMode(val isAuto: Boolean) : LocalControlEvent
    object ClearFault : LocalControlEvent
    object Disconnect : LocalControlEvent
    object ClearMessages : LocalControlEvent
}

data class LocalControlUiState(
    val apSsid: String = "",
    val apPassword: String = "",
    val supportsAutoApSwitch: Boolean = true,
    val requestEnableWifiPanel: Boolean = false,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val isSendingCommand: Boolean = false,
    val statusMessage: String = "",
    val hubStatus: HubApFullStatus? = null,
    val successMessage: String? = null,
    val error: String? = null
)
