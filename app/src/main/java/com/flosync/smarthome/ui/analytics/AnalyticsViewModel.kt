package com.flosync.smarthome.ui.analytics

import android.app.Application
import androidx.lifecycle.AndroidViewModel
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class AnalyticsViewModel(application: Application) : AndroidViewModel(application) {

    private val auth = FirebaseAuth.getInstance()
    private val database = FirebaseDatabase.getInstance()
    private val prefs = AnalyticsPreferences(application)

    private val _uiState = MutableStateFlow(
        prefs.loadPowerConfig().let { cfg ->
            AnalyticsUiState(
                motorWattageWatts = cfg.motorWattageWatts,
                electricityRatePerKwh = cfg.electricityRatePerKwh,
                currencySymbol = cfg.currencySymbol
            )
        }
    )
    val uiState = _uiState.asStateFlow()

    private var devicePath: String? = null
    private var deviceListener: ValueEventListener? = null
    private var latestSessions: List<RecordedFillSession> = emptyList()
    private var latestTankCapacity: Int = 1000

    init {
        connectToDeviceAnalytics()
    }

    fun onEvent(event: AnalyticsEvent) {
        when (event) {
            is AnalyticsEvent.SelectRange -> {
                _uiState.update { it.copy(rangeDays = event.days, selectedDayIndex = event.days - 1) }
                recomputeBuckets()
            }
            is AnalyticsEvent.SelectMetric -> {
                _uiState.update { it.copy(selectedMetric = event.metric) }
            }
            is AnalyticsEvent.SelectDay -> {
                _uiState.update { it.copy(selectedDayIndex = event.index) }
            }
            is AnalyticsEvent.UpdatePowerConfig -> {
                val cfg = PowerCostConfig(
                    motorWattageWatts = event.motorWattageWatts.coerceIn(100, 10_000),
                    electricityRatePerKwh = event.electricityRatePerKwh.coerceIn(0.0, 500.0),
                    currencySymbol = event.currencySymbol.trim().ifBlank { "₹" }
                )
                prefs.savePowerConfig(cfg)
                _uiState.update {
                    it.copy(
                        motorWattageWatts = cfg.motorWattageWatts,
                        electricityRatePerKwh = cfg.electricityRatePerKwh,
                        currencySymbol = cfg.currencySymbol
                    )
                }
                recomputeBuckets()
            }
        }
    }

    private fun connectToDeviceAnalytics() {
        viewModelScope.launch {
            val uid = auth.currentUser?.uid
            if (uid == null) {
                _uiState.update { it.copy(isLoading = false, error = "Sign in to view analytics.") }
                return@launch
            }
            try {
                val userSnap = database.getReference("Users").child(uid).get().await()
                val serial = userSnap.child("deviceSerialNumber").getValue<String>().orEmpty().trim()
                if (serial.isBlank()) {
                    _uiState.update { it.copy(isLoading = false, error = "No Hub linked to this account.") }
                    return@launch
                }
                devicePath = "devices/$serial"
                val ref = database.getReference(devicePath!!)
                deviceListener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        parseDeviceAnalytics(snapshot)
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

    private fun parseDeviceAnalytics(snapshot: DataSnapshot) {
        val tankCapacity = (snapshot.child("config/tankCapacity").getValue<Int>() ?: 1000).coerceAtLeast(100)
        val minLevel = (snapshot.child("config/minWaterLevel").getValue<Int>() ?: 30).coerceIn(0, 90)
        val maxLevel = (snapshot.child("config/maxWaterLevel").getValue<Int>() ?: 90).coerceIn(10, 100)
        val lastRunDuration = snapshot.child("lastRunDuration").getValue<Long>() ?: 0L
        latestTankCapacity = tankCapacity

        val combined = mutableListOf<RecordedFillSession>()

        // 1. App-observed sessions stored under devices/<serial>/analytics_sessions
        snapshot.child("analytics_sessions").children.forEach { child ->
            val ts = child.child("timestampMs").getValue<Long>() ?: 0L
            val dur = child.child("durationSec").getValue<Long>() ?: 0L
            val liters = child.child("litersPumped").getValue<Int>() ?: 0
            val startLvl = child.child("startLevel").getValue<Int>() ?: 0
            val endLvl = child.child("endLevel").getValue<Int>() ?: 0
            if (ts > 0L && (dur > 0L || liters > 0)) {
                combined.add(
                    RecordedFillSession(
                        id = child.key ?: ts.toString(),
                        timestampMs = ts,
                        durationSec = dur.coerceAtLeast(1L),
                        litersPumped = liters.coerceAtLeast(0),
                        startLevel = startLvl,
                        endLevel = endLvl,
                        source = "Tracked"
                    )
                )
            }
        }

        // 2. Fallback estimation from existing Hub/App logs (zero firmware changes!)
        val logParser = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val parsedLogs = mutableListOf<Pair<Long, String>>()
        snapshot.child("logs").children.forEach { child ->
            if (child.key == "next_log_slot") return@forEach
            val tsText = child.child("timestamp").getValue<String>().orEmpty().trim()
            val msg = child.child("message").getValue<String>().orEmpty().trim()
            if (tsText.isNotEmpty() && msg.isNotEmpty()) {
                val parsedMs = runCatching { logParser.parse(tsText)?.time }.getOrNull()
                if (parsedMs != null) {
                    parsedLogs.add(parsedMs to msg)
                }
            }
        }
        parsedLogs.sortBy { it.first }

        val defaultCycleLiters = (((maxLevel - minLevel).coerceAtLeast(15) / 100.0) * tankCapacity).roundToInt()
        val defaultCycleSec = if (lastRunDuration in 15L..7200L) lastRunDuration else 480L

        var pendingStartMs: Long? = null
        parsedLogs.forEach { (tsMs, message) ->
            val lower = message.lowercase(Locale.US)
            val isStart = lower.contains("command: start") ||
                lower.contains("pump start") ||
                lower.contains("motor started") ||
                lower.contains("timer started")
            val isStop = lower.contains("command: stop") ||
                lower.contains("pump stop") ||
                lower.contains("motor turned off") ||
                lower.contains("motor stopped") ||
                lower.contains("tank full")

            when {
                isStart -> {
                    pendingStartMs = tsMs
                }
                isStop -> {
                    val alreadyTracked = combined.any { abs(it.timestampMs - tsMs) < 120_000L }
                    if (!alreadyTracked) {
                        val elapsedSec = pendingStartMs?.let { ((tsMs - it) / 1000L).coerceIn(10L, 7200L) }
                            ?: defaultCycleSec
                        val estimatedLiters = ((elapsedSec.toDouble() / defaultCycleSec.toDouble()).coerceIn(0.15, 1.5) * defaultCycleLiters)
                            .roundToInt()
                            .coerceIn(10, tankCapacity)
                        combined.add(
                            RecordedFillSession(
                                id = "log_$tsMs",
                                timestampMs = tsMs,
                                durationSec = elapsedSec,
                                litersPumped = estimatedLiters,
                                startLevel = minLevel,
                                endLevel = maxLevel,
                                source = "Estimated from Logs"
                            )
                        )
                    }
                    pendingStartMs = null
                }
            }
        }

        // If no sessions or logs yet, but Hub reports a valid lastRunDuration, show today's baseline run
        if (combined.isEmpty() && lastRunDuration >= 10L) {
            val estimatedLiters = defaultCycleLiters.coerceIn(20, tankCapacity)
            combined.add(
                RecordedFillSession(
                    id = "last_run_baseline",
                    timestampMs = System.currentTimeMillis(),
                    durationSec = lastRunDuration,
                    litersPumped = estimatedLiters,
                    startLevel = minLevel,
                    endLevel = maxLevel,
                    source = "Hub Last Run"
                )
            )
        }

        latestSessions = combined.sortedByDescending { it.timestampMs }
        recomputeBuckets()
    }

    private fun recomputeBuckets() {
        val current = _uiState.value
        val days = current.rangeDays.coerceIn(7, 14)
        val wattage = current.motorWattageWatts
        val rate = current.electricityRatePerKwh

        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayFmt = SimpleDateFormat("EEE", Locale.getDefault())
        val fullFmt = SimpleDateFormat("MMM d", Locale.getDefault())

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -(days - 1))
        }

        val sessionsByDate = latestSessions.groupBy { keyFmt.format(Date(it.timestampMs)) }
        val points = mutableListOf<DailyUsagePoint>()

        for (i in 0 until days) {
            val date = cal.time
            val key = keyFmt.format(date)
            val daySessions = sessionsByDate[key].orEmpty()
            val liters = daySessions.sumOf { it.litersPumped }
            val runSec = daySessions.sumOf { it.durationSec }
            val cycles = daySessions.size
            val kwh = (runSec / 3600.0) * (wattage / 1000.0)
            val cost = kwh * rate

            points.add(
                DailyUsagePoint(
                    dateKey = key,
                    dayLabel = if (days <= 7) dayFmt.format(date) else SimpleDateFormat("d", Locale.getDefault()).format(date),
                    fullDateLabel = fullFmt.format(date),
                    litersPumped = liters,
                    runSeconds = runSec,
                    fillCycles = cycles,
                    energyKwh = kwh,
                    cost = cost
                )
            )
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }

        val totalLiters = points.sumOf { it.litersPumped }
        val totalRunSec = points.sumOf { it.runSeconds }
        val totalCycles = points.sumOf { it.fillCycles }
        val totalKwh = points.sumOf { it.energyKwh }
        val totalCost = points.sumOf { it.cost }

        val clampedSelected = current.selectedDayIndex.coerceIn(0, (points.size - 1).coerceAtLeast(0))

        _uiState.update {
            it.copy(
                isLoading = false,
                dailyPoints = points,
                selectedDayIndex = clampedSelected,
                totalLiters = totalLiters,
                totalRunSeconds = totalRunSec,
                totalFillCycles = totalCycles,
                totalEnergyKwh = totalKwh,
                totalCost = totalCost,
                tankCapacity = latestTankCapacity,
                recentSessions = latestSessions.take(15),
                hasAnyData = latestSessions.isNotEmpty()
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        devicePath?.let { path ->
            deviceListener?.let { database.getReference(path).removeEventListener(it) }
        }
    }
}
