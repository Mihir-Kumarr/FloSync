package com.flosync.smarthome.ui.schedule

data class MotorSchedule(
    val slotIndex: Int,
    val label: String = "Scheduled Fill",
    val enabled: Boolean = true,
    val daysMask: Int = 127, // Bit 0=Sun .. 6=Sat (127 = Every day)
    val startHour: Int = 6,
    val startMin: Int = 30,
    val stopMode: String = "SENSOR", // "SENSOR" or "TIME"
    val endHour: Int = 7,
    val endMin: Int = 0
)

data class ScheduleUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null,
    val isFaultActive: Boolean = false,
    val isMotorOn: Boolean = false,
    val waterLevel: Int = 0,
    // Countdown Run Timer
    val timerActive: Boolean = false,
    val timerRemainingSec: Int = 0,
    val selectedDurationMin: Int = 15,
    val customDurationInput: String = "15",
    val respectSensorCut: Boolean = true,
    // Weekly Scheduler (up to 6 EEPROM slots)
    val schedules: List<MotorSchedule> = emptyList(),
    val scheduleSyncStatus: String = "idle"
)

sealed interface ScheduleEvent {
    data class SelectDuration(val minutes: Int) : ScheduleEvent
    data class CustomDurationChanged(val value: String) : ScheduleEvent
    data class ToggleRespectSensorCut(val enabled: Boolean) : ScheduleEvent
    object StartTimer : ScheduleEvent
    object CancelTimer : ScheduleEvent
    data class SaveSchedule(val schedule: MotorSchedule) : ScheduleEvent
    data class ToggleScheduleEnabled(val slotIndex: Int, val enabled: Boolean) : ScheduleEvent
    data class DeleteSchedule(val slotIndex: Int) : ScheduleEvent
    object ClearMessages : ScheduleEvent
}
