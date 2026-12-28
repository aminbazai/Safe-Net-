package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.DevicePrefs
import com.example.data.local.OfflinePolicyEntity
import com.example.data.local.SafeNestDatabase
import com.example.data.model.ChildDevice
import com.example.device.DevicePolicyHelper
import com.example.device.LocationTracker
import com.example.device.NotificationHelper
import com.example.security.CryptoHelper
import com.example.ui.child.LockOverlayActivity
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Visible foreground service keeping a permanent, non-dismissible notification on the
 * child phone stating that SafeNest family supervision is active. Maintains a live
 * Firestore policy listener to update notifications, show the transparent Pause screen
 * on state transitions, and trigger a one-time Device Admin lock when Parent explicitly
 * locks the phone — without causing black-screen re-lock loops.
 */
class SupervisionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var policyListener: ListenerRegistration? = null
    private var listeningKey: String? = null
    private var lastLockReason: String? = null
    private var lastManualLocked: Boolean = false
    private var firstSnapshotHandled: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        NotificationHelper.ensureAlertsChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            cleanupListener()
            LockOverlayActivity.dismiss(this)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?: getString(R.string.notif_supervision_body)
        val notification = buildNotification(this, statusText)
        promoteToForeground(notification)
        startPolicyWatcherIfPaired()
        return START_STICKY
    }

    override fun onDestroy() {
        cleanupListener()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasLoc = LocationTracker.hasLocationPermission(this)
                val type = if (hasLoc && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                }
                startForeground(NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Foreground start fallback to ongoing notification: ${e.message}")
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun startPolicyWatcherIfPaired() {
        if (FirebaseApp.getApps(this).isEmpty()) return
        serviceScope.launch {
            val uid = Firebase.auth.currentUser?.uid ?: return@launch
            val session = DevicePrefs(applicationContext).sessionFlow.first()
            val familyId = session.familyId?.takeIf { it.isNotBlank() } ?: return@launch
            val key = "$familyId/$uid"
            if (listeningKey == key && policyListener != null) return@launch

            cleanupListener()
            listeningKey = key
            firstSnapshotHandled = false
            val db = FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
            policyListener = db.collection("families").document(familyId)
                .collection("children").document(uid)
                .addSnapshotListener { snap, error ->
                    if (error != null) {
                        Log.w(TAG, "Background policy listener warning: ${error.message}")
                        return@addSnapshotListener
                    }
                    if (snap == null || !snap.exists()) {
                        serviceScope.launch {
                            lastLockReason = null
                            lastManualLocked = false
                            LockOverlayActivity.dismiss(applicationContext)
                        }
                        return@addSnapshotListener
                    }
                    val device = snap.toObject(ChildDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?: return@addSnapshotListener
                    serviceScope.launch {
                        handleLiveDeviceUpdate(familyId, uid, device)
                    }
                }
        }
    }

    private suspend fun handleLiveDeviceUpdate(familyId: String, uid: String, device: ChildDevice) {
        val dao = SafeNestDatabase.getInstance(applicationContext).supervisionDao()
        val cached = OfflinePolicyEntity(
            childUid = device.childUid.ifBlank { uid },
            familyId = familyId,
            parentUid = device.parentUid,
            childName = device.childName,
            locked = device.locked,
            encryptedLockReason = CryptoHelper.encrypt(device.lockReason),
            dailyLimitMinutes = device.dailyLimitMinutes,
            usedTodayMinutes = device.usedTodayMinutes,
            bedtimeEnabled = device.bedtimeEnabled,
            bedtimeStartHour = device.bedtimeStartHour.toInt(),
            bedtimeStartMinute = device.bedtimeStartMinute.toInt(),
            bedtimeEndHour = device.bedtimeEndHour.toInt(),
            bedtimeEndMinute = device.bedtimeEndMinute.toInt(),
            schoolModeEnabled = device.schoolModeEnabled,
            schoolStartHour = device.schoolStartHour.toInt(),
            schoolStartMinute = device.schoolStartMinute.toInt(),
            schoolEndHour = device.schoolEndHour.toInt(),
            schoolEndMinute = device.schoolEndMinute.toInt(),
            locationSharingEnabled = device.locationSharingEnabled,
            lastSyncedAtMillis = System.currentTimeMillis(),
        )
        dao.upsertPolicy(cached)

        val reason = device.effectiveLockReason
        val wasReason = lastLockReason
        val wasManual = lastManualLocked
        val isInitial = !firstSnapshotHandled
        firstSnapshotHandled = true
        lastLockReason = reason
        lastManualLocked = device.locked

        val nm = getSystemService(NotificationManager::class.java)
        val bannerBody = if (reason != null) {
            "Paused: $reason"
        } else {
            getString(R.string.notif_supervision_body)
        }
        nm?.notify(NOTIFICATION_ID, buildNotification(this, bannerBody))

        if (reason != null) {
            // Only notify/lock/pop overlay on real state transitions (not on telemetry updates
            // or initial service start, preventing surprise black-screen loops).
            val becamePaused = !isInitial && wasReason == null
            val manualJustLocked = !isInitial && device.locked && !wasManual
            if (becamePaused || manualJustLocked) {
                NotificationHelper.postAlert(
                    context = applicationContext,
                    title = "Phone Paused",
                    body = reason,
                    tagKey = "child_lock_state",
                    urgent = true,
                )
                if (!LockOverlayActivity.isSnoozed()) {
                    LockOverlayActivity.show(applicationContext, reason)
                }
                if (manualJustLocked) {
                    DevicePolicyHelper.lockDeviceIfAllowed(applicationContext)
                }
            }
        } else if (wasReason != null) {
            NotificationHelper.postAlert(
                context = applicationContext,
                title = "Phone Unlocked",
                body = "Your parent removed the pause.",
                tagKey = "child_lock_state",
                urgent = false,
            )
            LockOverlayActivity.dismiss(applicationContext)
        }
    }

    private fun cleanupListener() {
        policyListener?.remove()
        policyListener = null
        listeningKey = null
        firstSnapshotHandled = false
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
            NotificationHelper.ensureAlertsChannel(context)
            val intent = Intent(context, SupervisionService::class.java).apply {
                putExtra(EXTRA_STATUS_TEXT, statusBody)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Fallback notification update: ${e.message}")
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(context, statusBody))
            }
        }

        fun stop(context: Context) {
            LockOverlayActivity.dismiss(context)
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
            runCatching {
                context.startService(
                    Intent(context, SupervisionService::class.java).apply {
                        action = ACTION_STOP
                    }
                )
            }.onFailure {
                context.stopService(Intent(context, SupervisionService::class.java))
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            SupervisionService.createChannel(context)
            NotificationHelper.ensureAlertsChannel(context)
            SupervisionService.showOrUpdate(
                context,
                context.getString(R.string.notif_supervision_body),
            )
            Log.i("BootReceiver", "Device rebooted; SafeNest supervision service restarted.")
        }
    }
}
