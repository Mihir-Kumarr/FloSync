package com.flosync.smarthome.ui.wifireset

import com.flosync.smarthome.ui.onboarding.ScannedWifiNetwork

enum class QrWifiChangeStep {
    SCAN_HUB_QR,
    VERIFY_OWNER,
    UPDATE_WIFI,
    SUCCESS
}

sealed interface QrWifiChangeEvent {
    data class QrScanned(val rawValue: String) : QrWifiChangeEvent
    data class HomeWifiQrScanned(val rawValue: String) : QrWifiChangeEvent
    object WifiPanelResultReturned : QrWifiChangeEvent
    object UseLinkedHub : QrWifiChangeEvent
    data class OwnerEmailChanged(val value: String) : QrWifiChangeEvent
    data class OwnerPasswordChanged(val value: String) : QrWifiChangeEvent
    object VerifyOwnerAccount : QrWifiChangeEvent
    object SendAccountPasswordReset : QrWifiChangeEvent
    data class SelectNetwork(val ssid: String) : QrWifiChangeEvent
    data class WifiSsidChanged(val value: String) : QrWifiChangeEvent
    data class WifiPasswordChanged(val value: String) : QrWifiChangeEvent
    object SubmitNewWifi : QrWifiChangeEvent
    object ClearMessages : QrWifiChangeEvent
}

data class QrWifiChangeUiState(
    val step: QrWifiChangeStep = QrWifiChangeStep.SCAN_HUB_QR,
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val requestEnableWifiPanel: Boolean = false,
    val hasLinkedSignedInHub: Boolean = false,
    val linkedHubSerial: String = "",
    val hubSerial: String = "",
    val hubDeviceId: String = "",
    val maskedOwnerEmail: String = "",
    val isSignedInAsHubOwner: Boolean = false,
    val ownerEmailInput: String = "",
    val ownerPasswordInput: String = "",
    val isOwnerVerified: Boolean = false,
    val availableNetworks: List<String> = emptyList(),
    val availableNetworkDetails: List<ScannedWifiNetwork> = emptyList(),
    val targetWifiSsid: String = "",
    val targetWifiPassword: String = "",
    val usedDirectApMode: Boolean = false,
    val infoMessage: String? = null,
    val error: String? = null
)
