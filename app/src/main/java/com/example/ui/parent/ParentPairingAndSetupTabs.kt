package com.example.ui.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.PairingStatus
import com.example.device.NotificationHelper
import com.example.device.QrCodeUtils
import com.example.ui.auth.copyText
import com.example.ui.auth.readApkSigningFingerprint
import com.example.ui.components.ParentPinDialog
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.SafeNestStrings
import com.example.ui.admin.DeveloperCreditCard
import com.example.ui.theme.StatusSafe
import com.example.ui.theme.StatusSafeContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@Composable
fun ParentPairingTab(
    state: ParentUiState,
    onGenerateCode: (String) -> Unit,
    onCancelCode: (String) -> Unit,
) {
    var childName by remember { mutableStateOf("") }
    val active = state.activeQrCode
    val qrBitmap = remember(active?.code) {
        active?.let { QrCodeUtils.generateQrBitmap(QrCodeUtils.buildQrPayload(it.code), 512) }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(22.dp),
                ) {
                    SectionHeader(
                        title = "One-Time QR Pairing",
                        subtitle = "Single-use token · expires in 15 minutes · atomic Firestore redemption",
                    )
                    Spacer(Modifier.height(16.dp))

                    if (active != null && qrBitmap != null) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.padding(4.dp),
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "One-time pairing QR code for ${active.childName}",
                                modifier = Modifier
                                    .size(220.dp)
                                    .padding(14.dp),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Backup code (if camera is unavailable)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = QrCodeUtils.formatDisplayCode(active.code),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        val minsLeft = ((active.expiresAtMillis - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
                        Text(
                            text = "For ${active.childName} · expires in ~$minsLeft min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { onCancelCode(active.code) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cancel Code")
                        }
                    } else {
                        OutlinedTextField(
                            value = childName,
                            onValueChange = { childName = it.take(40) },
                            label = { Text("Child's name or device label") },
                            placeholder = { Text("e.g. Sam's Phone") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pairing_child_name_input"),
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { onGenerateCode(childName.ifBlank { "Child Phone" }) },
                            enabled = !state.isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("generate_qr_button"),
                        ) {
                            Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Create One-Time QR Code")
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Pairing History",
                subtitle = "Each code works once and cannot be reused",
            )
        }

        items(state.pairingCodes, key = { it.code }) { item ->
            val st = PairingStatus.safeParse(item.status)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(14.dp),
                ) {
                    Column {
                        Text(item.childName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = QrCodeUtils.formatDisplayCode(item.code),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(
                        label = st.name,
                        containerColor = when (st) {
                            PairingStatus.REDEEMED -> StatusSafeContainer
                            PairingStatus.PENDING -> StatusWarningContainer
                            PairingStatus.EXPIRED -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = when (st) {
                            PairingStatus.REDEEMED -> StatusSafe
                            PairingStatus.PENDING -> StatusWarning
                            PairingStatus.EXPIRED -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

private data class RoadmapStep(
    val title: String,
    val status: String,
    val done: Boolean,
    val notes: String,
)

@Composable
fun ParentRoadmapTab(
    strings: SafeNestStrings = AppStrings.english,
    languageCode: String = "en",
    hasParentPin: Boolean = false,
    onLanguageChange: (String) -> Unit = {},
    onSetPin: (String?) -> Unit = {},
    onOpenDeveloperAdmin: () -> Unit = {},
) {
    val context = LocalContext.current
    val currentEmail = remember { Firebase.auth.currentUser?.email }
    var showPinDialog by remember { mutableStateOf(false) }
    var notifGranted by remember { mutableStateOf(NotificationHelper.hasNotificationPermission(context)) }
    val sha1 = remember(context) { readApkSigningFingerprint(context, "SHA-1") }
    val sha256 = remember(context) { readApkSigningFingerprint(context, "SHA-256") }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
    }

    val steps = remember {
        listOf(
            RoadmapStep(
                "Phase 1: Auth, One-Time QR Pairing & Sync",
                "Active now",
                true,
                "Google Sign-In via Credential Manager, single-use expiring QR codes, atomic Firestore redemption, and encrypted local offline cache (Room + Android Keystore AES-256-GCM).",
            ),
            RoadmapStep(
                "Phase 1: Lock, Limits, Bedtime & School Mode",
                "Active now",
                true,
                "Real background SupervisionService listener + Device Admin lockNow() + full-screen Pause overlay with SOS and Ask +15m buttons, active online & offline.",
            ),
            RoadmapStep(
                "Phase 1: Location, Safe Zones, Maps & 30-Day Cleanup",
                "Active now",
                true,
                "Real GPS check-ins, Google Maps deep-link button, geofence enter/exit alerts, offline queue sync, SOS emergency button, and automatic 30-day history pruning.",
            ),
            RoadmapStep(
                "Phase 2: UsageStats, Per-App Limits & Auto-Sync",
                "Active now",
                true,
                "Grant Usage Access on Child phone to sync installed apps, 7-day weekly bar chart, per-app daily limits (15m/30m/60m/120m), and 15-min WorkManager background sync.",
            ),
            RoadmapStep(
                "Phase 3: Device Owner & Password Reset",
                "Active (optional ADB)",
                true,
                "Built with DevicePolicyManager.resetPasswordWithToken (API 26+) and Keystore AES-256-GCM escrow. Provision on a fresh child phone if you want remote lock password reset and hard app blocking.",
            ),
            RoadmapStep(
                "Phase 4: Real-Time Safety Alerts & Notifications",
                "Active on device",
                true,
                "High-priority local notifications are live for SOS emergencies, safe-zone enter/exit, lock/unlock updates, extra-time requests, and screen-view requests. Optional: add FCM Cloud Functions later to wake sleeping phones remotely.",
            ),
            RoadmapStep(
                "Phase 5: Consented Live Screen View",
                "Consent active",
                true,
                "Explicit per-session Accept/Decline handshake and real Android MediaProjection prompt work live between Parent and Child phones. Live remote video relay requires your own STUN/TURN server.",
            ),
            RoadmapStep(
                "Phase 6: Release Signing & SHA-1 Keystore",
                "Ready (see card below)",
                true,
                "Live APK SHA-1 and SHA-256 are shown below with one-tap Copy buttons. GitHub Actions caches the debug keystore so future builds keep the same fingerprint.",
            ),
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text(strings.languageTitle, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = strings.languageSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = languageCode == "en",
                            onClick = { onLanguageChange("en") },
                            label = { Text("English") },
                            modifier = Modifier.testTag("lang_chip_en"),
                        )
                        FilterChip(
                            selected = languageCode == "ur",
                            onClick = { onLanguageChange("ur") },
                            label = { Text("اردو (Urdu)") },
                            modifier = Modifier.testTag("lang_chip_ur"),
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = if (hasParentPin) StatusSafe else StatusWarning,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.parentPinTitle, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = strings.parentPinSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            label = if (hasParentPin) "On" else "Off",
                            containerColor = if (hasParentPin) StatusSafeContainer else StatusWarningContainer,
                            contentColor = if (hasParentPin) StatusSafe else StatusWarning,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { showPinDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("parent_set_pin_button"),
                        ) {
                            Text(if (hasParentPin) strings.changePin else strings.setPin)
                        }
                        if (hasParentPin) {
                            TextButton(
                                onClick = { onSetPin(null) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("parent_remove_pin_button"),
                            ) {
                                Text(strings.removePin, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = if (notifGranted) StatusSafe else MaterialTheme.colorScheme.primary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Real-Time Safety Alerts", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Get high-priority alerts for SOS, safe zones, extra-time requests, and screen-view replies.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            label = if (notifGranted) "Ready" else "Enable",
                            containerColor = if (notifGranted) StatusSafeContainer else MaterialTheme.colorScheme.primaryContainer,
                            contentColor = if (notifGranted) StatusSafe else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Button(
                                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("setup_enable_notif_button"),
                            ) {
                                Text("Enable Alerts")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    NotificationHelper.postAlert(
                                        context = context,
                                        title = "SafeNest Alerts Active",
                                        body = "Real-time SOS, safe-zone, and lock alerts are working on this phone.",
                                        tagKey = "setup_test_alert",
                                        urgent = true,
                                    )
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("setup_test_notif_button"),
                        ) {
                            Text("Send Test Alert")
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Fingerprint,
                            contentDescription = null,
                            tint = StatusSafe,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Signing Fingerprints", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Keep these registered in Firebase Console for Google Sign-In.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            label = "Live",
                            containerColor = StatusSafeContainer,
                            contentColor = StatusSafe,
                        )
                    }
                    Text(
                        text = "SHA-1: $sha1",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "SHA-256: $sha256",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { copyText(context, "SHA-1", sha1) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("setup_copy_sha1_button"),
                        ) { Text("Copy SHA-1") }
                        OutlinedButton(
                            onClick = { copyText(context, "SHA-256", sha256) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("setup_copy_sha256_button"),
                        ) { Text("Copy SHA-256") }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Feature Status Overview",
                subtitle = "Live capabilities active in this SafeNest build",
            )
        }
        items(steps) { step ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Icon(
                        imageVector = if (step.done) Icons.Filled.CheckCircle else Icons.Filled.Schedule,
                        contentDescription = step.status,
                        tint = if (step.done) StatusSafe else StatusWarning,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(step.title, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        StatusPill(
                            label = step.status,
                            containerColor = if (step.done) StatusSafeContainer else StatusWarningContainer,
                            contentColor = if (step.done) StatusSafe else StatusWarning,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = step.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("30-Day Server TTL Setup (Optional)", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Every locationHistory and alerts document stores expiresAtMillis (+30 days). SafeNest purges expired items automatically on sync, and you can also enable a Firestore TTL policy in the Firebase Console for background server deletion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        item {
            DeveloperCreditCard(
                currentEmail = currentEmail,
                onOpenAdminPanel = onOpenDeveloperAdmin,
            )
        }
    }

    if (showPinDialog) {
        ParentPinDialog(
            title = if (hasParentPin) strings.changePin else strings.setPin,
            prompt = strings.createPinPrompt,
            confirmLabel = strings.confirm,
            cancelLabel = strings.cancel,
            onDismiss = { showPinDialog = false },
            onSubmit = { pin ->
                showPinDialog = false
                onSetPin(pin)
            },
        )
    }
}
