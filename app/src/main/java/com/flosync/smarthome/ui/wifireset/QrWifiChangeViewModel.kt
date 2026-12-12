package com.flosync.smarthome.ui.wifireset

import android.app.Application
import android.content.Intent
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flosync.smarthome.ui.onboarding.HubApProvisioningClient
import com.flosync.smarthome.ui.onboarding.HubQrParser
import com.flosync.smarthome.ui.onboarding.ScannedWifiNetwork
import com.flosync.smarthome.ui.onboarding.WifiDisabledException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class QrWifiChangeViewModel(application: Application) : AndroidViewModel(application) {

    private val apClient = HubApProvisioningClient(application)
    private val auth = FirebaseAuth.getInstance()
    private val database = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(QrWifiChangeUiState())
    val uiState = _uiState.asStateFlow()

    // Kept strictly in ViewModel memory
    private var resolvedOwnerUid: String = ""
    private var resolvedOwnerEmail: String = ""
    private var scannedApSsid: String = ""
    private var scannedApPassword: String = ""
    private var hubSavedWifiSsid: String = ""
    private var hubSavedWifiPassword: String = ""
    private var pendingQrRawAfterWifiEnable: String? = null
    private var pendingSubmitWifiAfterWifiEnable: Boolean = false
    private var startedSignedIn: Boolean = auth.currentUser != null

    init {
        checkSignedInLinkedHub()
    }

    fun createEnableWifiIntent(): Intent = apClient.createEnableWifiIntent()

    private fun checkSignedInLinkedHub() {
        val uid = auth.currentUser?.uid ?: return
        viewModelScope.launch {
            try {
                val userSnap = database.getReference("Users").child(uid).get().await()
                val serial = userSnap.child("deviceSerialNumber").getValue<String>().orEmpty().trim()
                if (serial.isNotEmpty()) {
                    _uiState.update {
                        it.copy(hasLinkedSignedInHub = true, linkedHubSerial = serial)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun onEvent(event: QrWifiChangeEvent) {
        when (event) {
            is QrWifiChangeEvent.QrScanned -> handleQrScanned(event.rawValue)
            is QrWifiChangeEvent.HomeWifiQrScanned -> handleHomeWifiQrScanned(event.rawValue)
            QrWifiChangeEvent.WifiPanelResultReturned -> handleWifiPanelReturned()
            QrWifiChangeEvent.UseLinkedHub -> useSignedInLinkedHub()
            is QrWifiChangeEvent.OwnerEmailChanged -> _uiState.update { it.copy(ownerEmailInput = event.value) }
            is QrWifiChangeEvent.OwnerPasswordChanged -> _uiState.update { it.copy(ownerPasswordInput = event.value) }
            QrWifiChangeEvent.VerifyOwnerAccount -> verifyOwnerCredentials()
            QrWifiChangeEvent.SendAccountPasswordReset -> sendAccountPasswordReset()
            is QrWifiChangeEvent.SelectNetwork -> handleSelectNetwork(event.ssid)
            is QrWifiChangeEvent.WifiSsidChanged -> _uiState.update { it.copy(targetWifiSsid = event.value) }
            is QrWifiChangeEvent.WifiPasswordChanged -> _uiState.update { it.copy(targetWifiPassword = event.value) }
            QrWifiChangeEvent.SubmitNewWifi -> submitUpdatedWifiCredentials()
            QrWifiChangeEvent.ClearMessages -> _uiState.update { it.copy(error = null, infoMessage = null) }
        }
    }

    private fun handleWifiPanelReturned() {
        _uiState.update { it.copy(requestEnableWifiPanel = false) }
        viewModelScope.launch {
            val enabled = apClient.waitForWifiEnabled(4_000L)
            if (!enabled) {
                pendingQrRawAfterWifiEnable = null
                pendingSubmitWifiAfterWifiEnable = false
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        error = "Phone Wi-Fi is still turned off. Turn on Wi-Fi to connect to the Hub."
                    )
                }
                return@launch
            }
            val pendingQr = pendingQrRawAfterWifiEnable
            if (pendingQr != null) {
                pendingQrRawAfterWifiEnable = null
                handleQrScanned(pendingQr)
            } else if (pendingSubmitWifiAfterWifiEnable) {
                pendingSubmitWifiAfterWifiEnable = false
                submitUpdatedWifiCredentials()
            }
        }
    }

    private fun handleHomeWifiQrScanned(rawValue: String) {
        val parsed = HubQrParser.parse(rawValue)
        if (parsed == null) {
            _uiState.update {
                it.copy(error = "Unrecognized Wi-Fi QR code. Use your phone's Wi-Fi Share QR code.")
            }
            return
        }
        val ssid = parsed.apSsid.trim()
        val pass = parsed.apPassword
        if (pass.isNotEmpty()) {
            apClient.rememberHomeWifiCredentials(ssid, pass)
        }
        _uiState.update {
            it.copy(
                targetWifiSsid = ssid,
                targetWifiPassword = pass,
                infoMessage = if (pass.isNotEmpty()) "Fetched SSID & password from Wi-Fi QR!" else "Fetched open Wi-Fi SSID from QR!"
            )
        }
    }

    private fun handleSelectNetwork(ssid: String) {
        val isOpen = _uiState.value.availableNetworkDetails.firstOrNull { it.ssid == ssid }?.isOpen == true
        val autoPass = when {
            isOpen -> ""
            ssid == hubSavedWifiSsid && hubSavedWifiPassword.isNotEmpty() -> hubSavedWifiPassword
            else -> apClient.getRememberedHomeWifiPassword(ssid).orEmpty()
        }
        _uiState.update {
            it.copy(targetWifiSsid = ssid, targetWifiPassword = autoPass)
        }
    }

    private fun handleQrScanned(rawValue: String) {
        val parsed = HubQrParser.parse(rawValue)
        if (parsed == null) {
            _uiState.update {
                it.copy(error = "Invalid Hub QR code. Scan the Wi-Fi QR printed on your FloSync Hub.")
            }
            return
        }

        scannedApSsid = parsed.apSsid
        scannedApPassword = parsed.apPassword

        viewModelScope.launch {
            if (!apClient.isWifiEnabled()) {
                if (apClient.tryEnableWifiDirectly()) {
                    apClient.waitForWifiEnabled(5_000L)
                }
                if (!apClient.isWifiEnabled()) {
                    pendingQrRawAfterWifiEnable = rawValue
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            requestEnableWifiPanel = true
                        )
                    }
                    return@launch
                }
            }

            _uiState.update {
                it.copy(
                    isBusy = true,
                    error = null,
                    busyMessage = "Connecting briefly to ${parsed.apSsid} to identify Hub..."
                )
            }

            var serial = parsed.prefilledSerial.orEmpty().trim()
            var deviceId = ""
            var scannedDetails = emptyList<ScannedWifiNetwork>()

            if (apClient.supportsAutomaticApConnection()) {
                val connectRes = apClient.connectToHubAp(parsed.apSsid, parsed.apPassword)
                if (connectRes.isSuccess) {
                    delay(450)
                    val status = apClient.fetchHubStatus().getOrNull()
                    if (status != null) {
                        serial = status.serialNumber
                        deviceId = status.deviceId
                        hubSavedWifiSsid = status.savedWifiSsid
                        hubSavedWifiPassword = status.savedWifiPassword
                    }
                    _uiState.update { it.copy(busyMessage = "Scanning nearby 2.4 GHz networks...") }
                    scannedDetails = apClient.scanDetailedNetworks().getOrDefault(emptyList())
                    // Disconnect from Hub AP so the phone regains Internet for Firebase owner verification
                    apClient.disconnectFromHubAp()
                    refreshFirebaseConnection()
                    _uiState.update { it.copy(busyMessage = "Restoring internet connection...") }
                    delay(1400)
                } else if (connectRes.exceptionOrNull() is WifiDisabledException) {
                    pendingQrRawAfterWifiEnable = rawValue
                    _uiState.update {
                        it.copy(isBusy = false, busyMessage = "", requestEnableWifiPanel = true)
                    }
                    return@launch
                } else if (serial.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            error = connectRes.exceptionOrNull()?.message
                                ?: "Could not connect to Hub AP \"${parsed.apSsid}\"."
                        )
                    }
                    return@launch
                }
            }

            if (serial.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        error = "Could not read Hub serial number. Ensure the Hub is powered on and nearby."
                    )
                }
                return@launch
            }

            lookupOwnerAndAdvance(
                serial = serial,
                knownDeviceId = deviceId,
                scannedDetails = scannedDetails,
                usedDirectAp = true
            )
        }
    }

    private fun useSignedInLinkedHub() {
        val serial = _uiState.value.linkedHubSerial.trim()
        if (serial.isEmpty()) {
            _uiState.update { it.copy(error = "No Hub is currently linked to your account.") }
            return
        }
        scannedApSsid = ""
        scannedApPassword = ""
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, error = null, busyMessage = "Verifying Hub $serial ownership...")
            }
            lookupOwnerAndAdvance(
                serial = serial,
                knownDeviceId = "",
                scannedDetails = emptyList(),
                usedDirectAp = false
            )
        }
    }

    private suspend fun lookupOwnerAndAdvance(
        serial: String,
        knownDeviceId: String,
        scannedDetails: List<ScannedWifiNetwork>,
        usedDirectAp: Boolean
    ) {
        _uiState.update { it.copy(busyMessage = "Checking registered Hub owner...") }

        var ownerUid = ""
        var ownerEmail = ""
        var deviceId = knownDeviceId
        var cloudWifiSsid = ""
        var cloudWifiPass = ""
        var lastError: Exception? = null

        for (attempt in 1..4) {
            try {
                val deviceSnap = database.getReference("devices").child(serial).get().await()
                if (!deviceSnap.exists()) {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            error = "Hub $serial is not claimed yet. Use \"New Hub? Scan QR to Sign Up\" instead."
                        )
                    }
                    return
                }
                ownerUid = deviceSnap.child("ownerUid").getValue<String>().orEmpty().trim()
                if (deviceId.isBlank()) {
                    deviceId = deviceSnap.child("deviceId").getValue<String>().orEmpty().trim()
                }
                cloudWifiSsid = deviceSnap.child("WiFi").child("ssid").getValue<String>().orEmpty().trim()
                cloudWifiPass = deviceSnap.child("WiFi").child("password").getValue<String>().orEmpty()
                if (ownerUid.isBlank()) {
                    throw IllegalStateException("Hub $serial does not have a registered owner.")
                }

                val userSnap = database.getReference("Users").child(ownerUid).get().await()
                ownerEmail = userSnap.child("email").getValue<String>().orEmpty().trim()
                if (ownerEmail.isBlank()) {
                    ownerEmail = database.getReference("admins").child(ownerUid)
                        .child("adminInfo").child("email").get().await().getValue<String>().orEmpty().trim()
                }
                lastError = null
                break
            } catch (e: Exception) {
                lastError = e
                refreshFirebaseConnection()
                if (attempt < 4) delay(1400)
            }
        }

        if (lastError != null || ownerUid.isBlank()) {
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyMessage = "",
                    error = lastError?.message ?: "Could not reach FloSync cloud. Check your internet connection."
                )
            }
            return
        }

        if (hubSavedWifiSsid.isBlank() && cloudWifiSsid.isNotBlank()) {
            hubSavedWifiSsid = cloudWifiSsid
        }
        if (hubSavedWifiPassword.isBlank() && cloudWifiPass.isNotBlank()) {
            hubSavedWifiPassword = cloudWifiPass
        }

        resolvedOwnerUid = ownerUid
        resolvedOwnerEmail = ownerEmail

        val currentUser = auth.currentUser
        val isSignedInOwner = currentUser != null && currentUser.uid == ownerUid
        val masked = maskEmail(ownerEmail)
        val scannedNetworks = scannedDetails.map { it.ssid }
        val prefillSsid = hubSavedWifiSsid.ifBlank { scannedNetworks.firstOrNull().orEmpty() }
        val prefillPass = when {
            prefillSsid == hubSavedWifiSsid && hubSavedWifiPassword.isNotEmpty() -> hubSavedWifiPassword
            prefillSsid.isNotBlank() -> apClient.getRememberedHomeWifiPassword(prefillSsid).orEmpty()
            else -> ""
        }

        _uiState.update {
            it.copy(
                isBusy = false,
                busyMessage = "",
                step = QrWifiChangeStep.VERIFY_OWNER,
                hubSerial = serial,
                hubDeviceId = deviceId.ifBlank { serial },
                maskedOwnerEmail = masked,
                isSignedInAsHubOwner = isSignedInOwner,
                ownerEmailInput = if (isSignedInOwner) currentUser?.email.orEmpty() else "",
                ownerPasswordInput = "",
                availableNetworks = scannedNetworks,
                availableNetworkDetails = scannedDetails,
                targetWifiSsid = prefillSsid,
                targetWifiPassword = prefillPass,
                usedDirectApMode = usedDirectAp,
                isOwnerVerified = false
            )
        }
    }

    private fun verifyOwnerCredentials() {
        val state = _uiState.value
        val email = state.ownerEmailInput.trim()
        val password = state.ownerPasswordInput

        if (email.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            _uiState.update { it.copy(error = "Enter the registered Hub owner's email address.") }
            return
        }
        if (password.isBlank()) {
            _uiState.update { it.copy(error = "Enter the FloSync account password to continue.") }
            return
        }
        if (resolvedOwnerEmail.isNotBlank() && !email.equals(resolvedOwnerEmail, ignoreCase = true)) {
            _uiState.update {
                it.copy(error = "That email does not match the registered owner of Hub ${state.hubSerial}.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, error = null, busyMessage = "Verifying Hub owner account...")
            }
            try {
                val currentUser = auth.currentUser
                if (currentUser != null && currentUser.uid == resolvedOwnerUid) {
                    val credential = EmailAuthProvider.getCredential(email, password)
                    currentUser.reauthenticate(credential).await()
                } else {
                    val wasSignedIn = currentUser != null
                    if (wasSignedIn) {
                        throw IllegalStateException(
                            "You're signed into a different account. Sign out first or update Wi-Fi from the owner's account."
                        )
                    }
                    val result = auth.signInWithEmailAndPassword(email, password).await()
                    val verifiedUid = result.user?.uid.orEmpty()
                    // Sign back out right away so another person's phone does not stay logged into the owner's account
                    auth.signOut()
                    if (verifiedUid != resolvedOwnerUid) {
                        throw IllegalStateException("This account is not the registered owner of Hub ${state.hubSerial}.")
                    }
                }

                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        isOwnerVerified = true,
                        ownerPasswordInput = "",
                        step = QrWifiChangeStep.UPDATE_WIFI,
                        infoMessage = "Owner verified! You can now update the Hub's Wi-Fi."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        error = e.message ?: "Owner verification failed. Check email and password."
                    )
                }
            }
        }
    }

    private fun sendAccountPasswordReset() {
        val targetEmail = if (resolvedOwnerEmail.isNotBlank()) {
            resolvedOwnerEmail
        } else {
            _uiState.value.ownerEmailInput.trim()
        }
        if (targetEmail.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(targetEmail).matches()) {
            _uiState.update { it.copy(error = "Enter the owner's email address first.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, error = null, busyMessage = "Sending password reset link...")
            }
            try {
                auth.sendPasswordResetEmail(targetEmail).await()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        infoMessage = "Password reset link sent to ${maskEmail(targetEmail)}. Reset your password, then verify here."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        error = e.message ?: "Could not send password reset email."
                    )
                }
            }
        }
    }

    private fun submitUpdatedWifiCredentials() {
        if (!_uiState.value.isOwnerVerified) {
            _uiState.update { it.copy(error = "Owner verification is required before updating Hub Wi-Fi.") }
            return
        }
        val newSsid = _uiState.value.targetWifiSsid.trim()
        val newPass = _uiState.value.targetWifiPassword
        val serial = _uiState.value.hubSerial.trim()

        if (newSsid.isBlank()) {
            _uiState.update { it.copy(error = "Select or enter the new 2.4 GHz Wi-Fi network name.") }
            return
        }

        val matchedNetwork = _uiState.value.availableNetworkDetails.firstOrNull { it.ssid == newSsid }
        if (matchedNetwork != null && !matchedNetwork.isOpen && newPass.isEmpty()) {
            _uiState.update {
                it.copy(error = "\"$newSsid\" is password-protected. Please enter its Wi-Fi password.")
            }
            return
        }

        viewModelScope.launch {
            if (scannedApSsid.isNotBlank() && apClient.supportsAutomaticApConnection()) {
                if (!apClient.isWifiEnabled()) {
                    if (apClient.tryEnableWifiDirectly()) {
                        apClient.waitForWifiEnabled(5_000L)
                    }
                    if (!apClient.isWifiEnabled()) {
                        pendingSubmitWifiAfterWifiEnable = true
                        _uiState.update { it.copy(isBusy = false, requestEnableWifiPanel = true) }
                        return@launch
                    }
                }

                _uiState.update {
                    it.copy(isBusy = true, error = null, busyMessage = "Reconnecting to $scannedApSsid to push new Wi-Fi...")
                }
                val connRes = apClient.connectToHubAp(scannedApSsid, scannedApPassword)
                if (connRes.isFailure) {
                    if (connRes.exceptionOrNull() is WifiDisabledException) {
                        pendingSubmitWifiAfterWifiEnable = true
                        _uiState.update { it.copy(isBusy = false, busyMessage = "", requestEnableWifiPanel = true) }
                        return@launch
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            error = connRes.exceptionOrNull()?.message
                                ?: "Could not reconnect to Hub AP \"$scannedApSsid\"."
                        )
                    }
                    return@launch
                }
                delay(450)
                val saveRes = apClient.saveHomeWifi(newSsid, newPass)
                apClient.disconnectFromHubAp()
                refreshFirebaseConnection()
                if (saveRes.isFailure) {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            error = saveRes.exceptionOrNull()?.message ?: "Hub rejected Wi-Fi update."
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        step = QrWifiChangeStep.SUCCESS,
                        infoMessage = "Hub Wi-Fi updated to $newSsid!"
                    )
                }
            } else {
                // Cloud push fallback when launched from Hub Diagnostics while signed in
                _uiState.update {
                    it.copy(isBusy = true, error = null, busyMessage = "Updating Wi-Fi credentials on Hub...")
                }
                try {
                    val wifiRef = database.getReference("devices").child(serial).child("WiFi")
                    wifiRef.child("ssid").setValue(newSsid).await()
                    wifiRef.child("password").setValue(newPass).await()
                    wifiRef.child("update").setValue(true).await()
                    apClient.rememberHomeWifiCredentials(newSsid, newPass)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            step = QrWifiChangeStep.SUCCESS,
                            infoMessage = "New Wi-Fi credentials pushed to Hub!"
                        )
                    }
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            error = e.message ?: "Failed to push Wi-Fi update. Scan the Hub QR code to update locally."
                        )
                    }
                }
            }
        }
    }

    private fun refreshFirebaseConnection() {
        try {
            database.goOffline()
            database.goOnline()
        } catch (_: Exception) {
        }
    }

    private fun maskEmail(email: String): String {
        val trimmed = email.trim()
        val atIdx = trimmed.indexOf('@')
        if (atIdx <= 1) return "***"
        return "${trimmed.take(2)}***${trimmed.substring(atIdx)}"
    }

    override fun onCleared() {
        super.onCleared()
        apClient.disconnectFromHubAp()
        if (!startedSignedIn && auth.currentUser != null) {
            auth.signOut()
        }
    }
}
