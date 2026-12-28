package com.example.ui.child

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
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
import androidx.compose.runtime.Composable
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
import com.example.R
import com.example.data.local.DevicePrefs
import com.example.data.remote.SafeNestRepository
import com.example.device.DevicePolicyHelper
import com.example.device.LocationTracker
import com.example.ui.theme.SafeNestTheme
import com.example.ui.theme.StatusLocked
import com.example.ui.theme.StatusLockedContainer
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Visible full-screen pause screen displayed on the Child device when a parent lock,
 * bedtime window, School Mode, or daily limit is active. Always shows SafeNest branding,
 * the clear reason, an SOS button, and an "Ask +15m" button. Closes automatically when
 * the parent unlocks the device.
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        reasonState.value = intent?.getStringExtra(EXTRA_REASON).orEmpty().ifBlank { "Paused by parent" }

        val filter = IntentFilter(ACTION_UNLOCKED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(this, unlockReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        setContent {
            SafeNestTheme {
                LockOverlayScreen(
                    reason = reasonState.value,
                    onRequestEnableAdmin = {
                        runCatching { startActivity(DevicePolicyHelper.buildEnableAdminIntent(this)) }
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
        runCatching { unregisterReceiver(unlockReceiver) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_UNLOCKED = "com.example.ACTION_SAFENEST_UNLOCKED"
        const val EXTRA_REASON = "extra_lock_reason"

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
    onRequestEnableAdmin: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    val adminActive = remember { DevicePolicyHelper.isAdminActive(context) }

    // Keep child on the transparent pause screen until the parent unlocks it
    BackHandler { }

    Surface(
        color = StatusLockedContainer,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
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
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Phone paused",
                        tint = StatusLocked,
                        modifier = Modifier.size(56.dp),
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
                        text = "SafeNest Supervision is visible and active. Ask your parent to unlock from their dashboard when ready.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    if (!adminActive) {
                        OutlinedButton(
                            onClick = onRequestEnableAdmin,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("lock_overlay_enable_admin_button"),
                        ) {
                            Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Enable Device Admin Lock")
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
                                        feedback = if (res.isSuccess) "Sent +15 min request to your parent."
                                        else "Could not send request right now."
                                    } else {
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
                                        feedback = if (res.isSuccess) "SOS emergency alert sent to parent!"
                                        else "Could not send SOS. Please call directly."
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

                    feedback?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
