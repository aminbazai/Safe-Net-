package com.example.ui.child

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.BedtimeHelper
import com.example.device.AppUsageHelper
import com.example.device.DevicePolicyHelper
import com.example.device.QrScannerCameraPreview
import com.example.ui.admin.DeveloperCreditCard
import com.example.ui.components.ParentPinDialog
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.SafeNestStrings
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import com.example.ui.theme.StatusLocked
import com.example.ui.theme.StatusLockedContainer
import com.example.ui.theme.StatusSafe
import com.example.ui.theme.StatusSafeContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer

private enum class ChildTab(val label: String) {
    STATUS("Status"),
    TRANSPARENCY("What's Shared"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChildHomeScreen(
    viewModel: ChildViewModel,
    languageCode: String = "en",
    hasParentPin: Boolean = false,
    onOpenDeveloperAdmin: () -> Unit = {},
    onVerifyParentPin: suspend (String) -> Boolean = { true },
    onSwitchRole: () -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = remember(languageCode) { AppStrings.forCode(languageCode) }
    val snackbarHostState = remember { SnackbarHostState() }
    val pinRequired = hasParentPin || state.device?.hasSyncedParentPin == true
    var activeTab by remember { mutableStateOf(ChildTab.STATUS) }
    var pendingScreenReqId by remember { mutableStateOf<String?>(null) }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val reqId = pendingScreenReqId
        pendingScreenReqId = null
        if (reqId != null) {
            if (result.resultCode == Activity.RESULT_OK) {
                viewModel.respondToScreenRequest(
                    reqId,
                    accepted = true,
                    note = "Consent granted (MediaProjection approved). TURN server required for live stream.",
                )
            } else {
                viewModel.respondToScreenRequest(
                    reqId,
                    accepted = false,
                    note = "System screen-capture prompt cancelled by child.",
                )
            }
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.updatePermanentNotification()
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshDeviceState()
        viewModel.checkInLocationNow()
    }

    DisposableEffect(lifecycleOwner, state.device?.locked, state.device?.effectiveLockReason) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshDeviceState()
                val dev = state.device
                if (dev?.locked == true && !LockOverlayActivity.isSnoozed()) {
                    LockOverlayActivity.show(context, dev.effectiveLockReason ?: "Paused by parent")
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.isPaired) {
        if (state.isPaired && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(state.message, state.error) {
        val text = state.error ?: state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        viewModel.clearBanner()
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text(
                            text = if (state.isPaired) "Supervision Is On" else "Pair This Phone",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = if (state.isPaired) "SafeNest Child · Always visible" else "Scan Parent's one-time QR code",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onSwitchRole,
                        modifier = Modifier.testTag("child_switch_role_button"),
                    ) {
                        Icon(Icons.Filled.SwapHoriz, contentDescription = "Switch device role")
                    }
                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("child_sign_out_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                    }
                },
            )
        },
        bottomBar = {
            if (state.isPaired) {
                NavigationBar(windowInsets = WindowInsets.navigationBars) {
                    ChildTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        NavigationBarItem(
                            selected = selected,
                            onClick = { activeTab = tab },
                            icon = {
                                Icon(
                                    imageVector = when (tab) {
                                        ChildTab.STATUS -> if (selected) Icons.Filled.Shield else Icons.Outlined.Shield
                                        ChildTab.TRANSPARENCY -> if (selected) Icons.Filled.Visibility else Icons.Outlined.Visibility
                                    },
                                    contentDescription = tab.label,
                                )
                            },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("child_tab_${tab.name.lowercase()}"),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.isInitializing -> {
                    Column(
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Checking supervision rules…")
                    }
                }

                !state.isPaired -> ChildPairingView(
                    isBusy = state.isBusy,
                    onCodeSubmitted = viewModel::redeemPairingCode,
                )

                activeTab == ChildTab.TRANSPARENCY -> ChildTransparencyTab(
                    childName = state.childName,
                    isDeviceOwner = state.isDeviceOwner,
                    onOpenDeveloperAdmin = onOpenDeveloperAdmin,
                )

                else -> ChildStatusTab(
                    state = state,
                    strings = strings,
                    pinRequired = pinRequired,
                    onVerifyParentPin = onVerifyParentPin,
                    onRequestNotif = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onEnableAdmin = {
                        runCatching {
                            context.startActivity(DevicePolicyHelper.buildEnableAdminIntent(context))
                        }
                    },
                    onCheckInLocation = {
                        if (state.hasLocationPermission) {
                            viewModel.checkInLocationNow()
                        } else {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                )
                            )
                        }
                    },
                    onSyncNow = viewModel::flushPendingLocationsAndSync,
                    onSyncUsage = {
                        if (state.hasUsageAccess) {
                            viewModel.syncAppUsageNow()
                        } else {
                            runCatching {
                                context.startActivity(AppUsageHelper.buildUsageAccessSettingsIntent(context))
                            }
                        }
                    },
                    onSendSos = viewModel::sendSosNow,
                    onRequestMoreTime = viewModel::requestMoreTime,
                    onAddDemoUsage = { viewModel.logPracticeScreenTime(15L) },
                    onUnpair = viewModel::unpairSelf,
                )
            }
        }
    }

    // Explicit per-session consent dialog for parent Live Screen View requests
    val pendingScreenReq = state.screenRequests.firstOrNull { it.status == "PENDING" }
    if (pendingScreenReq != null && pendingScreenReqId == null) {
        AlertDialog(
            onDismissRequest = {},
            icon = {
                Icon(
                    imageVector = Icons.Filled.ScreenShare,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text(strings.screenShareConsentTitle) },
            text = { Text(strings.screenShareConsentBody) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingScreenReqId = pendingScreenReq.id
                        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                        val intent = mpm?.createScreenCaptureIntent()
                        if (intent != null) {
                            screenCaptureLauncher.launch(intent)
                        } else {
                            pendingScreenReqId = null
                            viewModel.respondToScreenRequest(
                                pendingScreenReq.id,
                                accepted = false,
                                note = "Screen capture service unavailable on this device.",
                            )
                        }
                    },
                    modifier = Modifier.testTag("child_accept_screen_share_button"),
                ) {
                    Text(strings.accept)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.respondToScreenRequest(
                            pendingScreenReq.id,
                            accepted = false,
                            note = "Declined by child.",
                        )
                    },
                    modifier = Modifier.testTag("child_decline_screen_share_button"),
                ) {
                    Text(strings.decline)
                }
            },
        )
    }
}

@Composable
private fun ChildPairingView(
    isBusy: Boolean,
    onCodeSubmitted: (String) -> Unit,
) {
    val context = LocalContext.current
    var manualCode by remember { mutableStateOf("") }
    var useCamera by remember { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
        useCamera = granted
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 560.dp),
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
                    modifier = Modifier.padding(20.dp),
                ) {
                    if (useCamera && cameraGranted) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(20.dp)),
                        ) {
                            QrScannerCameraPreview(
                                onCodeScanned = { code ->
                                    useCamera = false
                                    onCodeSubmitted(code)
                                },
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(12.dp),
                            ) {
                                Text(
                                    text = "Point at the QR code on the Parent phone",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { useCamera = false }) { Text("Close Camera") }
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCodeScanner,
                                contentDescription = "Scan QR code",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "Connect to Parent Phone",
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Ask your parent to open SafeNest → Pair QR, then scan the code or enter the 12-character code below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = {
                                if (cameraGranted) useCamera = true
                                else cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("scan_qr_button"),
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Scan One-Time QR Code")
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    OutlinedTextField(
                        value = manualCode,
                        onValueChange = { manualCode = it.uppercase().take(16) },
                        label = { Text("Or enter 12-char pairing code") },
                        placeholder = { Text("ABCD-EFGH-2345") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_pairing_code_input"),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { onCodeSubmitted(manualCode) },
                        enabled = !isBusy && manualCode.replace("-", "").trim().length >= 8,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("submit_manual_code_button"),
                    ) {
                        if (isBusy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("Pair with Code")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChildStatusTab(
    state: ChildUiState,
    strings: SafeNestStrings,
    pinRequired: Boolean = false,
    onVerifyParentPin: suspend (String) -> Boolean = { true },
    onRequestNotif: () -> Unit,
    onEnableAdmin: () -> Unit,
    onCheckInLocation: () -> Unit,
    onSyncNow: () -> Unit,
    onSyncUsage: () -> Unit,
    onSendSos: () -> Unit,
    onRequestMoreTime: (Long, String) -> Unit,
    onAddDemoUsage: () -> Unit,
    onUnpair: () -> Unit,
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showUnpairDialog by remember { mutableStateOf(false) }
    var showUnpairPinGate by remember { mutableStateOf(false) }
    var unpairPinError by remember { mutableStateOf<String?>(null) }
    var showSosConfirm by remember { mutableStateOf(false) }
    var selectedReason by remember { mutableStateOf("Finishing homework") }
    val lockReason = state.effectiveLockReason
    val dailyLimit = state.device?.dailyLimitMinutes ?: state.offlinePolicy?.dailyLimitMinutes ?: 120L
    val usedToday = state.device?.usedTodayMinutes ?: state.offlinePolicy?.usedTodayMinutes ?: 0L
    val notifGranted = remember(state.isPaired, state.deviceAdminActive, state.hasLocationPermission) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp),
    ) {
        if (lockReason != null) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusLockedContainer),
                    border = BorderStroke(1.5.dp, StatusLocked),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Phone paused",
                            tint = StatusLocked,
                            modifier = Modifier.size(42.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Phone Paused",
                            style = MaterialTheme.typography.headlineSmall,
                            color = StatusLocked,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = lockReason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (state.isOnline) "Synced with your parent" else "Enforced offline from saved rules",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (!state.deviceAdminActive) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusWarningContainer.copy(alpha = 0.85f)),
                    border = BorderStroke(1.5.dp, StatusWarning),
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
                                imageVector = Icons.Filled.AdminPanelSettings,
                                contentDescription = "Screen lock setup needed",
                                tint = StatusWarning,
                                modifier = Modifier.size(26.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Turn On Screen Lock Protection",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Required so Parent's Lock Phone button can immediately lock this screen.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Button(
                            onClick = onEnableAdmin,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("child_top_enable_admin_button"),
                        ) {
                            Text("Enable Screen Lock Now")
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Supervision Active", style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            label = if (state.isOnline) "Online" else "Offline",
                            containerColor = if (state.isOnline) StatusSafeContainer else StatusWarningContainer,
                            contentColor = if (state.isOnline) StatusSafe else StatusWarning,
                            icon = if (state.isOnline) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (state.isOnline) {
                            "A permanent notification reminds you that SafeNest is on. Saved rules stay encrypted locally for offline protection."
                        } else {
                            "You are offline. Saved bedtime & screen-time limits stay active, and ${state.pendingSyncCount} location check-ins are queued to sync."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(18.dp),
                ) {
                    SectionHeader(
                        title = "Today's Rules",
                        subtitle = "Screen time: ${BedtimeHelper.formatDuration(usedToday)} / ${if (dailyLimit == 0L) "No limit" else BedtimeHelper.formatDuration(dailyLimit)}",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onCheckInLocation,
                            enabled = !state.isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("child_check_in_button"),
                        ) {
                            Icon(Icons.Filled.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Check In")
                        }
                        OutlinedButton(
                            onClick = onSyncNow,
                            enabled = !state.isBusy && state.isOnline,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("child_sync_button"),
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = "Sync now", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Sync")
                        }
                    }
                    OutlinedButton(
                        onClick = onSyncUsage,
                        enabled = !state.isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("child_sync_usage_button"),
                    ) {
                        Text(
                            if (state.hasUsageAccess) {
                                "Sync Usage & Apps (${state.syncedAppsCount} apps · ${state.blockedAppsCount} blocked)"
                            } else {
                                "Grant Usage Access to Share App Usage"
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = onAddDemoUsage,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("+15m Test Screen-Time Counter")
                    }
                    Text(
                        text = strings.backgroundSyncActive,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (state.blockedAppLabels.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusLockedContainer.copy(alpha = 0.55f)),
                    border = BorderStroke(1.dp, StatusLocked.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth().testTag("child_blocked_apps_card"),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Block, contentDescription = null, tint = StatusLocked)
                            Text(
                                text = "Apps Blocked by Parent (${state.blockedAppLabels.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = StatusLocked,
                            )
                        }
                        Text(
                            text = state.blockedAppLabels.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        // SOS Emergency Button Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = StatusLockedContainer.copy(alpha = 0.65f)),
                border = BorderStroke(1.dp, StatusLocked),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Button(
                        onClick = { showSosConfirm = true },
                        enabled = !state.isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusLocked),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("child_sos_button"),
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.sosButton, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Ask for Extra Screen Time Card
        item {
            val latestTimeReq = state.timeRequests.firstOrNull()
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(strings.askMoreTimeTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        if (latestTimeReq != null) {
                            StatusPill(
                                label = latestTimeReq.status,
                                containerColor = when (latestTimeReq.status) {
                                    "APPROVED" -> StatusSafeContainer
                                    "PENDING" -> StatusWarningContainer
                                    else -> StatusLockedContainer
                                },
                                contentColor = when (latestTimeReq.status) {
                                    "APPROVED" -> StatusSafe
                                    "PENDING" -> StatusWarning
                                    else -> StatusLocked
                                },
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        listOf("Finishing homework", "Calling family", "Study research", "Game break").forEach { reason ->
                            FilterChip(
                                selected = selectedReason == reason,
                                onClick = { selectedReason = reason },
                                label = { Text(reason) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onRequestMoreTime(15L, selectedReason) },
                            enabled = !state.isBusy && state.isOnline,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("child_ask_15m_button"),
                        ) {
                            Text(strings.askPlus15)
                        }
                        Button(
                            onClick = { onRequestMoreTime(30L, selectedReason) },
                            enabled = !state.isBusy && state.isOnline,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("child_ask_30m_button"),
                        ) {
                            Text(strings.askPlus30)
                        }
                    }
                }
            }
        }

        // Guided Permission Setup Wizard Checklist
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
                        title = strings.setupWizardTitle,
                        subtitle = "Complete these steps for reliable supervision",
                    )
                    PermissionCheckRow(
                        label = "Notifications (visible banner)",
                        granted = notifGranted,
                        actionLabel = "Allow",
                        onAction = onRequestNotif,
                    )
                    PermissionCheckRow(
                        label = "Device Admin (parent screen lock)",
                        granted = state.deviceAdminActive,
                        actionLabel = "Enable",
                        onAction = onEnableAdmin,
                    )
                    PermissionCheckRow(
                        label = "Location (Safe Zones & SOS)",
                        granted = state.hasLocationPermission,
                        actionLabel = "Allow",
                        onAction = onCheckInLocation,
                    )
                    PermissionCheckRow(
                        label = "Usage Access (app usage & limits)",
                        granted = state.hasUsageAccess,
                        actionLabel = "Open",
                        onAction = onSyncUsage,
                    )
                    PermissionCheckRow(
                        label = "Device Owner (optional · reset & hard block)",
                        granted = state.isDeviceOwner,
                        actionLabel = "ADB info",
                        onAction = null,
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(18.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = "Device Admin",
                        tint = if (state.deviceAdminActive) StatusSafe else StatusWarning,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Screen Lock Protection", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = when {
                                state.isDeviceOwner -> "Device Owner mode active (password reset ready)"
                                state.deviceAdminActive -> "Device Admin active (parent can lock screen)"
                                else -> "Enable Device Admin so parent lock works"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!state.deviceAdminActive) {
                        Button(onClick = onEnableAdmin, shape = RoundedCornerShape(12.dp)) {
                            Text("Enable")
                        }
                    } else {
                        StatusPill(
                            label = "Ready",
                            containerColor = StatusSafeContainer,
                            contentColor = StatusSafe,
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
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
                            imageVector = Icons.Filled.DeleteForever,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.childDeleteTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = strings.childDeleteSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (pinRequired) {
                                unpairPinError = null
                                showUnpairPinGate = true
                            } else {
                                showUnpairDialog = true
                            }
                        },
                        enabled = !state.isBusy,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("child_delete_unpair_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (pinRequired) "${strings.deleteDevice} (Parent PIN)" else strings.deleteDevice)
                    }
                }
            }
        }
    }

    if (showSosConfirm) {
        AlertDialog(
            onDismissRequest = { showSosConfirm = false },
            icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusLocked) },
            title = { Text(strings.sosDialogTitle) },
            text = { Text(strings.sosDialogBody) },
            confirmButton = {
                Button(
                    onClick = {
                        showSosConfirm = false
                        onSendSos()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusLocked),
                    modifier = Modifier.testTag("child_sos_confirm_button"),
                ) { Text(strings.sosConfirmSend) }
            },
            dismissButton = {
                TextButton(onClick = { showSosConfirm = false }) { Text(strings.cancel) }
            },
        )
    }

    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text(strings.childDeleteTitle) },
            text = { Text(strings.childDeleteDialogBody) },
            confirmButton = {
                Button(
                    onClick = {
                        showUnpairDialog = false
                        onUnpair()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("child_delete_confirm_button"),
                ) { Text(strings.deleteDevice) }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairDialog = false }) { Text(strings.cancel) }
            },
        )
    }

    if (showUnpairPinGate) {
        ParentPinDialog(
            title = strings.parentPinTitle,
            prompt = strings.enterPinPrompt,
            confirmLabel = strings.confirm,
            cancelLabel = strings.cancel,
            errorText = unpairPinError,
            onDismiss = {
                showUnpairPinGate = false
                unpairPinError = null
            },
            onSubmit = { entered ->
                scope.launch {
                    val ok = onVerifyParentPin(entered)
                    if (ok) {
                        showUnpairPinGate = false
                        unpairPinError = null
                        showUnpairDialog = true
                    } else {
                        unpairPinError = strings.wrongPinError
                    }
                }
            },
        )
    }
}

@Composable
private fun PermissionCheckRow(
    label: String,
    granted: Boolean,
    actionLabel: String,
    onAction: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = if (granted) "Granted" else "Not granted",
            tint = if (granted) StatusSafe else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        if (!granted && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        } else if (granted) {
            Text(
                text = "Ready",
                style = MaterialTheme.typography.labelSmall,
                color = StatusSafe,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            Text(
                text = "Optional",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChildTransparencyTab(
    childName: String,
    isDeviceOwner: Boolean,
    onOpenDeveloperAdmin: () -> Unit = {},
) {
    val currentEmail = remember { Firebase.auth.currentUser?.email }
    val previewShield = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_transparency_shield_1798388554897)
    } else null

    val sharedItems = listOf(
        "Screen lock / pause status and reason",
        "Daily screen-time limit, bedtime schedule, and installed app usage time (Usage Access)",
        "Blocked/allowed app list enforced transparently",
        "Location & safe-zone arrival/departure alerts (when enabled)",
        "Device battery level and online/offline sync state",
        "Whether Device Admin or Device Owner lock/reset mode is active (${if (isDeviceOwner) "Owner" else "Standard"})",
    )

    val neverItems = listOf(
        "No hidden mode — the icon & notification stay visible",
        "No keylogging or password snooping",
        "No secret microphone or camera recording",
        "No reading private messages, SMS, or call logs",
        "Live screen view (later phase) requires your tap to accept each session",
    )

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp),
    ) {
        item {
            AsyncImage(
                model = R.drawable.img_transparency_shield_1798388554897,
                contentDescription = "Transparent shield representing honest family supervision",
                placeholder = previewShield,
                error = previewShield,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(22.dp)),
            )
        }

        item {
            Text(
                text = "What your parent can see",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Hi ${childName.ifBlank { "there" }} — SafeNest is designed to be honest. Here is exactly what is shared and what stays private.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Text("Shared with your parent", style = MaterialTheme.typography.titleSmall, color = StatusSafe)
                    sharedItems.forEach { text ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusSafe, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(text, style = MaterialTheme.typography.bodySmall)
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
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Text("Never collected by SafeNest", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    neverItems.forEach { text ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.Block, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(text, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "History retention: Location check-ins and alerts are encrypted in transit/locally and automatically deleted after 30 days.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
        item {
            DeveloperCreditCard(
                currentEmail = currentEmail,
                onOpenAdminPanel = onOpenDeveloperAdmin,
            )
        }
    }
}
