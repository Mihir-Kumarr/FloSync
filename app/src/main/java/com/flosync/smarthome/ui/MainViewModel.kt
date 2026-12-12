package com.flosync.smarthome.ui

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

class MainViewModel : ViewModel() {
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn = _isLoggedIn.asStateFlow()

    // --- NEW: State for user details ---
    private val _userName = MutableStateFlow("")
    val userName = _userName.asStateFlow()

    private val _userEmail = MutableStateFlow("")
    val userEmail = _userEmail.asStateFlow()

    init {
        checkUserStatus()
    }

    private fun checkUserStatus() {
        val authListener = object : FirebaseAuth.AuthStateListener {
            override fun onAuthStateChanged(firebaseAuth: FirebaseAuth) {
                val user = firebaseAuth.currentUser
                if (user != null) {
                    _isLoggedIn.value = true
                    _userEmail.value = user.email ?: ""
                    // User is logged in, now fetch their full name and initial data.
                    fetchInitialData(user.uid)
                } else {
                    _isLoggedIn.value = false
                    _isLoading.value = false
                }
                auth.removeAuthStateListener(this)
            }
        }
        auth.addAuthStateListener(authListener)
    }

    fun refreshUserProfile() {
        val user = auth.currentUser ?: return
        _userEmail.value = user.email ?: ""
        fetchInitialData(user.uid)
    }

    private fun fetchInitialData(uid: String) {
        viewModelScope.launch {
            try {
                val userRef = database.getReference("Users").child(uid)
                val snapshot = userRef.get().await()
                // Fetch the full name from the database
                _userName.value = snapshot.child("fullName").getValue<String>() ?: "User"

                _isLoading.value = false

            } catch (e: Exception) {
                _isLoading.value = false
            }
        }
    }
}
