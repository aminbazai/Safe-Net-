package com.example.ui.child

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.DevicePrefs
import com.example.data.model.ChildDevice
import com.example.data.remote.SafeNestRepository
import com.example.device.DevicePolicyHelper
import com.example.device.LocationTracker
import com.example.ui.components.ParentPinDialog
import com.example.ui.theme.SafeNestTheme
import com.example.ui.theme.StatusLocked
import com.example.ui.theme.StatusLockedContainer
import com.example.ui.theme.StatusSafe
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Visible full-screen pause screen displayed on the Child device when a parent lock,
 * bedtime window, School Mode, or daily limit is active. Listens directly to Firestore
 * so it closes immediately when the parent unlocks or approves +15m, and always allows
 * SOS, Ask +15m, or returning to SafeNest status/unpair without trapping the screen.
 */
class LockOverlayActivity : ComponentActivity() {
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_UNLOCKED) {
                finish()
            }
        }
    }

    private var reasonState = mutableStateOf("Paused by parent")
    private var manualLockedState = mutableStateOf(false)
    private var pinRequiredState = mutableStateOf(false)
    private var pinHashState = mutableStateOf<String?>(null)
    private var pinSaltState = mutableStateOf<String?>(null)
    private var liveListener: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        if (DevicePolicyHelper.isEmulator()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        enableEdgeToEdge()
        reasonState.value = intent?.getStringExtra(EXTRA_REASON).orEmpty().ifBlank { "Paused by parent" }

        val filter = IntentFilter(ACTION_UNLOCKED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(this, unlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        }

        setContent {
            SafeNestTheme {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()

                DisposableEffect(Unit) {
                    var registration: ListenerRegistration? = null
                    scope.launch {
                        val prefs = DevicePrefs(context)
                        val (localHash, localSalt) = prefs.getPinHashPair()
                        if (!localHash.isNullOrBlank() && !localSalt.isNullOrBlank()) {
                            pinHashState.value = localHash
                            pinSaltState.value = localSalt
                            pinRequiredState.value = true
                        }
                        if (FirebaseApp.getApps(context).isNotEmpty()) {
                            val uid = Firebase.auth.currentUser?.uid
                            val session = prefs.sessionFlow.first()
                            val familyId = session.familyId
                            if (!uid.isNullOrBlank() && !familyId.isNullOrBlank()) {
                                val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                                registration = db.collection("families").document(familyId)
                                    .collection("children").document(uid)
                                    .addSnapshotListener { snap, _ ->
                                        if (snap == null || !snap.exists()) {
                                            finish()
                                            return@addSnapshotListener
                                        }
                                        val dev = snap.toObject(
                                            ChildDevice::class.java,
                                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                                        )
                                        val liveReason = dev?.effectiveLockReason
                                        if (liveReason == null) {
                                            finish()
                                        } else {
                                            reasonState.value = liveReason
                                            manualLockedState.value = dev.locked
                                            if (dev.hasSyncedParentPin) {
                                                pinHashState.value = dev.parentPinHash
                                                pinSaltState.value = dev.parentPinSalt
                                                pinRequiredState.value = true
                                            }
                                        }
                                    }
                                liveListener = registration
                            }
                        }
                    }
                    onDispose {
                        registration?.remove()
                        liveListener = null
                    }
                }

                LockOverlayScreen(
                    reason = reasonState.value,
                    isManualLock = manualLockedState.value,
                    pinRequired = pinRequiredState.value,
                    verifyPin = { entered ->
                        val h = pinHashState.value
                        val s = pinSaltState.value
                        if (!h.isNullOrBlank() && !s.isNullOrBlank()) {
                            DevicePrefs.verifyPinHash(entered, h, s)
                        } else {
                            true
                        }
                    },
                    onRequestEnableAdmin = {
                        runCatching { startActivity(DevicePolicyHelper.buildEnableAdminIntent(this)) }
                    },
                    onOpenSafeNest = {
                        snoozeTemporarily()
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                        )
                        finish()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newReason = intent.getStringExtra(EXTRA_REASON)
        if (!newReason.isNullOrBlank()) {
            reasonState.value = newReason
        }
    }

    override fun onDestroy() {
        liveListener?.remove()
        liveListener = null
        runCatching { unregisterReceiver(unlockReceiver) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_UNLOCKED = "com.example.ACTION_SAFENEST_UNLOCKED"
        const val EXTRA_REASON = "extra_lock_reason"
        @Volatile
        private var snoozeUntilMillis: Long = 0L

        fun snoozeTemporarily(durationMillis: Long = 30_000L) {
            snoozeUntilMillis = System.currentTimeMillis() + durationMillis
        }

        fun isSnoozed(): Boolean = System.currentTimeMillis() < snoozeUntilMillis

        fun show(context: Context, reason: String) {
            val intent = Intent(context, LockOverlayActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                putExtra(EXTRA_REASON, reason)
            }
            runCatching { context.startActivity(intent) }
        }

        fun dismiss(context: Context) {
            snoozeUntilMillis = 0L
            val intent = Intent(ACTION_UNLOCKED).apply {
                setPackage(context.packageName)
            }
            context.sendBroadcast(intent)
        }
    }
}

@Composable
private fun LockOverlayScreen(
    reason: String,
    isManualLock: Boolean,
    pinRequired: Boolean,
    verifyPin: (String) -> Boolean,
    onRequestEnableAdmin: () -> Unit,
    onOpenSafeNest: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackOk by remember { mutableStateOf(true) }
    var isBusy by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var pinError by remember { mutableStateOf<String?>(null) }
    val adminActive = remember { DevicePolicyHelper.isAdminActive(context) }
    val requirePinToLeave = isManualLock && pinRequired

    // When Parent manually locks the phone with a PIN set, Back asks for the Parent PIN.
    BackHandler {
        if (requirePinToLeave) {
            pinError = null
            showPinDialog = true
        } else {
            onOpenSafeNest()
        }
    }

    Surface(
        color = StatusLockedContainer,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
        ) {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(2.dp, StatusLocked),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Phone paused",
                        tint = StatusLocked,
                        modifier = Modifier.size(52.dp),
                    )
                    Text(
                        text = "Phone Paused",
                        style = MaterialTheme.typography.headlineMedium,
                        color = StatusLocked,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "This screen closes automatically as soon as your parent unlocks or approves extra time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    if (feedback != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (feedbackOk) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = feedback.orEmpty(),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (feedbackOk) StatusSafe else MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            if (isBusy) return@OutlinedButton
                            isBusy = true
                            scope.launch {
                                if (FirebaseApp.getApps(context).isNotEmpty() && Firebase.auth.currentUser != null) {
                                    val session = DevicePrefs(context).sessionFlow.first()
                                    val familyId = session.familyId
                                    val parentUid = session.parentUid
                                    if (!familyId.isNullOrBlank() && !parentUid.isNullOrBlank()) {
                                        val repo = SafeNestRepository(
                                            FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                                        )
                                        val res = repo.createTimeRequest(
                                            familyId = familyId,
                                            parentUid = parentUid,
                                            childName = session.childName.orEmpty().ifBlank { "Child" },
                                            requestedMinutes = 15L,
                                            reason = "Asked from paused screen",
                                        )
                                        if (res.isSuccess) {
                                            feedbackOk = true
                                            feedback = "Sent +15 min request! Waiting for parent approval…"
                                        } else {
                                            feedbackOk = false
                                            feedback = "Could not send request. Check internet."
                                        }
                                    } else {
                                        feedbackOk = false
                                        feedback = "Waiting for parent connection."
                                    }
                                }
                                isBusy = false
                            }
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("lock_overlay_ask_time_button"),
                    ) {
                        Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ask Parent for +15m")
                    }

                    Button(
                        onClick = {
                            if (isBusy) return@Button
                            isBusy = true
                            scope.launch {
                                if (FirebaseApp.getApps(context).isNotEmpty() && Firebase.auth.currentUser != null) {
                                    val session = DevicePrefs(context).sessionFlow.first()
                                    val familyId = session.familyId
                                    val parentUid = session.parentUid
                                    if (!familyId.isNullOrBlank() && !parentUid.isNullOrBlank()) {
                                        val fix = if (LocationTracker.hasLocationPermission(context)) {
                                            LocationTracker.fetchCurrentLocation(context)
                                        } else null
                                        val repo = SafeNestRepository(
                                            FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                                        )
                                        val res = repo.sendSosAlert(
                                            familyId = familyId,
                                            parentUid = parentUid,
                                            childName = session.childName.orEmpty().ifBlank { "Child" },
                                            latitude = fix?.latitude,
                                            longitude = fix?.longitude,
                                            label = fix?.label,
                                        )
                                        if (res.isSuccess) {
                                            feedbackOk = true
                                            feedback = "SOS emergency alert sent to your parent!"
                                        } else {
                                            feedbackOk = false
                                            feedback = "Could not send SOS. Please call directly."
                                        }
                                    }
                                }
                                isBusy = false
                            }
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusLocked),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("lock_overlay_sos_button"),
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("SOS Emergency Alert", fontWeight = FontWeight.Bold)
                    }

                    TextButton(
                        onClick = {
                            if (requirePinToLeave) {
                                pinError = null
                                showPinDialog = true
                            } else {
                                onOpenSafeNest()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("lock_overlay_back_button"),
                    ) {
                        Icon(
                            imageVector = if (requirePinToLeave) Icons.Filled.Lock else Icons.Filled.Home,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (requirePinToLeave) "Parent Unlock (PIN)" else "Open SafeNest Status")
                    }

                    if (!adminActive) {
                        TextButton(
                            onClick = onRequestEnableAdmin,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lock_overlay_enable_admin_button"),
                        ) {
                            Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Enable Device Admin Lock (Optional)")
                        }
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        ParentPinDialog(
            title = "Parent Unlock PIN",
            prompt = "Enter your 4-digit Parent Security PIN to open SafeNest settings.",
            confirmLabel = "Unlock",
            cancelLabel = "Cancel",
            errorText = pinError,
            onDismiss = {
                showPinDialog = false
                pinError = null
            },
            onSubmit = { entered ->
                if (verifyPin(entered)) {
                    showPinDialog = false
                    pinError = null
                    onOpenSafeNest()
                } else {
                    pinError = "Incorrect Parent PIN."
                }
            },
        )
    }
}
