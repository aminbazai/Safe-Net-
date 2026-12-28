package com.example.ui.admin

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.device.AppUsageHelper
import com.example.device.DevicePolicyHelper
import com.example.device.LocationTracker
import com.example.device.NetworkMonitor
import com.example.device.NotificationHelper
import com.example.ui.auth.copyText
import com.example.ui.auth.readApkSigningFingerprint
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.StatusLocked
import com.example.ui.theme.StatusLockedContainer
import com.example.ui.theme.StatusSafe
import com.example.ui.theme.StatusSafeContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

const val DEVELOPER_NAME = "Muhammad Amin Khan"
const val DEVELOPER_EMAIL = "aminbazai118@gmail.com"

fun isDeveloperAccount(email: String?): Boolean =
    email?.trim()?.equals(DEVELOPER_EMAIL, ignoreCase = true) == true

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperAdminScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val currentUser = remember { Firebase.auth.currentUser }
    val authorized = remember(currentUser?.email) { isDeveloperAccount(currentUser?.email) }
    var refreshTick by remember { mutableIntStateOf(0) }

    BackHandler { onBack() }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("dev_admin_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Developer Admin Panel", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Restricted to $DEVELOPER_EMAIL",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (authorized) {
                        IconButton(
                            onClick = { refreshTick++ },
                            modifier = Modifier.testTag("dev_admin_refresh_button"),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh diagnostics")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!authorized) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                        .testTag("dev_admin_denied_screen"),
                ) {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = StatusLockedContainer),
                        border = BorderStroke(1.5.dp, StatusLocked),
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
                                contentDescription = "Access denied",
                                tint = StatusLocked,
                                modifier = Modifier.size(44.dp),
                            )
                            Text(
                                text = "Developer Access Required",
                                style = MaterialTheme.typography.headlineSmall,
                                color = StatusLocked,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "This admin panel is locked exclusively to $DEVELOPER_NAME ($DEVELOPER_EMAIL).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Button(
                                onClick = onBack,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                Text("Go Back")
                            }
                        }
                    }
                }
                return@Box
            }

            val isOnline = remember(refreshTick) { NetworkMonitor(context).isCurrentlyOnline() }
            val adminActive = remember(refreshTick) { DevicePolicyHelper.isAdminActive(context) }
            val deviceOwner = remember(refreshTick) { DevicePolicyHelper.isDeviceOwner(context) }
            val resetReady = remember(refreshTick) { DevicePolicyHelper.isResetPasswordTokenReady(context) }
            val usageAccess = remember(refreshTick) { AppUsageHelper.hasUsageStatsPermission(context) }
            val locationPerm = remember(refreshTick) { LocationTracker.hasLocationPermission(context) }
            val notifPerm = remember(refreshTick) { NotificationHelper.hasNotificationPermission(context) }
            val isEmu = remember(refreshTick) { DevicePolicyHelper.isEmulator() }
            val sha1 = remember(context) { readApkSigningFingerprint(context, "SHA-1") }
            val sha256 = remember(context) { readApkSigningFingerprint(context, "SHA-256") }
            val dbId = remember(context) { context.getString(R.string.firestore_database_id) }

            val report = remember(refreshTick, isOnline, adminActive, deviceOwner, resetReady, usageAccess, locationPerm, notifPerm) {
                buildString {
                    appendLine("SafeNest Diagnostic Report")
                    appendLine("Developer: $DEVELOPER_NAME ($DEVELOPER_EMAIL)")
                    appendLine("Package: ${BuildConfig.APPLICATION_ID}")
                    appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
                    appendLine("Runtime: ${if (isEmu) "Emulator" else "Physical Device"}")
                    appendLine("Network: ${if (isOnline) "ONLINE" else "OFFLINE"}")
                    appendLine("Firestore DB: $dbId")
                    appendLine("Auth Email: ${currentUser?.email.orEmpty()}")
                    appendLine("Device Admin: $adminActive | Device Owner: $deviceOwner | Reset Token: $resetReady")
                    appendLine("Usage Access: $usageAccess | Location: $locationPerm | Notifications: $notifPerm")
                    appendLine("SHA-1: $sha1")
                    appendLine("SHA-256: $sha256")
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .testTag("dev_admin_authorized_list"),
            ) {
                // Developer Identity Hero
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(20.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = "Verified Developer",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = DEVELOPER_NAME,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = DEVELOPER_EMAIL,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                                Spacer(Modifier.height(6.dp))
                                StatusPill(
                                    label = "Verified Developer Admin",
                                    containerColor = StatusSafeContainer,
                                    contentColor = StatusSafe,
                                    icon = Icons.Filled.CheckCircle,
                                )
                            }
                        }
                    }
                }

                // Build & Cloud Diagnostics
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(18.dp),
                        ) {
                            SectionHeader(
                                title = "Build & Cloud Diagnostics",
                                subtitle = "Live telemetry for this installation",
                            )
                            DiagRow("Package ID", BuildConfig.APPLICATION_ID)
                            DiagRow("Version", "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
                            DiagRow("Device", "${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT}")
                            DiagRow("Environment", if (isEmu) "Emulator Preview" else "Physical Phone")
                            DiagRow("Connectivity", if (isOnline) "Online (Auto-Sync Live)" else "Offline (Local Cache)")
                            DiagRow("Firestore DB", dbId.take(28) + if (dbId.length > 28) "…" else "")
                            DiagRow("Signed-in UID", currentUser?.uid?.take(18).orEmpty() + "…")
                        }
                    }
                }

                // Supervision Policy Health
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(18.dp),
                        ) {
                            SectionHeader(
                                title = "Device Policy & Permission Health",
                                subtitle = "Checks active protections on this handset",
                                trailing = {
                                    Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                },
                            )
                            HealthBadgeRow("Device Admin (Screen Lock)", adminActive)
                            HealthBadgeRow("Device Owner (Hard App Block / Reset)", deviceOwner)
                            HealthBadgeRow("Escrowed Reset Password Token", resetReady)
                            HealthBadgeRow("Usage Access (App Usage Tracking)", usageAccess)
                            HealthBadgeRow("Location Permission (GPS & Safe Zones)", locationPerm)
                            HealthBadgeRow("Notifications (Alerts & Status Banner)", notifPerm)
                        }
                    }
                }

                // Signing Fingerprints
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(18.dp),
                        ) {
                            SectionHeader(
                                title = "Signing Fingerprints",
                                subtitle = "Must match Firebase Console for Google Sign-In",
                                trailing = {
                                    Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = StatusSafe)
                                },
                            )
                            Text("SHA-1: $sha1", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("SHA-256: $sha256", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { copyText(context, "SHA-1", sha1) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) { Text("Copy SHA-1") }
                                OutlinedButton(
                                    onClick = { copyText(context, "SHA-256", sha256) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) { Text("Copy SHA-256") }
                            }
                        }
                    }
                }

                // Quick Developer Actions
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(18.dp),
                        ) {
                            SectionHeader(
                                title = "Admin Tools",
                                subtitle = "Quick diagnostics and alert verification",
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { copyText(context, "Diagnostic Report", report) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("dev_admin_copy_report_button"),
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy Report")
                                }
                                OutlinedButton(
                                    onClick = {
                                        NotificationHelper.postAlert(
                                            context = context,
                                            title = "SafeNest Developer Test",
                                            body = "Admin diagnostic alert triggered by $DEVELOPER_NAME.",
                                            tagKey = "dev_admin_test",
                                            urgent = true,
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("dev_admin_test_notif_button"),
                                ) {
                                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Test Alert")
                                }
                            }
                        }
                    }
                }

                // Zero-Trust Privacy Guarantee
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(16.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Zero-Trust Family Privacy: Even in Developer Admin mode, SafeNest strictly isolates every family's private child records in Firestore. Other families' locations, rules, and PINs remain private and inaccessible.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun HealthBadgeRow(label: String, ok: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = if (ok) "Active" else "Needs setup",
                tint = if (ok) StatusSafe else StatusWarning,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
        StatusPill(
            label = if (ok) "Active" else "Off",
            containerColor = if (ok) StatusSafeContainer else StatusWarningContainer,
            contentColor = if (ok) StatusSafe else StatusWarning,
        )
    }
}

@Composable
fun DeveloperCreditCard(
    currentEmail: String?,
    onOpenAdminPanel: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val canAccessAdmin = isDeveloperAccount(currentEmail)
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = "Developer",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Developer: $DEVELOPER_NAME",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = DEVELOPER_EMAIL,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canAccessAdmin) {
                    StatusPill(
                        label = "Admin",
                        containerColor = StatusSafeContainer,
                        contentColor = StatusSafe,
                    )
                }
            }
            if (canAccessAdmin && onOpenAdminPanel != null) {
                Button(
                    onClick = onOpenAdminPanel,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_developer_admin_button"),
                ) {
                    Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open Developer Admin Panel")
                }
            }
        }
    }
}
