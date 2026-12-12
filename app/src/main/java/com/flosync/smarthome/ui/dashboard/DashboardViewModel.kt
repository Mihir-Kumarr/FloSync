package com.flosync.smarthome.ui.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flosync.smarthome.alerts.FloSyncAlertNotifier
import com.flosync.smarthome.alerts.HubAlertReading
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
import kotlin.math.ceil
import kotlin.math.roundToInt

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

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

    // Live fill session & ETA tracking (zero firmware changes required)
    private var hasObservedInitialMotor = false
    private var lastObservedMotorOn = false
    private var activeFillStartMs = 0L
    private var activeFillStartLevel = 0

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
                val waterLevel = (snapshot.child("waterLevel").getValue<Int>() ?: 0).coerceIn(0, 100)
                val lastRun = snapshot.child("lastRunDuration").getValue<Long>() ?: 0L
                val autoMode = snapshot.child("mode").getValue<String>() ?: "manual"
                val hubSsid = snapshot.child("WiFi/ssid").getValue<String>() ?: "Not Connected"
                val capacity = (snapshot.child("config/tankCapacity").getValue<Int>() ?: 1000).coerceAtLeast(100)
                val minWaterLevel = (snapshot.child("config/minWaterLevel").getValue<Int>() ?: 30).coerceIn(5, 85)
                val maxWaterLevel = (snapshot.child("config/maxWaterLevel").getValue<Int>() ?: 90).coerceIn(15, 100)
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

                var resolvedHubStatus = _uiState.value.hubStatus
                if (hubConnection == "PONG") {
                    isWaitingForHubPong = false
                    resolvedHubStatus = "Online"
                }

                val isHubCurrentlyOnline = resolvedHubStatus.equals("Online", ignoreCase = true)
                val resolvedSensorStatus = if (!isHubCurrentlyOnline) {
                    "Offline"
                } else {
                    when {
                        !explicitSensorStatus.isNullOrBlank() -> explicitSensorStatus
                        fault && faultReason.equals("SENSOR", ignoreCase = true) -> "Fault"
                        legacySonarConn == "PONG" -> "Online"
                        hubConnection == "PONG" -> "Online"
                        else -> "Offline"
                    }
                }

                // Track live pump fill session & record completed cycles for Analytics
                if (isHubCurrentlyOnline) {
                    trackFillSession(
                        isMotorOn = motState,
                        waterLevel = waterLevel,
                        tankCapacity = capacity,
                        lastRunDuration = lastRun,
                        minLevel = minWaterLevel,
                        maxLevel = maxWaterLevel
                    )
                }

                val etaMin = if (isHubCurrentlyOnline) {
                    computeEstimatedMinutesToFull(
                        isMotorOn = motState,
                        sensorStatus = resolvedSensorStatus,
                        waterLevel = waterLevel,
                        minLevel = minWaterLevel,
                        maxLevel = maxWaterLevel,
                        lastRunDuration = lastRun
                    )
                } else {
                    null
                }

                val updateAvailable = latestReleaseVersion.isNotBlank() &&
                    latestReleaseUrl.isNotBlank() &&
                    installedFw.isNotBlank() &&
                    !installedFw.equals("Pending sync", ignoreCase = true) &&
                    !installedFw.equals(latestReleaseVersion, ignoreCase = true)

                _uiState.update {
                    it.copy(
                        hubStatus = resolvedHubStatus,
                        isMotorOn = motState,
                        waterLevel = waterLevel,
                        sensorStatus = resolvedSensorStatus,
                        lastRunDuration = lastRun,
                        isAutoMode = autoMode.equals("auto", ignoreCase = true),
                        hubWifiSsid = hubSsid,
                        tankCapacity = capacity,
                        minWaterLevel = minWaterLevel,
                        maxWaterLevel = maxWaterLevel,
                        estimatedMinutesToFull = etaMin,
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

                FloSyncAlertNotifier.evaluateAndNotify(
                    getApplication(),
                    HubAlertReading(
                        waterLevel = waterLevel,
                        minWaterLevel = minWaterLevel,
                        maxWaterLevel = maxWaterLevel,
                        isMotorOn = motState,
                        isHubOnline = resolvedHubStatus.equals("Online", ignoreCase = true),
                        isFault = fault,
                        faultReason = faultReason,
                        dryRunState = dryRunState,
                        sensorStatus = resolvedSensorStatus
                    )
                )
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

    private fun trackFillSession(
        isMotorOn: Boolean,
        waterLevel: Int,
        tankCapacity: Int,
        lastRunDuration: Long,
        minLevel: Int,
        maxLevel: Int
    ) {
        val now = System.currentTimeMillis()
        if (!hasObservedInitialMotor) {
            hasObservedInitialMotor = true
            lastObservedMotorOn = isMotorOn
            if (isMotorOn) {
                activeFillStartMs = now
                activeFillStartLevel = waterLevel
            }
            return
        }

        if (isMotorOn && !lastObservedMotorOn) {
            activeFillStartMs = now
            activeFillStartLevel = waterLevel
        } else if (!isMotorOn && lastObservedMotorOn) {
            val elapsedSec = if (activeFillStartMs > 0L) {
                ((now - activeFillStartMs) / 1000L).coerceAtLeast(1L)
            } else {
                lastRunDuration.coerceAtLeast(1L)
            }

            if (elapsedSec >= 5L) {
                val pctGain = (waterLevel - activeFillStartLevel).coerceAtLeast(0)
                val litersPumped = if (pctGain > 0) {
                    ((pctGain / 100.0) * tankCapacity).roundToInt()
                } else {
                    val span = (maxLevel - minLevel).coerceAtLeast(15)
                    val baselineSec = if (lastRunDuration in 20L..7200L) lastRunDuration else 480L
                    val approxPct = (elapsedSec.toDouble() / baselineSec.toDouble()) * span
                    ((approxPct / 100.0) * tankCapacity).roundToInt().coerceIn(5, tankCapacity)
                }
                recordFillSessionToCloud(
                    timestampMs = now,
                    durationSec = elapsedSec,
                    litersPumped = litersPumped,
                    startLevel = activeFillStartLevel,
                    endLevel = waterLevel
                )
            }
            activeFillStartMs = 0L
        }
        lastObservedMotorOn = isMotorOn
    }

    private fun computeEstimatedMinutesToFull(
        isMotorOn: Boolean,
        sensorStatus: String,
        waterLevel: Int,
        minLevel: Int,
        maxLevel: Int,
        lastRunDuration: Long
    ): Int? {
        if (!isMotorOn || !sensorStatus.equals("online", ignoreCase = true)) return null
        val targetLevel = maxLevel.coerceIn(50, 100)
        val remainingPct = targetLevel - waterLevel
        if (remainingPct <= 0) return null

        // 1. Prefer live observed rate during this active fill session
        if (activeFillStartMs > 0L) {
            val elapsedMin = (System.currentTimeMillis() - activeFillStartMs) / 60_000.0
            val gainedPct = waterLevel - activeFillStartLevel
            if (elapsedMin >= 0.25 && gainedPct >= 2) {
                val pctPerMin = gainedPct / elapsedMin
                if (pctPerMin > 0.1) {
                    return ceil(remainingPct / pctPerMin).toInt().coerceIn(1, 180)
                }
            }
        }

        // 2. Fallback to Hub's lastRunDuration over calibrated fill span
        if (lastRunDuration in 20L..7200L) {
            val spanPct = (targetLevel - minLevel).coerceAtLeast(15)
            val pctPerMin = spanPct / (lastRunDuration / 60.0)
            if (pctPerMin > 0.1) {
                return ceil(remainingPct / pctPerMin).toInt().coerceIn(1, 180)
            }
        }

        return null
    }

    private fun recordFillSessionToCloud(
        timestampMs: Long,
        durationSec: Long,
        litersPumped: Int,
        startLevel: Int,
        endLevel: Int
    ) {
        val path = devicePath ?: return
        val payload = mapOf(
            "timestampMs" to timestampMs,
            "durationSec" to durationSec,
            "litersPumped" to litersPumped,
            "startLevel" to startLevel,
            "endLevel" to endLevel
        )
        database.getReference(path).child("analytics_sessions").push().setValue(payload)
    }

    private fun startConnectionChecker(path: String) {
        val connectionTestRef = database.getReference(path).child("connectionTest")

        viewModelScope.launch {
            while (isActive) {
                connectionTestRef.setValue("PING")
                isWaitingForHubPong = true

                delay(pongTimeoutMs)

                if (isWaitingForHubPong) {
                    _uiState.update {
                        it.copy(
                            hubStatus = "Offline",
                            sensorStatus = "Offline",
                            estimatedMinutesToFull = null
                        )
                    }
                    val s = _uiState.value
                    FloSyncAlertNotifier.evaluateAndNotify(
                        getApplication(),
                        HubAlertReading(
                            waterLevel = s.waterLevel,
                            minWaterLevel = s.minWaterLevel,
                            maxWaterLevel = s.maxWaterLevel,
                            isMotorOn = s.isMotorOn,
                            isHubOnline = false,
                            isFault = s.fault,
                            faultReason = s.faultReason,
                            dryRunState = s.dryRunState,
                            sensorStatus = "Offline"
                        )
                    )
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
                delay(5000)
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