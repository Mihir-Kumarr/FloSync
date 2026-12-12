package com.flosync.smarthome.alerts

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ktx.getValue
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

class HubStatusAlertWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val user = FirebaseAuth.getInstance().currentUser ?: return Result.success()
        if (!FloSyncAlertNotifier.hasNotificationPermission(applicationContext)) {
            return Result.success()
        }

        return try {
            val database = FirebaseDatabase.getInstance()
            val userSnap = database.getReference("Users").child(user.uid).get().await()
            val serial = userSnap.child("deviceSerialNumber").getValue<String>().orEmpty().trim()
            if (serial.isBlank()) return Result.success()

            val deviceSnap = database.getReference("devices").child(serial).get().await()
            if (!deviceSnap.exists()) return Result.success()

            val waterLevel = deviceSnap.child("waterLevel").getValue<Int>() ?: 0
            val minLevel = deviceSnap.child("config/minWaterLevel").getValue<Int>() ?: 30
            val maxLevel = deviceSnap.child("config/maxWaterLevel").getValue<Int>() ?: 90
            val isMotorOn = deviceSnap.child("motState").getValue<Boolean>() ?: false
            val deviceStatus = deviceSnap.child("deviceStatus").getValue<String>().orEmpty()
            val connectionTest = deviceSnap.child("connectionTest").getValue<String>().orEmpty()
            val isHubOnline = deviceStatus.equals("online", ignoreCase = true) ||
                connectionTest.equals("PONG", ignoreCase = true)
            val isFault = deviceSnap.child("fault").getValue<Boolean>() ?: false
            val faultReason = deviceSnap.child("faultReason").getValue<String>() ?: "NONE"
            val dryRunState = deviceSnap.child("dryRunState").getValue<String>() ?: "IDLE"
            val sensorStatus = deviceSnap.child("sensorStatus").getValue<String>()
                ?.takeIf { it.isNotBlank() }
                ?: if (isFault && faultReason.equals("SENSOR", ignoreCase = true)) "Fault" else "Online"

            FloSyncAlertNotifier.evaluateAndNotify(
                applicationContext,
                HubAlertReading(
                    waterLevel = waterLevel,
                    minWaterLevel = minLevel,
                    maxWaterLevel = maxLevel,
                    isMotorOn = isMotorOn,
                    isHubOnline = isHubOnline,
                    isFault = isFault,
                    faultReason = faultReason,
                    dryRunState = dryRunState,
                    sensorStatus = sensorStatus
                )
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "flosync_hub_status_alerts"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<HubStatusAlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
