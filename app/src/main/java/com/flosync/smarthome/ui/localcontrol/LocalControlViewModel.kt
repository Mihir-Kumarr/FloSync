package com.flosync.smarthome.ui.localcontrol

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flosync.smarthome.ui.onboarding.HubApProvisioningClient
import com.flosync.smarthome.ui.onboarding.HubQrParser
import com.flosync.smarthome.ui.onboarding.WifiDisabledException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class LocalControlViewModel(application: Application) : AndroidViewModel(application) {

    private val apClient = HubApProvisioningClient(application)
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val auth = FirebaseAuth.getInstance()
    private val database = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(
        LocalControlUiState(
            apSsid = prefs.getString(KEY_AP_SSID, "").orEmpty(),
            apPassword = prefs.getString(KEY_AP_PASS, "").orEmpty(),
            supportsAutoApSwitch = apClient.supportsAutomaticApConnection()
        )
    )
    val uiState = _uiState.asStateFlow()

    private var pollingJob: Job? = null

    init {
        prefillHubApSsidFromCloud()
    }

    fun createEnableWifiIntent(): Intent = apClient.createEnableWifiIntent()

    private fun prefillHubApSsidFromCloud() {
        val uid = auth.currentUser?.uid ?: return
        viewModelScope.launch {
            try {
                val userSnap = database.getReference("Users").child(uid).get().await()
                val serial = userSnap.child("deviceSerialNumber").getValue<String>().orEmpty().trim()
                if (serial.isNotEmpty()) {
                    val apSsid = database.getReference("devices").child(serial).child("apSsid")
                        .get().await().getValue<String>().orEmpty().trim()
                    if (apSsid.isNotEmpty() && _uiState.value.apSsid.isBlank()) {
                        _uiState.update { it.copy(apSsid = apSsid) }
                        prefs.edit().putString(KEY_AP_SSID, apSsid).apply()
                    }
                }
            } catch (_: Exception) {
                // Expected when completely offline — rely on saved AP credentials or QR scan
            }
        }
    }

    fun onEvent(event: LocalControlEvent) {
        when (event) {
            is LocalControlEvent.ApSsidChanged -> _uiState.update { it.copy(apSsid = event.value) }
            is LocalControlEvent.ApPasswordChanged -> _uiState.update { it.copy(apPassword = event.value) }
            is LocalControlEvent.QrScanned -> handleQrScanned(event.rawValue)
            LocalControlEvent.WifiPanelResultReturned -> handleWifiPanelReturned()
            LocalControlEvent.ConnectToHubAp -> connectAutomatically()
            LocalControlEvent.ConnectAlreadyOnHubAp -> connectAlreadyOnAp()
            LocalControlEvent.ToggleMotor -> toggleMotor()
            is LocalControlEvent.SetAutoMode -> setAutoMode(event.isAuto)
            LocalControlEvent.ClearFault -> clearFault()
            LocalControlEvent.Disconnect -> disconnect()
            LocalControlEvent.ClearMessages -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun handleWifiPanelReturned() {
        _uiState.update { it.copy(requestEnableWifiPanel = false) }
        viewModelScope.launch {
            val enabled = apClient.waitForWifiEnabled(4_000L)
            if (enabled) {
                if (_uiState.value.apSsid.isNotBlank()) {
                    connectAutomatically()
                }
            } else {
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        statusMessage = "",
                        error = "Phone Wi-Fi is still off. Turn on Wi-Fi and tap Connect."
                    )
                }
            }
        }
    }

    private fun handleQrScanned(rawValue: String) {
        val parsed = HubQrParser.parse(rawValue)
        if (parsed == null) {
            _uiState.update {
                it.copy(error = "Unrecognized QR code. Scan the Wi-Fi QR printed on your FloSync Hub.")
            }
            return
        }
        saveApPrefs(parsed.apSsid, parsed.apPassword)
        _uiState.update {
            it.copy(apSsid = parsed.apSsid, apPassword = parsed.apPassword, error = null)
        }
        connectAutomatically()
    }

    private fun connectAutomatically() {
        val ssid = _uiState.value.apSsid.trim()
        val pass = _uiState.value.apPassword
        if (ssid.isBlank()) {
            _uiState.update { it.copy(error = "Scan your Hub QR code or enter its AP SSID (e.g., FloSync-000036).") }
            return
        }
        saveApPrefs(ssid, pass)

        viewModelScope.launch {
            if (!apClient.isWifiEnabled()) {
                _uiState.update {
                    it.copy(
                        isConnecting = true,
                        error = null,
                        statusMessage = "Turning on phone Wi-Fi..."
                    )
                }
                if (apClient.tryEnableWifiDirectly()) {
                    apClient.waitForWifiEnabled(5_000L)
                }
                if (!apClient.isWifiEnabled()) {
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            statusMessage = "",
                            requestEnableWifiPanel = true
                        )
                    }
                    return@launch
                }
            }

            _uiState.update {
                it.copy(
                    isConnecting = true,
                    error = null,
                    statusMessage = "Connecting directly to $ssid..."
                )
            }
            val connectResult = apClient.connectToHubAp(ssid, pass)
            if (connectResult.isFailure) {
                if (connectResult.exceptionOrNull() is WifiDisabledException) {
                    _uiState.update {
                        it.copy(isConnecting = false, statusMessage = "", requestEnableWifiPanel = true)
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        statusMessage = "",
                        error = connectResult.exceptionOrNull()?.message
                            ?: "Could not connect to Hub AP \"$ssid\"."
                    )
                }
                return@launch
            }
            delay(450)
            verifyAndStartPolling()
        }
    }

    private fun connectAlreadyOnAp() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isConnecting = true,
                    error = null,
                    statusMessage = "Reading Hub status at 192.168.4.1..."
                )
            }
            verifyAndStartPolling()
        }
    }

    private suspend fun verifyAndStartPolling() {
        val statusResult = apClient.fetchFullHubStatus()
        if (statusResult.isFailure) {
            apClient.disconnectFromHubAp()
            _uiState.update {
                it.copy(
                    isConnecting = false,
                    isConnected = false,
                    statusMessage = "",
                    error = "Could not reach Hub at 192.168.4.1. Ensure you're near the Hub and its hotspot is active."
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isConnecting = false,
                isConnected = true,
                statusMessage = "Connected directly to 192.168.4.1",
                hubStatus = statusResult.getOrNull(),
                successMessage = "Local AP Control connected!"
            )
        }
        startStatusPolling()
    }

    private fun startStatusPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            var consecutiveFailures = 0
            while (isActive && _uiState.value.isConnected) {
                delay(1500L)
                val res = apClient.fetchFullHubStatus()
                if (res.isSuccess) {
                    consecutiveFailures = 0
                    _uiState.update { it.copy(hubStatus = res.getOrNull()) }
                } else {
                    consecutiveFailures++
                    if (consecutiveFailures >= 4) {
                        _uiState.update {
                            it.copy(
                                isConnected = false,
                                statusMessage = "",
                                error = "Lost local connection to 192.168.4.1. Tap Connect to rejoin."
                            )
                        }
                        apClient.disconnectFromHubAp()
                        break
                    }
                }
            }
        }
    }

    private fun toggleMotor() {
        val currentStatus = _uiState.value.hubStatus ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingCommand = true, error = null) }
            val result = if (currentStatus.isMotorOn) apClient.sendPumpStop() else apClient.sendPumpStart()
            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        isSendingCommand = false,
                        error = result.exceptionOrNull()?.message ?: "Failed to toggle pump locally."
                    )
                }
            } else {
                val refreshed = apClient.fetchFullHubStatus().getOrNull()
                _uiState.update {
                    it.copy(
                        isSendingCommand = false,
                        hubStatus = refreshed ?: currentStatus.copy(isMotorOn = !currentStatus.isMotorOn)
                    )
                }
            }
        }
    }

    private fun setAutoMode(isAuto: Boolean) {
        val currentStatus = _uiState.value.hubStatus ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingCommand = true, error = null) }
            val result = apClient.sendSetMode(isAuto)
            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        isSendingCommand = false,
                        error = result.exceptionOrNull()?.message ?: "Failed to switch mode locally."
                    )
                }
            } else {
                val refreshed = apClient.fetchFullHubStatus().getOrNull()
                _uiState.update {
                    it.copy(
                        isSendingCommand = false,
                        hubStatus = refreshed ?: currentStatus.copy(isAutoMode = isAuto)
                    )
                }
            }
        }
    }

    private fun clearFault() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingCommand = true, error = null) }
            val result = apClient.sendClearFault()
            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        isSendingCommand = false,
                        error = result.exceptionOrNull()?.message ?: "Could not clear fault."
                    )
                }
            } else {
                val refreshed = apClient.fetchFullHubStatus().getOrNull()
                _uiState.update {
                    it.copy(
                        isSendingCommand = false,
                        hubStatus = refreshed,
                        successMessage = "Fault cleared on Hub."
                    )
                }
            }
        }
    }

    private fun disconnect() {
        pollingJob?.cancel()
        pollingJob = null
        apClient.disconnectFromHubAp()
        try {
            database.goOffline()
            database.goOnline()
        } catch (_: Exception) {
        }
        _uiState.update {
            it.copy(
                isConnecting = false,
                isConnected = false,
                isSendingCommand = false,
                statusMessage = "",
                hubStatus = null,
                successMessage = "Disconnected from Hub AP. Normal internet restored."
            )
        }
    }

    private fun saveApPrefs(ssid: String, pass: String) {
        prefs.edit()
            .putString(KEY_AP_SSID, ssid)
            .putString(KEY_AP_PASS, pass)
            .apply()
    }

    override fun onCleared() {
        super.onCleared()
        pollingJob?.cancel()
        apClient.disconnectFromHubAp()
    }

    companion object {
        private const val PREFS_NAME = "flosync_local_ap_prefs"
        private const val KEY_AP_SSID = "ap_ssid"
        private const val KEY_AP_PASS = "ap_pass"
    }
}
