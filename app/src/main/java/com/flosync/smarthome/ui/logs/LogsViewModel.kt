package com.flosync.smarthome.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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

class LogsViewModel : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(LogsUiState())
    val uiState = _uiState.asStateFlow()

    private var logsPath: String? = null
    private var logsListener: ValueEventListener? = null

    init {
        fetchUserAndSetupListener()
    }

    private fun fetchUserAndSetupListener() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val user = auth.currentUser ?: run {
                _uiState.update { it.copy(isLoading = false) }
                return@launch
            }
            val userRef = database.getReference("Users").child(user.uid)
            val userSnapshot = userRef.get().await()
            val deviceSerialNumber = userSnapshot.child("deviceSerialNumber").getValue<String>()

            if (deviceSerialNumber != null) {
                logsPath = "devices/$deviceSerialNumber/logs"
                setupRealtimeListener(logsPath!!)
            } else {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun setupRealtimeListener(path: String) {
        val logsRef = database.getReference(path)

        logsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                // --- THIS IS THE FIX ---
                // We now filter out the 'next_log_slot' before trying to read the logs.
                val logList = snapshot.children
                    .filter { it.key != "next_log_slot" } // Ignore the counter
                    .mapNotNull { it.getValue<LogEntry>() }
                    .filter { it.timestamp.isNotBlank() }
                    .sortedByDescending { it.timestamp }

                _uiState.update { it.copy(logs = logList, isLoading = false) }
            }

            override fun onCancelled(error: DatabaseError) {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
        logsRef.addValueEventListener(logsListener!!)
    }

    override fun onCleared() {
        super.onCleared()
        logsListener?.let { listener ->
            logsPath?.let { path ->
                database.getReference(path).removeEventListener(listener)
            }
        }
    }
}
