package com.flosync.smarthome.ui.account

import android.util.Patterns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class AccountViewModel : ViewModel() {

    private val auth = FirebaseAuth.getInstance()
    private val database = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(AccountUiState())
    val uiState = _uiState.asStateFlow()

    init {
        loadAccount()
    }

    fun onEvent(event: AccountEvent) {
        when (event) {
            is AccountEvent.FullNameChanged -> _uiState.update { it.copy(fullName = event.value) }
            is AccountEvent.PhoneChanged -> _uiState.update { it.copy(phoneNumber = event.value) }
            AccountEvent.SaveProfile -> saveProfile()
            is AccountEvent.ChangePassword -> changePassword(
                event.currentPassword,
                event.newPassword,
                event.confirmPassword
            )
            is AccountEvent.UnclaimHub -> unclaimHub(event.currentPassword)
            is AccountEvent.TransferHub -> transferHub(event.recipientEmail, event.currentPassword)
            AccountEvent.ClearFeedback -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun loadAccount() {
        viewModelScope.launch {
            val user = auth.currentUser
            if (user == null) {
                _uiState.update { it.copy(isLoading = false, error = "Not signed in.") }
                return@launch
            }
            try {
                val userSnap = database.getReference("Users").child(user.uid).get().await()
                val fullName = userSnap.child("fullName").getValue<String>().orEmpty()
                val phone = userSnap.child("phoneNumber").getValue<String>().orEmpty()
                val serial = userSnap.child("deviceSerialNumber").getValue<String>().orEmpty().trim()
                val deviceId = if (serial.isNotEmpty()) {
                    database.getReference("devices").child(serial).child("deviceId")
                        .get().await().getValue<String>().orEmpty()
                } else ""

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        email = user.email.orEmpty(),
                        fullName = fullName,
                        phoneNumber = phone,
                        deviceSerialNumber = serial,
                        hubDeviceId = deviceId
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    private fun saveProfile() {
        val user = auth.currentUser ?: return
        val name = uiState.value.fullName.trim()
        val phone = uiState.value.phoneNumber.trim()
        if (name.isBlank()) {
            _uiState.update { it.copy(error = "Full name cannot be empty.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingProfile = true, error = null, successMessage = null) }
            try {
                val userRef = database.getReference("Users").child(user.uid)
                userRef.child("fullName").setValue(name).await()
                userRef.child("phoneNumber").setValue(phone).await()
                database.getReference("admins").child(user.uid)
                    .child("adminInfo").child("name").setValue(name).await()

                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        fullName = name,
                        phoneNumber = phone,
                        successMessage = "Profile updated successfully."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSavingProfile = false, error = e.message ?: "Failed to save profile.")
                }
            }
        }
    }

    private fun changePassword(currentPassword: String, newPassword: String, confirmPassword: String) {
        val user = auth.currentUser
        val email = user?.email
        if (user == null || email.isNullOrBlank()) {
            _uiState.update { it.copy(error = "Unable to verify signed-in account.") }
            return
        }
        if (currentPassword.isBlank()) {
            _uiState.update { it.copy(error = "Enter your current password to continue.") }
            return
        }
        if (newPassword.length < 6) {
            _uiState.update { it.copy(error = "New password must be at least 6 characters.") }
            return
        }
        if (newPassword != confirmPassword) {
            _uiState.update { it.copy(error = "New password and confirmation do not match.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingPassword = true, error = null, successMessage = null) }
            try {
                val credential = EmailAuthProvider.getCredential(email, currentPassword)
                user.reauthenticate(credential).await()
                user.updatePassword(newPassword).await()
                _uiState.update {
                    it.copy(
                        isUpdatingPassword = false,
                        successMessage = "Password updated successfully."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isUpdatingPassword = false,
                        error = e.message ?: "Current password is incorrect or update failed."
                    )
                }
            }
        }
    }

    private fun unclaimHub(currentPassword: String) {
        val user = auth.currentUser
        val email = user?.email
        val serial = uiState.value.deviceSerialNumber.trim()
        if (user == null || email.isNullOrBlank() || serial.isBlank()) {
            _uiState.update { it.copy(error = "No Hub is currently linked to your account.") }
            return
        }
        if (currentPassword.isBlank()) {
            _uiState.update { it.copy(error = "Confirm your password to unclaim this Hub.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingHub = true, error = null, successMessage = null) }
            try {
                val credential = EmailAuthProvider.getCredential(email, currentPassword)
                user.reauthenticate(credential).await()

                val deviceRef = database.getReference("devices").child(serial)
                val ownerUid = deviceRef.child("ownerUid").get().await().getValue<String>()
                if (ownerUid == null || ownerUid == user.uid) {
                    deviceRef.removeValue().await()
                }
                database.getReference("Users").child(user.uid)
                    .child("deviceSerialNumber").setValue("").await()

                _uiState.update {
                    it.copy(
                        isUpdatingHub = false,
                        deviceSerialNumber = "",
                        hubDeviceId = "",
                        successMessage = "Hub $serial unclaimed. Reboot your Hub to register it to a new account."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isUpdatingHub = false, error = e.message ?: "Could not unclaim Hub.")
                }
            }
        }
    }

    private fun transferHub(recipientEmail: String, currentPassword: String) {
        val user = auth.currentUser
        val email = user?.email
        val serial = uiState.value.deviceSerialNumber.trim()
        val targetEmail = recipientEmail.trim()

        if (user == null || email.isNullOrBlank() || serial.isBlank()) {
            _uiState.update { it.copy(error = "No Hub is currently linked to your account.") }
            return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(targetEmail).matches()) {
            _uiState.update { it.copy(error = "Enter a valid recipient email address.") }
            return
        }
        if (targetEmail.equals(email, ignoreCase = true)) {
            _uiState.update { it.copy(error = "Recipient email must be a different FloSync account.") }
            return
        }
        if (currentPassword.isBlank()) {
            _uiState.update { it.copy(error = "Confirm your password to transfer ownership.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingHub = true, error = null, successMessage = null) }
            try {
                val credential = EmailAuthProvider.getCredential(email, currentPassword)
                user.reauthenticate(credential).await()

                val usersSnap = database.getReference("Users").get().await()
                val recipientSnap = usersSnap.children.firstOrNull { child ->
                    child.child("email").getValue<String>().orEmpty().trim()
                        .equals(targetEmail, ignoreCase = true)
                } ?: throw IllegalStateException("No FloSync account found for $targetEmail. Ask the new owner to create an account first.")

                val recipientUid = recipientSnap.key
                    ?: throw IllegalStateException("Recipient account record is invalid.")
                val recipientExistingSerial = recipientSnap.child("deviceSerialNumber")
                    .getValue<String>().orEmpty().trim()
                if (recipientExistingSerial.isNotEmpty() && recipientExistingSerial != serial) {
                    throw IllegalStateException("Recipient already has Hub $recipientExistingSerial linked to their account.")
                }

                // Update ownership in RTDB
                val deviceRef = database.getReference("devices").child(serial)
                deviceRef.child("ownerUid").setValue(recipientUid).await()
                database.getReference("Users").child(recipientUid)
                    .child("deviceSerialNumber").setValue(serial).await()
                database.getReference("Users").child(user.uid)
                    .child("deviceSerialNumber").setValue("").await()

                _uiState.update {
                    it.copy(
                        isUpdatingHub = false,
                        deviceSerialNumber = "",
                        hubDeviceId = "",
                        successMessage = "Hub $serial transferred to $targetEmail."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isUpdatingHub = false, error = e.message ?: "Hub transfer failed.")
                }
            }
        }
    }
}
