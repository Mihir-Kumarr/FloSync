package com.flosync.smarthome.ui.auth

sealed interface AuthEvent {
    data class EmailOrPhoneChanged(val value: String) : AuthEvent
    data class PasswordChanged(val value: String) : AuthEvent
    data class FullNameChanged(val value: String) : AuthEvent
    data class PhoneNumberChanged(val value: String) : AuthEvent
    data class DeviceSerialChanged(val value: String) : AuthEvent
    object ToggleScreen : AuthEvent
    object Submit : AuthEvent
}

data class AuthUiState(
    val emailOrPhone: String = "",
    val password: String = "",
    val fullName: String = "",
    val phoneNumber: String = "",
    val deviceSerialNumber: String = "",
    val isLoginScreen: Boolean = true,
    val isLoading: Boolean = false,
    val isAuthenticated: Boolean = false,
    val error: String? = null
)
