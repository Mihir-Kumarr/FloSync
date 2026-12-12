package com.flosync.smarthome.alerts

import android.content.Context

data class AlertPrefsState(
    val tankLevelAlertsEnabled: Boolean = true,
    val faultAlertsEnabled: Boolean = true,
    val connectivityAlertsEnabled: Boolean = true,
    val motorAlertsEnabled: Boolean = true
)

data class LastHubAlertSnapshot(
    val initialized: Boolean = false,
    val isMotorOn: Boolean = false,
    val isHubOnline: Boolean = false,
    val isFault: Boolean = false,
    val faultReason: String = "NONE",
    val dryRunState: String = "IDLE",
    val tankBand: String = "NORMAL",
    val sensorStatus: String = "Online"
)

class AlertPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAlertPrefs(): AlertPrefsState = AlertPrefsState(
        tankLevelAlertsEnabled = prefs.getBoolean(KEY_TANK_LEVEL, true),
        faultAlertsEnabled = prefs.getBoolean(KEY_FAULTS, true),
        connectivityAlertsEnabled = prefs.getBoolean(KEY_CONNECTIVITY, true),
        motorAlertsEnabled = prefs.getBoolean(KEY_MOTOR, true)
    )

    fun setTankLevelAlerts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TANK_LEVEL, enabled).apply()
    }

    fun setFaultAlerts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FAULTS, enabled).apply()
    }

    fun setConnectivityAlerts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONNECTIVITY, enabled).apply()
    }

    fun setMotorAlerts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MOTOR, enabled).apply()
    }

    fun loadLastSnapshot(): LastHubAlertSnapshot = LastHubAlertSnapshot(
        initialized = prefs.getBoolean(KEY_SNAP_INIT, false),
        isMotorOn = prefs.getBoolean(KEY_SNAP_MOTOR, false),
        isHubOnline = prefs.getBoolean(KEY_SNAP_ONLINE, false),
        isFault = prefs.getBoolean(KEY_SNAP_FAULT, false),
        faultReason = prefs.getString(KEY_SNAP_FAULT_REASON, "NONE") ?: "NONE",
        dryRunState = prefs.getString(KEY_SNAP_DRY_RUN, "IDLE") ?: "IDLE",
        tankBand = prefs.getString(KEY_SNAP_TANK_BAND, "NORMAL") ?: "NORMAL",
        sensorStatus = prefs.getString(KEY_SNAP_SENSOR, "Online") ?: "Online"
    )

    fun saveLastSnapshot(snapshot: LastHubAlertSnapshot) {
        prefs.edit()
            .putBoolean(KEY_SNAP_INIT, snapshot.initialized)
            .putBoolean(KEY_SNAP_MOTOR, snapshot.isMotorOn)
            .putBoolean(KEY_SNAP_ONLINE, snapshot.isHubOnline)
            .putBoolean(KEY_SNAP_FAULT, snapshot.isFault)
            .putString(KEY_SNAP_FAULT_REASON, snapshot.faultReason)
            .putString(KEY_SNAP_DRY_RUN, snapshot.dryRunState)
            .putString(KEY_SNAP_TANK_BAND, snapshot.tankBand)
            .putString(KEY_SNAP_SENSOR, snapshot.sensorStatus)
            .apply()
    }

    fun clearSnapshot() {
        prefs.edit()
            .remove(KEY_SNAP_INIT)
            .remove(KEY_SNAP_MOTOR)
            .remove(KEY_SNAP_ONLINE)
            .remove(KEY_SNAP_FAULT)
            .remove(KEY_SNAP_FAULT_REASON)
            .remove(KEY_SNAP_DRY_RUN)
            .remove(KEY_SNAP_TANK_BAND)
            .remove(KEY_SNAP_SENSOR)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "flosync_alert_prefs"
        private const val KEY_TANK_LEVEL = "alert_tank_level"
        private const val KEY_FAULTS = "alert_faults"
        private const val KEY_CONNECTIVITY = "alert_connectivity"
        private const val KEY_MOTOR = "alert_motor"

        private const val KEY_SNAP_INIT = "snap_init"
        private const val KEY_SNAP_MOTOR = "snap_motor"
        private const val KEY_SNAP_ONLINE = "snap_online"
        private const val KEY_SNAP_FAULT = "snap_fault"
        private const val KEY_SNAP_FAULT_REASON = "snap_fault_reason"
        private const val KEY_SNAP_DRY_RUN = "snap_dry_run"
        private const val KEY_SNAP_TANK_BAND = "snap_tank_band"
        private const val KEY_SNAP_SENSOR = "snap_sensor"
    }
}
