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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.GeoHelper
import com.example.data.model.SafeZone
import com.example.data.model.SafetyAlert
import com.example.ui.components.OpenInMapsButton
import com.example.ui.components.SafeZoneRadarMap
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatClock
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.components.openInGoogleMaps
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.SafeNestStrings
import com.example.ui.theme.StatusSafe
import com.example.ui.theme.StatusSafeContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import kotlin.math.roundToInt

@Composable
fun ParentLocationTab(
    state: ParentUiState,
    strings: SafeNestStrings = AppStrings.english,
    onSelectChild: (String) -> Unit,
    onAddSafeZone: (String, Double, Double, Double, Boolean, Boolean) -> Unit,
    onToggleZone: (SafeZone, Boolean) -> Unit,
    onDeleteZone: (SafeZone) -> Unit,
    onAcknowledgeAlert: (SafetyAlert) -> Unit,
    onPurgeExpired: () -> Unit,
) {
    val context = LocalContext.current
    var showAddZoneDialog by remember { mutableStateOf(false) }
    val child = state.selectedChild

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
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
                        text = "Pair a child phone first to view live location, history, and safe-zone alerts.",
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

        item {
            SafeZoneRadarMap(
                childLat = child.lastLatitude,
                childLon = child.lastLongitude,
                zones = state.safeZones,
                history = state.locationHistory,
            )
            if (child.lastLatitude != null && child.lastLongitude != null) {
                Spacer(Modifier.height(10.dp))
                OpenInMapsButton(
                    onClick = {
                        openInGoogleMaps(
                            context = context,
                            latitude = child.lastLatitude,
                            longitude = child.lastLongitude,
                            label = child.lastLocationLabel ?: "${child.childName}'s Phone",
                        )
                    },
                    label = strings.openInMaps,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "location_open_in_maps_button",
                )
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = { showAddZoneDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("add_safe_zone_button"),
                ) {
                    Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Add Safe Zone")
                }
                OutlinedButton(
                    onClick = onPurgeExpired,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("purge_30d_button"),
                ) {
                    Icon(Icons.Filled.CleaningServices, contentDescription = "Clean expired history", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clean >30d")
                }
            }
        }

        item {
            SectionHeader(
                title = "Safe Zones",
                subtitle = "Alerts trigger when ${child.childName} enters or leaves a zone",
            )
        }

        if (state.safeZones.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No safe zones yet. Add Home or School to receive entry/exit alerts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(state.safeZones, key = { it.id }) { zone ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(zone.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${GeoHelper.formatCoords(zone.latitude, zone.longitude)} · ${zone.radiusMeters.roundToInt()} m radius",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = zone.active,
                            onCheckedChange = { onToggleZone(zone, it) },
                        )
                        IconButton(onClick = { onDeleteZone(zone) }) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete safe zone ${zone.name}",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Recent Alerts",
                subtitle = "Automatically retained for 30 days",
                trailing = {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
            )
        }

        if (state.alerts.isEmpty()) {
            item {
                Text(
                    text = "No alerts in the past 30 days.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.alerts.take(15), key = { it.id }) { alert ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (alert.acknowledged) MaterialTheme.colorScheme.surfaceContainerLow
                    else StatusWarningContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(alert.title, style = MaterialTheme.typography.titleSmall)
                            Text(alert.message, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = formatRelativeTimestamp(alert.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!alert.acknowledged) {
                            IconButton(onClick = { onAcknowledgeAlert(alert) }) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Acknowledge alert",
                                    tint = StatusWarning,
                                )
                            }
                        } else {
                            StatusPill(
                                label = "Seen",
                                containerColor = StatusSafeContainer,
                                contentColor = StatusSafe,
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Location History (30-day)",
                subtitle = "${state.locationHistory.size} check-ins synced",
                trailing = {
                    Icon(Icons.Filled.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
            )
        }

        items(state.locationHistory.take(20), key = { it.id }) { pt ->
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(pt.label.ifBlank { GeoHelper.formatCoords(pt.latitude, pt.longitude) }, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${pt.source} · ±${pt.accuracyMeters.roundToInt()} m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        openInGoogleMaps(
                            context = context,
                            latitude = pt.latitude,
                            longitude = pt.longitude,
                            label = pt.label.ifBlank { "Check-in" },
                        )
                    },
                    modifier = Modifier.testTag("history_map_btn_${pt.id}"),
                ) {
                    Text("Map")
                }
                Text(
                    text = formatClock(pt.recordedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showAddZoneDialog && child != null) {
        AddSafeZoneDialog(
            defaultLat = child.lastLatitude ?: 37.7749,
            defaultLon = child.lastLongitude ?: -122.4194,
            onDismiss = { showAddZoneDialog = false },
            onConfirm = { name, lat, lon, radius, enter, exit ->
                showAddZoneDialog = false
                onAddSafeZone(name, lat, lon, radius, enter, exit)
            },
        )
    }
}

@Composable
private fun AddSafeZoneDialog(
    defaultLat: Double,
    defaultLon: Double,
    onDismiss: () -> Unit,
    onConfirm: (String, Double, Double, Double, Boolean, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("Home") }
    var latText by remember { mutableStateOf("%.5f".format(defaultLat)) }
    var lonText by remember { mutableStateOf("%.5f".format(defaultLon)) }
    var radius by remember { mutableFloatStateOf(200f) }
    var notifyEnter by remember { mutableStateOf(true) }
    var notifyExit by remember { mutableStateOf(true) }

    val parsedLat = latText.toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    val parsedLon = lonText.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Safe Zone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(50) },
                    label = { Text("Zone name (e.g. Home, School)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = lonText,
                        onValueChange = { lonText = it },
                        label = { Text("Longitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("Radius: ${radius.roundToInt()} m", style = MaterialTheme.typography.titleSmall)
                Slider(value = radius, onValueChange = { radius = it }, valueRange = 50f..2000f)
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Alert on arrive")
                    Switch(checked = notifyEnter, onCheckedChange = { notifyEnter = it })
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Alert on leave")
                    Switch(checked = notifyExit, onCheckedChange = { notifyExit = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && parsedLat != null && parsedLon != null,
                onClick = {
                    if (parsedLat != null && parsedLon != null) {
                        onConfirm(name, parsedLat, parsedLon, radius.toDouble(), notifyEnter, notifyExit)
                    }
                },
            ) { Text("Save Zone") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
