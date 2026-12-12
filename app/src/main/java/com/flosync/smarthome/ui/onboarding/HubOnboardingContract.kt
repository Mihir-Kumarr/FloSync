package com.flosync.smarthome.ui.onboarding

import com.flosync.smarthome.ui.common.MotorUnitType

enum class OnboardingStep {
    SCAN_QR,
    CONNECTING_AP,
    SELECT_WIFI,
    ACCOUNT_DETAILS
}

enum class HubCloudStatus {
    IDLE,
    WAITING_FOR_HUB,
    READY_TO_CLAIM,
    ALREADY_CLAIMED
}

sealed interface HubOnboardingEvent {
    data class QrScanned(val rawValue: String) : HubOnboardingEvent
    data class QrScanFailed(val message: String) : HubOnboardingEvent
    data class HomeWifiQrScanned(val rawValue: String) : HubOnboardingEvent
    data class ManualApSsidChanged(val value: String) : HubOnboardingEvent
    data class ManualApPasswordChanged(val value: String) : HubOnboardingEvent
    object ConnectWithManualAp : HubOnboardingEvent
    object RetryApConnection : HubOnboardingEvent
    object WifiPanelResultReturned : HubOnboardingEvent
    object ContinueAfterManualWifiJoin : HubOnboardingEvent
    object RefreshWifiScan : HubOnboardingEvent
    data class SelectWifiSsid(val ssid: String) : HubOnboardingEvent
    data class CustomWifiSsidChanged(val value: String) : HubOnboardingEvent
    data class ToggleCustomWifiInput(val enabled: Boolean) : HubOnboardingEvent
    data class HomeWifiPasswordChanged(val value: String) : HubOnboardingEvent
    object SaveWifiAndContinue : HubOnboardingEvent
    object SkipQrToManualAccount : HubOnboardingEvent
    data class FullNameChanged(val value: String) : HubOnboardingEvent
    data class PhoneNumberChanged(val value: String) : HubOnboardingEvent
    data class EmailChanged(val value: String) : HubOnboardingEvent
    data class PasswordChanged(val value: String) : HubOnboardingEvent
    data class ManualSerialChanged(val value: String) : HubOnboardingEvent
    data class SelectMotorType(val motorType: MotorUnitType) : HubOnboardingEvent
    object RecheckHubOnline : HubOnboardingEvent
    object CompleteOnboarding : HubOnboardingEvent
    object GoBackStep : HubOnboardingEvent
    object ClearError : HubOnboardingEvent
}

data class HubOnboardingUiState(
    val currentStep: OnboardingStep = OnboardingStep.SCAN_QR,
    val supportsAutoApSwitch: Boolean = true,
    val needsManualWifiJoinOnLegacyAndroid: Boolean = false,
    val requestEnableWifiPanel: Boolean = false,
    // AP details (from QR or manual fallback)
    val hubApSsid: String = "",
    val hubApPassword: String = "",
    val statusMessage: String = "",
    // Discovered Hub identity from 192.168.4.1/api/status
    val serialNumber: String = "",
    val deviceId: String = "",
    val firmwareVersion: String = "",
    val hardwareRevision: String = "",
    val serialLockedFromHub: Boolean = false,
    val hubSavedWifiSsid: String = "",
    val hubSavedWifiPassword: String = "",
    // Home Wi-Fi selection
    val availableNetworks: List<String> = emptyList(),
    val availableNetworkDetails: List<ScannedWifiNetwork> = emptyList(),
    val isScanningNetworks: Boolean = false,
    val selectedHomeSsid: String = "",
    val useCustomWifiSsid: Boolean = false,
    val customHomeSsid: String = "",
    val homeWifiPassword: String = "",
    val passwordAutoFetchedHint: String? = null,
    val isSavingWifi: Boolean = false,
    // Account details
    val hubCloudStatus: HubCloudStatus = HubCloudStatus.IDLE,
    val fullName: String = "",
    val phoneNumber: String = "",
    val email: String = "",
    val password: String = "",
    val selectedMotorType: MotorUnitType = MotorUnitType.SUBMERSIBLE,
    val isSubmittingAccount: Boolean = false,
    val isOnboardingComplete: Boolean = false,
    val error: String? = null
)
