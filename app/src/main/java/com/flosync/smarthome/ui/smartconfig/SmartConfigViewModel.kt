package com.flosync.smarthome.ui.smartconfig

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.espressif.iot.esptouch.EsptouchTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SmartConfigViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SmartConfigUiState())
    val uiState = _uiState.asStateFlow()

    private val wifiManager = application.getSystemService(Context.WIFI_SERVICE) as WifiManager

    init {
        getCurrentSsid()
    }

    private fun getCurrentSsid() {
        val ssid = wifiManager.connectionInfo.ssid.removeSurrounding("\"")
        _uiState.update { it.copy(currentSsid = ssid) }
    }

    fun onEvent(event: SmartConfigEvent) {
        when (event) {
            is SmartConfigEvent.OnManualSsidChange -> _uiState.update { it.copy(manualSsid = event.value) }
            is SmartConfigEvent.OnPasswordChange -> _uiState.update { it.copy(password = event.value) }
            SmartConfigEvent.SendCredentials -> sendCredentials()
            SmartConfigEvent.ClearMessages -> _uiState.update { it.copy(successMessage = null, error = null) }
        }
    }

    private fun sendCredentials() {
        // --- NEW LOGIC: Prioritize manual SSID, fallback to current connection ---
        val ssidToSend = if (uiState.value.manualSsid.isNotBlank()) {
            uiState.value.manualSsid
        } else {
            uiState.value.currentSsid
        }

        if (ssidToSend == "No Wi-Fi Connected" || ssidToSend.isBlank()) {
            _uiState.update { it.copy(error = "Please connect to a Wi-Fi network or enter an SSID manually.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isProvisioning = true, error = null, successMessage = null) }
            withContext(Dispatchers.IO) {
                try {
                    val task = EsptouchTask(
                        ssidToSend, // Use the determined SSID
                        null, // BSSID, null is fine
                        uiState.value.password,
                        getApplication<Application>().applicationContext
                    )
                    val result = task.executeForResult()
                    if (result.isSuc) {
                        _uiState.update { it.copy(isProvisioning = false, successMessage = "Device connected successfully! It will now restart.") }
                    } else {
                        throw Exception("Failed to connect device. Please check password and try again.")
                    }
                } catch (e: Exception) {
                    _uiState.update { it.copy(isProvisioning = false, error = e.message ?: "An unknown error occurred.") }
                }
            }
        }
    }
}
