package com.example.ui.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Password
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.AppRule
import com.example.data.model.BedtimeHelper
import com.example.data.model.ChildDevice
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.SafeNestStrings
import com.example.ui.theme.StatusLocked
import com.example.ui.theme.StatusLockedContainer
import com.example.ui.theme.StatusSafe
import com.example.ui.theme.StatusSafeContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer

@Composable
fun ParentAppsTab(
    state: ParentUiState,
    strings: SafeNestStrings = AppStrings.english,
    onSelectChild: (String) -> Unit,
    onToggleAppBlocked: (ChildDevice, AppRule, Boolean) -> Unit,
    onQuickBlockApp: (ChildDevice, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    onSetAppDailyLimit: (ChildDevice, AppRule, Long) -> Unit = { _, _, _ -> },
    onRequestPasswordReset: (ChildDevice, String) -> Unit,
) {
    val child = state.selectedChild
    var showResetDialog by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
    ) {
        if (child == null) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Pair a child phone first to view installed apps, usage time, and password reset controls.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
            return@LazyColumn
        }

        if (state.children.size > 1) {
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    state.children.forEach { c ->
                        FilterChip(
                            selected = child.childUid == c.childUid,
                            onClick = { onSelectChild(c.childUid) },
                            label = { Text(c.childName) },
                        )
                    }
                }
            }
        }

        // Device Owner Password Reset Card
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
                        title = "Screen Lock Password Reset",
                        subtitle = "Uses Device Owner resetPasswordWithToken (API 26+)",
                        trailing = {
                            StatusPill(
                                label = if (child.resetTokenReady) "Token ready" else "Optional ADB",
                                containerColor = if (child.resetTokenReady) StatusSafeContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (child.resetTokenReady) StatusSafe else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    Text(
                        text = if (child.resetTokenReady) {
                            "${child.childName}'s phone has an active Device Owner reset token. Queue a temporary passcode below; it clears from the cloud immediately after applying."
                        } else {
                            "To activate password reset and hard app blocking, provision SafeNest as Device Owner on a fresh child phone via ADB (see Roadmap tab)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { showResetDialog = true },
                        enabled = !state.isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("parent_reset_password_button"),
                    ) {
                        Icon(Icons.Filled.Password, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Reset Lock Password")
                    }
                    state.securityActions.firstOrNull()?.let { latest ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Last request: ${latest.status} · ${formatRelativeTimestamp(latest.updatedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Text(
                                    text = latest.resultNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Block Popular Apps (works even before UsageStats sync)
        item {
            val popularApps = remember {
                listOf(
                    "com.zhiliaoapp.musically" to "TikTok",
                    "com.google.android.youtube" to "YouTube",
                    "com.tencent.ig" to "PUBG Mobile",
                    "com.dts.freefireth" to "Free Fire",
                    "com.instagram.android" to "Instagram",
                    "com.snapchat.android" to "Snapchat",
                    "com.roblox.client" to "Roblox",
                )
            }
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
                        title = "Quick Block Popular Apps",
                        subtitle = "Tap to block or allow immediately across Wi-Fi & mobile data",
                        trailing = {
                            Icon(Icons.Filled.Block, contentDescription = null, tint = StatusLocked)
                        },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        popularApps.forEach { (pkg, label) ->
                            val existing = state.appRules.firstOrNull { it.packageName == pkg }
                            val isBlocked = existing?.blocked == true
                            FilterChip(
                                selected = isBlocked,
                                onClick = { onQuickBlockApp(child, pkg, label, !isBlocked) },
                                label = { Text(if (isBlocked) "Blocked: $label" else label) },
                                leadingIcon = if (isBlocked) {
                                    { Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(16.dp), tint = StatusLocked) }
                                } else null,
                                modifier = Modifier.testTag("quick_block_${AppRule.toSafeDocId(pkg)}"),
                            )
                        }
                    }
                    Text(
                        text = "Tip: Blocked apps sync instantly to ${child.childName}'s phone. For hard OS-level app suspension, enable Device Owner mode.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "Installed Apps & Usage Today",
                subtitle = "${state.appRules.size} apps synced · ${state.appRules.count { it.blocked }} blocked",
                trailing = {
                    Icon(Icons.Filled.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
            )
        }

        if (state.appRules.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No apps synced yet. On the Child phone, grant Usage Access and tap 'Sync Usage & Apps' to populate today's usage times.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        } else {
            items(state.appRules, key = { it.id.ifBlank { it.packageName } }) { rule ->
                val isOverLimit = rule.isLimitReached
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (rule.blocked || isOverLimit) StatusLockedContainer.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.surface,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (rule.blocked || isOverLimit) Icons.Filled.Block else Icons.Filled.CheckCircle,
                                contentDescription = if (rule.blocked) "Blocked" else "Allowed",
                                tint = if (rule.blocked || isOverLimit) StatusLocked else StatusSafe,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(rule.appLabel, style = MaterialTheme.typography.titleSmall)
                                    if (isOverLimit) {
                                        StatusPill(
                                            label = strings.limitReachedBadge,
                                            containerColor = StatusLockedContainer,
                                            contentColor = StatusLocked,
                                        )
                                    }
                                }
                                Text(
                                    text = "${BedtimeHelper.formatDuration(rule.usageMinutesToday)} today · ${rule.packageName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = rule.blocked,
                                onCheckedChange = { shouldBlock -> onToggleAppBlocked(child, rule, shouldBlock) },
                                modifier = Modifier.testTag("app_block_switch_${AppRule.toSafeDocId(rule.packageName)}"),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = "${strings.perAppLimit}:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            listOf(0L, 15L, 30L, 60L, 120L).forEach { limit ->
                                val chipLabel = if (limit == 0L) strings.limitOff else "${limit}m"
                                FilterChip(
                                    selected = rule.dailyLimitMinutes == limit,
                                    onClick = { onSetAppDailyLimit(child, rule, limit) },
                                    label = { Text(chipLabel) },
                                    modifier = Modifier.testTag("app_limit_chip_${AppRule.toSafeDocId(rule.packageName)}_$limit"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResetDialog && child != null) {
        ResetPasswordDialog(
            childName = child.childName,
            onDismiss = { showResetDialog = false },
            onConfirm = { newPin ->
                showResetDialog = false
                onRequestPasswordReset(child, newPin)
            },
        )
    }
}

@Composable
private fun ResetPasswordDialog(
    childName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var passcode by remember { mutableStateOf("") }
    val valid = passcode.trim().length in 4..24

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset $childName's screen lock") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter a new temporary lock PIN or password (4–24 characters). The child device applies it via DevicePolicyManager.resetPasswordWithToken and clears it immediately.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = passcode,
                    onValueChange = { passcode = it.take(24) },
                    label = { Text("Temporary PIN / password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = { onConfirm(passcode) }) {
                Text("Queue Reset")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
