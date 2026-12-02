package com.flosync.smarthome.ui.dashboard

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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DashboardViewModel : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState = _uiState.asStateFlow()

    private var devicePath: String? = null
    private var deviceListener: ValueEventListener? = null
    private var networkListener: ValueEventListener? = null

    // Ping-Pong variables
    private var isWaitingForHubPong = false
    private val PING_INTERVAL = 50000L
    private val PONG_TIMEOUT = 10000L

    init {
        fetchUserAndSetupListener()
    }

    private fun fetchUserAndSetupListener() {
        viewModelScope.launch {
            val user = auth.currentUser ?: return@launch
            val userSnapshot = database.getReference("Users").child(user.uid).get().await()
            val userName = userSnapshot.child("fullName").getValue<String>() ?: "Unknown User"
            val deviceSerialNumber = userSnapshot.child("deviceSerialNumber").getValue<String>()

            _uiState.update { it.copy(ownerName = userName) }

            if (deviceSerialNumber != null) {
                devicePath = "devices/$deviceSerialNumber"
                setupRealtimeListener(devicePath!!)
            }
        }
    }

    private fun setupRealtimeListener(path: String) {
        val deviceRef = database.getReference(path)
        val networkRef = deviceRef.child("Network")

        deviceListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val motState = snapshot.child("motState").getValue<Boolean>() ?: false
                val waterLevel = snapshot.child("waterLevel").getValue<Int>() ?: 0
                val sonarSerial = snapshot.child("sonarSerialNumber").getValue<String>()
                val lastRun = snapshot.child("lastRunDuration").getValue<Long>() ?: 0
                val autoMode = snapshot.child("mode").getValue<String>() ?: "manual"
                val hubSsid = snapshot.child("WiFi/ssid").getValue<String>() ?: "Not Connected"

                // --- NEW: Fetch Tank Capacity ---
                val capacity = snapshot.child("config/tankCapacity").getValue<Int>() ?: 1000

                // Ping-pong results
                val hubConnection = snapshot.child("connectionTest").getValue<String>() ?: ""
                val sonarConnection = snapshot.child("tankConnection").getValue<String>() ?: ""

                if (hubConnection == "PONG") {
                    isWaitingForHubPong = false
                    _uiState.update { it.copy(hubStatus = "Online") }
                }

                _uiState.update {
                    it.copy(
                        isMotorOn = motState,
                        waterLevel = waterLevel,
                        // hubStatus handled by ping-pong logic below, but we can set it here too if PONG received
                        sonarStatus = if (sonarConnection == "PONG") "Online" else "Offline",
                        isSonarPaired = !sonarSerial.isNullOrBlank(),
                        lastRunDuration = lastRun,
                        isAutoMode = autoMode == "auto",
                        hubWifiSsid = hubSsid,
                        tankCapacity = capacity // Update state
                    )
                }
            }
            override fun onCancelled(error: DatabaseError) {
                _uiState.update { it.copy(hubStatus = "Error") }
            }
        }

        networkListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val networks = snapshot.children.mapNotNull { it.getValue<String>() }
                _uiState.update { it.copy(wifiNetworks = networks, isScanningWifi = false) }
            }
            override fun onCancelled(error: DatabaseError) {
                _uiState.update { it.copy(isScanningWifi = false) }
            }
        }

        deviceRef.addValueEventListener(deviceListener!!)
        networkRef.addValueEventListener(networkListener!!)
        startConnectionChecker(path)
    }

    private fun startConnectionChecker(path: String) {
        val connectionTestRef = database.getReference(path).child("connectionTest")
        val tankConnectionRef = database.getReference(path).child("tankConnection")

        viewModelScope.launch {
            while(isActive) {
                connectionTestRef.setValue("PING")
                tankConnectionRef.setValue("PING")
                isWaitingForHubPong = true

                delay(PONG_TIMEOUT)

                if (isWaitingForHubPong) {
                    _uiState.update { it.copy(hubStatus = "Offline") }
                }

                delay(PING_INTERVAL - PONG_TIMEOUT)
            }
        }
    }

    fun onEvent(event: DashboardEvent) {
        when (event) {
            is DashboardEvent.SetAutoMode -> setAutoMode(event.isEnabled)
            DashboardEvent.ToggleMotorState -> toggleMotorState()
            DashboardEvent.ResetDevice -> resetDevice()
            DashboardEvent.ToggleWifiSheet -> _uiState.update { it.copy(isWifiSheetVisible = !it.isWifiSheetVisible) }
            DashboardEvent.ScanForWifiNetworks -> scanForNetworks()
            is DashboardEvent.SubmitWifiCredentials -> submitWifiCredentials(event.ssid, event.pass)
            DashboardEvent.Logout -> auth.signOut()
        }
    }

    private fun setAutoMode(isEnabled: Boolean) {
        devicePath?.let { path ->
            viewModelScope.launch {
                val mode = if (isEnabled) "auto" else "manual"
                database.getReference(path).child("mode").setValue(mode).await()
                if (!isEnabled && uiState.value.isMotorOn) {
                    database.getReference(path).child("motState").setValue(false).await()
                    writeLog("Motor turned OFF due to disabling Auto-Mode")
                }
            }
        }
    }

    private fun toggleMotorState() {
        devicePath?.let { path ->
            viewModelScope.launch {
                val newState = !uiState.value.isMotorOn
                val action = if (newState) "START" else "STOP"
                writeLog("Manual command: $action")

                database.getReference(path).child("motState").setValue(newState).await()
                if (newState) {
                    database.getReference(path).child("mode").setValue("manual").await()
                }
            }
        }
    }

    private fun resetDevice() {
        devicePath?.let { path ->
            viewModelScope.launch {
                writeLog("Device reset command sent")
                val resetRef = database.getReference(path).child("reset")
                resetRef.setValue("True").await()
                delay(1000)
                resetRef.setValue("False").await()
            }
        }
    }

    private fun scanForNetworks() {
        devicePath?.let { path ->
            viewModelScope.launch {
                writeLog("Wi-Fi scan initiated")
                _uiState.update { it.copy(isScanningWifi = true, wifiNetworks = emptyList()) }
                database.getReference(path).child("refresh").setValue("Refreshing")
            }
        }
    }

    private fun submitWifiCredentials(ssid: String, pass: String) {
        devicePath?.let { path ->
            viewModelScope.launch {
                writeLog("Updated Wi-Fi to SSID: $ssid")
                val wifiRef = database.getReference(path).child("WiFi")
                wifiRef.child("ssid").setValue(ssid).await()
                wifiRef.child("password").setValue(pass).await()
                _uiState.update { it.copy(isWifiSheetVisible = false) }
            }
        }
    }

    private fun writeLog(message: String) {
        devicePath?.let { path ->
            val logRef = database.getReference(path).child("logs")
            val slotRef = logRef.child("next_log_slot")

            // Note: In real production code, transactions are better for counters,
            // but this simple get/set works for this logic.
            slotRef.get().addOnSuccessListener { snapshot ->
                val currentSlot = snapshot.getValue(Int::class.java) ?: 1
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                val logEntry = mapOf("timestamp" to timestamp, "message" to message)

                logRef.child("log_$currentSlot").setValue(logEntry)

                val nextSlot = (currentSlot % 5) + 1
                slotRef.setValue(nextSlot)
            }
        }
    }
}