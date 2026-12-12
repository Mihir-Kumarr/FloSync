package com.flosync.smarthome.ui.analytics

import android.content.Context

data class PowerCostConfig(
    val motorWattageWatts: Int = 750,
    val electricityRatePerKwh: Double = 8.0,
    val currencySymbol: String = "₹"
)

class AnalyticsPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPowerConfig(): PowerCostConfig = PowerCostConfig(
        motorWattageWatts = prefs.getInt(KEY_WATTAGE, 750).coerceIn(100, 10_000),
        electricityRatePerKwh = prefs.getFloat(KEY_RATE, 8.0f).toDouble().coerceIn(0.0, 500.0),
        currencySymbol = prefs.getString(KEY_CURRENCY, "₹")?.ifBlank { "₹" } ?: "₹"
    )

    fun savePowerConfig(config: PowerCostConfig) {
        prefs.edit()
            .putInt(KEY_WATTAGE, config.motorWattageWatts.coerceIn(100, 10_000))
            .putFloat(KEY_RATE, config.electricityRatePerKwh.toFloat().coerceIn(0f, 500f))
            .putString(KEY_CURRENCY, config.currencySymbol.trim().ifBlank { "₹" })
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "flosync_analytics_prefs"
        private const val KEY_WATTAGE = "motor_wattage_watts"
        private const val KEY_RATE = "electricity_rate_kwh"
        private const val KEY_CURRENCY = "currency_symbol"
    }
}
