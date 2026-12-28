package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.Calendar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

const val THIRTY_DAYS_MILLIS = 30L * 24L * 60L * 60L * 1000L

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class UserRole {
    PARENT,
    CHILD;

    companion object {
        fun safeParse(raw: String?): UserRole? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

enum class PairingStatus {
    PENDING,
    REDEEMED,
    EXPIRED;

    companion object {
        fun safeParse(raw: String?): PairingStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: EXPIRED
    }
}

enum class AlertType {
    ZONE_ENTER,
    ZONE_EXIT,
    LOCKED,
    UNLOCKED,
    BEDTIME,
    PAIRED,
    UNPAIRED,
    LIMIT_REACHED,
    APP_BLOCKED,
    PASSWORD_RESET,
    SOS,
    TIME_REQUEST,
    SCREEN_SHARE;

    companion object {
        fun safeParse(raw: String?): AlertType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LOCKED
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "",
    val displayName: String = "",
    val familyId: String? = null,
    val childName: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class Family(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val familyName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class PairingCode(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val familyId: String = "",
    val code: String = "",
    val childName: String = "",
    val status: String = PairingStatus.PENDING.name,
    val redeemedByUid: String? = null,
    val expiresAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ChildDevice(
    @DocumentId val id: String = "",
    val childUid: String = "",
    val parentUid: String = "",
    val memberUids: List<String> = emptyList(),
    val childName: String = "",
    val deviceName: String = "",
    val pairingCode: String? = null,
    val locked: Boolean = false,
    val lockReason: String = "",
    val dailyLimitMinutes: Long = 120L,
    val usedTodayMinutes: Long = 0L,
    val bedtimeEnabled: Boolean = true,
    val bedtimeStartHour: Long = 21L,
    val bedtimeStartMinute: Long = 30L,
    val bedtimeEndHour: Long = 7L,
    val bedtimeEndMinute: Long = 0L,
    val schoolModeEnabled: Boolean = false,
    val schoolStartHour: Long = 8L,
    val schoolStartMinute: Long = 0L,
    val schoolEndHour: Long = 14L,
    val schoolEndMinute: Long = 0L,
    val deviceAdminActive: Boolean = false,
    val supervisionVisible: Boolean = true,
    val locationSharingEnabled: Boolean = true,
    val batteryPercent: Long = 100L,
    val onlineStatus: String = "ONLINE",
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val lastAccuracyMeters: Double? = null,
    val lastLocationLabel: String? = null,
    val resetTokenReady: Boolean = false,
    val parentPinHash: String? = null,
    val parentPinSalt: String? = null,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val hasSyncedParentPin: Boolean
        get() = !parentPinHash.isNullOrBlank() && !parentPinSalt.isNullOrBlank()

    fun verifyParentPin(pin: String): Boolean {
        val h = parentPinHash?.takeIf { it.isNotBlank() } ?: return true
        val s = parentPinSalt?.takeIf { it.isNotBlank() } ?: return true
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val candidate = digest.digest("$s:${pin.trim()}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return java.security.MessageDigest.isEqual(h.toByteArray(), candidate.toByteArray())
    }

    val isInBedtimeWindow: Boolean
        get() = BedtimeHelper.isNowInBedtime(
            enabled = bedtimeEnabled,
            startHour = bedtimeStartHour.toInt(),
            startMinute = bedtimeStartMinute.toInt(),
            endHour = bedtimeEndHour.toInt(),
            endMinute = bedtimeEndMinute.toInt(),
        )

    val isInSchoolModeWindow: Boolean
        get() = BedtimeHelper.isNowInBedtime(
            enabled = schoolModeEnabled,
            startHour = schoolStartHour.toInt(),
            startMinute = schoolStartMinute.toInt(),
            endHour = schoolEndHour.toInt(),
            endMinute = schoolEndMinute.toInt(),
        )

    val isDailyLimitReached: Boolean
        get() = dailyLimitMinutes > 0L && usedTodayMinutes >= dailyLimitMinutes

    val effectiveLockReason: String?
        get() = when {
            locked -> lockReason.ifBlank { "Paused by parent" }
            isInBedtimeWindow -> "Bedtime schedule (${BedtimeHelper.formatWindow(bedtimeStartHour.toInt(), bedtimeStartMinute.toInt(), bedtimeEndHour.toInt(), bedtimeEndMinute.toInt())})"
            isInSchoolModeWindow -> "School Mode (${BedtimeHelper.formatWindow(schoolStartHour.toInt(), schoolStartMinute.toInt(), schoolEndHour.toInt(), schoolEndMinute.toInt())})"
            isDailyLimitReached -> "Daily screen-time limit reached ($dailyLimitMinutes min)"
            else -> null
        }
}

@Keep
@IgnoreExtraProperties
data class LocationPoint(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val memberUids: List<String> = emptyList(),
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val label: String = "",
    val source: String = "GPS",
    @ServerTimestamp val recordedAt: Timestamp? = null,
    val expiresAtMillis: Long = 0L,
)

@Keep
@IgnoreExtraProperties
data class SafeZone(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val memberUids: List<String> = emptyList(),
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val radiusMeters: Double = 200.0,
    val notifyOnEnter: Boolean = true,
    val notifyOnExit: Boolean = true,
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class SafetyAlert(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val memberUids: List<String> = emptyList(),
    val type: String = AlertType.LOCKED.name,
    val title: String = "",
    val message: String = "",
    val zoneName: String? = null,
    val acknowledged: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    val expiresAtMillis: Long = 0L,
)

@Keep
@IgnoreExtraProperties
data class AppRule(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val memberUids: List<String> = emptyList(),
    val packageName: String = "",
    val appLabel: String = "",
    val usageMinutesToday: Long = 0L,
    val blocked: Boolean = false,
    val dailyLimitMinutes: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val isLimitReached: Boolean
        get() = dailyLimitMinutes > 0L && usageMinutesToday >= dailyLimitMinutes

    companion object {
        fun toSafeDocId(packageName: String): String =
            packageName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
    }
}

@Keep
@IgnoreExtraProperties
data class SecurityAction(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val memberUids: List<String> = emptyList(),
    val actionType: String = "RESET_PASSWORD",
    val status: String = "PENDING",
    val tempPasscode: String? = null,
    val resultNote: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class TimeRequest(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val memberUids: List<String> = emptyList(),
    val requestedMinutes: Long = 15L,
    val reason: String = "",
    val status: String = "PENDING",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    val expiresAtMillis: Long = 0L,
)

@Keep
@IgnoreExtraProperties
data class ScreenViewRequest(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val memberUids: List<String> = emptyList(),
    val status: String = "PENDING",
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    val expiresAtMillis: Long = 0L,
)

object BedtimeHelper {
    fun isNowInBedtime(
        enabled: Boolean,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!enabled) return false
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val start = startHour * 60 + startMinute
        val end = endHour * 60 + endMinute
        if (start == end) return false
        return if (start < end) {
            nowMinutes in start until end
        } else {
            nowMinutes >= start || nowMinutes < end
        }
    }

    fun formatTime(hour: Int, minute: Int): String = "%02d:%02d".format(hour, minute)

    fun formatWindow(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int): String =
        "${formatTime(startHour, startMinute)}–${formatTime(endHour, endMinute)}"

    fun formatDuration(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }
}

object GeoHelper {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_METERS * c
    }

    fun formatDistance(meters: Double): String = if (meters >= 1000.0) {
        "%.1f km".format(meters / 1000.0)
    } else {
        "${meters.toInt()} m"
    }

    fun formatCoords(lat: Double, lon: Double): String =
        "%.4f, %.4f".format(lat, lon)
}
