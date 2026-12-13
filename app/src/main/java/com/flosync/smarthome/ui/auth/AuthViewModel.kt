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
            is AuthEvent.SendPasswordReset -> sendPasswordReset(event.email)
            AuthEvent.ClearFeedback -> _uiState.update { it.copy(error = null, infoMessage = null) }
            is AuthEvent.ToggleScreen -> _uiState.update { it.copy(isLoginScreen = !it.isLoginScreen) }
            AuthEvent.Submit -> handleSubmit()
        }
    }

    private fun sendPasswordReset(email: String) {
        val trimmed = email.trim()
        if (trimmed.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()) {
            _uiState.update { it.copy(error = "Enter a valid email address to receive a reset link.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingReset = true, error = null, infoMessage = null) }
            try {
                auth.sendPasswordResetEmail(trimmed).await()
                _uiState.update {
                    it.copy(
                        isSendingReset = false,
                        infoMessage = "Password reset link sent to $trimmed. Check your inbox or spam folder."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSendingReset = false,
                        error = e.message ?: "Could not send password reset email."
                    )
                }
            }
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
                auth.signInWithEmailAndPassword(uiState.value.emailOrPhone.trim(), uiState.value.password).await()
                _uiState.update { it.copy(isLoading = false, isAuthenticated = true) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    private fun signUp() {
        val currentState = uiState.value
        val trimmedSerial = currentState.deviceSerialNumber.trim()
        if (currentState.fullName.isBlank() || currentState.emailOrPhone.isBlank() || currentState.password.isBlank() || trimmedSerial.isBlank()) {
            _uiState.update { it.copy(error = "Please fill all required fields.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val deviceRef = database.getReference("devices").child(trimmedSerial)
                if (deviceRef.get().await().exists()) {
                    throw Exception("This hub serial number is already registered to an account.")
                }

                val unclaimedRef = database.getReference("unclaimed_devices").child(trimmedSerial)
                val unclaimedSnap = unclaimedRef.get().await()
                if (!unclaimedSnap.exists()) {
                    throw Exception("Hub serial not found in unclaimed devices. Power on your Hub and connect it to Wi-Fi first.")
                }

                val authResult = auth.createUserWithEmailAndPassword(
                    currentState.emailOrPhone.trim(),
                    currentState.password
                ).await()
                val user = authResult.user ?: throw Exception("Failed to create user.")

                val adminRef = database.getReference("admins").child(user.uid)
                adminRef.child("adminInfo").setValue(
                    mapOf("email" to user.email, "name" to currentState.fullName.trim())
                ).await()

                val userRef = database.getReference("Users").child(user.uid)
                val userData = UserData(
                    uid = user.uid,
                    fullName = currentState.fullName.trim(),
                    email = currentState.emailOrPhone.trim(),
                    phoneNumber = currentState.phoneNumber.trim(),
                    deviceSerialNumber = trimmedSerial
                )
                userRef.setValue(userData).await()

                val unclaimedCfg = unclaimedSnap.child("config")
                val initialDeviceId = unclaimedSnap.child("deviceId").getValue(String::class.java)
                    ?.ifBlank { "Pending sync" } ?: "Pending sync"
                val initialHwRev = unclaimedSnap.child("hardwareRevision").getValue(String::class.java)
                    ?.ifBlank { "REV-B" } ?: "REV-B"
                val initialFwVer = unclaimedSnap.child("firmwareVersion").getValue(String::class.java)
                    ?.ifBlank { "Pending sync" } ?: "Pending sync"
                val initialApSsid = unclaimedSnap.child("apSsid").getValue(String::class.java)
                    ?.ifBlank { "FloSync-$trimmedSerial" } ?: "FloSync-$trimmedSerial"

                val initialSensorToBottom = unclaimedCfg.child("sensorToBottom").getValue(Int::class.java) ?: 100
                val initialUsableHeight = unclaimedCfg.child("usableHeight").getValue(Int::class.java) ?: 90
                val initialTankCapacity = unclaimedCfg.child("tankCapacity").getValue(Int::class.java) ?: 1000
                val initialMinLevel = unclaimedCfg.child("minWaterLevel").getValue(Int::class.java) ?: 30
                val initialMaxLevel = unclaimedCfg.child("maxWaterLevel").getValue(Int::class.java) ?: 90
                val initialDryRunEnabled = unclaimedCfg.child("dryRunEnabled").getValue(Boolean::class.java) ?: true
                val initialDryRunTimeout = unclaimedCfg.child("dryRunTimeoutSec").getValue(Int::class.java) ?: 60
                val initialDryRunMinRise = unclaimedCfg.child("dryRunMinRisePct").getValue(Int::class.java) ?: 2
                val initialDryRunCooldown = unclaimedCfg.child("dryRunRetryCooldownSec").getValue(Int::class.java) ?: 300

                val initialDevicePayload = mapOf(
                    "ownerUid" to user.uid,
                    "deviceId" to initialDeviceId,
                    "hardwareRevision" to initialHwRev,
                    "firmwareVersion" to initialFwVer,
                    "apSsid" to initialApSsid,
                    "deviceStatus" to "online",
                    "sensorStatus" to "Offline",
                    "waterLevel" to 0,
                    "motState" to false,
                    "mode" to "auto",
                    "fault" to false,
                    "faultReason" to "NONE",
                    "dryRunState" to "IDLE",
                    "dryRunCooldownRemaining" to 0,
                    "otaEnabled" to false,
                    "config" to mapOf(
                        "sensorToBottom" to initialSensorToBottom,
                        "usableHeight" to initialUsableHeight,
                        "tankCapacity" to initialTankCapacity,
                        "minWaterLevel" to initialMinLevel,
                        "maxWaterLevel" to initialMaxLevel,
                        "dryRunEnabled" to initialDryRunEnabled,
                        "dryRunTimeoutSec" to initialDryRunTimeout,
                        "dryRunMinRisePct" to initialDryRunMinRise,
                        "dryRunRetryCooldownSec" to initialDryRunCooldown,
                        "motorType" to (unclaimedCfg.child("motorType").getValue(String::class.java) ?: "submersible")
                    )
                )
                deviceRef.setValue(initialDevicePayload).await()
                unclaimedRef.removeValue().await()

                _uiState.update { it.copy(isLoading = false, isAuthenticated = true) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }
}

@androidx.annotation.Keep
data class UserData(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val deviceSerialNumber: String = ""
)
