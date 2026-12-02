package com.flosync.smarthome.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class AuthViewModel : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState = _uiState.asStateFlow()

    fun onEvent(event: AuthEvent) {
        when (event) {
            is AuthEvent.EmailOrPhoneChanged -> _uiState.update { it.copy(emailOrPhone = event.value) }
            is AuthEvent.PasswordChanged -> _uiState.update { it.copy(password = event.value) }
            is AuthEvent.FullNameChanged -> _uiState.update { it.copy(fullName = event.value) }
            is AuthEvent.PhoneNumberChanged -> _uiState.update { it.copy(phoneNumber = event.value) }
            is AuthEvent.DeviceSerialChanged -> _uiState.update { it.copy(deviceSerialNumber = event.value) }
            is AuthEvent.SonarSerialChanged -> _uiState.update { it.copy(sonarSerialNumber = event.value) }
            is AuthEvent.ToggleScreen -> _uiState.update { it.copy(isLoginScreen = !it.isLoginScreen) }
            AuthEvent.Submit -> handleSubmit()
        }
    }

    private fun handleSubmit() {
        if (uiState.value.isLoginScreen) {
            signIn()
        } else {
            signUp()
        }
    }

    private fun signIn() {
        if (uiState.value.emailOrPhone.isBlank() || uiState.value.password.isBlank()) {
            _uiState.update { it.copy(error = "Email and password cannot be empty.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                auth.signInWithEmailAndPassword(uiState.value.emailOrPhone, uiState.value.password).await()
                _uiState.update { it.copy(isLoading = false, isAuthenticated = true) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    private fun signUp() {
        val currentState = uiState.value
        if (currentState.fullName.isBlank() || currentState.emailOrPhone.isBlank() || currentState.password.isBlank() || currentState.deviceSerialNumber.isBlank()) {
            _uiState.update { it.copy(error = "Please fill all required fields.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                // Step 1: Check if the device serial number is already in use
                val deviceRef = database.getReference("devices").child(currentState.deviceSerialNumber)
                if (deviceRef.get().await().exists()) {
                    throw Exception("This device serial number is already registered.")
                }

                // Step 2: Create the user account
                val authResult = auth.createUserWithEmailAndPassword(currentState.emailOrPhone, currentState.password).await()
                val user = authResult.user ?: throw Exception("Failed to create user.")

                // Step 3: Create the database structure for the new ADMIN user
                // The first user to sign up with a device becomes an admin.
                val adminRef = database.getReference("admins").child(user.uid)
                adminRef.child("adminInfo").setValue(mapOf("email" to user.email, "name" to currentState.fullName)).await()

                // Save user data under the correct "Users" (capital U) path
                val userRef = database.getReference("Users").child(user.uid)
                val userData = UserData(
                    uid = user.uid,
                    fullName = currentState.fullName,
                    email = currentState.emailOrPhone,
                    phoneNumber = currentState.phoneNumber,
                    deviceSerialNumber = currentState.deviceSerialNumber
                )
                userRef.setValue(userData).await()

                // Create the complete device entry, linking it to the user
                val newDevice = DeviceData(
                    ownerUid = user.uid,
                    sonarSerialNumber = currentState.sonarSerialNumber.ifBlank { null },
                    deviceStatus = "offline",
                    waterLevel = 0,
                    motorStatus = "off",
                    mode = "auto"
                )
                deviceRef.setValue(newDevice).await()

                // Step 4: Update UI state to success
                _uiState.update { it.copy(isLoading = false, isAuthenticated = true) }

            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }
}

// Data class to hold the database structure for a user
data class UserData(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val deviceSerialNumber: String = ""
)

// Data class to hold the database structure for a device
data class DeviceData(
    val ownerUid: String = "",
    val sonarSerialNumber: String? = null,
    val deviceStatus: String = "offline",
    val waterLevel: Int = 0,
    val motorStatus: String = "off",
    val mode: String = "auto"
)
