package com.flosync.smarthome.ui.auth

/**
 * Represents all the possible user actions on the authentication screen.
 */
sealed interface AuthEvent {
    data class EmailOrPhoneChanged(val value: String) : AuthEvent
    data class PasswordChanged(val value: String) : AuthEvent
    data class FullNameChanged(val value: String) : AuthEvent
    data class PhoneNumberChanged(val value: String) : AuthEvent
    data class DeviceSerialChanged(val value: String) : AuthEvent
    data class SonarSerialChanged(val value: String) : AuthEvent
    object ToggleScreen : AuthEvent
    object Submit : AuthEvent
}

/**
 * Represents the complete state of the authentication screen that the UI needs to render.
 */
data class AuthUiState(
    val emailOrPhone: String = "",
    val password: String = "",
    val fullName: String = "",
    val phoneNumber: String = "",
    val deviceSerialNumber: String = "",
    val sonarSerialNumber: String = "",
    val isLoginScreen: Boolean = true,
    val isLoading: Boolean = false,
    val isAuthenticated: Boolean = false,
    val error: String? = null
)
