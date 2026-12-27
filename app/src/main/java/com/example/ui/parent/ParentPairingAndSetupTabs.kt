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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.PairingStatus
import com.example.device.QrCodeUtils
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.StatusSafe
import com.example.ui.theme.StatusSafeContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer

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
fun ParentRoadmapTab() {
    val steps = remember {
        listOf(
            RoadmapStep(
                "Phase 1: Auth, One-Time QR Pairing & Sync",
                "Active now",
                true,
                "Google Sign-In via Credential Manager, single-use expiring QR codes, atomic Firestore redemption, and encrypted local offline cache (Room + Android Keystore AES-256-GCM).",
            ),
            RoadmapStep(
                "Phase 1: Lock, Daily Limits & Bedtime",
                "Active now",
                true,
                "Parent pause/lock, Device Admin lockNow(), daily screen-time budget, bedtime schedule enforced offline, and permanent visible supervision notification.",
            ),
            RoadmapStep(
                "Phase 1: Location, Safe Zones & 30-Day Cleanup",
                "Active now",
                true,
                "Real GPS check-ins via FusedLocationProviderClient, geofence enter/exit alerts, offline queue sync, and automatic 30-day history pruning.",
            ),
            RoadmapStep(
                "Phase 2: UsageStatsManager & App Blocking",
                "Active now",
                true,
                "Grant Usage Access on the child phone to sync installed apps and daily screen-time minutes. Toggle Block/Allow per app on the Apps tab (suspends apps automatically when Device Owner is provisioned).",
            ),
            RoadmapStep(
                "Phase 3: Device Owner & Password Reset",
                "Active (needs ADB owner)",
                true,
                "Built with DevicePolicyManager.resetPasswordWithToken (API 26+) and Android Keystore AES-256-GCM token escrow. Provision on a factory-reset child phone without accounts: adb shell dpm set-device-owner com.aistudio.safenest.kqvmtz/com.example.device.SafeNestDeviceAdminReceiver",
            ),
            RoadmapStep(
                "Phase 4: Push Alerts (FCM) & 2-Step Verification",
                "Manual console setup",
                false,
                "Enable Firebase Cloud Messaging in Firebase Console to wake locked child phones instantly and add Cloud Functions for high-priority pushes. Turn on 2-Step Verification on your parent Google Account (or Firebase Identity Platform MFA).",
            ),
            RoadmapStep(
                "Phase 5: Live Screen View (MediaProjection + WebRTC)",
                "Next feature step",
                false,
                "Requires an explicit child consent prompt before every session, Firestore SDP/ICE signaling, and your STUN/TURN server (e.g. coturn) credentials in Secrets.",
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
            SectionHeader(
                title = "Setup & Feature Roadmap",
                subtitle = "Start with pairing, lock & location — add advanced controls step by step",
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
    }
}
