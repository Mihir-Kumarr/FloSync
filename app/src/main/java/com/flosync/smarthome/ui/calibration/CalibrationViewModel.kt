package com.flosync.smarthome.ui.calibration

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class CalibrationViewModel : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(CalibrationUiState())
    val uiState = _uiState.asStateFlow()

    private var configPath: String? = null
    private var updateListener: ValueEventListener? = null
    private var saveTimeoutJob: Job? = null

    init {
        loadInitialConfig()
    }

    private fun loadInitialConfig() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val user = auth.currentUser ?: throw Exception("User not logged in")
                val userSnapshot = database.getReference("Users").child(user.uid).get().await()
                val deviceSerial = userSnapshot.child("deviceSerialNumber").getValue<String>()
                    ?: throw Exception("No hub assigned to user")

                configPath = "devices/$deviceSerial/config"
                val configSnapshot = database.getReference(configPath!!).get().await()

                // Prefer standardized production fields with graceful fallback from legacy keys
                val legacyMaxDist = configSnapshot.child("maxDist").getValue<Double>()
                val legacyMinDist = configSnapshot.child("minDist").getValue<Double>()

                val sensorToBottomVal = configSnapshot.child("sensorToBottom").getValue<Double>()
                    ?: legacyMaxDist
                    ?: 100.0
                val usableHeightVal = configSnapshot.child("usableHeight").getValue<Double>()
                    ?: if (legacyMaxDist != null && legacyMinDist != null && legacyMaxDist > legacyMinDist) {
                        legacyMaxDist - legacyMinDist
                    } else {
                        90.0
                    }

                val tankCap = configSnapshot.child("tankCapacity").getValue<Long>() ?: 1000L
                val minLevel = (configSnapshot.child("minWaterLevel").getValue<Long>() ?: 30L).toFloat()
                val maxLevel = (configSnapshot.child("maxWaterLevel").getValue<Long>() ?: 90L).toFloat()

                val dryRunEnabled = configSnapshot.child("dryRunEnabled").getValue<Boolean>() ?: true
                val dryRunTimeout = configSnapshot.child("dryRunTimeoutSec").getValue<Long>() ?: 60L
                val dryRunMinRise = configSnapshot.child("dryRunMinRisePct").getValue<Long>() ?: 2L
                val dryRunCooldown = configSnapshot.child("dryRunRetryCooldownSec").getValue<Long>() ?: 300L

                _uiState.update {
                    it.copy(
                        sensorToBottom = sensorToBottomVal.toInt().toString(),
                        usableHeight = usableHeightVal.toInt().toString(),
                        tankCapacity = tankCap.toString(),
                        minWaterLevel = minLevel,
                        maxWaterLevel = maxLevel,
                        dryRunEnabled = dryRunEnabled,
                        dryRunTimeoutSec = dryRunTimeout.toString(),
                        dryRunMinRisePct = dryRunMinRise.toString(),
                        dryRunRetryCooldownSec = dryRunCooldown.toString(),
                        isLoading = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun onEvent(event: CalibrationEvent) {
        when (event) {
            is CalibrationEvent.OnSensorToBottomChange ->
                _uiState.update { it.copy(sensorToBottom = event.value.filter { ch -> ch.isDigit() }) }
            is CalibrationEvent.OnUsableHeightChange ->
                _uiState.update { it.copy(usableHeight = event.value.filter { ch -> ch.isDigit() }) }
            is CalibrationEvent.OnTankCapacityChange ->
                _uiState.update { it.copy(tankCapacity = event.value.filter { ch -> ch.isDigit() }) }
            is CalibrationEvent.OnMinLevelChange ->
                _uiState.update { it.copy(minWaterLevel = event.value) }
            is CalibrationEvent.OnMaxLevelChange ->
                _uiState.update { it.copy(maxWaterLevel = event.value) }
            is CalibrationEvent.OnDryRunEnabledChange ->
                _uiState.update { it.copy(dryRunEnabled = event.enabled) }
            is CalibrationEvent.OnDryRunTimeoutChange ->
                _uiState.update { it.copy(dryRunTimeoutSec = event.value.filter { ch -> ch.isDigit() }) }
            is CalibrationEvent.OnDryRunMinRiseChange ->
                _uiState.update { it.copy(dryRunMinRisePct = event.value.filter { ch -> ch.isDigit() }) }
            is CalibrationEvent.OnDryRunCooldownChange ->
                _uiState.update { it.copy(dryRunRetryCooldownSec = event.value.filter { ch -> ch.isDigit() }) }
            CalibrationEvent.SaveChanges -> saveChanges()
            CalibrationEvent.ClearMessages -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun saveChanges() {
        val path = configPath
        if (path == null) {
            _uiState.update { it.copy(error = "Hub path not found.") }
            return
        }

        val state = uiState.value
        val sensorToBottom = state.sensorToBottom.toIntOrNull()
        val usableHeight = state.usableHeight.toIntOrNull()
        val tankCapacity = state.tankCapacity.toIntOrNull()
        val minLevel = state.minWaterLevel.toInt()
        val maxLevel = state.maxWaterLevel.toInt()
        val dryRunTimeout = state.dryRunTimeoutSec.toIntOrNull()
        val dryRunMinRise = state.dryRunMinRisePct.toIntOrNull()
        val dryRunCooldown = state.dryRunRetryCooldownSec.toIntOrNull()

        when {
            sensorToBottom == null || sensorToBottom < 20 || sensorToBottom > 400 -> {
                _uiState.update { it.copy(error = "Sensor-to-Bottom must be between 20 and 400 cm.") }
                return
            }
            usableHeight == null || usableHeight < 10 || usableHeight >= sensorToBottom -> {
                _uiState.update { it.copy(error = "Usable Height must be at least 10 cm and less than Sensor-to-Bottom.") }
                return
            }
            tankCapacity == null || tankCapacity < 50 -> {
                _uiState.update { it.copy(error = "Tank Capacity must be at least 50 Liters.") }
                return
            }
            minLevel >= maxLevel -> {
                _uiState.update { it.copy(error = "Start Pump level must be lower than Stop Pump level.") }
                return
            }
            dryRunTimeout == null || dryRunTimeout < 15 || dryRunTimeout > 1800 -> {
                _uiState.update { it.copy(error = "Dry-run check window must be between 15 and 1800 seconds.") }
                return
            }
            dryRunMinRise == null || dryRunMinRise < 1 || dryRunMinRise > 25 -> {
                _uiState.update { it.copy(error = "Minimum level rise must be between 1% and 25%.") }
                return
            }
            dryRunCooldown == null || dryRunCooldown < 30 || dryRunCooldown > 3600 -> {
                _uiState.update { it.copy(error = "Retry cooldown must be between 30 and 3600 seconds.") }
                return
            }
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, successMessage = null) }
            try {
                val configRef = database.getReference(path)
                val fullClearance = (sensorToBottom - usableHeight).coerceAtLeast(1)
                val updates = mapOf(
                    "sensorToBottom" to sensorToBottom,
                    "usableHeight" to usableHeight,
                    // Maintain legacy derived keys for backwards compatibility
                    "minDist" to fullClearance,
                    "maxDist" to sensorToBottom,
                    "tankCapacity" to tankCapacity,
                    "minWaterLevel" to minLevel,
                    "maxWaterLevel" to maxLevel,
                    "dryRunEnabled" to state.dryRunEnabled,
                    "dryRunTimeoutSec" to dryRunTimeout,
                    "dryRunMinRisePct" to dryRunMinRise,
                    "dryRunRetryCooldownSec" to dryRunCooldown
                )
                configRef.updateChildren(updates).await()

                val updateRef = configRef.child("update")
                updateListener?.let { updateRef.removeEventListener(it) }

                val listener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        if (snapshot.getValue<String>() == "saved") {
                            saveTimeoutJob?.cancel()
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    successMessage = "Saved and synced to Hub EEPROM!"
                                )
                            }
                            updateRef.removeEventListener(this)
                        }
                    }

                    override fun onCancelled(error: DatabaseError) {
                        saveTimeoutJob?.cancel()
                        _uiState.update { it.copy(isSaving = false, error = "Failed to confirm Hub sync.") }
                    }
                }
                updateListener = listener
                updateRef.addValueEventListener(listener)
                updateRef.setValue("save").await()

                // Graceful fallback if Hub is currently offline so spinner never hangs
                saveTimeoutJob?.cancel()
                saveTimeoutJob = viewModelScope.launch {
                    delay(6000)
                    if (uiState.value.isSaving) {
                        updateRef.removeEventListener(listener)
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                successMessage = "Saved to cloud — Hub will apply settings once online."
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = e.message) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        saveTimeoutJob?.cancel()
        updateListener?.let { listener ->
            configPath?.let { path ->
                database.getReference(path).child("update").removeEventListener(listener)
            }
        }
    }
}