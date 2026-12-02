package com.flosync.smarthome.ui.users

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flosync.smarthome.ui.auth.UserData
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

class UsersViewModel : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(UsersUiState())
    val uiState = _uiState.asStateFlow()

    private var usersListener: ValueEventListener? = null
    private var adminPath: String? = null

    init {
        checkAdminStatusAndFetchUsers()
    }

    private fun checkAdminStatusAndFetchUsers() {
        viewModelScope.launch {
            val currentUser = auth.currentUser ?: return@launch
            val adminRef = database.getReference("admins").child(currentUser.uid)

            adminRef.get().addOnSuccessListener { snapshot ->
                val isAdmin = snapshot.exists()
                _uiState.update { it.copy(isAdmin = isAdmin) }
                if (isAdmin) {
                    adminPath = "admins/${currentUser.uid}/users"
                    setupUsersListener(adminPath!!)
                } else {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }.addOnFailureListener { exception ->
                _uiState.update { it.copy(isLoading = false, error = exception.message) }
            }
        }
    }

    private fun setupUsersListener(path: String) {
        val usersRef = database.getReference(path)
        usersListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val userList = snapshot.children.mapNotNull { it.getValue<SubUser>() }
                _uiState.update { it.copy(subUsers = userList, isLoading = false) }
            }

            override fun onCancelled(error: DatabaseError) {
                _uiState.update { it.copy(isLoading = false, error = error.message) }
            }
        }
        usersRef.addValueEventListener(usersListener!!)
    }

    fun onEvent(event: UsersEvent) {
        when (event) {
            is UsersEvent.AddUser -> addUser(event.fullName, event.email, event.password)
            UsersEvent.ToggleAddUserDialog -> _uiState.update { it.copy(isAddUserDialogVisible = !it.isAddUserDialogVisible) }
        }
    }

    private fun addUser(fullName: String, email: String, pass: String) {
        viewModelScope.launch {
            val adminUser = auth.currentUser ?: return@launch
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                // --- FIX: Fetch the ADMIN's device serial number first ---
                val adminDataRef = database.getReference("Users").child(adminUser.uid)
                val adminSnapshot = adminDataRef.get().await()
                val adminDeviceSerial = adminSnapshot.child("deviceSerialNumber").getValue<String>()
                    ?: throw Exception("Admin has no device assigned.")

                // Create the new user account
                val tempAuth = FirebaseAuth.getInstance()
                val newUserAuth = tempAuth.createUserWithEmailAndPassword(email, pass).await()
                val newUser = newUserAuth.user ?: throw Exception("Failed to create user account.")

                // Save user data, assigning the ADMIN's device serial to the new user
                val newUserRef = database.getReference("Users").child(newUser.uid)
                val userData = UserData(newUser.uid, fullName, email, "", adminDeviceSerial)
                newUserRef.setValue(userData).await()

                // Add to admin's list of sub-users
                val adminUserRef = database.getReference("admins/${adminUser.uid}/users").child(newUser.uid)
                val subUserData = SubUser(newUser.uid, fullName, email, adminDeviceSerial)
                adminUserRef.setValue(subUserData).await()

                // No need to touch 'devices' or 'unclaimed_devices' as no new hardware is involved
                _uiState.update { it.copy(isLoading = false, isAddUserDialogVisible = false) }

            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }


    override fun onCleared() {
        super.onCleared()
        usersListener?.let { listener ->
            adminPath?.let { path ->
                database.getReference(path).removeEventListener(listener)
            }
        }
    }
}
