package com.example.ui.parent

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.SafeNestDatabase
import com.example.data.model.AlertType
import com.example.data.model.BedtimeHelper
import com.example.data.model.ChildDevice
import com.example.data.model.SafetyAlert
import com.example.data.model.ScreenViewRequest
import com.example.data.model.TimeRequest
import com.example.ui.components.OpenInMapsButton
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.WeeklyUsageBarChart
import com.example.ui.components.buildLastSevenDaysBars
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.components.openInGoogleMaps
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.SafeNestStrings
import com.example.ui.theme.StatusLocked
import com.example.ui.theme.StatusLockedContainer
import com.example.ui.theme.StatusSafe
import com.example.ui.theme.StatusSafeContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import kotlin.math.roundToInt

enum class ParentTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
) {
    OVERVIEW("Home", Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "parent_tab_home"),
    APPS("Apps", Icons.Filled.Apps, Icons.Outlined.Apps, "parent_tab_apps"),
    LOCATION("Location", Icons.Filled.LocationOn, Icons.Outlined.LocationOn, "parent_tab_location"),
    PAIRING("Pair", Icons.Filled.QrCode2, Icons.Outlined.QrCode2, "parent_tab_pair"),
    SETUP("Setup", Icons.Filled.Security, Icons.Outlined.Security, "parent_tab_setup"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentHomeScreen(
    viewModel: ParentViewModel,
    languageCode: String = "en",
    hasParentPin: Boolean = false,
    onLanguageChange: (String) -> Unit = {},
    onSetPin: (String?) -> Unit = {},
    onOpenDeveloperAdmin: () -> Unit = {},
    onSwitchRole: () -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = remember(languageCode) { AppStrings.forCode(languageCode) }
    var activeTab by remember { mutableStateOf(ParentTab.OVERVIEW) }
    val snackbarHostState = remember { SnackbarHostState() }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !com.example.device.NotificationHelper.hasNotificationPermission(context)
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(state.message, state.error) {
        val text = state.error ?: state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        viewModel.clearBanner()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    title = {
                        Column {
                            Text(
                                text = state.family?.familyName ?: "SafeNest Parent",
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = "${state.children.size} supervised ${if (state.children.size == 1) "phone" else "phones"} · Visible mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onSwitchRole,
                            modifier = Modifier.testTag("parent_switch_role_button"),
                        ) {
                            Icon(Icons.Filled.SwapHoriz, contentDescription = "Switch device role")
                        }
                        IconButton(
                            onClick = onSignOut,
                            modifier = Modifier.testTag("parent_sign_out_button"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                        }
                    },
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        ParentTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val tabLabel = when (tab) {
                                ParentTab.OVERVIEW -> strings.tabControls
                                ParentTab.APPS -> strings.tabApps
                                ParentTab.LOCATION -> strings.tabLocation
                                ParentTab.PAIRING -> strings.tabPair
                                ParentTab.SETUP -> strings.tabSetup
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tabLabel,
                                    )
                                },
                                label = { Text(tabLabel) },
                                modifier = Modifier.testTag(tab.tag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        ParentTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val tabLabel = when (tab) {
                                ParentTab.OVERVIEW -> strings.tabControls
                                ParentTab.APPS -> strings.tabApps
                                ParentTab.LOCATION -> strings.tabLocation
                                ParentTab.PAIRING -> strings.tabPair
                                ParentTab.SETUP -> strings.tabSetup
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tabLabel,
                                    )
                                },
                                label = { Text(tabLabel) },
                                modifier = Modifier.testTag(tab.tag),
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier.weight(1f).fillMaxSize(),
                ) {
                    when {
                        state.isInitializing -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text("Loading your family dashboard…", style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        activeTab == ParentTab.OVERVIEW -> ParentOverviewTab(
                            state = state,
                            strings = strings,
                            onSelectChild = viewModel::selectChild,
                            onToggleLock = viewModel::toggleLock,
                            onSaveSchedule = viewModel::saveSchedule,
                            onAcknowledgeAlert = viewModel::acknowledgeAlert,
                            onRespondTimeRequest = viewModel::respondToTimeRequest,
                            onRequestScreenView = viewModel::requestScreenView,
                            onEndScreenView = viewModel::endScreenView,
                            onGoToPairing = { activeTab = ParentTab.PAIRING },
                            onUnpair = viewModel::unpairSelectedChild,
                        )

                        activeTab == ParentTab.APPS -> ParentAppsTab(
                            state = state,
                            strings = strings,
                            onSelectChild = viewModel::selectChild,
                            onToggleAppBlocked = viewModel::toggleAppBlocked,
                            onQuickBlockApp = viewModel::quickBlockPopularApp,
                            onSetAppDailyLimit = viewModel::setAppDailyLimit,
                            onRequestPasswordReset = viewModel::requestPasswordReset,
                        )

                        activeTab == ParentTab.LOCATION -> ParentLocationTab(
                            state = state,
                            strings = strings,
                            onSelectChild = viewModel::selectChild,
                            onAddSafeZone = viewModel::addSafeZone,
                            onToggleZone = viewModel::toggleZoneActive,
                            onDeleteZone = viewModel::deleteZone,
                            onAcknowledgeAlert = viewModel::acknowledgeAlert,
                            onPurgeExpired = viewModel::purgeExpiredHistory,
                        )

                        activeTab == ParentTab.PAIRING -> ParentPairingTab(
                            state = state,
                            onGenerateCode = viewModel::generatePairingCode,
                            onCancelCode = viewModel::cancelPairingCode,
                        )

                        activeTab == ParentTab.SETUP -> ParentRoadmapTab(
                            strings = strings,
                            languageCode = languageCode,
                            hasParentPin = hasParentPin,
                            onLanguageChange = onLanguageChange,
                            onSetPin = { pin ->
                                onSetPin(pin)
                                if (pin.isNullOrBlank()) {
                                    viewModel.syncParentPinHashToChildren(null, null)
                                } else {
                                    val (hash, salt) = com.example.data.local.DevicePrefs.hashPinWithNewSalt(pin)
                                    viewModel.syncParentPinHashToChildren(hash, salt)
                                }
                            },
                            onOpenDeveloperAdmin = onOpenDeveloperAdmin,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentOverviewTab(
    state: ParentUiState,
    strings: SafeNestStrings,
    onSelectChild: (String) -> Unit,
    onToggleLock: (ChildDevice, Boolean, String) -> Unit,
    onSaveSchedule: (ChildDevice, Long, Boolean, Int, Int, Int, Int, Boolean, Boolean, Int, Int, Int, Int) -> Unit,
    onAcknowledgeAlert: (SafetyAlert) -> Unit,
    onRespondTimeRequest: (ChildDevice, TimeRequest, Boolean) -> Unit,
    onRequestScreenView: (ChildDevice) -> Unit,
    onEndScreenView: (ChildDevice, String) -> Unit,
    onGoToPairing: () -> Unit,
    onUnpair: (ChildDevice) -> Unit,
) {
    val context = LocalContext.current
    var showLockDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var showUnpairDialog by remember { mutableStateOf(false) }

    val activeChildUid = state.selectedChild?.childUid.orEmpty()
    val dao = remember(context) { SafeNestDatabase.getInstance(context).supervisionDao() }
    val weeklyEntities by remember(activeChildUid) {
        dao.observeWeeklyUsage(activeChildUid)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
    ) {
        if (state.children.isEmpty()) {
            item {
                EmptyPairedCard(onGoToPairing = onGoToPairing)
            }
        } else {
            if (state.children.size > 1) {
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        state.children.forEach { child ->
                            FilterChip(
                                selected = state.selectedChild?.childUid == child.childUid,
                                onClick = { onSelectChild(child.childUid) },
                                label = { Text(child.childName) },
                            )
                        }
                    }
                }
            }

            val child = state.selectedChild
            if (child != null) {
                // Urgent SOS Emergency Banner
                val activeSos = state.alerts.firstOrNull {
                    AlertType.safeParse(it.type) == AlertType.SOS && !it.acknowledged
                }
                if (activeSos != null) {
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = StatusLockedContainer),
                            border = BorderStroke(2.dp, StatusLocked),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("parent_sos_banner"),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusLocked)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = strings.sosUrgentBanner,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = StatusLocked,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = activeSos.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (child.lastLatitude != null && child.lastLongitude != null) {
                                        OpenInMapsButton(
                                            onClick = {
                                                openInGoogleMaps(
                                                    context = context,
                                                    latitude = child.lastLatitude,
                                                    longitude = child.lastLongitude,
                                                    label = "${child.childName} SOS",
                                                )
                                            },
                                            label = strings.openInMaps,
                                            modifier = Modifier.weight(1f),
                                            testTag = "sos_open_maps_button",
                                        )
                                    }
                                    Button(
                                        onClick = { onAcknowledgeAlert(activeSos) },
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusLocked),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("sos_acknowledge_button"),
                                    ) {
                                        Text(strings.acknowledge)
                                    }
                                }
                            }
                        }
                    }
                }

                // Pending Extra-Time Requests from Child
                val pendingRequests = state.timeRequests.filter { it.status == "PENDING" }
                if (pendingRequests.isNotEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = StatusWarningContainer.copy(alpha = 0.7f)),
                            border = BorderStroke(1.dp, StatusWarning),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("parent_time_requests_card"),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Text(
                                    text = "${strings.timeRequestsTitle} (${pendingRequests.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                pendingRequests.forEach { req ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(12.dp),
                                        ) {
                                            Text(
                                                text = "${child.childName} asked for +${req.requestedMinutes} min",
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Text(
                                                text = req.reason,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = { onRespondTimeRequest(child, req, true) },
                                                    enabled = !state.isBusy,
                                                    colors = ButtonDefaults.buttonColors(containerColor = StatusSafe),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                        .testTag("approve_time_req_${req.id}"),
                                                ) {
                                                    Text(strings.approve)
                                                }
                                                OutlinedButton(
                                                    onClick = { onRespondTimeRequest(child, req, false) },
                                                    enabled = !state.isBusy,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                        .testTag("deny_time_req_${req.id}"),
                                                ) {
                                                    Text(strings.deny)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    ChildHeroStatusCard(
                        child = child,
                        strings = strings,
                        onLockClick = {
                            if (child.locked) onToggleLock(child, false, "")
                            else showLockDialog = true
                        },
                        onEditSchedule = { showScheduleDialog = true },
                        onDeleteClick = { showUnpairDialog = true },
                        isBusy = state.isBusy,
                    )
                }

                item {
                    DailyLimitCard(
                        child = child,
                        onEditSchedule = { showScheduleDialog = true },
                    )
                }

                item {
                    val usageMap = weeklyEntities.associate { it.dateKey to it.usedMinutes }
                    val bars = remember(usageMap, child.usedTodayMinutes) {
                        buildLastSevenDaysBars(usageMap, todayMinutesFallback = child.usedTodayMinutes)
                    }
                    WeeklyUsageBarChart(
                        bars = bars,
                        dailyLimitMinutes = child.dailyLimitMinutes,
                        topApps = state.appRules.sortedByDescending { it.usageMinutesToday }.take(3),
                        strings = strings,
                    )
                }

                item {
                    BedtimeCard(
                        child = child,
                        onEditSchedule = { showScheduleDialog = true },
                    )
                }

                item {
                    SchoolModeCard(
                        child = child,
                        strings = strings,
                        onEditSchedule = { showScheduleDialog = true },
                    )
                }

                item {
                    LiveScreenViewCard(
                        child = child,
                        latestRequest = state.screenRequests.firstOrNull(),
                        strings = strings,
                        isBusy = state.isBusy,
                        onRequest = { onRequestScreenView(child) },
                        onEnd = { reqId -> onEndScreenView(child, reqId) },
                    )
                }

                item {
                    DeviceTransparencyStatusCard(
                        child = child,
                        strings = strings,
                        onUnpairClick = { showUnpairDialog = true },
                    )
                }

                val activeZoneAlerts = state.alerts.count { !it.acknowledged }
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(16.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Recent alerts & safe zones", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "$activeZoneAlerts unread · ${state.safeZones.count { it.active }} active safe zones",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusPill(
                                label = "30d auto-expiry",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }

    val child = state.selectedChild
    if (showLockDialog && child != null) {
        LockReasonDialog(
            childName = child.childName,
            onDismiss = { showLockDialog = false },
            onConfirm = { reason ->
                showLockDialog = false
                onToggleLock(child, true, reason)
            },
        )
    }
    if (showScheduleDialog && child != null) {
        ScheduleEditorDialog(
            child = child,
            onDismiss = { showScheduleDialog = false },
            onSave = { limit, bedEnabled, sH, sM, eH, eM, locEnabled, schoolEnabled, scSH, scSM, scEH, scEM ->
                showScheduleDialog = false
                onSaveSchedule(child, limit, bedEnabled, sH, sM, eH, eM, locEnabled, schoolEnabled, scSH, scSM, scEH, scEM)
            },
        )
    }
    if (showUnpairDialog && child != null) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text(strings.removeDeviceTitle) },
            text = { Text("${child.childName}: ${strings.removeDeviceBody}") },
            confirmButton = {
                Button(
                    onClick = {
                        showUnpairDialog = false
                        onUnpair(child)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("parent_delete_confirm_button"),
                ) { Text(strings.deleteDevice) }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairDialog = false }) { Text(strings.cancel) }
            },
        )
    }
}

@Composable
private fun EmptyPairedCard(onGoToPairing: () -> Unit) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Icon(
                    imageVector = Icons.Filled.QrCode2,
                    contentDescription = "Pair a phone",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text("Pair your child's phone", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Generate a single-use QR code valid for 15 minutes. Scan it from SafeNest on your child's device to start transparent supervision.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onGoToPairing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("empty_state_pair_button"),
            ) {
                Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Generate One-Time QR Code")
            }
        }
    }
}

@Composable
private fun ChildHeroStatusCard(
    child: ChildDevice,
    strings: SafeNestStrings,
    onLockClick: () -> Unit,
    onEditSchedule: () -> Unit,
    onDeleteClick: () -> Unit,
    isBusy: Boolean,
) {
    val isPaused = child.locked || child.isInBedtimeWindow || child.isInSchoolModeWindow || child.isDailyLimitReached
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isPaused) StatusLockedContainer.copy(alpha = 0.72f)
            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = child.childName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${child.deviceName} · Seen ${formatRelativeTimestamp(child.lastSeenAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(
                    label = if (isPaused) "Paused" else "Active",
                    containerColor = if (isPaused) StatusLocked else StatusSafe,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = if (isPaused) Icons.Filled.Lock else Icons.Filled.LockOpen,
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    label = "${child.batteryPercent}%",
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    icon = Icons.Filled.BatteryChargingFull,
                )
                StatusPill(
                    label = if (child.onlineStatus == "ONLINE") "Online" else "Offline",
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    icon = if (child.onlineStatus == "ONLINE") Icons.Filled.Wifi else Icons.Filled.WifiOff,
                )
                StatusPill(
                    label = if (child.deviceAdminActive) "Lock ready" else "Admin off",
                    containerColor = if (child.deviceAdminActive) StatusSafeContainer else StatusWarningContainer,
                    contentColor = if (child.deviceAdminActive) StatusSafe else StatusWarning,
                )
            }

            AnimatedVisibility(visible = child.effectiveLockReason != null) {
                Text(
                    text = "Active rule: ${child.effectiveLockReason.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = StatusLocked,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onLockClick,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (child.locked) StatusSafe else StatusLocked,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("toggle_lock_button"),
                ) {
                    Icon(
                        imageVector = if (child.locked) Icons.Filled.LockOpen else Icons.Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (child.locked) "Unlock Now" else "Lock Phone")
                }

                OutlinedButton(
                    onClick = onEditSchedule,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("edit_rules_button"),
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = "Edit rules", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rules")
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = onDeleteClick,
                enabled = !isBusy,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("parent_delete_device_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteForever,
                    contentDescription = strings.deleteDevice,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(strings.deleteDevice)
            }
        }
    }
}

@Composable
private fun DailyLimitCard(
    child: ChildDevice,
    onEditSchedule: () -> Unit,
) {
    val progress = if (child.dailyLimitMinutes > 0L) {
        (child.usedTodayMinutes.toFloat() / child.dailyLimitMinutes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEditSchedule),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            SectionHeader(
                title = "Daily Screen-Time Limit",
                subtitle = "Enforced online & offline from saved rule cache",
                trailing = {
                    Icon(Icons.Filled.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
            )
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${BedtimeHelper.formatDuration(child.usedTodayMinutes)} used",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = if (child.dailyLimitMinutes == 0L) "No limit"
                    else "${BedtimeHelper.formatDuration(child.dailyLimitMinutes)} limit",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                color = if (progress >= 1f) StatusLocked else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
        }
    }
}

@Composable
private fun BedtimeCard(
    child: ChildDevice,
    onEditSchedule: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEditSchedule),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(18.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
            ) {
                Icon(
                    imageVector = Icons.Filled.Bedtime,
                    contentDescription = "Bedtime schedule",
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Bedtime Schedule", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (child.bedtimeEnabled) {
                        BedtimeHelper.formatWindow(
                            child.bedtimeStartHour.toInt(),
                            child.bedtimeStartMinute.toInt(),
                            child.bedtimeEndHour.toInt(),
                            child.bedtimeEndMinute.toInt(),
                        )
                    } else "Off",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(
                label = when {
                    !child.bedtimeEnabled -> "Off"
                    child.isInBedtimeWindow -> "Active now"
                    else -> "Scheduled"
                },
                containerColor = if (child.isInBedtimeWindow) StatusWarningContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (child.isInBedtimeWindow) StatusWarning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DeviceTransparencyStatusCard(
    child: ChildDevice,
    strings: SafeNestStrings,
    onUnpairClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Permanent supervision banner ON", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Location sharing: ${if (child.locationSharingEnabled) "Enabled" else "Paused"} · No hidden mode",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            TextButton(
                onClick = onUnpairClick,
                modifier = Modifier.testTag("parent_transparency_delete_button"),
            ) {
                Text(strings.deleteDevice, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun LockReasonDialog(
    childName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var reason by remember { mutableStateOf("Time for a break") }
    val presets = listOf("Time for a break", "Homework time", "Dinner together", "Bedtime")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pause $childName's phone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "The child phone shows this clear message and enforces the lock even offline.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(120) },
                    label = { Text("Reason shown to child") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = reason == preset,
                            onClick = { reason = preset },
                            label = { Text(preset) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reason) },
                colors = ButtonDefaults.buttonColors(containerColor = StatusLocked),
            ) { Text("Lock Now") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun SchoolModeCard(
    child: ChildDevice,
    strings: SafeNestStrings,
    onEditSchedule: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEditSchedule),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(18.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Icon(
                    imageVector = Icons.Filled.School,
                    contentDescription = strings.schoolModeTitle,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(strings.schoolModeTitle, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (child.schoolModeEnabled) {
                        BedtimeHelper.formatWindow(
                            child.schoolStartHour.toInt(),
                            child.schoolStartMinute.toInt(),
                            child.schoolEndHour.toInt(),
                            child.schoolEndMinute.toInt(),
                        )
                    } else strings.schoolModeSubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(
                label = when {
                    !child.schoolModeEnabled -> "Off"
                    child.isInSchoolModeWindow -> "Active now"
                    else -> "Scheduled"
                },
                containerColor = if (child.isInSchoolModeWindow) StatusWarningContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (child.isInSchoolModeWindow) StatusWarning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LiveScreenViewCard(
    child: ChildDevice,
    latestRequest: ScreenViewRequest?,
    strings: SafeNestStrings,
    isBusy: Boolean,
    onRequest: () -> Unit,
    onEnd: (String) -> Unit,
) {
    val activeReq = latestRequest?.takeIf { it.status == "PENDING" || it.status == "ACCEPTED" }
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.ScreenShare,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.liveScreenTitle, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = when (activeReq?.status) {
                            "PENDING" -> "Waiting for ${child.childName}'s explicit consent…"
                            "ACCEPTED" -> "Consent granted on child phone. Configure WebRTC STUN/TURN server to stream video."
                            else -> "One-tap consented handshake via Android MediaProjection."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(
                    label = activeReq?.status ?: "Idle",
                    containerColor = when (activeReq?.status) {
                        "ACCEPTED" -> StatusSafeContainer
                        "PENDING" -> StatusWarningContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = when (activeReq?.status) {
                        "ACCEPTED" -> StatusSafe
                        "PENDING" -> StatusWarning
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Text(
                text = strings.screenConsentNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (activeReq != null) {
                OutlinedButton(
                    onClick = { onEnd(activeReq.id) },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("end_screen_view_button"),
                ) {
                    Text(strings.endScreenSession)
                }
            } else {
                Button(
                    onClick = onRequest,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("request_screen_view_button"),
                ) {
                    Text(strings.requestScreenView)
                }
            }
        }
    }
}

@Composable
private fun ScheduleEditorDialog(
    child: ChildDevice,
    onDismiss: () -> Unit,
    onSave: (Long, Boolean, Int, Int, Int, Int, Boolean, Boolean, Int, Int, Int, Int) -> Unit,
) {
    var limitMinutes by remember { mutableFloatStateOf(child.dailyLimitMinutes.toFloat()) }
    var bedtimeEnabled by remember { mutableStateOf(child.bedtimeEnabled) }
    var startHour by remember { mutableIntStateOf(child.bedtimeStartHour.toInt()) }
    var endHour by remember { mutableIntStateOf(child.bedtimeEndHour.toInt()) }
    var schoolEnabled by remember { mutableStateOf(child.schoolModeEnabled) }
    var schoolStartHour by remember { mutableIntStateOf(child.schoolStartHour.toInt()) }
    var schoolEndHour by remember { mutableIntStateOf(child.schoolEndHour.toInt()) }
    var locationEnabled by remember { mutableStateOf(child.locationSharingEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rules for ${child.childName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Daily limit: ${if (limitMinutes.roundToInt() == 0) "Unlimited" else BedtimeHelper.formatDuration(limitMinutes.roundToInt().toLong())}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = limitMinutes,
                    onValueChange = { limitMinutes = it },
                    valueRange = 0f..480f,
                    steps = 31,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Bedtime lock", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = bedtimeEnabled, onCheckedChange = { bedtimeEnabled = it })
                }
                if (bedtimeEnabled) {
                    Text(
                        text = "Bedtime: %02d:00 – %02d:00".format(startHour, endHour),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = startHour.toFloat(),
                        onValueChange = { startHour = it.roundToInt() },
                        valueRange = 18f..23f,
                        steps = 4,
                    )
                    Slider(
                        value = endHour.toFloat(),
                        onValueChange = { endHour = it.roundToInt() },
                        valueRange = 5f..10f,
                        steps = 4,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("School Mode lock", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = schoolEnabled, onCheckedChange = { schoolEnabled = it })
                }
                if (schoolEnabled) {
                    Text(
                        text = "School hours: %02d:00 – %02d:00".format(schoolStartHour, schoolEndHour),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = schoolStartHour.toFloat(),
                        onValueChange = { schoolStartHour = it.roundToInt() },
                        valueRange = 6f..11f,
                        steps = 4,
                    )
                    Slider(
                        value = schoolEndHour.toFloat(),
                        onValueChange = { schoolEndHour = it.roundToInt() },
                        valueRange = 12f..18f,
                        steps = 5,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Location sharing", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = locationEnabled, onCheckedChange = { locationEnabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        limitMinutes.roundToInt().toLong(),
                        bedtimeEnabled,
                        startHour,
                        0,
                        endHour,
                        0,
                        locationEnabled,
                        schoolEnabled,
                        schoolStartHour,
                        0,
                        schoolEndHour,
                        0,
                    )
                },
            ) { Text("Save Rules") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
