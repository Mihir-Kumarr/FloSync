package com.flosync.smarthome.ui.account

sealed interface AccountEvent {
    data class FullNameChanged(val value: String) : AccountEvent
    data class PhoneChanged(val value: String) : AccountEvent
    object SaveProfile : AccountEvent
    data class ChangePassword(
        val currentPassword: String,
        val newPassword: String,
        val confirmPassword: String
    ) : AccountEvent
    data class UnclaimHub(val currentPassword: String) : AccountEvent
    data class TransferHub(val recipientEmail: String, val currentPassword: String) : AccountEvent
    object ClearFeedback : AccountEvent
}

data class AccountUiState(
    val isLoading: Boolean = true,
    val isSavingProfile: Boolean = false,
    val isUpdatingPassword: Boolean = false,
    val isUpdatingHub: Boolean = false,
    val email: String = "",
    val fullName: String = "",
    val phoneNumber: String = "",
    val deviceSerialNumber: String = "",
    val hubDeviceId: String = "",
    val successMessage: String? = null,
    val error: String? = null
)
