package com.flosync.smarthome.ui.users

/**
 * Represents a single sub-user managed by an admin.
 */
@androidx.annotation.Keep
data class SubUser(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val deviceSerialNumber: String = ""
)

/**
 * Represents the state of the user management screen.
 */
data class UsersUiState(
    val isAdmin: Boolean = false,
    val subUsers: List<SubUser> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val isAddUserDialogVisible: Boolean = false
)

/**
 * Represents user actions on the user management screen.
 */
sealed interface UsersEvent {
    object ToggleAddUserDialog : UsersEvent
    // --- THIS IS THE FIX ---
    // The deviceSerial parameter has been removed from this event.
    data class AddUser(
        val fullName: String,
        val email: String,
        val password: String
    ) : UsersEvent
}
