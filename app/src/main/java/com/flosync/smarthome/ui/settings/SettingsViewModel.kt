package com.flosync.smarthome.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsViewModel : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState = _uiState.asStateFlow()

    private var devicePath: String? = null
    private var deviceListener: ValueEventListener? = null

    init {
        attachHubListener()
    }

    private fun attachHubListener() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val user = auth.currentUser ?: throw Exception("Not signed in")
                val userSnapshot = database.getReference("Users").child(user.uid).get().await()
                val hubSerial = userSnapshot.child("deviceSerialNumber").getValue<String>().orEmpty()

                if (hubSerial.isBlank()) {
                    _uiState.update { it.copy(isLoading = false, error = "No Hub serial linked to this account.") }
                    return@launch
                }

                devicePath = "devices/$hubSerial"
                _uiState.update { it.copy(hubSerial = hubSerial) }

                val ref = database.getReference(devicePath!!)
                deviceListener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        val deviceId = snapshot.child("deviceId").getValue<String>()
                            ?.ifBlank { "Pending sync" } ?: "Pending sync"
                        val hwRev = snapshot.child("hardwareRevision").getValue<String>()
                            ?.ifBlank { "REV-A" } ?: "REV-A"
                        val fwVer = snapshot.child("firmwareVersion").getValue<String>()
                            ?.ifBlank { "Pending sync" } ?: "Pending sync"
                        val apSsid = snapshot.child("apSsid").getValue<String>()
                            ?.ifBlank { "FloSync-$hubSerial" } ?: "FloSync-$hubSerial"
                        val wifiSsid = snapshot.child("WiFi/ssid").getValue<String>()
                            ?.ifBlank { "Not Connected" } ?: "Not Connected"

                        val sensorStatus = snapshot.child("sensorStatus").getValue<String>()
                            ?.ifBlank { "Offline" } ?: "Offline"
                        val waterLevel = snapshot.child("waterLevel").getValue<Int>() ?: 0
                        val tankCapacity = snapshot.child("config/tankCapacity").getValue<Int>() ?: 1000

                        val fault = snapshot.child("fault").getValue<Boolean>() ?: false
                        val faultReason = snapshot.child("faultReason").getValue<String>() ?: "NONE"
                        val dryRunEnabled = snapshot.child("config/dryRunEnabled").getValue<Boolean>() ?: true
                        val dryRunState = snapshot.child("dryRunState").getValue<String>() ?: "IDLE"
                        val cooldownRem = snapshot.child("dryRunCooldownRemaining").getValue<Int>() ?: 0
                        val otaEnabled = snapshot.child("otaEnabled").getValue<Boolean>() ?: false

                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                deviceId = deviceId,
                                hardwareRevision = hwRev,
                                firmwareVersion = fwVer,
                                apSsid = apSsid,
                                wifiSsid = wifiSsid,
                                sensorStatus = sensorStatus,
                                waterLevel = waterLevel,
                                tankCapacity = tankCapacity,
                                fault = fault,
                                faultReason = faultReason,
                                dryRunEnabled = dryRunEnabled,
                                dryRunState = dryRunState,
                                dryRunCooldownRemaining = cooldownRem,
                                otaEnabled = otaEnabled
                            )
                        }
                    }

                    override fun onCancelled(error: DatabaseError) {
                        _uiState.update { it.copy(isLoading = false, error = error.message) }
                    }
                }
                ref.addValueEventListener(deviceListener!!)
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.ToggleOta -> toggleOta(event.enabled)
            SettingsEvent.ClearFault -> clearFault()
            SettingsEvent.RebootHub -> rebootHub()
            SettingsEvent.ClearMessages -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun toggleOta(enabled: Boolean) {
        val path = devicePath ?: return
        viewModelScope.launch {
            try {
                database.getReference(path).child("otaEnabled").setValue(enabled).await()
                writeLog(if (enabled) "OTA updates enabled" else "OTA updates disabled")
                _uiState.update {
                    it.copy(
                        successMessage = if (enabled) {
                            "OTA firmware updates enabled on Hub."
                        } else {
                            "OTA firmware updates disabled."
                        }
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private fun clearFault() {
        val path = devicePath ?: return
        viewModelScope.launch {
            try {
                val ref = database.getReference(path)
                ref.child("clearFault").setValue(true).await()
                ref.child("fault").setValue(false).await()
                ref.child("faultReason").setValue("NONE").await()
                ref.child("dryRunState").setValue("IDLE").await()
                ref.child("dryRunCooldownRemaining").setValue(0).await()
                writeLog("Fault cleared from Hub Diagnostics")
                _uiState.update { it.copy(successMessage = "Clear fault command sent to Hub.") }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private fun rebootHub() {
        val path = devicePath ?: return
        viewModelScope.launch {
            try {
                writeLog("Hub reboot requested from Diagnostics")
                val resetRef = database.getReference(path).child("reset")
                resetRef.setValue("True").await()
                _uiState.update { it.copy(successMessage = "Reboot command sent to Hub.") }
                delay(1000)
                resetRef.setValue("False").await()
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private fun writeLog(message: String) {
        devicePath?.let { path ->
            val logRef = database.getReference(path).child("logs")
            val slotRef = logRef.child("next_log_slot")
            slotRef.get().addOnSuccessListener { snapshot ->
                val currentSlot = snapshot.getValue(Int::class.java) ?: 1
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                logRef.child("log_$currentSlot").setValue(
                    mapOf("timestamp" to timestamp, "message" to message)
                )
                slotRef.setValue((currentSlot % 10) + 1)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        devicePath?.let { path ->
            deviceListener?.let { database.getReference(path).removeEventListener(it) }
        }
    }
}
