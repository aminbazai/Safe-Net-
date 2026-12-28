package com.example.ui.child

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.local.DailyUsageEntity
import com.example.data.local.DevicePrefs
import com.example.data.local.OfflinePolicyEntity
import com.example.data.local.PendingLocationEntity
import com.example.data.local.SupervisionDao
import com.example.data.model.AppRule
import com.example.data.model.BedtimeHelper
import com.example.data.model.ChildDevice
import com.example.data.model.SafeZone
import com.example.data.model.ScreenViewRequest
import com.example.data.model.THIRTY_DAYS_MILLIS
import com.example.data.model.TimeRequest
import com.example.data.remote.SafeNestRepository
import com.example.device.AppUsageHelper
import com.example.device.DevicePolicyHelper
import com.example.device.LocationTracker
import com.example.device.NetworkMonitor
import com.example.device.NotificationHelper
import com.example.device.SupervisionSyncWorker
import com.example.security.CryptoHelper
import com.example.service.SupervisionService
import com.google.firebase.firestore.FirebaseFirestoreException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChildUiState(
    val isPaired: Boolean = false,
    val isInitializing: Boolean = true,
    val familyId: String? = null,
    val parentUid: String? = null,
    val childName: String = "",
    val device: ChildDevice? = null,
    val offlinePolicy: OfflinePolicyEntity? = null,
    val safeZones: List<SafeZone> = emptyList(),
    val timeRequests: List<TimeRequest> = emptyList(),
    val screenRequests: List<ScreenViewRequest> = emptyList(),
    val isOnline: Boolean = true,
    val pendingSyncCount: Int = 0,
    val deviceAdminActive: Boolean = false,
    val isDeviceOwner: Boolean = false,
    val resetTokenReady: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val hasUsageAccess: Boolean = false,
    val blockedAppsCount: Int = 0,
    val blockedAppLabels: List<String> = emptyList(),
    val syncedAppsCount: Int = 0,
    val isBusy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
) {
    /**
     * Evaluates active lock/bedtime/school/limit rules using live Firestore policy when online
     * or encrypted Room cached policy when offline.
     */
    val effectiveLockReason: String?
        get() {
            val live = device
            if (live != null) return live.effectiveLockReason
            val cached = offlinePolicy ?: return null
            val decryptedReason = CryptoHelper.decrypt(cached.encryptedLockReason)
            return when {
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
        }
}

class ChildViewModel(
    private val appContext: Context,
    private val repository: SafeNestRepository,
    private val dao: SupervisionDao,
    private val prefs: DevicePrefs,
    private val networkMonitor: NetworkMonitor,
    private val currentUserId: String,
    private val displayName: String,
    initialFamilyId: String?,
    initialParentUid: String?,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        ChildUiState(
            familyId = initialFamilyId,
            parentUid = initialParentUid,
            hasLocationPermission = LocationTracker.hasLocationPermission(appContext),
            hasUsageAccess = AppUsageHelper.hasUsageStatsPermission(appContext),
            deviceAdminActive = DevicePolicyHelper.isAdminActive(appContext),
            isDeviceOwner = DevicePolicyHelper.isDeviceOwner(appContext),
            resetTokenReady = DevicePolicyHelper.isResetPasswordTokenReady(appContext),
            isOnline = networkMonitor.isCurrentlyOnline(),
        )
    )
    val uiState: StateFlow<ChildUiState> = _uiState.asStateFlow()

    private var syncJob: Job? = null
    private var lastKnownLockReason: String? = null
    private var lastKnownManualLocked: Boolean = false
    private var firstPolicySnapshotSeen: Boolean = false
    private var hasConfirmedRemoteDevice = false
    private val seenScreenRequestIds = mutableSetOf<String>()
    private var screenReqSeeded = false
    private val seenTimeReqStatuses = mutableMapOf<String, String>()
    private var timeReqSeeded = false

    init {
        observeNetworkAndPending()
        restoreSession()
    }

    private fun observeNetworkAndPending() {
        viewModelScope.launch {
            networkMonitor.onlineFlow.collect { online ->
                val wasOffline = !_uiState.value.isOnline
                _uiState.update { it.copy(isOnline = online) }
                if (online && wasOffline && _uiState.value.isPaired) {
                    flushPendingLocationsAndSync()
                }
                updatePermanentNotification()
            }
        }
        viewModelScope.launch {
            dao.observePendingLocations(currentUserId).collect { queue ->
                _uiState.update { it.copy(pendingSyncCount = queue.size) }
            }
        }
    }

    private fun restoreSession() {
        viewModelScope.launch {
            dao.purgeExpiredPendingLocations(System.currentTimeMillis())
            val cached = dao.getPolicy(currentUserId)
            val saved = prefs.sessionFlow.first()
            val localFamilyId = saved.familyId ?: cached?.familyId
            val localParentUid = saved.parentUid ?: cached?.parentUid
            val candidateFamilyId = _uiState.value.familyId

            if (cached != null) {
                _uiState.update {
                    it.copy(
                        isPaired = true,
                        isInitializing = false,
                        familyId = cached.familyId,
                        parentUid = cached.parentUid,
                        childName = cached.childName,
                        offlinePolicy = cached,
                    )
                }
            }
            when {
                !localFamilyId.isNullOrBlank() -> {
                    _uiState.update {
                        it.copy(
                            isPaired = true,
                            isInitializing = false,
                            familyId = localFamilyId,
                            parentUid = localParentUid ?: cached?.parentUid,
                            childName = saved.childName ?: cached?.childName.orEmpty(),
                        )
                    }
                    startObservingPolicy(localFamilyId)
                    SupervisionSyncWorker.schedule(appContext)
                    updatePermanentNotification()
                }

                !candidateFamilyId.isNullOrBlank() && networkMonitor.isCurrentlyOnline() -> {
                    // Candidate familyId came from user profile (may be a Parent familyId when
                    // switching roles on the same account). Verify the child doc actually exists
                    // before marking paired or issuing telemetry updates.
                    val existing = repository.fetchChildDeviceOnce(candidateFamilyId, currentUserId).getOrNull()
                    if (existing != null) {
                        hasConfirmedRemoteDevice = true
                        prefs.savePairing(candidateFamilyId, existing.parentUid, existing.childName)
                        saveOfflinePolicy(candidateFamilyId, existing)
                        _uiState.update {
                            it.copy(
                                isPaired = true,
                                isInitializing = false,
                                familyId = candidateFamilyId,
                                parentUid = existing.parentUid,
                                childName = existing.childName,
                                device = existing,
                            )
                        }
                        startObservingPolicy(candidateFamilyId)
                        SupervisionSyncWorker.schedule(appContext)
                        updatePermanentNotification()
                        flushPendingLocationsAndSync()
                    } else {
                        _uiState.update {
                            it.copy(
                                isInitializing = false,
                                isPaired = false,
                                familyId = null,
                                parentUid = null,
                            )
                        }
                    }
                }

                else -> {
                    _uiState.update {
                        it.copy(
                            isInitializing = false,
                            isPaired = false,
                            familyId = null,
                            parentUid = null,
                        )
                    }
                }
            }
        }
    }

    fun redeemPairingCode(code: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null, message = null) }
            val battery = DevicePolicyHelper.readBatteryPercent(appContext)
            val adminActive = DevicePolicyHelper.isAdminActive(appContext)
            repository.redeemPairingCodeAtomic(
                rawCode = code,
                displayName = displayName,
                batteryPercent = battery,
                deviceAdminActive = adminActive,
            ).onSuccess { pairing ->
                val finalFamily = pairing.familyId
                val device = pairing.device
                if (finalFamily.isNotBlank()) {
                    hasConfirmedRemoteDevice = true
                    prefs.savePairing(finalFamily, device.parentUid, device.childName)
                    saveOfflinePolicy(finalFamily, device)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            isPaired = true,
                            familyId = finalFamily,
                            parentUid = device.parentUid,
                            childName = device.childName,
                            device = device,
                            message = "Paired successfully with your parent's SafeNest.",
                        )
                    }
                    startObservingPolicy(finalFamily)
                    SupervisionSyncWorker.schedule(appContext)
                    updatePermanentNotification()
                } else {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            error = "Paired, but could not resolve family ID. Please reopen SafeNest.",
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        error = err.localizedMessage ?: "Pairing failed. Double-check the QR code or 12-character code.",
                    )
                }
            }
        }
    }

    private fun startObservingPolicy(familyId: String) {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            launch {
                repository.observeChildDevice(familyId, currentUserId)
                    .catch { error ->
                        val fs = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fs == null && error is CancellationException) throw error
                        Log.w("ChildVM", "Policy observe warning (offline fallback active)", fs ?: error)
                    }
                    .collect { device ->
                        if (device == null) {
                            // Parent deleted/unpaired this child device (or doc no longer exists)
                            hasConfirmedRemoteDevice = false
                            lastKnownLockReason = null
                            lastKnownManualLocked = false
                            firstPolicySnapshotSeen = false
                            if (networkMonitor.isCurrentlyOnline()) {
                                repository.clearUserFamilyId()
                            }
                            clearLocalChildState()
                            _uiState.update {
                                it.copy(
                                    isPaired = false,
                                    familyId = null,
                                    parentUid = null,
                                    device = null,
                                    offlinePolicy = null,
                                    safeZones = emptyList(),
                                    timeRequests = emptyList(),
                                    screenRequests = emptyList(),
                                    blockedAppsCount = 0,
                                    syncedAppsCount = 0,
                                    message = "This device was removed from the parent dashboard.",
                                )
                            }
                            syncJob?.cancel()
                        } else {
                            val wasConfirmed = hasConfirmedRemoteDevice
                            hasConfirmedRemoteDevice = true
                            saveOfflinePolicy(familyId, device)
                            prefs.savePairing(familyId, device.parentUid, device.childName)
                            prefs.saveSyncedParentPinHash(device.parentPinHash, device.parentPinSalt)
                            val wasReason = lastKnownLockReason
                            val wasManual = lastKnownManualLocked
                            val isInitial = !firstPolicySnapshotSeen
                            firstPolicySnapshotSeen = true
                            val nowReason = device.effectiveLockReason
                            lastKnownLockReason = nowReason
                            lastKnownManualLocked = device.locked
                            _uiState.update {
                                it.copy(
                                    isPaired = true,
                                    device = device,
                                    parentUid = device.parentUid,
                                    childName = device.childName,
                                )
                            }
                            if (nowReason != null && !isInitial && (wasReason == null || (device.locked && !wasManual))) {
                                NotificationHelper.postAlert(
                                    context = appContext,
                                    title = "Phone Paused",
                                    body = nowReason,
                                    tagKey = "child_lock_state",
                                    urgent = true,
                                )
                                if (!LockOverlayActivity.isSnoozed()) {
                                    LockOverlayActivity.show(appContext, nowReason)
                                }
                                if (device.locked && !wasManual) {
                                    DevicePolicyHelper.lockDeviceIfAllowed(appContext)
                                }
                            } else if (nowReason == null && wasReason != null) {
                                NotificationHelper.postAlert(
                                    context = appContext,
                                    title = "Phone Unlocked",
                                    body = "Your parent removed the pause.",
                                    tagKey = "child_lock_state",
                                    urgent = false,
                                )
                                LockOverlayActivity.dismiss(appContext)
                            }
                            updatePermanentNotification()
                            if (!wasConfirmed && networkMonitor.isCurrentlyOnline()) {
                                flushPendingLocationsAndSync()
                            }
                        }
                    }
            }
            launch {
                repository.observeSafeZones(familyId, currentUserId, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                    }
                    .collect { zones -> _uiState.update { it.copy(safeZones = zones) } }
            }
            launch {
                repository.observeAppRules(familyId, currentUserId, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                    }
                    .collect { rules ->
                        val blockedRules = rules.filter { it.blocked || it.isLimitReached }
                        val blocked = blockedRules.map { it.packageName }
                        val blockedLabels = blockedRules.map { it.appLabel.ifBlank { it.packageName } }
                        val allowed = rules
                            .filter { !it.blocked && !it.isLimitReached }
                            .map { it.packageName }
                        DevicePolicyHelper.applyBlockedPackages(appContext, blocked, allowed)
                        _uiState.update {
                            it.copy(
                                blockedAppsCount = blocked.size,
                                blockedAppLabels = blockedLabels,
                                syncedAppsCount = rules.size,
                            )
                        }
                    }
            }
            launch {
                repository.observeSecurityActions(familyId, currentUserId, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                    }
                    .collect { actions ->
                        actions.firstOrNull {
                            it.actionType == "RESET_PASSWORD" && it.status == "PENDING"
                        }?.let { pending ->
                            val newPass = pending.tempPasscode.orEmpty()
                            if (newPass.length in 4..24) {
                                val (ok, note) = DevicePolicyHelper.resetPasswordWithEscrowedToken(appContext, newPass)
                                repository.completeSecurityAction(familyId, currentUserId, pending.id, ok, note)
                                _uiState.update { it.copy(message = note) }
                            }
                        }
                    }
            }
            launch {
                repository.observeTimeRequests(familyId, currentUserId, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                    }
                    .collect { reqs ->
                        if (timeReqSeeded) {
                            reqs.forEach { req ->
                                val prev = seenTimeReqStatuses[req.id]
                                if (prev == "PENDING" && (req.status == "APPROVED" || req.status == "DENIED")) {
                                    NotificationHelper.postAlert(
                                        context = appContext,
                                        title = if (req.status == "APPROVED") "Extra Time Approved!" else "Extra Time Denied",
                                        body = if (req.status == "APPROVED") "Parent added +${req.requestedMinutes} min to today's limit."
                                        else "Parent declined your +${req.requestedMinutes} min request.",
                                        tagKey = "time_req_${req.id}",
                                        urgent = req.status == "APPROVED",
                                    )
                                }
                            }
                        } else {
                            timeReqSeeded = true
                        }
                        reqs.forEach { seenTimeReqStatuses[it.id] = it.status }
                        _uiState.update { it.copy(timeRequests = reqs) }
                    }
            }
            launch {
                repository.observeScreenRequests(familyId, currentUserId, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                    }
                    .collect { reqs ->
                        if (screenReqSeeded) {
                            reqs.filter { it.status == "PENDING" && it.id !in seenScreenRequestIds }.forEach { req ->
                                NotificationHelper.postAlert(
                                    context = appContext,
                                    title = "Screen View Request",
                                    body = "Your parent asked to view your screen. Open SafeNest to Accept or Decline.",
                                    tagKey = "screen_req_${req.id}",
                                    urgent = true,
                                )
                            }
                        } else {
                            screenReqSeeded = true
                        }
                        seenScreenRequestIds.addAll(reqs.map { it.id })
                        _uiState.update { it.copy(screenRequests = reqs) }
                    }
            }
        }
    }

    private suspend fun saveOfflinePolicy(familyId: String, device: ChildDevice) {
        val entity = OfflinePolicyEntity(
            childUid = device.childUid.ifBlank { currentUserId },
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
        dao.upsertPolicy(entity)
        _uiState.update { it.copy(offlinePolicy = entity) }
    }

    fun refreshDeviceState() {
        val admin = DevicePolicyHelper.isAdminActive(appContext)
        val owner = DevicePolicyHelper.isDeviceOwner(appContext)
        val locPerm = LocationTracker.hasLocationPermission(appContext)
        val usagePerm = AppUsageHelper.hasUsageStatsPermission(appContext)
        val tokenReady = if (owner) DevicePolicyHelper.ensureResetPasswordToken(appContext) else false
        _uiState.update {
            it.copy(
                deviceAdminActive = admin,
                isDeviceOwner = owner,
                resetTokenReady = tokenReady,
                hasLocationPermission = locPerm,
                hasUsageAccess = usagePerm,
            )
        }
        if (hasConfirmedRemoteDevice && _uiState.value.isPaired && networkMonitor.isCurrentlyOnline()) {
            syncTelemetryOnly()
        }
    }

    fun syncAppUsageNow() {
        val familyId = _uiState.value.familyId ?: return
        val parentUid = _uiState.value.parentUid ?: _uiState.value.device?.parentUid ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            val (totalMinutes, apps) = AppUsageHelper.collectTodayAppUsage(appContext)
            if (totalMinutes > 0L) {
                prefs.setUsedTodayMinutes(totalMinutes)
                recordTodayDailyUsage(totalMinutes)
            }
            if (networkMonitor.isCurrentlyOnline()) {
                repository.syncAppUsageStats(familyId, parentUid, apps)
                    .onSuccess {
                        syncTelemetryOnly()
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                syncedAppsCount = apps.size,
                                message = "Synced ${apps.size} apps (${BedtimeHelper.formatDuration(totalMinutes)} today).",
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(isBusy = false, error = err.localizedMessage ?: "Failed to sync app usage.")
                        }
                    }
            } else {
                _uiState.update {
                    it.copy(isBusy = false, message = "Offline: saved today's usage locally (${BedtimeHelper.formatDuration(totalMinutes)}).")
                }
            }
        }
    }

    fun checkInLocationNow() {
        val familyId = _uiState.value.familyId ?: return
        val parentUid = _uiState.value.parentUid ?: _uiState.value.device?.parentUid ?: return
        val childName = _uiState.value.childName.ifBlank { displayName.ifBlank { "Child" } }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            val fix = LocationTracker.fetchCurrentLocation(appContext)
            if (fix == null) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        error = "Location unavailable. Grant Location permission and turn on GPS to check in.",
                    )
                }
                return@launch
            }
            val battery = DevicePolicyHelper.readBatteryPercent(appContext)
            val adminActive = DevicePolicyHelper.isAdminActive(appContext)
            val used = prefs.sessionFlow.first().usedTodayMinutes

            if (networkMonitor.isCurrentlyOnline()) {
                val prev = _uiState.value.device
                repository.updateChildTelemetry(
                    familyId = familyId,
                    childUid = currentUserId,
                    batteryPercent = battery,
                    usedTodayMinutes = used,
                    deviceAdminActive = adminActive,
                    onlineStatus = "ONLINE",
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    accuracyMeters = fix.accuracyMeters,
                    locationLabel = fix.label,
                )
                repository.recordLocationAndCheckZones(
                    familyId = familyId,
                    parentUid = parentUid,
                    childName = childName,
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    accuracyMeters = fix.accuracyMeters,
                    label = fix.label,
                    source = "MANUAL_CHECKIN",
                    previousLat = prev?.lastLatitude,
                    previousLon = prev?.lastLongitude,
                ).onSuccess {
                    _uiState.update {
                        it.copy(isBusy = false, message = "Shared live location (${fix.label}) with parent.")
                    }
                }.onFailure {
                    queueOfflineLocation(familyId, parentUid, fix.latitude, fix.longitude, fix.accuracyMeters, fix.label, fix.source)
                    _uiState.update {
                        it.copy(isBusy = false, message = "Saved location offline — will sync when connected.")
                    }
                }
            } else {
                queueOfflineLocation(familyId, parentUid, fix.latitude, fix.longitude, fix.accuracyMeters, fix.label, fix.source)
                _uiState.update {
                    it.copy(isBusy = false, message = "Offline: saved location to queue. Will sync when back online.")
                }
            }
        }
    }

    private suspend fun queueOfflineLocation(
        familyId: String,
        parentUid: String,
        lat: Double,
        lon: Double,
        acc: Double,
        label: String,
        source: String,
    ) {
        val now = System.currentTimeMillis()
        dao.insertPendingLocation(
            PendingLocationEntity(
                familyId = familyId,
                childUid = currentUserId,
                parentUid = parentUid,
                latitude = lat,
                longitude = lon,
                accuracyMeters = acc,
                label = label,
                source = source,
                recordedAtMillis = now,
                expiresAtMillis = now + THIRTY_DAYS_MILLIS,
            )
        )
    }

    fun flushPendingLocationsAndSync() {
        val familyId = _uiState.value.familyId ?: return
        if (!hasConfirmedRemoteDevice) return
        viewModelScope.launch {
            syncTelemetryOnly()
            val pending = dao.getPendingLocations(currentUserId)
            val childName = _uiState.value.childName.ifBlank { "Child" }
            for (item in pending) {
                if (item.expiresAtMillis < System.currentTimeMillis()) {
                    dao.deletePendingLocation(item.id)
                    continue
                }
                val res = repository.recordLocationAndCheckZones(
                    familyId = item.familyId,
                    parentUid = item.parentUid,
                    childName = childName,
                    latitude = item.latitude,
                    longitude = item.longitude,
                    accuracyMeters = item.accuracyMeters,
                    label = item.label,
                    source = item.source,
                )
                if (res.isSuccess) {
                    dao.deletePendingLocation(item.id)
                }
            }
            repository.purgeExpiredHistory30Days(familyId, currentUserId)
        }
    }

    private fun syncTelemetryOnly() {
        val familyId = _uiState.value.familyId ?: return
        if (!hasConfirmedRemoteDevice) return
        viewModelScope.launch {
            val battery = DevicePolicyHelper.readBatteryPercent(appContext)
            val adminActive = DevicePolicyHelper.isAdminActive(appContext)
            val tokenReady = DevicePolicyHelper.isResetPasswordTokenReady(appContext)
            val used = prefs.sessionFlow.first().usedTodayMinutes
            repository.updateChildTelemetry(
                familyId = familyId,
                childUid = currentUserId,
                batteryPercent = battery,
                usedTodayMinutes = used,
                deviceAdminActive = adminActive,
                onlineStatus = if (networkMonitor.isCurrentlyOnline()) "ONLINE" else "OFFLINE",
                resetTokenReady = tokenReady,
            )
        }
    }

    fun logPracticeScreenTime(addMinutes: Long) {
        viewModelScope.launch {
            val current = prefs.sessionFlow.first().usedTodayMinutes
            val next = (current + addMinutes).coerceIn(0L, 1440L)
            prefs.setUsedTodayMinutes(next)
            recordTodayDailyUsage(next)
            val cached = _uiState.value.offlinePolicy
            if (cached != null) {
                val updated = cached.copy(usedTodayMinutes = next)
                dao.upsertPolicy(updated)
                _uiState.update { it.copy(offlinePolicy = updated) }
            }
            if (networkMonitor.isCurrentlyOnline()) {
                syncTelemetryOnly()
            }
            updatePermanentNotification()
        }
    }

    private suspend fun recordTodayDailyUsage(minutes: Long) {
        val now = System.currentTimeMillis()
        val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        dao.upsertDailyUsage(
            DailyUsageEntity(
                childUid = currentUserId,
                dateKey = key,
                usedMinutes = minutes.coerceIn(0L, 1440L),
                updatedAtMillis = now,
            )
        )
        dao.purgeExpiredDailyUsage(now - THIRTY_DAYS_MILLIS)
    }

    fun sendSosNow() {
        val familyId = _uiState.value.familyId ?: return
        val parentUid = _uiState.value.parentUid ?: _uiState.value.device?.parentUid ?: return
        val childName = _uiState.value.childName.ifBlank { displayName.ifBlank { "Child" } }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            val fix = if (LocationTracker.hasLocationPermission(appContext)) {
                LocationTracker.fetchCurrentLocation(appContext)
            } else null
            if (fix != null && networkMonitor.isCurrentlyOnline()) {
                repository.updateChildTelemetry(
                    familyId = familyId,
                    childUid = currentUserId,
                    batteryPercent = DevicePolicyHelper.readBatteryPercent(appContext),
                    usedTodayMinutes = prefs.sessionFlow.first().usedTodayMinutes,
                    deviceAdminActive = DevicePolicyHelper.isAdminActive(appContext),
                    onlineStatus = "ONLINE",
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    accuracyMeters = fix.accuracyMeters,
                    locationLabel = fix.label,
                )
            }
            repository.sendSosAlert(
                familyId = familyId,
                parentUid = parentUid,
                childName = childName,
                latitude = fix?.latitude,
                longitude = fix?.longitude,
                label = fix?.label,
            ).onSuccess {
                _uiState.update { it.copy(isBusy = false, message = "SOS emergency alert sent to your parent.") }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Could not send SOS alert.") }
            }
        }
    }

    fun requestMoreTime(minutes: Long, reason: String) {
        val familyId = _uiState.value.familyId ?: return
        val parentUid = _uiState.value.parentUid ?: _uiState.value.device?.parentUid ?: return
        val childName = _uiState.value.childName.ifBlank { displayName.ifBlank { "Child" } }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.createTimeRequest(
                familyId = familyId,
                parentUid = parentUid,
                childName = childName,
                requestedMinutes = minutes,
                reason = reason,
            ).onSuccess {
                _uiState.update { it.copy(isBusy = false, message = "Sent +${minutes}m request to your parent.") }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Could not send request.") }
            }
        }
    }

    fun respondToScreenRequest(requestId: String, accepted: Boolean, note: String) {
        val familyId = _uiState.value.familyId ?: return
        viewModelScope.launch {
            repository.respondToScreenRequest(familyId, currentUserId, requestId, accepted, note)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            message = if (accepted) "Screen-view consent granted for this session."
                            else "Declined screen-view request.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = err.localizedMessage ?: "Could not respond.") }
                }
        }
    }

    private suspend fun clearLocalChildState() {
        dao.clearPolicy(currentUserId)
        dao.clearPendingLocations(currentUserId)
        dao.clearDailyUsage(currentUserId)
        prefs.clearPairing()
        SupervisionSyncWorker.cancel(appContext)
        SupervisionService.stop(appContext)
    }

    fun unpairSelf() {
        val familyId = _uiState.value.familyId ?: return
        viewModelScope.launch {
            if (!networkMonitor.isCurrentlyOnline()) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        error = "Internet connection required to remove this phone from the parent dashboard.",
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(isBusy = true, error = null) }
            val result = repository.unpairChild(familyId, currentUserId, deleteAsParent = false)
            if (result.isSuccess) {
                hasConfirmedRemoteDevice = false
                lastKnownLockReason = null
                lastKnownManualLocked = false
                firstPolicySnapshotSeen = false
                syncJob?.cancel()
                clearLocalChildState()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        isPaired = false,
                        familyId = null,
                        parentUid = null,
                        device = null,
                        offlinePolicy = null,
                        safeZones = emptyList(),
                        timeRequests = emptyList(),
                        screenRequests = emptyList(),
                        blockedAppsCount = 0,
                        blockedAppLabels = emptyList(),
                        syncedAppsCount = 0,
                        message = "Device deleted and unpaired from both phones.",
                    )
                }
            } else {
                val err = result.exceptionOrNull()
                val fsCode = generateSequence<Throwable>(err) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()?.code
                if (fsCode == FirebaseFirestoreException.Code.NOT_FOUND) {
                    hasConfirmedRemoteDevice = false
                    lastKnownLockReason = null
                    lastKnownManualLocked = false
                    firstPolicySnapshotSeen = false
                    syncJob?.cancel()
                    repository.clearUserFamilyId()
                    clearLocalChildState()
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            isPaired = false,
                            familyId = null,
                            parentUid = null,
                            device = null,
                            offlinePolicy = null,
                            safeZones = emptyList(),
                            timeRequests = emptyList(),
                            screenRequests = emptyList(),
                            blockedAppsCount = 0,
                            blockedAppLabels = emptyList(),
                            syncedAppsCount = 0,
                            message = "Device was already removed. Local pairing cleared.",
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            error = err?.localizedMessage ?: "Could not delete device right now. Please try again.",
                        )
                    }
                }
            }
        }
    }

    fun updatePermanentNotification() {
        if (!_uiState.value.isPaired) return
        val statusText = when {
            _uiState.value.effectiveLockReason != null ->
                appContext.getString(R.string.notif_supervision_locked_body)
            !_uiState.value.isOnline ->
                appContext.getString(R.string.notif_supervision_offline_body)
            else ->
                appContext.getString(R.string.notif_supervision_body)
        }
        SupervisionService.showOrUpdate(appContext, statusText)
    }

    fun clearBanner() {
        _uiState.update { it.copy(message = null, error = null) }
    }
}
