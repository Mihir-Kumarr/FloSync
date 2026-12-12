package com.flosync.smarthome.ui.schedule

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

private val DAY_LABELS = listOf("S", "M", "T", "W", "T", "F", "S")
private val DAY_NAMES = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

@Composable
fun ScheduleScreen(
    scheduleViewModel: ScheduleViewModel = viewModel()
) {
    val uiState by scheduleViewModel.uiState.collectAsState()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var editingSchedule by remember { mutableStateOf<MotorSchedule?>(null) }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            scheduleViewModel.onEvent(ScheduleEvent.ClearMessages)
        }
    }
    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            scheduleViewModel.onEvent(ScheduleEvent.ClearMessages)
        }
    }

    editingSchedule?.let { draft ->
        ScheduleEditorDialog(
            initial = draft,
            onDismiss = { editingSchedule = null },
            onSave = { updated ->
                editingSchedule = null
                scheduleViewModel.onEvent(ScheduleEvent.SaveSchedule(updated))
            }
        )
    }

    if (uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val nextFreeSlot = remember(uiState.schedules) {
        val used = uiState.schedules.map { it.slotIndex }.toSet()
        (0 until ScheduleViewModel.MAX_SCHEDULES).firstOrNull { it !in used }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Countdown Motor Timer Card
            item {
                CountdownTimerCard(
                    uiState = uiState,
                    onEvent = scheduleViewModel::onEvent
                )
            }

            // 2. Weekly Scheduler Header Row
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Weekly Motor Scheduler",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Runs on Hub clock (${uiState.schedules.size}/${ScheduleViewModel.MAX_SCHEDULES} slots) — stops by sensor autocut or end time",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = {
                            val slot = nextFreeSlot ?: return@FilledTonalButton
                            editingSchedule = MotorSchedule(
                                slotIndex = slot,
                                label = "Schedule ${slot + 1}"
                            )
                        },
                        enabled = nextFreeSlot != null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("add_schedule_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add schedule",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }

            // 3. Schedule List or Empty State
            if (uiState.schedules.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CalendarMonth,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text(
                                text = "No Weekly Schedules Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Create a schedule to automatically start the motor on chosen days and stop either when the tank is full or at a set time.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(uiState.schedules, key = { it.slotIndex }) { schedule ->
                    ScheduleItemCard(
                        schedule = schedule,
                        onToggle = { enabled ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scheduleViewModel.onEvent(
                                ScheduleEvent.ToggleScheduleEnabled(schedule.slotIndex, enabled)
                            )
                        },
                        onEdit = { editingSchedule = schedule },
                        onDelete = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            scheduleViewModel.onEvent(ScheduleEvent.DeleteSchedule(schedule.slotIndex))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CountdownTimerCard(
    uiState: ScheduleUiState,
    onEvent: (ScheduleEvent) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = if (uiState.timerActive) {
            colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            if (uiState.timerActive) {
                colorScheme.primary.copy(alpha = 0.45f)
            } else {
                colorScheme.outlineVariant.copy(alpha = 0.35f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = null,
                            tint = colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Motor Run Timer",
                            style = MaterialTheme.typography.titleMedium,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = "Run the motor for a fixed duration",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (uiState.timerActive) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = colorScheme.primary
                    ) {
                        Text(
                            text = formatTimerClock(uiState.timerRemainingSec),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (uiState.timerActive) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Timer running — motor will stop automatically in ${formatTimerClock(uiState.timerRemainingSec)}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurface
                    )
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onEvent(ScheduleEvent.CancelTimer)
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.error,
                            contentColor = colorScheme.onError
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("cancel_motor_timer_button")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Stop & Cancel Timer", style = MaterialTheme.typography.labelLarge)
                    }
                }
            } else {
                val quickPresets = listOf(5, 10, 15, 30, 45, 60)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickPresets.chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { mins ->
                                FilterChip(
                                    selected = uiState.selectedDurationMin == mins && uiState.customDurationInput == mins.toString(),
                                    onClick = { onEvent(ScheduleEvent.SelectDuration(mins)) },
                                    label = {
                                        Text(
                                            text = "${mins}m",
                                            style = MaterialTheme.typography.labelMedium,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("timer_preset_$mins")
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = uiState.customDurationInput,
                    onValueChange = { onEvent(ScheduleEvent.CustomDurationChanged(it)) },
                    label = { Text("Duration (minutes, 1–240)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("timer_custom_minutes_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sensor Tank-Full Autocut",
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = "Stop early if tank reaches full level before timer ends",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.respectSensorCut,
                        onCheckedChange = { onEvent(ScheduleEvent.ToggleRespectSensorCut(it)) },
                        modifier = Modifier.testTag("timer_sensor_autocut_switch")
                    )
                }

                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onEvent(ScheduleEvent.StartTimer)
                    },
                    enabled = !uiState.isFaultActive && (uiState.customDurationInput.toIntOrNull() ?: 0) >= 1,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("start_motor_timer_button")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.isFaultActive) "Fault Active — Clear First" else "Start ${uiState.selectedDurationMin}m Timer",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleItemCard(
    schedule: MotorSchedule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val isSensorStop = schedule.stopMode.equals("SENSOR", ignoreCase = true)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("schedule_card_${schedule.slotIndex}"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (schedule.enabled) colorScheme.primary.copy(alpha = 0.35f)
            else colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = schedule.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = "Starts at ${format12Hour(schedule.startHour, schedule.startMin)}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (schedule.enabled) colorScheme.primary else colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = schedule.enabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("schedule_toggle_${schedule.slotIndex}")
                )
            }

            // Weekday pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DAY_LABELS.forEachIndexed { bit, letter ->
                    val active = (schedule.daysMask and (1 shl bit)) != 0
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(
                                if (active && schedule.enabled) colorScheme.primaryContainer
                                else if (active) colorScheme.surfaceContainerHighest
                                else colorScheme.surfaceContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = letter,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active && schedule.enabled) colorScheme.onPrimaryContainer
                            else colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isSensorStop) colorScheme.tertiaryContainer else colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (isSensorStop) Icons.Filled.Sensors else Icons.Filled.Schedule,
                            contentDescription = null,
                            tint = if (isSensorStop) colorScheme.onTertiaryContainer else colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isSensorStop) {
                                "Stop: Sensor Autocut"
                            } else {
                                "Stop at ${format12Hour(schedule.endHour, schedule.endMin)}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSensorStop) colorScheme.onTertiaryContainer else colorScheme.onSecondaryContainer
                        )
                    }
                }

                Row {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("schedule_edit_${schedule.slotIndex}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit schedule",
                            tint = colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("schedule_delete_${schedule.slotIndex}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete schedule",
                            tint = colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleEditorDialog(
    initial: MotorSchedule,
    onDismiss: () -> Unit,
    onSave: (MotorSchedule) -> Unit
) {
    var label by remember { mutableStateOf(initial.label) }
    var daysMask by remember { mutableIntStateOf(initial.daysMask) }
    var startHour by remember { mutableIntStateOf(initial.startHour) }
    var startMin by remember { mutableIntStateOf(initial.startMin) }
    var stopMode by remember { mutableStateOf(initial.stopMode) }
    var endHour by remember { mutableIntStateOf(initial.endHour) }
    var endMin by remember { mutableIntStateOf(initial.endMin) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure Schedule", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(28) },
                    label = { Text("Schedule Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_label_input")
                )

                // Days of week selector
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Repeat Days", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DAY_LABELS.forEachIndexed { bit, letter ->
                            val selected = (daysMask and (1 shl bit)) != 0
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                    .clickable {
                                        daysMask = daysMask xor (1 shl bit)
                                    }
                                    .testTag("schedule_day_$bit"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = letter,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(onClick = { daysMask = 127 }, label = { Text("Every day") })
                        AssistChip(onClick = { daysMask = 62 }, label = { Text("Weekdays") })
                        AssistChip(onClick = { daysMask = 65 }, label = { Text("Weekends") })
                    }
                }

                // Start Time
                TimeStepperRow(
                    title = "Start Time",
                    hour = startHour,
                    minute = startMin,
                    onHourChange = { startHour = it },
                    onMinuteChange = { startMin = it }
                )

                // Stop Mode Selector
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Turn Off Motor By", style = MaterialTheme.typography.titleSmall)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = stopMode == "SENSOR",
                            onClick = { stopMode = "SENSOR" },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            modifier = Modifier.testTag("stop_mode_sensor")
                        ) {
                            Text("Sensor Autocut", style = MaterialTheme.typography.labelMedium)
                        }
                        SegmentedButton(
                            selected = stopMode == "TIME",
                            onClick = { stopMode = "TIME" },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            modifier = Modifier.testTag("stop_mode_time")
                        ) {
                            Text("Specific Time", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                AnimatedVisibility(visible = stopMode == "TIME") {
                    TimeStepperRow(
                        title = "Stop Time",
                        hour = endHour,
                        minute = endMin,
                        onHourChange = { endHour = it },
                        onMinuteChange = { endMin = it }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            label = label.trim().ifBlank { "Scheduled Fill" },
                            enabled = true,
                            daysMask = daysMask,
                            startHour = startHour,
                            startMin = startMin,
                            stopMode = stopMode,
                            endHour = endHour,
                            endMin = endMin
                        )
                    )
                },
                modifier = Modifier.testTag("save_schedule_dialog_button")
            ) {
                Text("Save Schedule")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun TimeStepperRow(
    title: String,
    hour: Int,
    minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(
                    text = format12Hour(hour, minute),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Hour controls
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = { onHourChange((hour + 23) % 24) },
                        modifier = Modifier.size(36.dp)
                    ) { Text("−", fontWeight = FontWeight.Bold) }
                    Text(
                        text = String.format("%02d hr", hour),
                        style = MaterialTheme.typography.labelMedium
                    )
                    FilledTonalIconButton(
                        onClick = { onHourChange((hour + 1) % 24) },
                        modifier = Modifier.size(36.dp)
                    ) { Text("+", fontWeight = FontWeight.Bold) }
                }
                // Minute controls (5-min step or 1-min step — 5-min is fast, let's support 5-min + 1-min? 1-min via +/- is exact; let's use 5-min? Wait: users may want exact minute! Let's do 5-min and 1-min? Even simpler: +/- 1 min OR +/- 5 min. Let's use +/- 5 min? Wait: what if they want 6:32? Let's use +/- 1 min with clean buttons, or +/- 5 min — actually +/- 5 min is 12 taps max, +/- 1 min is up to 30 taps. Let's make Hour +/- 1 and Minute +/- 5 AND a quick +1m tap? Or simply +/- 5 min on buttons and tapping the minute text adds +1 min!)
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = { onMinuteChange((minute + 55) % 60) },
                        modifier = Modifier.size(36.dp)
                    ) { Text("−", fontWeight = FontWeight.Bold) }
                    Text(
                        text = String.format("%02d m", minute),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onMinuteChange((minute + 1) % 60) }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                    FilledTonalIconButton(
                        onClick = { onMinuteChange((minute + 5) % 60) },
                        modifier = Modifier.size(36.dp)
                    ) { Text("+", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

private fun format12Hour(hour: Int, minute: Int): String {
    val amPm = if (hour < 12) "AM" else "PM"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return String.format("%02d:%02d %s", h12, minute, amPm)
}

fun formatTimerClock(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val hrs = safe / 3600
    val mins = (safe % 3600) / 60
    val secs = safe % 60
    return if (hrs > 0) {
        String.format("%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format("%02d:%02d", mins, secs)
    }
}
