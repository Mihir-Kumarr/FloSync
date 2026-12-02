package com.flosync.smarthome.ui.calibration

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.ktx.getValue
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
                    ?: throw Exception("No device assigned to user")

                configPath = "devices/$deviceSerial/config"
                val configRef = database.getReference(configPath!!)
                val configSnapshot = configRef.get().await()

                _uiState.update {
                    it.copy(
                        minDist = (configSnapshot.child("minDist").getValue<Long>() ?: 25L).toString(),
                        maxDist = (configSnapshot.child("maxDist").getValue<Long>() ?: 123L).toString(),
                        // --- NEW: Load Tank Capacity (default 1000L) ---
                        tankCapacity = (configSnapshot.child("tankCapacity").getValue<Long>() ?: 1000L).toString(),

                        minWaterLevel = (configSnapshot.child("minWaterLevel").getValue<Long>() ?: 25L).toFloat(),
                        maxWaterLevel = (configSnapshot.child("maxWaterLevel").getValue<Long>() ?: 95L).toFloat(),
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
            is CalibrationEvent.OnMinDistChange -> _uiState.update { it.copy(minDist = event.value) }
            is CalibrationEvent.OnMaxDistChange -> _uiState.update { it.copy(maxDist = event.value) }
            // --- NEW: Handle Capacity Change ---
            is CalibrationEvent.OnTankCapacityChange -> _uiState.update { it.copy(tankCapacity = event.value) }

            is CalibrationEvent.OnMinLevelChange -> _uiState.update { it.copy(minWaterLevel = event.value) }
            is CalibrationEvent.OnMaxLevelChange -> _uiState.update { it.copy(maxWaterLevel = event.value) }
            CalibrationEvent.SaveChanges -> saveChanges()
            CalibrationEvent.ClearMessages -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun saveChanges() {
        if (configPath == null) {
            _uiState.update { it.copy(error = "Device path not found.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, successMessage = null) }
            try {
                val configRef = database.getReference(configPath!!)
                val updates = mapOf(
                    "minDist" to (uiState.value.minDist.toIntOrNull() ?: 25),
                    "maxDist" to (uiState.value.maxDist.toIntOrNull() ?: 123),
                    // --- NEW: Save Tank Capacity ---
                    "tankCapacity" to (uiState.value.tankCapacity.toIntOrNull() ?: 1000),

                    "minWaterLevel" to uiState.value.minWaterLevel.toInt(),
                    "maxWaterLevel" to uiState.value.maxWaterLevel.toInt()
                )
                configRef.updateChildren(updates).await()

                // Trigger update on device
                val updateRef = configRef.child("update")
                updateListener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        if (snapshot.getValue<String>() == "saved") {
                            _uiState.update { it.copy(isSaving = false, successMessage = "Configuration saved successfully!") }
                            updateRef.removeEventListener(this)
                        }
                    }
                    override fun onCancelled(error: DatabaseError) {
                        _uiState.update { it.copy(isSaving = false, error = "Failed to get save confirmation.") }
                    }
                }
                updateRef.addValueEventListener(updateListener!!)
                updateRef.setValue("save").await()

            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = e.message) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        updateListener?.let { listener ->
            configPath?.let { path ->
                database.getReference(path).child("update").removeEventListener(listener)
            }
        }
    }
}