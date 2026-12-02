package com.flosync.smarthome.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class SettingsViewModel : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState = _uiState.asStateFlow()

    init {
        loadCurrentDeviceSerials()
    }

    private fun loadCurrentDeviceSerials() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val user = auth.currentUser ?: return@launch
            val userSnapshot = database.getReference("Users").child(user.uid).get().await()
            val hubSerial = userSnapshot.child("deviceSerialNumber").getValue<String>() ?: ""

            if (hubSerial.isNotEmpty()) {
                val deviceSnapshot = database.getReference("devices").child(hubSerial).get().await()
                val sonarSerial = deviceSnapshot.child("sonarSerialNumber").getValue<String>() ?: ""
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        currentHubSerial = hubSerial,
                        currentSonarSerial = sonarSerial
                    )
                }
            } else {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.OnSonarSerialChange -> {
                _uiState.update { it.copy(sonarSerialNumber = event.value) }
            }
            SettingsEvent.PairNewSonar -> pairNewSonar()
            SettingsEvent.UnpairSonar -> unpairSonar() // Handle the new event
            SettingsEvent.ClearMessages -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun pairNewSonar() {
        val newSonarSerial = uiState.value.sonarSerialNumber
        val hubSerial = uiState.value.currentHubSerial

        if (newSonarSerial.isBlank()) {
            _uiState.update { it.copy(error = "Sonar serial number cannot be empty.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, successMessage = null) }
            try {
                val unclaimedDeviceRef = database.getReference("unclaimed_devices").child(newSonarSerial)
                if (!unclaimedDeviceRef.get().await().exists()) {
                    throw Exception("Invalid or already claimed Sonar serial number.")
                }

                database.getReference("sonar_hub_pairs").child(newSonarSerial).setValue(hubSerial).await()
                database.getReference("devices").child(hubSerial).child("sonarSerialNumber").setValue(newSonarSerial).await()
                unclaimedDeviceRef.removeValue().await()

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        successMessage = "Successfully paired new Sonar device!",
                        currentSonarSerial = newSonarSerial,
                        sonarSerialNumber = ""
                    )
                }

            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    // --- NEW: Logic to unpair a Sonar device ---
    private fun unpairSonar() {
        val hubSerial = uiState.value.currentHubSerial
        val sonarSerial = uiState.value.currentSonarSerial

        if (hubSerial.isBlank() || sonarSerial.isBlank()) {
            _uiState.update { it.copy(error = "No Sonar is currently paired.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, successMessage = null) }
            try {
                // 1. Remove the link from sonar_hub_pairs
                database.getReference("sonar_hub_pairs").child(sonarSerial).removeValue().await()

                // 2. Clear the sonarSerialNumber from the Hub's data
                database.getReference("devices").child(hubSerial).child("sonarSerialNumber").setValue("").await()

                // 3. Add the Sonar back to the unclaimed_devices list so it can be used again
                database.getReference("unclaimed_devices").child(sonarSerial).setValue(true).await()

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        successMessage = "Sonar successfully unpaired.",
                        currentSonarSerial = "" // Clear the current sonar serial
                    )
                }

            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }
}
