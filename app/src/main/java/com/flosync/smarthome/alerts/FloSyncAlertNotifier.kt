package com.flosync.smarthome.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.flosync.smarthome.MainActivity
import com.flosync.smarthome.R

data class HubAlertReading(
    val waterLevel: Int,
    val minWaterLevel: Int,
    val maxWaterLevel: Int,
    val isMotorOn: Boolean,
    val isHubOnline: Boolean,
    val isFault: Boolean,
    val faultReason: String,
    val dryRunState: String,
    val sensorStatus: String
)

object FloSyncAlertNotifier {

    const val CHANNEL_CRITICAL = "flosync_alerts_critical"
    const val CHANNEL_STATUS = "flosync_alerts_status"

    private const val NOTIF_ID_TANK = 4101
    private const val NOTIF_ID_FAULT = 4102
    private const val NOTIF_ID_CONNECTIVITY = 4103
    private const val NOTIF_ID_MOTOR = 4104
    private const val NOTIF_ID_TEST = 4105

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val criticalChannel = NotificationChannel(
            CHANNEL_CRITICAL,
            "FloSync Critical Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Dry-run faults, sensor errors, tank full/low alerts, and Hub offline alerts."
            enableVibration(true)
        }

        val statusChannel = NotificationChannel(
            CHANNEL_STATUS,
            "FloSync Pump & Hub Status",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Motor start/stop events and Hub back-online notifications."
        }

        manager.createNotificationChannel(criticalChannel)
        manager.createNotificationChannel(statusChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    @Synchronized
    fun evaluateAndNotify(context: Context, reading: HubAlertReading) {
        val appContext = context.applicationContext
        ensureChannels(appContext)
        val alertPrefs = AlertPreferences(appContext)
        val settings = alertPrefs.loadAlertPrefs()
        val prev = alertPrefs.loadLastSnapshot()

        val sensorOnline = reading.sensorStatus.equals("online", ignoreCase = true)
        val currentBand = when {
            !sensorOnline -> prev.tankBand
            reading.waterLevel >= reading.maxWaterLevel.coerceIn(50, 100) -> "FULL"
            reading.waterLevel in 0..reading.minWaterLevel.coerceIn(5, 80) -> "LOW"
            else -> "NORMAL"
        }

        val nextSnapshot = LastHubAlertSnapshot(
            initialized = true,
            isMotorOn = reading.isMotorOn,
            isHubOnline = reading.isHubOnline,
            isFault = reading.isFault,
            faultReason = reading.faultReason,
            dryRunState = reading.dryRunState,
            tankBand = currentBand,
            sensorStatus = reading.sensorStatus
        )

        if (!prev.initialized) {
            alertPrefs.saveLastSnapshot(nextSnapshot)
            // Notify immediately only if an active fault is already latched on first connect
            if (settings.faultAlertsEnabled && reading.isFault) {
                val (title, body) = buildFaultCopy(reading.faultReason)
                postNotification(appContext, CHANNEL_CRITICAL, NOTIF_ID_FAULT, title, body, true)
            }
            return
        }

        // 1. Dry-Run Fault & Sensor Errors
        if (settings.faultAlertsEnabled) {
            val faultTriggered = reading.isFault && (!prev.isFault || !reading.faultReason.equals(prev.faultReason, ignoreCase = true))
            val cooldownTriggered = reading.dryRunState.equals("COOLDOWN", ignoreCase = true) &&
                !prev.dryRunState.equals("COOLDOWN", ignoreCase = true)
            val sensorErrorTriggered = reading.sensorStatus.equals("Fault", ignoreCase = true) &&
                !prev.sensorStatus.equals("Fault", ignoreCase = true)

            when {
                faultTriggered -> {
                    val (title, body) = buildFaultCopy(reading.faultReason)
                    postNotification(appContext, CHANNEL_CRITICAL, NOTIF_ID_FAULT, title, body, true)
                }
                cooldownTriggered -> {
                    postNotification(
                        appContext,
                        CHANNEL_CRITICAL,
                        NOTIF_ID_FAULT,
                        "Dry-Run Detected — Pump Paused",
                        "Water level didn't rise as expected. FloSync paused the pump and will automatically retry.",
                        true
                    )
                }
                sensorErrorTriggered -> {
                    postNotification(
                        appContext,
                        CHANNEL_CRITICAL,
                        NOTIF_ID_FAULT,
                        "Tank Sensor Fault",
                        "Ultrasonic water sensor readings are out of range. Inspect sensor wiring on your Hub.",
                        true
                    )
                }
            }
        }

        // 2. Tank Full & Low Water Level
        if (settings.tankLevelAlertsEnabled && sensorOnline && currentBand != prev.tankBand) {
            when (currentBand) {
                "FULL" -> postNotification(
                    appContext,
                    CHANNEL_CRITICAL,
                    NOTIF_ID_TANK,
                    "Tank Full (${reading.waterLevel}%)",
                    "Your overhead tank reached the configured full threshold.",
                    false
                )
                "LOW" -> postNotification(
                    appContext,
                    CHANNEL_CRITICAL,
                    NOTIF_ID_TANK,
                    "Low Water Level (${reading.waterLevel}%)",
                    "Tank level dropped to ${reading.waterLevel}%. Turn on Auto-Mode or start the pump.",
                    true
                )
            }
        }

        // 3. Hub Offline & Back Online
        if (settings.connectivityAlertsEnabled && reading.isHubOnline != prev.isHubOnline) {
            if (!reading.isHubOnline) {
                postNotification(
                    appContext,
                    CHANNEL_CRITICAL,
                    NOTIF_ID_CONNECTIVITY,
                    "FloSync Hub Offline",
                    "Your Hub stopped responding over Wi-Fi. Tap to check status or control locally via Hub AP.",
                    true
                )
            } else {
                postNotification(
                    appContext,
                    CHANNEL_STATUS,
                    NOTIF_ID_CONNECTIVITY,
                    "FloSync Hub Back Online",
                    "Cloud telemetry and remote pump controls are active again.",
                    false
                )
            }
        }

        // 4. Motor Started & Stopped
        if (settings.motorAlertsEnabled && reading.isMotorOn != prev.isMotorOn) {
            if (reading.isMotorOn) {
                postNotification(
                    appContext,
                    CHANNEL_STATUS,
                    NOTIF_ID_MOTOR,
                    "Pump Started",
                    "Filling tank — current water level is ${reading.waterLevel}%.",
                    false
                )
            } else {
                postNotification(
                    appContext,
                    CHANNEL_STATUS,
                    NOTIF_ID_MOTOR,
                    "Pump Stopped",
                    "Motor turned off — tank level is now ${reading.waterLevel}%.",
                    false
                )
            }
        }

        alertPrefs.saveLastSnapshot(nextSnapshot)
    }

    fun sendTestNotification(context: Context): Boolean {
        val appContext = context.applicationContext
        ensureChannels(appContext)
        if (!hasNotificationPermission(appContext)) return false
        postNotification(
            appContext,
            CHANNEL_CRITICAL,
            NOTIF_ID_TEST,
            "FloSync Alerts Active",
            "You'll receive real-time alerts for tank levels, faults, Hub status, and pump cycles.",
            false
        )
        return true
    }

    private fun buildFaultCopy(faultReason: String): Pair<String, String> = when {
        faultReason.equals("DRY_RUN", ignoreCase = true) ->
            "Dry-Run Fault — Pump Locked" to "Water level did not rise after retry. Check water supply and clear the fault in FloSync."
        faultReason.equals("SENSOR", ignoreCase = true) ->
            "Wired Sonar Sensor Fault" to "Ultrasonic sensor readings are invalid. Check wiring on your FloSync Hub."
        else ->
            "System Protection Fault" to "Your FloSync Hub paused pump operation due to a safety fault."
    }

    private fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        highPriority: Boolean
    ) {
        if (!hasNotificationPermission(context)) return

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_flosync)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }
}
