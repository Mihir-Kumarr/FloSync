package com.flosync.smarthome.ui.analytics

enum class AnalyticsChartMetric(val label: String) {
    WATER("Water (L)"),
    ENERGY("Energy (kWh)")
}

data class DailyUsagePoint(
    val dateKey: String,
    val dayLabel: String,
    val fullDateLabel: String,
    val litersPumped: Int,
    val runSeconds: Long,
    val fillCycles: Int,
    val energyKwh: Double,
    val cost: Double
)

data class RecordedFillSession(
    val id: String,
    val timestampMs: Long,
    val durationSec: Long,
    val litersPumped: Int,
    val startLevel: Int,
    val endLevel: Int,
    val source: String = "Live"
)

sealed interface AnalyticsEvent {
    data class SelectRange(val days: Int) : AnalyticsEvent
    data class SelectMetric(val metric: AnalyticsChartMetric) : AnalyticsEvent
    data class SelectDay(val index: Int) : AnalyticsEvent
    data class UpdatePowerConfig(
        val motorWattageWatts: Int,
        val electricityRatePerKwh: Double,
        val currencySymbol: String
    ) : AnalyticsEvent
}

data class AnalyticsUiState(
    val isLoading: Boolean = true,
    val rangeDays: Int = 7,
    val selectedMetric: AnalyticsChartMetric = AnalyticsChartMetric.WATER,
    val dailyPoints: List<DailyUsagePoint> = emptyList(),
    val selectedDayIndex: Int = 6,
    val totalLiters: Int = 0,
    val totalRunSeconds: Long = 0L,
    val totalFillCycles: Int = 0,
    val totalEnergyKwh: Double = 0.0,
    val totalCost: Double = 0.0,
    val tankCapacity: Int = 1000,
    val motorWattageWatts: Int = 750,
    val electricityRatePerKwh: Double = 8.0,
    val currencySymbol: String = "₹",
    val recentSessions: List<RecordedFillSession> = emptyList(),
    val hasAnyData: Boolean = false,
    val error: String? = null
)
