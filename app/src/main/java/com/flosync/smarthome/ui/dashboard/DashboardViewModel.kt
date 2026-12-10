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
    private var releaseListener: ValueEventListener? = null
    private var latestReleaseVersion: String = ""
    private var latestReleaseUrl: String = ""

    private var isWaitingForHubPong = false
    private val pingIntervalMs = 30_000L
    private val pongTimeoutMs = 8_000L

    init {
        fetchUserAndSetupListener()
        attachFirmwareReleaseListener()
        startLocalTimerTick()
    }

    private fun startLocalTimerTick() {
        viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                _uiState.update { s ->
                    if (s.timerActive && s.timerRemainingSec > 0) {
                        s.copy(timerRemainingSec = s.timerRemainingSec - 1)
                    } else s
                }
            }
        }
    }

    private fun attachFirmwareReleaseListener() {
        val ref = database.getReference("firmware_releases/latest")
        releaseListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                latestReleaseVersion = snapshot.child("version").getValue<String>().orEmpty().trim()
                latestReleaseUrl = snapshot.child("url").getValue<String>().orEmpty().trim()
                _uiState.update { current ->
                    val available = latestReleaseVersion.isNotBlank() &&
                        latestReleaseUrl.isNotBlank() &&
                        current.installedFirmwareVersion.isNotBlank() &&
                        !current.installedFirmwareVersion.equals("Pending sync", ignoreCase = true) &&
                        !current.installedFirmwareVersion.equals(latestReleaseVersion, ignoreCase = true)
                    current.copy(
                        latestFirmwareVersion = latestReleaseVersion,
                        isFirmwareUpdateAvailable = available
                    )
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(releaseListener!!)
    }

    private fun fetchUserAndSetupListener() {
        viewModelScope.launch {
            val user = auth.currentUser ?: return@launch
            try {
                val userSnapshot = database.getReference("Users").child(user.uid).get().await()
                val userName = userSnapshot.child("fullName").getValue<String>() ?: "User"
                val deviceSerialNumber = userSnapshot.child("deviceSerialNumber").getValue<String>()

                _uiState.update { it.copy(ownerName = userName) }

                if (!deviceSerialNumber.isNullOrBlank()) {
                    devicePath = "devices/$deviceSerialNumber"
                    setupRealtimeListener(devicePath!!)
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(hubStatus = "Offline") }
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
                val lastRun = snapshot.child("lastRunDuration").getValue<Long>() ?: 0L
                val autoMode = snapshot.child("mode").getValue<String>() ?: "manual"
                val hubSsid = snapshot.child("WiFi/ssid").getValue<String>() ?: "Not Connected"
                val capacity = snapshot.child("config/tankCapacity").getValue<Int>() ?: 1000
                val dryRunEnabled = snapshot.child("config/dryRunEnabled").getValue<Boolean>() ?: true

                val hubConnection = snapshot.child("connectionTest").getValue<String>() ?: ""
                val explicitSensorStatus = snapshot.child("sensorStatus").getValue<String>()
                val legacySonarConn = snapshot.child("tankConnection").getValue<String>() ?: ""

                val fault = snapshot.child("fault").getValue<Boolean>() ?: false
                val faultReason = snapshot.child("faultReason").getValue<String>() ?: "NONE"
                val dryRunState = snapshot.child("dryRunState").getValue<String>() ?: "IDLE"
                val dryRunCooldownRemaining = snapshot.child("dryRunCooldownRemaining").getValue<Int>() ?: 0
                val autoResumeMinutes = snapshot.child("config/autoResumeMinutes").getValue<Int>() ?: 120
                val autoResumeRemainingMin = snapshot.child("autoResumeRemainingMin").getValue<Int>() ?: 0
                val timerActive = snapshot.child("timer/active").getValue<Boolean>() ?: false
                val timerRemainingSec = snapshot.child("timer/remainingSec").getValue<Int>() ?: 0
                val installedFw = snapshot.child("firmwareVersion").getValue<String>().orEmpty().trim()

                if (hubConnection == "PONG") {
                    isWaitingForHubPong = false
                    _uiState.update { it.copy(hubStatus = "Online") }
                }

                val resolvedSensorStatus = when {
                    !explicitSensorStatus.isNullOrBlank() -> explicitSensorStatus
                    fault && faultReason.equals("SENSOR", ignoreCase = true) -> "Fault"
                    legacySonarConn == "PONG" -> "Online"
                    hubConnection == "PONG" -> "Online"
                    else -> "Offline"
                }

                val updateAvailable = latestReleaseVersion.isNotBlank() &&
                    latestReleaseUrl.isNotBlank() &&
                    installedFw.isNotBlank() &&
                    !installedFw.equals("Pending sync", ignoreCase = true) &&
                    !installedFw.equals(latestReleaseVersion, ignoreCase = true)

                _uiState.update {
                    it.copy(
                        isMotorOn = motState,
                        waterLevel = waterLevel,
                        sensorStatus = resolvedSensorStatus,
                        lastRunDuration = lastRun,
                        isAutoMode = autoMode.equals("auto", ignoreCase = true),
                        hubWifiSsid = hubSsid,
                        tankCapacity = capacity,
                        fault = fault,
                        faultReason = faultReason,
                        dryRunEnabled = dryRunEnabled,
                        dryRunState = dryRunState,
                        dryRunCooldownRemaining = dryRunCooldownRemaining,
                        autoResumeMinutes = autoResumeMinutes,
                        autoResumeRemainingMin = autoResumeRemainingMin,
                        timerActive = timerActive,
                        timerRemainingSec = timerRemainingSec,
                        installedFirmwareVersion = installedFw,
                        latestFirmwareVersion = latestReleaseVersion,
                        isFirmwareUpdateAvailable = updateAvailable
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

        viewModelScope.launch {
            while (isActive) {
                connectionTestRef.setValue("PING")
                isWaitingForHubPong = true

                delay(pongTimeoutMs)

                if (isWaitingForHubPong) {
                    _uiState.update { it.copy(hubStatus = "Offline") }
                }

                delay(pingIntervalMs - pongTimeoutMs)
            }
        }
    }

    fun onEvent(event: DashboardEvent) {
        when (event) {
            is DashboardEvent.SetAutoMode -> setAutoMode(event.isEnabled)
            DashboardEvent.ToggleMotorState -> toggleMotorState()
            DashboardEvent.CancelTimer -> cancelTimer()
            DashboardEvent.ClearFault -> clearFault()
            DashboardEvent.ResetDevice -> resetDevice()
            DashboardEvent.ToggleWifiSheet -> _uiState.update { it.copy(isWifiSheetVisible = !it.isWifiSheetVisible) }
            DashboardEvent.ScanForWifiNetworks -> scanForNetworks()
            is DashboardEvent.SubmitWifiCredentials -> submitWifiCredentials(event.ssid, event.pass)
            DashboardEvent.Logout -> auth.signOut()
        }
    }

    private fun cancelTimer() {
        devicePath?.let { path ->
            viewModelScope.launch {
                database.getReference(path).child("timer/command").setValue("CANCEL").await()
                writeLog("Countdown timer cancelled from Dashboard")
            }
        }
    }

    private fun setAutoMode(isEnabled: Boolean) {
        devicePath?.let { path ->
            viewModelScope.launch {
                val mode = if (isEnabled) "auto" else "manual"
                database.getReference(path).child("mode").setValue(mode).await()
                writeLog(if (isEnabled) "Mode changed to AUTO" else "Mode changed to MANUAL")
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
                // Never turn off Auto Mode on manual motor toggle — Hub applies a safe temporary override
                database.getReference(path).child("motState").setValue(newState).await()
                writeLog("Manual command: $action (Auto mode preserved)")
            }
        }
    }

    private fun clearFault() {
        devicePath?.let { path ->
            viewModelScope.launch {
                val ref = database.getReference(path)
                ref.child("clearFault").setValue(true).await()
                ref.child("fault").setValue(false).await()
                ref.child("faultReason").setValue("NONE").await()
                ref.child("dryRunState").setValue("IDLE").await()
                ref.child("dryRunCooldownRemaining").setValue(0).await()
                writeLog("Dry run / system fault cleared by user")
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

            slotRef.get().addOnSuccessListener { snapshot ->
                val currentSlot = snapshot.getValue(Int::class.java) ?: 1
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                val logEntry = mapOf("timestamp" to timestamp, "message" to message)

                logRef.child("log_$currentSlot").setValue(logEntry)

                val nextSlot = (currentSlot % 10) + 1
                slotRef.setValue(nextSlot)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        devicePath?.let { path ->
            val deviceRef = database.getReference(path)
            deviceListener?.let { deviceRef.removeEventListener(it) }
            networkListener?.let { deviceRef.child("Network").removeEventListener(it) }
        }
        releaseListener?.let {
            database.getReference("firmware_releases/latest").removeEventListener(it)
        }
    }
}