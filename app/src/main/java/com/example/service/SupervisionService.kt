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
import com.example.data.model.BedtimeHelper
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
 * child phone stating that SafeNest family supervision is active. Also maintains a live
 * Firestore policy listener and screen-unlock receiver so parent locks, bedtime, School Mode,
 * and daily limits keep enforcing even when the SafeNest UI is in the background or offline.
 */
class SupervisionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var policyListener: ListenerRegistration? = null
    private var listeningKey: String? = null
    private var screenReceiverRegistered = false
    private var lastLockReason: String? = null
    private var lastLockTimestampMillis: Long = 0L

    private val screenUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_USER_PRESENT || action == Intent.ACTION_SCREEN_ON) {
                serviceScope.launch {
                    enforceCachedPolicyFromRoom(triggerHardwareLock = action == Intent.ACTION_USER_PRESENT)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        NotificationHelper.ensureAlertsChannel(this)
        registerScreenReceiver()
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
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenUnlockReceiver) }
            screenReceiverRegistered = false
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasLoc = LocationTracker.hasLocationPermission(this)
                val type = if (hasLoc && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    0
                }
                if (type != 0) {
                    startForeground(NOTIFICATION_ID, notification, type)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Foreground start fallback to ongoing notification: ${e.message}")
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenUnlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenUnlockReceiver, filter)
            }
            screenReceiverRegistered = true
        }.onFailure {
            Log.w(TAG, "Could not register screen receiver: ${it.message}")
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
        lastLockReason = reason

        val nm = getSystemService(NotificationManager::class.java)
        val bannerBody = if (reason != null) {
            "Paused: $reason"
        } else {
            getString(R.string.notif_supervision_body)
        }
        nm?.notify(NOTIFICATION_ID, buildNotification(this, bannerBody))

        if (reason != null) {
            val transitionedToLocked = wasReason == null
            if (transitionedToLocked) {
                NotificationHelper.postAlert(
                    context = applicationContext,
                    title = "Phone Paused",
                    body = reason,
                    tagKey = "child_lock_state",
                    urgent = true,
                )
                DevicePolicyHelper.lockDeviceIfAllowed(applicationContext)
                lastLockTimestampMillis = System.currentTimeMillis()
            }
            LockOverlayActivity.show(applicationContext, reason)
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

    private suspend fun enforceCachedPolicyFromRoom(triggerHardwareLock: Boolean) {
        if (FirebaseApp.getApps(this).isEmpty()) return
        val uid = Firebase.auth.currentUser?.uid ?: return
        val dao = SafeNestDatabase.getInstance(applicationContext).supervisionDao()
        val cached = dao.getPolicy(uid) ?: return
        val decryptedReason = CryptoHelper.decrypt(cached.encryptedLockReason)
        val reason = when {
            cached.locked -> decryptedReason.ifBlank { "Paused by parent" }
            BedtimeHelper.isNowInBedtime(
                cached.bedtimeEnabled,
                cached.bedtimeStartHour,
                cached.bedtimeStartMinute,
                cached.bedtimeEndHour,
                cached.bedtimeEndMinute,
            ) -> "Bedtime schedule (${BedtimeHelper.formatWindow(cached.bedtimeStartHour, cached.bedtimeStartMinute, cached.bedtimeEndHour, cached.bedtimeEndMinute)})"
            BedtimeHelper.isNowInBedtime(
                cached.schoolModeEnabled,
                cached.schoolStartHour,
                cached.schoolStartMinute,
                cached.schoolEndHour,
                cached.schoolEndMinute,
            ) -> "School Mode (${BedtimeHelper.formatWindow(cached.schoolStartHour, cached.schoolStartMinute, cached.schoolEndHour, cached.schoolEndMinute)})"
            cached.dailyLimitMinutes > 0L && cached.usedTodayMinutes >= cached.dailyLimitMinutes ->
                "Daily screen-time limit reached (${cached.dailyLimitMinutes} min)"
            else -> null
        }

        if (reason != null) {
            LockOverlayActivity.show(applicationContext, reason)
            val now = System.currentTimeMillis()
            if (triggerHardwareLock && now - lastLockTimestampMillis > 10_000L) {
                if (DevicePolicyHelper.lockDeviceIfAllowed(applicationContext)) {
                    lastLockTimestampMillis = now
                }
            }
        }
    }

    private fun cleanupListener() {
        policyListener?.remove()
        policyListener = null
        listeningKey = null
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
