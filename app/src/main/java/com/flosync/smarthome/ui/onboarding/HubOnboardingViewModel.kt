package com.flosync.smarthome.ui.onboarding

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flosync.smarthome.ui.auth.UserData
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class HubOnboardingViewModel(application: Application) : AndroidViewModel(application) {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()
    private val apClient = HubApProvisioningClient(application.applicationContext)

    private val _uiState = MutableStateFlow(
        HubOnboardingUiState(supportsAutoApSwitch = apClient.supportsAutomaticApConnection())
    )
    val uiState = _uiState.asStateFlow()

    private var apConnectJob: Job? = null
    private var cloudWatcherJob: Job? = null

    fun onEvent(event: HubOnboardingEvent) {
        when (event) {
            is HubOnboardingEvent.QrScanned -> handleQrScanned(event.rawValue)
            is HubOnboardingEvent.QrScanFailed -> _uiState.update { it.copy(error = event.message) }
            is HubOnboardingEvent.ManualApSsidChanged -> _uiState.update { it.copy(hubApSsid = event.value, error = null) }
            is HubOnboardingEvent.ManualApPasswordChanged -> _uiState.update { it.copy(hubApPassword = event.value, error = null) }
            HubOnboardingEvent.ConnectWithManualAp -> startHubApConnection()
            HubOnboardingEvent.RetryApConnection -> startHubApConnection()
            HubOnboardingEvent.ContinueAfterManualWifiJoin -> fetchHubIdentityAndNetworks()
            HubOnboardingEvent.RefreshWifiScan -> refreshNearbyNetworks()
            is HubOnboardingEvent.SelectWifiSsid -> _uiState.update {
                it.copy(selectedHomeSsid = event.ssid, useCustomWifiSsid = false, error = null)
            }
            is HubOnboardingEvent.CustomWifiSsidChanged -> _uiState.update {
                it.copy(customHomeSsid = event.value, error = null)
            }
            is HubOnboardingEvent.ToggleCustomWifiInput -> _uiState.update {
                it.copy(useCustomWifiSsid = event.enabled, error = null)
            }
            is HubOnboardingEvent.HomeWifiPasswordChanged -> _uiState.update {
                it.copy(homeWifiPassword = event.value, error = null)
            }
            HubOnboardingEvent.SaveWifiAndContinue -> saveWifiToHub()
            HubOnboardingEvent.SkipQrToManualAccount -> {
                apClient.disconnectFromHubAp()
                cloudWatcherJob?.cancel()
                _uiState.update {
                    it.copy(
                        currentStep = OnboardingStep.ACCOUNT_DETAILS,
                        serialLockedFromHub = false,
                        hubCloudStatus = HubCloudStatus.IDLE,
                        error = null
                    )
                }
            }
            is HubOnboardingEvent.FullNameChanged -> _uiState.update { it.copy(fullName = event.value, error = null) }
            is HubOnboardingEvent.PhoneNumberChanged -> _uiState.update { it.copy(phoneNumber = event.value, error = null) }
            is HubOnboardingEvent.EmailChanged -> _uiState.update { it.copy(email = event.value, error = null) }
            is HubOnboardingEvent.PasswordChanged -> _uiState.update { it.copy(password = event.value, error = null) }
            is HubOnboardingEvent.ManualSerialChanged -> _uiState.update {
                it.copy(serialNumber = event.value, hubCloudStatus = HubCloudStatus.IDLE, error = null)
            }
            HubOnboardingEvent.RecheckHubOnline -> startWatchingHubInCloud()
            HubOnboardingEvent.CompleteOnboarding -> completeAccountAndClaimHub()
            HubOnboardingEvent.GoBackStep -> handleBackStep()
            HubOnboardingEvent.ClearError -> _uiState.update { it.copy(error = null) }
        }
    }

    private fun handleQrScanned(rawValue: String) {
        val parsed = HubQrParser.parse(rawValue)
        if (parsed == null) {
            _uiState.update {
                it.copy(error = "That QR code doesn't look like a FloSync Hub Wi-Fi QR. Scan the Wi-Fi QR printed on your device box or label.")
            }
            return
        }
        _uiState.update {
            it.copy(
                hubApSsid = parsed.apSsid,
                hubApPassword = parsed.apPassword,
                serialNumber = parsed.prefilledSerial ?: it.serialNumber,
                error = null
            )
        }
        startHubApConnection()
    }

    private fun startHubApConnection() {
        val ssid = _uiState.value.hubApSsid.trim()
        val pass = _uiState.value.hubApPassword
        if (ssid.isEmpty()) {
            _uiState.update { it.copy(error = "Please enter the Hub Wi-Fi name (e.g. FloSync-000036).") }
            return
        }

        apConnectJob?.cancel()
        apConnectJob = viewModelScope.launch {
            if (!apClient.supportsAutomaticApConnection()) {
                _uiState.update {
                    it.copy(
                        currentStep = OnboardingStep.CONNECTING_AP,
                        needsManualWifiJoinOnLegacyAndroid = true,
                        statusMessage = "Connect your phone to \"$ssid\" in Wi-Fi Settings, then tap Continue.",
                        error = null
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    currentStep = OnboardingStep.CONNECTING_AP,
                    needsManualWifiJoinOnLegacyAndroid = false,
                    statusMessage = "Connecting to Hub Wi-Fi \"$ssid\"…\nApprove the Android Wi-Fi prompt if shown.",
                    error = null
                )
            }

            val connectResult = apClient.connectToHubAp(ssid, pass)
            if (connectResult.isFailure) {
                _uiState.update {
                    it.copy(
                        statusMessage = "",
                        error = connectResult.exceptionOrNull()?.message
                            ?: "Unable to connect to Hub Wi-Fi \"$ssid\"."
                    )
                }
                return@launch
            }

            // Brief settle pause after Wi-Fi association before first HTTP call to 192.168.4.1
            delay(500)
            fetchHubIdentityAndNetworksInternal()
        }
    }

    private fun fetchHubIdentityAndNetworks() {
        apConnectJob?.cancel()
        apConnectJob = viewModelScope.launch {
            fetchHubIdentityAndNetworksInternal()
        }
    }

    private suspend fun fetchHubIdentityAndNetworksInternal() {
        _uiState.update {
            it.copy(
                statusMessage = "Connected to Hub! Reading serial number…",
                error = null
            )
        }

        // Retry /api/status up to 3 times in case DHCP/ARP is still settling
        var statusResult: Result<HubApStatus>? = null
        for (attempt in 1..3) {
            statusResult = apClient.fetchHubStatus()
            if (statusResult.isSuccess) break
            delay(700)
        }

        val hubStatus = statusResult?.getOrNull()
        if (hubStatus == null) {
            _uiState.update {
                it.copy(
                    statusMessage = "",
                    error = statusResult?.exceptionOrNull()?.message
                        ?: "Connected to AP, but couldn't reach Hub at 192.168.4.1. Make sure Mobile Data isn't overriding local Wi-Fi and retry."
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                serialNumber = hubStatus.serialNumber,
                deviceId = hubStatus.deviceId,
                firmwareVersion = hubStatus.firmwareVersion,
                hardwareRevision = hubStatus.hardwareRevision,
                serialLockedFromHub = true,
                statusMessage = "Hub ${hubStatus.serialNumber} found! Scanning nearby 2.4 GHz Wi-Fi networks…",
                isScanningNetworks = true
            )
        }

        val scanResult = apClient.scanAvailableNetworks()
        val networks = scanResult.getOrDefault(emptyList())

        _uiState.update {
            it.copy(
                currentStep = OnboardingStep.SELECT_WIFI,
                availableNetworks = networks,
                selectedHomeSsid = networks.firstOrNull().orEmpty(),
                useCustomWifiSsid = networks.isEmpty(),
                isScanningNetworks = false,
                statusMessage = "",
                error = if (scanResult.isFailure) {
                    "Couldn't auto-scan Wi-Fi networks — you can type your Wi-Fi name manually."
                } else null
            )
        }
    }

    private fun refreshNearbyNetworks() {
        if (_uiState.value.isScanningNetworks) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningNetworks = true, error = null) }
            val result = apClient.scanAvailableNetworks()
            result.onSuccess { list ->
                _uiState.update { state ->
                    val nextSelected = if (state.selectedHomeSsid in list) {
                        state.selectedHomeSsid
                    } else {
                        list.firstOrNull().orEmpty()
                    }
                    state.copy(
                        availableNetworks = list,
                        selectedHomeSsid = nextSelected,
                        useCustomWifiSsid = if (list.isNotEmpty()) false else state.useCustomWifiSsid,
                        isScanningNetworks = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isScanningNetworks = false,
                        error = err.message ?: "Wi-Fi scan failed. Try again or enter SSID manually."
                    )
                }
            }
        }
    }

    private fun saveWifiToHub() {
        val state = _uiState.value
        val targetSsid = if (state.useCustomWifiSsid) {
            state.customHomeSsid.trim()
        } else {
            state.selectedHomeSsid.trim()
        }

        if (targetSsid.isEmpty()) {
            _uiState.update { it.copy(error = "Select a Wi-Fi network or enter your Wi-Fi name.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingWifi = true, error = null) }
            val saveResult = apClient.saveHomeWifi(targetSsid, state.homeWifiPassword)
            if (saveResult.isFailure) {
                _uiState.update {
                    it.copy(
                        isSavingWifi = false,
                        error = saveResult.exceptionOrNull()?.message
                            ?: "Could not send Wi-Fi credentials to the Hub. Retry."
                    )
                }
                return@launch
            }

            // Release the Hub AP immediately so the phone returns to Internet for account creation!
            apClient.disconnectFromHubAp()
            _uiState.update {
                it.copy(
                    isSavingWifi = false,
                    selectedHomeSsid = targetSsid,
                    currentStep = OnboardingStep.ACCOUNT_DETAILS,
                    hubCloudStatus = HubCloudStatus.WAITING_FOR_HUB,
                    error = null
                )
            }

            // Watch Firebase RTDB in background while the user fills in Name, Email & Phone
            startWatchingHubInCloud()
        }
    }

    private fun startWatchingHubInCloud() {
        val serial = _uiState.value.serialNumber.trim()
        if (serial.isEmpty()) return

        cloudWatcherJob?.cancel()
        cloudWatcherJob = viewModelScope.launch {
            _uiState.update { it.copy(hubCloudStatus = HubCloudStatus.WAITING_FOR_HUB) }
            // Give the phone ~2s to switch back from Hub AP to home Wi-Fi / mobile data
            delay(2_000)

            repeat(30) {
                if (!isActive) return@launch
                try {
                    val claimedSnap = database.getReference("devices").child(serial).get().await()
                    if (claimedSnap.exists()) {
                        _uiState.update { it.copy(hubCloudStatus = HubCloudStatus.ALREADY_CLAIMED) }
                        return@launch
                    }
                    val unclaimedSnap = database.getReference("unclaimed_devices").child(serial).get().await()
                    if (unclaimedSnap.exists()) {
                        _uiState.update { it.copy(hubCloudStatus = HubCloudStatus.READY_TO_CLAIM) }
                        return@launch
                    }
                } catch (_: Exception) {
                    // Phone internet may still be reconnecting after releasing AP — keep polling
                }
                delay(2_000)
            }
        }
    }

    private fun completeAccountAndClaimHub() {
        val state = _uiState.value
        val trimmedName = state.fullName.trim()
        val trimmedPhone = state.phoneNumber.trim()
        val trimmedEmail = state.email.trim()
        val trimmedSerial = state.serialNumber.trim()

        if (trimmedName.isEmpty() || trimmedPhone.isEmpty() || trimmedEmail.isEmpty() || state.password.isBlank()) {
            _uiState.update { it.copy(error = "Please enter your name, phone number, email, and password.") }
            return
        }
        if (state.password.length < 6) {
            _uiState.update { it.copy(error = "Password must be at least 6 characters.") }
            return
        }
        if (trimmedSerial.isEmpty()) {
            _uiState.update { it.copy(error = "Hub serial number is required.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAccount = true, error = null) }
            try {
                // Ensure phone is completely disconnected from Hub AP before calling Firebase
                apClient.disconnectFromHubAp()

                val deviceRef = database.getReference("devices").child(trimmedSerial)
                if (deviceRef.get().await().exists()) {
                    _uiState.update { it.copy(hubCloudStatus = HubCloudStatus.ALREADY_CLAIMED) }
                    throw Exception("This Hub ($trimmedSerial) is already linked to an account. Please Sign In instead.")
                }

                // Wait up to 16 seconds if the Hub is still finishing its Wi-Fi connect & boot registration
                val unclaimedRef = database.getReference("unclaimed_devices").child(trimmedSerial)
                var unclaimedSnap = unclaimedRef.get().await()
                var retries = 0
                while (!unclaimedSnap.exists() && retries < 8) {
                    delay(2_000)
                    retries++
                    unclaimedSnap = unclaimedRef.get().await()
                }

                if (!unclaimedSnap.exists()) {
                    throw Exception(
                        "Hub $trimmedSerial hasn't come online yet. Check your Wi-Fi password or wait a few seconds and tap Complete Setup again."
                    )
                }

                _uiState.update { it.copy(hubCloudStatus = HubCloudStatus.READY_TO_CLAIM) }

                val authResult = auth.createUserWithEmailAndPassword(trimmedEmail, state.password).await()
                val user = authResult.user ?: throw Exception("Failed to create user account.")

                database.getReference("admins").child(user.uid).child("adminInfo").setValue(
                    mapOf("email" to user.email, "name" to trimmedName)
                ).await()

                val userData = UserData(
                    uid = user.uid,
                    fullName = trimmedName,
                    email = trimmedEmail,
                    phoneNumber = trimmedPhone,
                    deviceSerialNumber = trimmedSerial
                )
                database.getReference("Users").child(user.uid).setValue(userData).await()

                val unclaimedCfg = unclaimedSnap.child("config")
                val initialDeviceId = unclaimedSnap.child("deviceId").getValue(String::class.java)
                    ?.ifBlank { state.deviceId.ifBlank { "Pending sync" } }
                    ?: state.deviceId.ifBlank { "Pending sync" }
                val initialHwRev = unclaimedSnap.child("hardwareRevision").getValue(String::class.java)
                    ?.ifBlank { state.hardwareRevision.ifBlank { "REV-B" } }
                    ?: state.hardwareRevision.ifBlank { "REV-B" }
                val initialFwVer = unclaimedSnap.child("firmwareVersion").getValue(String::class.java)
                    ?.ifBlank { state.firmwareVersion.ifBlank { "Pending sync" } }
                    ?: state.firmwareVersion.ifBlank { "Pending sync" }
                val initialApSsid = unclaimedSnap.child("apSsid").getValue(String::class.java)
                    ?.ifBlank { state.hubApSsid.ifBlank { "FloSync-$trimmedSerial" } }
                    ?: state.hubApSsid.ifBlank { "FloSync-$trimmedSerial" }

                val initialDevicePayload = mapOf(
                    "ownerUid" to user.uid,
                    "deviceId" to initialDeviceId,
                    "hardwareRevision" to initialHwRev,
                    "firmwareVersion" to initialFwVer,
                    "apSsid" to initialApSsid,
                    "deviceStatus" to "online",
                    "sensorStatus" to "Offline",
                    "waterLevel" to 0,
                    "motState" to false,
                    "mode" to "auto",
                    "fault" to false,
                    "faultReason" to "NONE",
                    "dryRunState" to "IDLE",
                    "dryRunCooldownRemaining" to 0,
                    "otaEnabled" to false,
                    "config" to mapOf(
                        "sensorToBottom" to (unclaimedCfg.child("sensorToBottom").getValue(Int::class.java) ?: 100),
                        "usableHeight" to (unclaimedCfg.child("usableHeight").getValue(Int::class.java) ?: 90),
                        "tankCapacity" to (unclaimedCfg.child("tankCapacity").getValue(Int::class.java) ?: 1000),
                        "minWaterLevel" to (unclaimedCfg.child("minWaterLevel").getValue(Int::class.java) ?: 30),
                        "maxWaterLevel" to (unclaimedCfg.child("maxWaterLevel").getValue(Int::class.java) ?: 90),
                        "dryRunEnabled" to (unclaimedCfg.child("dryRunEnabled").getValue(Boolean::class.java) ?: true),
                        "dryRunTimeoutSec" to (unclaimedCfg.child("dryRunTimeoutSec").getValue(Int::class.java) ?: 60),
                        "dryRunMinRisePct" to (unclaimedCfg.child("dryRunMinRisePct").getValue(Int::class.java) ?: 2),
                        "dryRunRetryCooldownSec" to (unclaimedCfg.child("dryRunRetryCooldownSec").getValue(Int::class.java) ?: 300),
                        "autoResumeMinutes" to (unclaimedCfg.child("autoResumeMinutes").getValue(Int::class.java) ?: 120)
                    )
                )

                deviceRef.setValue(initialDevicePayload).await()
                unclaimedRef.removeValue().await()

                cloudWatcherJob?.cancel()
                _uiState.update { it.copy(isSubmittingAccount = false, isOnboardingComplete = true) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSubmittingAccount = false,
                        error = e.message ?: "Account creation failed. Please try again."
                    )
                }
            }
        }
    }

    private fun handleBackStep() {
        when (_uiState.value.currentStep) {
            OnboardingStep.SCAN_QR -> Unit
            OnboardingStep.CONNECTING_AP -> {
                apConnectJob?.cancel()
                apClient.disconnectFromHubAp()
                _uiState.update {
                    it.copy(currentStep = OnboardingStep.SCAN_QR, statusMessage = "", error = null)
                }
            }
            OnboardingStep.SELECT_WIFI -> {
                apClient.disconnectFromHubAp()
                _uiState.update {
                    it.copy(currentStep = OnboardingStep.SCAN_QR, statusMessage = "", error = null)
                }
            }
            OnboardingStep.ACCOUNT_DETAILS -> {
                cloudWatcherJob?.cancel()
                _uiState.update {
                    it.copy(currentStep = OnboardingStep.SCAN_QR, error = null)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        apConnectJob?.cancel()
        cloudWatcherJob?.cancel()
        apClient.disconnectFromHubAp()
    }
}
