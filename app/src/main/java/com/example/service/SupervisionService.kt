package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.device.LocationTracker

/**
 * Visible foreground service keeping a permanent, non-dismissible notification on the
 * child phone stating that SafeNest family supervision is active. No hidden mode.
 */
class SupervisionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?: getString(R.string.notif_supervision_body)
        val notification = buildNotification(this, statusText)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasLocPerm = LocationTracker.hasLocationPermission(this)
                if (hasLocPerm) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                    )
                } else {
                    // Fallback post visible ongoing notification without crashing on Android 14+ missing location perm
                    val nm = getSystemService(NotificationManager::class.java)
                    nm?.notify(NOTIFICATION_ID, notification)
                    stopSelf()
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Foreground service start fallback to ongoing notification: ${e.message}")
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification)
        }

        return START_STICKY
    }

    companion object {
        private const val TAG = "SupervisionService"
        const val CHANNEL_ID = "safenest_supervision_status"
        const val NOTIFICATION_ID = 4107
        const val EXTRA_STATUS_TEXT = "extra_status_text"
        const val ACTION_STOP = "com.example.ACTION_STOP_SUPERVISION"

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_supervision),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notif_channel_supervision_desc)
                    setShowBadge(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun buildNotification(context: Context, statusBody: String): Notification {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(context.getString(R.string.notif_supervision_title))
                .setContentText(statusBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(statusBody))
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(pendingIntent)
                .build()
        }

        fun showOrUpdate(context: Context, statusBody: String) {
            createChannel(context)
            val intent = Intent(context, SupervisionService::class.java).apply {
                putExtra(EXTRA_STATUS_TEXT, statusBody)
            }
            try {
                if (LocationTracker.hasLocationPermission(context)) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    val nm = context.getSystemService(NotificationManager::class.java)
                    nm?.notify(NOTIFICATION_ID, buildNotification(context, statusBody))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Fallback notification update: ${e.message}")
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(context, statusBody))
            }
        }

        fun stop(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
            context.stopService(Intent(context, SupervisionService::class.java))
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            SupervisionService.createChannel(context)
            Log.i("BootReceiver", "Device rebooted; SafeNest supervision notification channel ready.")
        }
    }
}
