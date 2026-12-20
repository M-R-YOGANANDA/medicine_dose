package com.smartdosing.app.domain.notification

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
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.smartdosing.app.MainActivity
import com.smartdosing.app.R
import com.smartdosing.app.SmartDosingApplication
import com.smartdosing.app.data.local.preferences.AppPreferencesDataStore
import com.smartdosing.app.device.network.Esp8266CallResult
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Handles Android platform-scheduled background ESP8266 status checks within
 * WorkManager scheduling limits (minimum 15 minutes, local Wi-Fi only).
 * Never posts fabricated error notifications.
 */
class DosingNotificationManager(
    private val context: Context,
    private val preferencesDataStore: AppPreferencesDataStore
) {

    companion object {
        const val CHANNEL_DEVICE_ERRORS = "esp8266_device_errors"
        private const val WORK_NAME_DEVICE_CHECK = "esp8266_periodic_status_check"
    }

    fun ensureChannelsCreated() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_DEVICE_ERRORS,
            "ESP8266 Hardware & Sync Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts for verified hardware errors reported by the ESP8266 over local Wi-Fi."
        }
        manager.createNotificationChannel(channel)
    }

    fun schedulePeriodicDeviceCheck() {
        val request = PeriodicWorkRequestBuilder<BackgroundDeviceCheckWorker>(15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME_DEVICE_CHECK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    suspend fun postDeviceErrorNotification(title: String, body: String, notificationId: Int) {
        val prefs = preferencesDataStore.preferences.first()
        if (!prefs.errorAlertsEnabled) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_DEVICE_ERRORS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}

class BackgroundDeviceCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SmartDosingApplication ?: return Result.success()
        val endpoint = app.container.connectionManager.getSavedEndpointOrNull() ?: return Result.success()
        return try {
            when (val res = app.container.espRepository.fetchStatus(endpoint)) {
                is Esp8266CallResult.Success -> {
                    val status = res.data
                    if (!status.activeErrorMessage.isNullOrBlank() || !status.activeErrorCode.isNullOrBlank()) {
                        val msg = status.activeErrorMessage ?: "Error code ${status.activeErrorCode}"
                        app.container.errorRepository.recordHardwareReportedError(status.activeErrorCode, msg)
                        app.container.notificationManager.postDeviceErrorNotification(
                            title = "ESP8266 Device Error",
                            body = msg,
                            notificationId = (status.activeErrorCode ?: msg).hashCode()
                        )
                    }
                    Result.success()
                }
                else -> Result.success()
            }
        } finally {
            endpoint.clearSecrets()
        }
    }
}
