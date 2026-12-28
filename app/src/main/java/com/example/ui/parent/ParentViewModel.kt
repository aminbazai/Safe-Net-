package com.example.ui.parent

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AlertType
import com.example.data.model.AppRule
import com.example.data.model.ChildDevice
import com.example.data.model.Family
import com.example.data.model.LocationPoint
import com.example.data.model.PairingCode
import com.example.data.model.SafeZone
import com.example.data.model.SafetyAlert
import com.example.data.model.ScreenViewRequest
import com.example.data.model.SecurityAction
import com.example.data.model.TimeRequest
import com.example.data.remote.SafeNestRepository
import com.example.device.NotificationHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ParentUiState(
    val isInitializing: Boolean = true,
    val family: Family? = null,
    val children: List<ChildDevice> = emptyList(),
    val selectedChildUid: String? = null,
    val pairingCodes: List<PairingCode> = emptyList(),
    val activeQrCode: PairingCode? = null,
    val locationHistory: List<LocationPoint> = emptyList(),
    val safeZones: List<SafeZone> = emptyList(),
    val alerts: List<SafetyAlert> = emptyList(),
    val appRules: List<AppRule> = emptyList(),
    val securityActions: List<SecurityAction> = emptyList(),
    val timeRequests: List<TimeRequest> = emptyList(),
    val screenRequests: List<ScreenViewRequest> = emptyList(),
    val isBusy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
) {
    val selectedChild: ChildDevice?
        get() = children.firstOrNull { it.childUid == selectedChildUid } ?: children.firstOrNull()
}

class ParentViewModel(
    private val repository: SafeNestRepository,
    private val currentUserId: String,
    private val displayName: String,
    private val appContext: Context? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ParentUiState())
    val uiState: StateFlow<ParentUiState> = _uiState.asStateFlow()

    private var childrenJob: Job? = null
    private var codesJob: Job? = null
    private var detailsJob: Job? = null
    private val seenAlertIds = mutableSetOf<String>()
    private var alertsSeeded = false

    init {
        bootstrapFamily()
    }

    private fun bootstrapFamily() {
        viewModelScope.launch {
            _uiState.update { it.copy(isInitializing = true, error = null) }
            repository.ensureParentFamily(displayName)
                .onSuccess { family ->
                    _uiState.update { it.copy(isInitializing = false, family = family) }
                    observeChildren(family.id)
                    observePairingCodes()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isInitializing = false,
                            error = err.localizedMessage ?: "Could not initialize family profile.",
                        )
                    }
                }
        }
    }

    private fun observeChildren(familyId: String) {
        childrenJob?.cancel()
        childrenJob = viewModelScope.launch {
            repository.observeChildren(familyId, currentUserId)
                .catch { error ->
                    val fs = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fs == null && error is CancellationException) throw error
                    Log.w("ParentVM", "observeChildren error", fs ?: error)
                    _uiState.update { it.copy(error = (fs ?: error).message ?: "Failed to load devices.") }
                }
                .collect { list ->
                    val currentSelected = _uiState.value.selectedChildUid
                    val nextSelected = when {
                        list.any { it.childUid == currentSelected } -> currentSelected
                        else -> list.firstOrNull()?.childUid
                    }
                    _uiState.update { it.copy(children = list, selectedChildUid = nextSelected) }
                    if (nextSelected != null) {
                        observeChildDetails(familyId, nextSelected)
                    } else {
                        detailsJob?.cancel()
                        _uiState.update {
                            it.copy(
                                locationHistory = emptyList(),
                                safeZones = emptyList(),
                                alerts = emptyList(),
                                appRules = emptyList(),
                                securityActions = emptyList(),
                                timeRequests = emptyList(),
                                screenRequests = emptyList(),
                            )
                        }
                    }
                }
        }
    }

    private fun observePairingCodes() {
        codesJob?.cancel()
        codesJob = viewModelScope.launch {
            repository.observeParentPairingCodes(currentUserId)
                .catch { error ->
                    val fs = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fs == null && error is CancellationException) throw error
                    Log.w("ParentVM", "observePairingCodes error", fs ?: error)
                }
                .collect { codes ->
                    val latestPending = codes.firstOrNull {
                        it.status == "PENDING" && it.expiresAtMillis > System.currentTimeMillis()
                    }
                    _uiState.update { it.copy(pairingCodes = codes, activeQrCode = latestPending) }
                }
        }
    }

    private fun observeChildDetails(familyId: String, childUid: String) {
        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            launch {
                repository.observeLocationHistory(familyId, childUid, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                        Log.w("ParentVM", "history error", e)
                    }
                    .collect { pts -> _uiState.update { it.copy(locationHistory = pts) } }
            }
            launch {
                repository.observeSafeZones(familyId, childUid, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                        Log.w("ParentVM", "zones error", e)
                    }
                    .collect { zones -> _uiState.update { it.copy(safeZones = zones) } }
            }
            launch {
                repository.observeAlerts(familyId, childUid, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                        Log.w("ParentVM", "alerts error", e)
                    }
                    .collect { alerts ->
                        if (appContext != null) {
                            if (alertsSeeded) {
                                alerts.filter { !it.acknowledged && it.id !in seenAlertIds }.forEach { alert ->
                                    val type = AlertType.safeParse(alert.type)
                                    val urgent = type == AlertType.SOS ||
                                        type == AlertType.ZONE_EXIT ||
                                        type == AlertType.TIME_REQUEST ||
                                        type == AlertType.SCREEN_SHARE
                                    if (type in setOf(
                                            AlertType.SOS,
                                            AlertType.ZONE_ENTER,
                                            AlertType.ZONE_EXIT,
                                            AlertType.TIME_REQUEST,
                                            AlertType.SCREEN_SHARE,
                                            AlertType.PAIRED,
                                        )
                                    ) {
                                        NotificationHelper.postAlert(
                                            context = appContext,
                                            title = alert.title,
                                            body = alert.message,
                                            tagKey = "parent_alert_${alert.id}",
                                            urgent = urgent,
                                        )
                                    }
                                }
                            } else {
                                alertsSeeded = true
                            }
                        }
                        seenAlertIds.addAll(alerts.map { it.id })
                        _uiState.update { it.copy(alerts = alerts) }
                    }
            }
            launch {
                repository.observeAppRules(familyId, childUid, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                        Log.w("ParentVM", "appRules error", e)
                    }
                    .collect { rules -> _uiState.update { it.copy(appRules = rules) } }
            }
            launch {
                repository.observeSecurityActions(familyId, childUid, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                        Log.w("ParentVM", "securityActions error", e)
                    }
                    .collect { actions -> _uiState.update { it.copy(securityActions = actions) } }
            }
            launch {
                repository.observeTimeRequests(familyId, childUid, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                        Log.w("ParentVM", "timeRequests error", e)
                    }
                    .collect { reqs -> _uiState.update { it.copy(timeRequests = reqs) } }
            }
            launch {
                repository.observeScreenRequests(familyId, childUid, currentUserId)
                    .catch { e ->
                        if (e is CancellationException && e.cause !is FirebaseFirestoreException) throw e
                        Log.w("ParentVM", "screenRequests error", e)
                    }
                    .collect { reqs -> _uiState.update { it.copy(screenRequests = reqs) } }
            }
        }
    }

    fun selectChild(childUid: String) {
        val familyId = _uiState.value.family?.id ?: return
        _uiState.update { it.copy(selectedChildUid = childUid) }
        observeChildDetails(familyId, childUid)
    }

    fun generatePairingCode(childName: String) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.createOneTimePairingCode(familyId, childName)
                .onSuccess { code ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeQrCode = code,
                            message = "One-time QR code ready (valid for 15 minutes).",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, error = err.localizedMessage ?: "Failed to create QR code.")
                    }
                }
        }
    }

    fun cancelPairingCode(code: String) {
        viewModelScope.launch {
            repository.expirePairingCode(code)
                .onSuccess { _uiState.update { it.copy(message = "Pairing code cancelled.") } }
                .onFailure { err -> _uiState.update { it.copy(error = err.localizedMessage) } }
        }
    }

    fun toggleLock(child: ChildDevice, lock: Boolean, reason: String) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.updateChildLock(familyId, child, lock, reason)
                .onSuccess {
                    val msg = when {
                        lock && !child.deviceAdminActive ->
                            "${child.childName}'s phone paused! Enable Device Admin on the child phone for instant hardware screen lock."
                        lock -> "${child.childName}'s phone locked & paused."
                        else -> "${child.childName}'s phone unlocked."
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            message = msg,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Update failed.") }
                }
        }
    }

    fun saveSchedule(
        child: ChildDevice,
        dailyLimitMinutes: Long,
        bedtimeEnabled: Boolean,
        bedtimeStartHour: Int,
        bedtimeStartMinute: Int,
        bedtimeEndHour: Int,
        bedtimeEndMinute: Int,
        locationSharingEnabled: Boolean,
        schoolModeEnabled: Boolean = child.schoolModeEnabled,
        schoolStartHour: Int = child.schoolStartHour.toInt(),
        schoolStartMinute: Int = child.schoolStartMinute.toInt(),
        schoolEndHour: Int = child.schoolEndHour.toInt(),
        schoolEndMinute: Int = child.schoolEndMinute.toInt(),
    ) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.updateChildSchedule(
                familyId = familyId,
                childUid = child.childUid,
                dailyLimitMinutes = dailyLimitMinutes,
                bedtimeEnabled = bedtimeEnabled,
                bedtimeStartHour = bedtimeStartHour,
                bedtimeStartMinute = bedtimeStartMinute,
                bedtimeEndHour = bedtimeEndHour,
                bedtimeEndMinute = bedtimeEndMinute,
                locationSharingEnabled = locationSharingEnabled,
                schoolModeEnabled = schoolModeEnabled,
                schoolStartHour = schoolStartHour,
                schoolStartMinute = schoolStartMinute,
                schoolEndHour = schoolEndHour,
                schoolEndMinute = schoolEndMinute,
            ).onSuccess {
                _uiState.update { it.copy(isBusy = false, message = "Schedule & limits synced to ${child.childName}.") }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Could not save schedule.") }
            }
        }
    }

    fun addSafeZone(
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        notifyOnEnter: Boolean,
        notifyOnExit: Boolean,
    ) {
        val familyId = _uiState.value.family?.id ?: return
        val child = _uiState.value.selectedChild ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.createSafeZone(
                familyId = familyId,
                childUid = child.childUid,
                name = name,
                latitude = latitude,
                longitude = longitude,
                radiusMeters = radiusMeters,
                notifyOnEnter = notifyOnEnter,
                notifyOnExit = notifyOnExit,
            ).onSuccess {
                _uiState.update { it.copy(isBusy = false, message = "Safe zone '$name' added.") }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Could not create safe zone.") }
            }
        }
    }

    fun toggleZoneActive(zone: SafeZone, active: Boolean) {
        val familyId = _uiState.value.family?.id ?: return
        val child = _uiState.value.selectedChild ?: return
        viewModelScope.launch {
            repository.toggleSafeZone(familyId, child.childUid, zone.id, active)
                .onFailure { err -> _uiState.update { it.copy(error = err.localizedMessage) } }
        }
    }

    fun deleteZone(zone: SafeZone) {
        val familyId = _uiState.value.family?.id ?: return
        val child = _uiState.value.selectedChild ?: return
        viewModelScope.launch {
            repository.deleteSafeZone(familyId, child.childUid, zone.id)
                .onSuccess { _uiState.update { it.copy(message = "Removed safe zone '${zone.name}'.") } }
                .onFailure { err -> _uiState.update { it.copy(error = err.localizedMessage) } }
        }
    }

    fun acknowledgeAlert(alert: SafetyAlert) {
        val familyId = _uiState.value.family?.id ?: return
        val child = _uiState.value.selectedChild ?: return
        viewModelScope.launch {
            repository.acknowledgeAlert(familyId, child.childUid, alert.id)
        }
    }

    fun purgeExpiredHistory() {
        val familyId = _uiState.value.family?.id ?: return
        val child = _uiState.value.selectedChild ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            repository.purgeExpiredHistory30Days(familyId, child.childUid)
                .onSuccess { removed ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            message = if (removed > 0) "Removed $removed expired items older than 30 days."
                            else "All history is within the 30-day retention window.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, error = err.localizedMessage) }
                }
        }
    }

    fun unpairSelectedChild(child: ChildDevice) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.unpairChild(familyId, child.childUid, deleteAsParent = true)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            message = "Deleted ${child.childName}'s device from your dashboard.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            error = err.localizedMessage ?: "Could not delete device. Check internet and try again.",
                        )
                    }
                }
        }
    }

    fun toggleAppBlocked(child: ChildDevice, rule: AppRule, blocked: Boolean) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            repository.setAppBlocked(familyId, child, rule, blocked)
                .onSuccess {
                    _uiState.update {
                        it.copy(message = if (blocked) "Blocked ${rule.appLabel}." else "Allowed ${rule.appLabel}.")
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = err.localizedMessage ?: "Could not update app rule.") }
                }
        }
    }

    fun quickBlockPopularApp(child: ChildDevice, packageName: String, appLabel: String, blocked: Boolean) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.quickSetAppBlocked(familyId, child, packageName, appLabel, blocked)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            message = if (blocked) "$appLabel blocked on ${child.childName}'s phone."
                            else "$appLabel allowed on ${child.childName}'s phone.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            error = err.localizedMessage ?: "Could not update $appLabel rule.",
                        )
                    }
                }
        }
    }

    fun syncParentPinHashToChildren(pinHash: String?, pinSalt: String?) {
        val familyId = _uiState.value.family?.id ?: return
        val targets = _uiState.value.children
        if (targets.isEmpty()) return
        viewModelScope.launch {
            var syncedCount = 0
            for (child in targets) {
                if (repository.syncParentPinHash(familyId, child.childUid, pinHash, pinSalt).isSuccess) {
                    syncedCount++
                }
            }
            if (syncedCount > 0) {
                _uiState.update {
                    it.copy(
                        message = if (pinHash.isNullOrBlank()) "Removed Parent PIN from $syncedCount child phone(s)."
                        else "Synced Parent PIN to $syncedCount child phone(s). Child cannot change or delete SafeNest without it.",
                    )
                }
            }
        }
    }

    fun requestPasswordReset(child: ChildDevice, tempPasscode: String) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.requestPasswordReset(familyId, child, tempPasscode)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            message = "Password reset queued for ${child.childName}. It applies automatically when online.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Could not queue reset.") }
                }
        }
    }

    fun setAppDailyLimit(child: ChildDevice, rule: AppRule, minutes: Long) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            repository.setAppDailyLimit(familyId, child, rule, minutes)
                .onSuccess {
                    val label = if (minutes == 0L) "No daily limit" else "${minutes}m/day"
                    _uiState.update { it.copy(message = "${rule.appLabel}: $label.") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = err.localizedMessage ?: "Could not set app limit.") }
                }
        }
    }

    fun respondToTimeRequest(child: ChildDevice, request: TimeRequest, approved: Boolean) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.respondToTimeRequest(familyId, child, request, approved)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            message = if (approved) "Approved +${request.requestedMinutes}m and unlocked ${child.childName}'s phone."
                            else "Denied extra time request.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Could not respond.") }
                }
        }
    }

    fun requestScreenView(child: ChildDevice) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            repository.requestScreenView(familyId, child)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            message = "Sent screen-view request to ${child.childName}. Waiting for explicit consent.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, error = err.localizedMessage ?: "Could not send request.") }
                }
        }
    }

    fun endScreenView(child: ChildDevice, requestId: String) {
        val familyId = _uiState.value.family?.id ?: return
        viewModelScope.launch {
            repository.endScreenView(familyId, child.childUid, requestId, "Ended by parent")
                .onSuccess { _uiState.update { it.copy(message = "Screen-view session ended.") } }
                .onFailure { err -> _uiState.update { it.copy(error = err.localizedMessage) } }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(message = null, error = null) }
    }
}
