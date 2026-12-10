package com.flosync.smarthome.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScheduleViewModel : ViewModel() {

    companion object {
        const val MAX_SCHEDULES = 6
    }

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance()

    private val _uiState = MutableStateFlow(ScheduleUiState())
    val uiState = _uiState.asStateFlow()

    private var devicePath: String? = null
    private var deviceListener: ValueEventListener? = null

    init {
        attachListener()
        startSmoothLocalCountdown()
    }

    private fun startSmoothLocalCountdown() {
        viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                _uiState.update { state ->
                    if (state.timerActive && state.timerRemainingSec > 0) {
                        state.copy(timerRemainingSec = state.timerRemainingSec - 1)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun attachListener() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val user = auth.currentUser ?: throw Exception("Not signed in")
                val userSnap = database.getReference("Users").child(user.uid).get().await()
                val serial = userSnap.child("deviceSerialNumber").getValue<String>().orEmpty()
                if (serial.isBlank()) {
                    _uiState.update { it.copy(isLoading = false, error = "No Hub linked to this account.") }
                    return@launch
                }

                devicePath = "devices/$serial"
                val ref = database.getReference(devicePath!!)
                deviceListener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        val isMotorOn = snapshot.child("motState").getValue<Boolean>() ?: false
                        val waterLevel = snapshot.child("waterLevel").getValue<Int>() ?: 0
                        val fault = snapshot.child("fault").getValue<Boolean>() ?: false
                        val dryRunState = snapshot.child("dryRunState").getValue<String>() ?: "IDLE"
                        val isFaultActive = fault || dryRunState.equals("FAULT", ignoreCase = true)

                        val timerSnap = snapshot.child("timer")
                        val timerActive = timerSnap.child("active").getValue<Boolean>() ?: false
                        val timerRem = timerSnap.child("remainingSec").getValue<Int>() ?: 0
                        val respectCut = timerSnap.child("respectSensorCut").getValue<Boolean>() ?: true

                        val schedulesSnap = snapshot.child("schedules")
                        val syncStatus = schedulesSnap.child("update").getValue<String>() ?: "idle"
                        val parsed = mutableListOf<MotorSchedule>()
                        for (i in 0 until MAX_SCHEDULES) {
                            val slotSnap = schedulesSnap.child("s$i")
                            if (slotSnap.exists() && slotSnap.child("daysMask").exists()) {
                                parsed.add(
                                    MotorSchedule(
                                        slotIndex = i,
                                        label = slotSnap.child("label").getValue<String>()
                                            ?.ifBlank { "Schedule ${i + 1}" } ?: "Schedule ${i + 1}",
                                        enabled = slotSnap.child("enabled").getValue<Boolean>() ?: false,
                                        daysMask = slotSnap.child("daysMask").getValue<Int>() ?: 127,
                                        startHour = slotSnap.child("startHour").getValue<Int>() ?: 6,
                                        startMin = slotSnap.child("startMin").getValue<Int>() ?: 30,
                                        stopMode = slotSnap.child("stopMode").getValue<String>() ?: "SENSOR",
                                        endHour = slotSnap.child("endHour").getValue<Int>() ?: 7,
                                        endMin = slotSnap.child("endMin").getValue<Int>() ?: 0
                                    )
                                )
                            }
                        }

                        _uiState.update { current ->
                            current.copy(
                                isLoading = false,
                                isMotorOn = isMotorOn,
                                waterLevel = waterLevel,
                                isFaultActive = isFaultActive,
                                timerActive = timerActive,
                                timerRemainingSec = timerRem,
                                respectSensorCut = if (current.isLoading) respectCut else current.respectSensorCut,
                                schedules = parsed,
                                scheduleSyncStatus = syncStatus
                            )
                        }
                    }

                    override fun onCancelled(error: DatabaseError) {
                        _uiState.update { it.copy(isLoading = false, error = error.message) }
                    }
                }
                ref.addValueEventListener(deviceListener!!)
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun onEvent(event: ScheduleEvent) {
        when (event) {
            is ScheduleEvent.SelectDuration -> _uiState.update {
                it.copy(
                    selectedDurationMin = event.minutes,
                    customDurationInput = event.minutes.toString()
                )
            }
            is ScheduleEvent.CustomDurationChanged -> {
                val filtered = event.value.filter { it.isDigit() }.take(3)
                val parsed = filtered.toIntOrNull()?.coerceIn(1, 240)
                _uiState.update {
                    it.copy(
                        customDurationInput = filtered,
                        selectedDurationMin = parsed ?: it.selectedDurationMin
                    )
                }
            }
            is ScheduleEvent.ToggleRespectSensorCut -> _uiState.update {
                it.copy(respectSensorCut = event.enabled)
            }
            ScheduleEvent.StartTimer -> startTimer()
            ScheduleEvent.CancelTimer -> cancelTimer()
            is ScheduleEvent.SaveSchedule -> saveSchedule(event.schedule)
            is ScheduleEvent.ToggleScheduleEnabled -> toggleScheduleEnabled(event.slotIndex, event.enabled)
            is ScheduleEvent.DeleteSchedule -> deleteSchedule(event.slotIndex)
            ScheduleEvent.ClearMessages -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun startTimer() {
        val path = devicePath ?: return
        val state = _uiState.value
        val mins = state.customDurationInput.toIntOrNull()?.coerceIn(1, 240)
        if (mins == null || mins < 1) {
            _uiState.update { it.copy(error = "Enter a timer duration between 1 and 240 minutes.") }
            return
        }
        if (state.isFaultActive) {
            _uiState.update { it.copy(error = "Clear the active system fault before starting the timer.") }
            return
        }

        viewModelScope.launch {
            try {
                val updates = mapOf(
                    "timer/durationMin" to mins,
                    "timer/respectSensorCut" to state.respectSensorCut,
                    "timer/command" to "START"
                )
                database.getReference(path).updateChildren(updates).await()
                writeLog("Countdown timer started for ${mins}m")
                _uiState.update {
                    it.copy(
                        timerActive = true,
                        timerRemainingSec = mins * 60,
                        successMessage = "Motor timer started for $mins min."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private fun cancelTimer() {
        val path = devicePath ?: return
        viewModelScope.launch {
            try {
                database.getReference(path).child("timer/command").setValue("CANCEL").await()
                writeLog("Countdown timer cancelled")
                _uiState.update {
                    it.copy(
                        timerActive = false,
                        timerRemainingSec = 0,
                        successMessage = "Timer cancelled — stopping motor."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private fun saveSchedule(schedule: MotorSchedule) {
        val path = devicePath ?: return
        if (schedule.daysMask == 0) {
            _uiState.update { it.copy(error = "Select at least one day of the week.") }
            return
        }
        if (schedule.stopMode == "TIME" &&
            schedule.startHour == schedule.endHour &&
            schedule.startMin == schedule.endMin
        ) {
            _uiState.update { it.copy(error = "End time must differ from start time.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                val slotMap = mapOf(
                    "label" to schedule.label.trim().ifBlank { "Scheduled Fill" },
                    "enabled" to schedule.enabled,
                    "daysMask" to schedule.daysMask,
                    "startHour" to schedule.startHour,
                    "startMin" to schedule.startMin,
                    "stopMode" to schedule.stopMode,
                    "endHour" to schedule.endHour,
                    "endMin" to schedule.endMin
                )
                val updates = mapOf(
                    "schedules/s${schedule.slotIndex}" to slotMap,
                    "schedules/update" to "save"
                )
                database.getReference(path).updateChildren(updates).await()
                writeLog("Saved weekly schedule '${schedule.label.ifBlank { "Schedule" }}'")
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        successMessage = "Schedule saved and synced to Hub."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = e.message) }
            }
        }
    }

    private fun toggleScheduleEnabled(slotIndex: Int, enabled: Boolean) {
        val path = devicePath ?: return
        viewModelScope.launch {
            try {
                val updates = mapOf(
                    "schedules/s$slotIndex/enabled" to enabled,
                    "schedules/update" to "save"
                )
                database.getReference(path).updateChildren(updates).await()
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private fun deleteSchedule(slotIndex: Int) {
        val path = devicePath ?: return
        viewModelScope.launch {
            try {
                val updates = mapOf<String, Any?>(
                    "schedules/s$slotIndex" to null,
                    "schedules/update" to "save"
                )
                database.getReference(path).updateChildren(updates).await()
                writeLog("Deleted weekly schedule slot ${slotIndex + 1}")
                _uiState.update { it.copy(successMessage = "Schedule removed from Hub.") }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private fun writeLog(message: String) {
        devicePath?.let { path ->
            val logRef = database.getReference(path).child("logs")
            val slotRef = logRef.child("next_log_slot")
            slotRef.get().addOnSuccessListener { snapshot ->
                val currentSlot = snapshot.getValue(Int::class.java) ?: 1
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                logRef.child("log_$currentSlot").setValue(
                    mapOf("timestamp" to timestamp, "message" to message)
                )
                slotRef.setValue((currentSlot % 10) + 1)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        devicePath?.let { path ->
            deviceListener?.let { database.getReference(path).removeEventListener(it) }
        }
    }
}
