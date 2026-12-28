package com.example.data.remote

import android.content.Context
import android.os.Build
import com.example.R
import com.example.data.model.AlertType
import com.example.data.model.AppRule
import com.example.data.model.ChildDevice
import com.example.data.model.Family
import com.example.data.model.GeoHelper
import com.example.data.model.LocationPoint
import com.example.data.model.PairingCode
import com.example.data.model.PairingStatus
import com.example.data.model.SafeZone
import com.example.data.model.SafetyAlert
import com.example.data.model.ScreenViewRequest
import com.example.data.model.SecurityAction
import com.example.data.model.THIRTY_DAYS_MILLIS
import com.example.data.model.TimeRequest
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.device.InstalledAppUsage
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

data class PairingResult(
    val familyId: String,
    val device: ChildDevice,
)

class SafeNestRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google before continuing.")

    private fun generatePairingCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString(12) {
            repeat(12) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
    }

    private fun <T> Flow<T>.logAndRethrow(uid: String, op: OperationType, path: String): Flow<T> =
        catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val ex = firestoreError ?: (error as? Exception)
            if (ex != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(ex, op, path)
            }
            throw error
        }

    // --- User Profile ---

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logAndRethrow(userId, OperationType.GET, path)
        )
    }

    suspend fun saveUserRole(
        role: UserRole,
        displayName: String,
        familyId: String? = null,
        childName: String? = null,
    ): Result<Unit> {
        var path = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            val safeName = displayName.trim().ifBlank { "Family Member" }.take(60)
            val existing = ref.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "role" to role.name,
                    "displayName" to safeName,
                    "familyId" to familyId?.takeIf { it.isNotBlank() },
                    "childName" to childName?.trim()?.takeIf { it.isNotBlank() }?.take(40),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null }
                ref.set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "role" to role.name,
                    "displayName" to safeName,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                familyId?.takeIf { it.isNotBlank() }?.let { updates["familyId"] = it }
                childName?.trim()?.takeIf { it.isNotBlank() }?.take(40)?.let { updates["childName"] = it }
                ref.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- Parent Family Setup ---

    suspend fun ensureParentFamily(displayName: String): Result<Family> {
        var path = "families"
        return try {
            val uid = requireUserId()
            val querySnap = db.collection("families")
                .whereEqualTo("parentUid", uid)
                .get()
                .await()
            val existingDoc = querySnap.documents.firstOrNull()
            val family: Family = if (existingDoc != null) {
                existingDoc.toObject(Family::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: Family(id = existingDoc.id, parentUid = uid, familyName = "My Family")
            } else {
                val familyId = "fam_${uid.take(18)}"
                val ref = db.collection("families").document(familyId)
                path = ref.path
                val familyName = "${displayName.trim().ifBlank { "My" }.substringBefore(" ")}'s Family".take(60)
                val payload = mapOf(
                    "parentUid" to uid,
                    "familyName" to familyName,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                ref.set(payload).await()
                Family(id = familyId, parentUid = uid, familyName = familyName)
            }
            // Persist familyId pointer on parent user profile
            saveUserRole(UserRole.PARENT, displayName, familyId = family.id)
            Result.success(family)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- One-Time QR Pairing ---

    suspend fun createOneTimePairingCode(familyId: String, childName: String): Result<PairingCode> {
        var path = "pairingCodes"
        return try {
            val uid = requireUserId()
            val cleanName = childName.trim().ifBlank { "Child Phone" }.take(40)
            val code = generatePairingCode()
            val expiresAtMillis = System.currentTimeMillis() + 15L * 60L * 1000L
            val ref = db.collection("pairingCodes").document(code)
            path = ref.path
            val payload = mapOf(
                "parentUid" to uid,
                "familyId" to familyId,
                "code" to code,
                "childName" to cleanName,
                "status" to PairingStatus.PENDING.name,
                "expiresAtMillis" to expiresAtMillis,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            Result.success(
                PairingCode(
                    id = code,
                    parentUid = uid,
                    familyId = familyId,
                    code = code,
                    childName = cleanName,
                    status = PairingStatus.PENDING.name,
                    expiresAtMillis = expiresAtMillis,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeParentPairingCodes(parentUid: String): Flow<List<PairingCode>> = flow {
        val path = "pairingCodes"
        emitAll(
            db.collection("pairingCodes")
                .whereEqualTo("parentUid", parentUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PairingCode::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                        .take(10)
                }
                .logAndRethrow(parentUid, OperationType.LIST, path)
        )
    }

    suspend fun expirePairingCode(code: String): Result<Unit> {
        val path = "pairingCodes/$code"
        return try {
            requireUserId()
            db.collection("pairingCodes").document(code).update(
                mapOf(
                    "status" to PairingStatus.EXPIRED.name,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically redeems a single-use QR pairing code AND links this child device
     * under /families/{familyId}/children/{childUid} in one Firestore WriteBatch.
     */
    suspend fun redeemPairingCodeAtomic(
        rawCode: String,
        displayName: String,
        batteryPercent: Int,
        deviceAdminActive: Boolean,
    ): Result<PairingResult> {
        val normalized = rawCode
            .removePrefix("SAFENEST:")
            .trim()
            .replace("-", "")
            .replace(" ", "")
            .uppercase()
            .substringBefore(":")
        if (normalized.length !in 8..32 || !normalized.matches(Regex("^[A-Z0-9]+$"))) {
            return Result.failure(IllegalArgumentException("Invalid pairing code format. Enter the 12-character code shown on the Parent phone."))
        }
        var path = "pairingCodes/$normalized"
        return try {
            val childUid = requireUserId()
            val codeRef = db.collection("pairingCodes").document(normalized)
            val codeSnap = codeRef.get().await()
            if (!codeSnap.exists()) {
                return Result.failure(IllegalArgumentException("Pairing code not found or already expired."))
            }
            val codeObj = codeSnap.toObject(PairingCode::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Could not read pairing code details."))

            if (PairingStatus.safeParse(codeObj.status) != PairingStatus.PENDING) {
                return Result.failure(IllegalStateException("This pairing code was already used or cancelled."))
            }
            if (codeObj.expiresAtMillis <= System.currentTimeMillis()) {
                return Result.failure(IllegalStateException("This pairing code has expired. Generate a fresh QR code on the Parent phone."))
            }

            val familyId = codeObj.familyId
            val parentUid = codeObj.parentUid
            val memberUids = listOf(parentUid, childUid)
            val childRef = db.collection("families").document(familyId).collection("children").document(childUid)
            val deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".take(60)
            val childName = codeObj.childName.ifBlank { displayName.ifBlank { "Child Phone" } }.take(40)
            path = childRef.path

            val childPayload = mapOf(
                "childUid" to childUid,
                "parentUid" to parentUid,
                "memberUids" to memberUids,
                "childName" to childName,
                "deviceName" to deviceName,
                "pairingCode" to normalized,
                "locked" to false,
                "lockReason" to "",
                "dailyLimitMinutes" to 120L,
                "usedTodayMinutes" to 0L,
                "bedtimeEnabled" to false,
                "bedtimeStartHour" to 21L,
                "bedtimeStartMinute" to 30L,
                "bedtimeEndHour" to 7L,
                "bedtimeEndMinute" to 0L,
                "deviceAdminActive" to deviceAdminActive,
                "supervisionVisible" to true,
                "locationSharingEnabled" to true,
                "batteryPercent" to batteryPercent.coerceIn(0, 100).toLong(),
                "onlineStatus" to "ONLINE",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            val batch = db.batch()
            batch.update(
                codeRef,
                mapOf(
                    "status" to PairingStatus.REDEEMED.name,
                    "redeemedByUid" to childUid,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.set(childRef, childPayload)
            batch.commit().await()

            // Log pairing alert transparently
            createAlertInternal(
                familyId = familyId,
                childUid = childUid,
                parentUid = parentUid,
                type = AlertType.PAIRED,
                title = "Phone Paired",
                message = "$childName's $deviceName connected via one-time QR code.",
            )

            saveUserRole(
                role = UserRole.CHILD,
                displayName = displayName.ifBlank { childName },
                familyId = familyId,
                childName = childName,
            )

            Result.success(
                PairingResult(
                    familyId = familyId,
                    device = ChildDevice(
                        id = childUid,
                        childUid = childUid,
                        parentUid = parentUid,
                        memberUids = memberUids,
                        childName = childName,
                        deviceName = deviceName,
                        pairingCode = normalized,
                        supervisionVisible = true,
                        batteryPercent = batteryPercent.toLong(),
                        deviceAdminActive = deviceAdminActive,
                        onlineStatus = "ONLINE",
                    ),
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- Observing Children & Policy ---

    fun observeChildren(familyId: String, parentUid: String): Flow<List<ChildDevice>> = flow {
        val path = "families/$familyId/children"
        emitAll(
            db.collection("families").document(familyId).collection("children")
                .whereArrayContains("memberUids", parentUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChildDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.childName.lowercase() }
                }
                .logAndRethrow(parentUid, OperationType.LIST, path)
        )
    }

    fun observeChildDevice(familyId: String, childUid: String): Flow<ChildDevice?> = flow {
        val path = "families/$familyId/children/$childUid"
        emitAll(
            db.collection("families").document(familyId).collection("children").document(childUid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(ChildDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logAndRethrow(childUid, OperationType.GET, path)
        )
    }

    suspend fun fetchChildDeviceOnce(familyId: String, childUid: String): Result<ChildDevice?> {
        val path = "families/$familyId/children/$childUid"
        return try {
            requireUserId()
            val snap = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .get()
                .await()
            val device = if (snap.exists()) {
                snap.toObject(ChildDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(device)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    // --- Parent Controls ---

    suspend fun updateChildLock(
        familyId: String,
        child: ChildDevice,
        locked: Boolean,
        reason: String,
    ): Result<Unit> {
        val path = "families/$familyId/children/${child.childUid}"
        return try {
            val uid = requireUserId()
            val cleanReason = if (locked) reason.trim().ifBlank { "Paused by parent" }.take(120) else ""
            db.collection("families").document(familyId)
                .collection("children").document(child.childUid)
                .update(
                    mapOf(
                        "locked" to locked,
                        "lockReason" to cleanReason,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()

            createAlertInternal(
                familyId = familyId,
                childUid = child.childUid,
                parentUid = uid,
                type = if (locked) AlertType.LOCKED else AlertType.UNLOCKED,
                title = if (locked) "${child.childName} paused" else "${child.childName} unlocked",
                message = if (locked) "Device locked: $cleanReason" else "Parent removed the instant pause.",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateChildSchedule(
        familyId: String,
        childUid: String,
        dailyLimitMinutes: Long,
        bedtimeEnabled: Boolean,
        bedtimeStartHour: Int,
        bedtimeStartMinute: Int,
        bedtimeEndHour: Int,
        bedtimeEndMinute: Int,
        locationSharingEnabled: Boolean,
        schoolModeEnabled: Boolean = false,
        schoolStartHour: Int = 8,
        schoolStartMinute: Int = 0,
        schoolEndHour: Int = 14,
        schoolEndMinute: Int = 0,
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .update(
                    mapOf(
                        "dailyLimitMinutes" to dailyLimitMinutes.coerceIn(0L, 1440L),
                        "bedtimeEnabled" to bedtimeEnabled,
                        "bedtimeStartHour" to bedtimeStartHour.coerceIn(0, 23).toLong(),
                        "bedtimeStartMinute" to bedtimeStartMinute.coerceIn(0, 59).toLong(),
                        "bedtimeEndHour" to bedtimeEndHour.coerceIn(0, 23).toLong(),
                        "bedtimeEndMinute" to bedtimeEndMinute.coerceIn(0, 59).toLong(),
                        "locationSharingEnabled" to locationSharingEnabled,
                        "schoolModeEnabled" to schoolModeEnabled,
                        "schoolStartHour" to schoolStartHour.coerceIn(0, 23).toLong(),
                        "schoolStartMinute" to schoolStartMinute.coerceIn(0, 59).toLong(),
                        "schoolEndHour" to schoolEndHour.coerceIn(0, 23).toLong(),
                        "schoolEndMinute" to schoolEndMinute.coerceIn(0, 59).toLong(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun clearUserFamilyId(): Result<Unit> {
        var path = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            val snap = ref.get().await()
            if (snap.exists() && snap.contains("familyId")) {
                ref.update(
                    mapOf(
                        "familyId" to FieldValue.delete(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private suspend fun deleteSubcollectionDocs(
        familyId: String,
        childUid: String,
        subcollection: String,
        queryUid: String,
    ) {
        try {
            val docs = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection(subcollection)
                .whereArrayContains("memberUids", queryUid)
                .get()
                .await()
                .documents
            for (chunk in docs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(
                "SafeNestRepo",
                "Skipping cleanup of $subcollection for child=$childUid: ${e.message}",
            )
        }
    }

    suspend fun unpairChild(
        familyId: String,
        childUid: String,
        deleteAsParent: Boolean = false,
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid"
        return try {
            val callerUid = requireUserId()
            val memberDeletable = listOf("locationHistory", "alerts", "timeRequests", "screenRequests")
            val parentOnlyDeletable = listOf("safeZones", "appRules", "securityActions")
            val collectionsToDelete = if (deleteAsParent) {
                memberDeletable + parentOnlyDeletable
            } else {
                memberDeletable
            }
            for (sub in collectionsToDelete) {
                deleteSubcollectionDocs(familyId, childUid, sub, callerUid)
            }
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .delete()
                .await()
            if (!deleteAsParent) {
                clearUserFamilyId()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Child Telemetry & Location ---

    suspend fun updateChildTelemetry(
        familyId: String,
        childUid: String,
        batteryPercent: Int,
        usedTodayMinutes: Long,
        deviceAdminActive: Boolean,
        onlineStatus: String,
        latitude: Double? = null,
        longitude: Double? = null,
        accuracyMeters: Double? = null,
        locationLabel: String? = null,
        resetTokenReady: Boolean? = null,
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid"
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "batteryPercent" to batteryPercent.coerceIn(0, 100).toLong(),
                "usedTodayMinutes" to usedTodayMinutes.coerceIn(0L, 1440L),
                "deviceAdminActive" to deviceAdminActive,
                "onlineStatus" to onlineStatus,
                "lastSeenAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (resetTokenReady != null) {
                updates["resetTokenReady"] = resetTokenReady
            }
            if (latitude != null && longitude != null) {
                updates["lastLatitude"] = latitude.coerceIn(-90.0, 90.0)
                updates["lastLongitude"] = longitude.coerceIn(-180.0, 180.0)
                updates["lastAccuracyMeters"] = (accuracyMeters ?: 0.0).coerceIn(0.0, 50000.0)
                updates["lastLocationLabel"] = (locationLabel ?: GeoHelper.formatCoords(latitude, longitude)).take(120)
            }
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .update(updates)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordLocationAndCheckZones(
        familyId: String,
        parentUid: String,
        childName: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        label: String,
        source: String,
        previousLat: Double? = null,
        previousLon: Double? = null,
    ): Result<Unit> {
        val childUid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "families/$familyId/children/$childUid/locationHistory"
        return try {
            val expiresAtMillis = System.currentTimeMillis() + THIRTY_DAYS_MILLIS
            val memberUids = listOf(parentUid, childUid)
            val docRef = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("locationHistory").document()

            docRef.set(
                mapOf(
                    "parentUid" to parentUid,
                    "childUid" to childUid,
                    "memberUids" to memberUids,
                    "latitude" to latitude.coerceIn(-90.0, 90.0),
                    "longitude" to longitude.coerceIn(-180.0, 180.0),
                    "accuracyMeters" to accuracyMeters.coerceIn(0.0, 50000.0),
                    "label" to label.take(120),
                    "source" to source,
                    "recordedAt" to FieldValue.serverTimestamp(),
                    "expiresAtMillis" to expiresAtMillis,
                )
            ).await()

            // Evaluate active safe zones for entry/exit transitions
            val zonesSnap = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("safeZones")
                .whereArrayContains("memberUids", childUid)
                .get()
                .await()
            val zones = zonesSnap.toObjects(SafeZone::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .filter { it.active }

            for (zone in zones) {
                val nowDist = GeoHelper.distanceMeters(latitude, longitude, zone.latitude, zone.longitude)
                val nowInside = nowDist <= zone.radiusMeters
                val prevInside = if (previousLat != null && previousLon != null) {
                    GeoHelper.distanceMeters(previousLat, previousLon, zone.latitude, zone.longitude) <= zone.radiusMeters
                } else {
                    !nowInside
                }
                if (nowInside && !prevInside && zone.notifyOnEnter) {
                    createAlertInternal(
                        familyId = familyId,
                        childUid = childUid,
                        parentUid = parentUid,
                        type = AlertType.ZONE_ENTER,
                        title = "Arrived at ${zone.name}",
                        message = "$childName entered safe zone ${zone.name} (${GeoHelper.formatDistance(nowDist)} from center).",
                        zoneName = zone.name,
                    )
                } else if (!nowInside && prevInside && zone.notifyOnExit) {
                    createAlertInternal(
                        familyId = familyId,
                        childUid = childUid,
                        parentUid = parentUid,
                        type = AlertType.ZONE_EXIT,
                        title = "Left ${zone.name}",
                        message = "$childName left safe zone ${zone.name} (${GeoHelper.formatDistance(nowDist)} away).",
                        zoneName = zone.name,
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeLocationHistory(familyId: String, childUid: String, currentUid: String): Flow<List<LocationPoint>> = flow {
        val path = "families/$familyId/children/$childUid/locationHistory"
        emitAll(
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("locationHistory")
                .whereArrayContains("memberUids", currentUid)
                .snapshots()
                .map { snap ->
                    val cutoff = System.currentTimeMillis() - THIRTY_DAYS_MILLIS
                    snap.toObjects(LocationPoint::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { (it.recordedAt?.toDate()?.time ?: System.currentTimeMillis()) >= cutoff }
                        .sortedByDescending { it.recordedAt ?: Timestamp(0, 0) }
                        .take(50)
                }
                .logAndRethrow(currentUid, OperationType.LIST, path)
        )
    }

    // --- Safe Zones ---

    fun observeSafeZones(familyId: String, childUid: String, currentUid: String): Flow<List<SafeZone>> = flow {
        val path = "families/$familyId/children/$childUid/safeZones"
        emitAll(
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("safeZones")
                .whereArrayContains("memberUids", currentUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(SafeZone::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .logAndRethrow(currentUid, OperationType.LIST, path)
        )
    }

    suspend fun createSafeZone(
        familyId: String,
        childUid: String,
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        notifyOnEnter: Boolean,
        notifyOnExit: Boolean,
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid/safeZones"
        return try {
            val parentUid = requireUserId()
            val cleanName = name.trim().take(50)
            require(cleanName.isNotEmpty()) { "Zone name is required." }
            val ref = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("safeZones").document()
            ref.set(
                mapOf(
                    "parentUid" to parentUid,
                    "childUid" to childUid,
                    "memberUids" to listOf(parentUid, childUid),
                    "name" to cleanName,
                    "latitude" to latitude.coerceIn(-90.0, 90.0),
                    "longitude" to longitude.coerceIn(-180.0, 180.0),
                    "radiusMeters" to radiusMeters.coerceIn(50.0, 5000.0),
                    "notifyOnEnter" to notifyOnEnter,
                    "notifyOnExit" to notifyOnExit,
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleSafeZone(familyId: String, childUid: String, zoneId: String, active: Boolean): Result<Unit> {
        val path = "families/$familyId/children/$childUid/safeZones/$zoneId"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("safeZones").document(zoneId)
                .update(
                    mapOf(
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSafeZone(familyId: String, childUid: String, zoneId: String): Result<Unit> {
        val path = "families/$familyId/children/$childUid/safeZones/$zoneId"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("safeZones").document(zoneId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Alerts & 30-Day Retention ---

    fun observeAlerts(familyId: String, childUid: String, currentUid: String): Flow<List<SafetyAlert>> = flow {
        val path = "families/$familyId/children/$childUid/alerts"
        emitAll(
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("alerts")
                .whereArrayContains("memberUids", currentUid)
                .snapshots()
                .map { snap ->
                    val cutoff = System.currentTimeMillis() - THIRTY_DAYS_MILLIS
                    snap.toObjects(SafetyAlert::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { (it.createdAt?.toDate()?.time ?: System.currentTimeMillis()) >= cutoff }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                        .take(40)
                }
                .logAndRethrow(currentUid, OperationType.LIST, path)
        )
    }

    suspend fun acknowledgeAlert(familyId: String, childUid: String, alertId: String): Result<Unit> {
        val path = "families/$familyId/children/$childUid/alerts/$alertId"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("alerts").document(alertId)
                .update(mapOf("acknowledged" to true))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun purgeExpiredHistory30Days(familyId: String, childUid: String): Result<Int> {
        val path = "families/$familyId/children/$childUid"
        return try {
            val uid = requireUserId()
            val now = System.currentTimeMillis()
            var removed = 0
            val locRef = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("locationHistory")
            val expiredLocs = locRef.whereArrayContains("memberUids", uid).get().await()
            expiredLocs.documents
                .filter { ((it.getLong("expiresAtMillis") ?: Long.MAX_VALUE) < now) }
                .forEach {
                    it.reference.delete().await()
                    removed++
                }
            val alertRef = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("alerts")
            val expiredAlerts = alertRef.whereArrayContains("memberUids", uid).get().await()
            expiredAlerts.documents
                .filter { ((it.getLong("expiresAtMillis") ?: Long.MAX_VALUE) < now) }
                .forEach {
                    it.reference.delete().await()
                    removed++
                }
            Result.success(removed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- App Usage & Block/Allow Rules ---

    fun observeAppRules(familyId: String, childUid: String, currentUid: String): Flow<List<AppRule>> = flow {
        val path = "families/$familyId/children/$childUid/appRules"
        emitAll(
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("appRules")
                .whereArrayContains("memberUids", currentUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(AppRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareByDescending<AppRule> { it.blocked }
                                .thenByDescending { it.usageMinutesToday }
                                .thenBy { it.appLabel.lowercase() }
                        )
                }
                .logAndRethrow(currentUid, OperationType.LIST, path)
        )
    }

    suspend fun syncAppUsageStats(
        familyId: String,
        parentUid: String,
        apps: List<InstalledAppUsage>,
    ): Result<Unit> {
        val childUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "families/$familyId/children/$childUid/appRules"
        return try {
            val rulesCol = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("appRules")
            val existingDocs = rulesCol.whereArrayContains("memberUids", childUid).get().await()
                .documents.map { it.id }.toSet()
            val memberUids = listOf(parentUid, childUid)

            for (app in apps.take(30)) {
                val docId = AppRule.toSafeDocId(app.packageName)
                val docRef = rulesCol.document(docId)
                if (docId in existingDocs) {
                    docRef.update(
                        mapOf(
                            "appLabel" to app.appLabel.take(80),
                            "usageMinutesToday" to app.usageMinutesToday.coerceIn(0L, 1440L),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "parentUid" to parentUid,
                            "childUid" to childUid,
                            "memberUids" to memberUids,
                            "packageName" to app.packageName.take(160),
                            "appLabel" to app.appLabel.take(80),
                            "usageMinutesToday" to app.usageMinutesToday.coerceIn(0L, 1440L),
                            "blocked" to false,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setAppBlocked(
        familyId: String,
        child: ChildDevice,
        rule: AppRule,
        blocked: Boolean,
    ): Result<Unit> {
        val docId = rule.id.ifBlank { AppRule.toSafeDocId(rule.packageName) }
        val path = "families/$familyId/children/${child.childUid}/appRules/$docId"
        return try {
            val parentUid = requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(child.childUid)
                .collection("appRules").document(docId)
                .update(
                    mapOf(
                        "blocked" to blocked,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            createAlertInternal(
                familyId = familyId,
                childUid = child.childUid,
                parentUid = parentUid,
                type = AlertType.APP_BLOCKED,
                title = if (blocked) "Blocked ${rule.appLabel}" else "Allowed ${rule.appLabel}",
                message = if (blocked) "${child.childName} cannot open ${rule.appLabel} while Device Owner rules are active."
                else "${rule.appLabel} is allowed again.",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Allows the Parent to block or allow a popular app (TikTok, YouTube, PUBG, etc.)
     * directly from the Parent dashboard even before the Child phone runs UsageStats sync.
     */
    suspend fun quickSetAppBlocked(
        familyId: String,
        child: ChildDevice,
        packageName: String,
        appLabel: String,
        blocked: Boolean,
    ): Result<Unit> {
        val docId = AppRule.toSafeDocId(packageName)
        val path = "families/$familyId/children/${child.childUid}/appRules/$docId"
        return try {
            val parentUid = requireUserId()
            val ref = db.collection("families").document(familyId)
                .collection("children").document(child.childUid)
                .collection("appRules").document(docId)
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "blocked" to blocked,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "parentUid" to parentUid,
                        "childUid" to child.childUid,
                        "memberUids" to listOf(parentUid, child.childUid),
                        "packageName" to packageName.take(160),
                        "appLabel" to appLabel.take(80),
                        "usageMinutesToday" to 0L,
                        "blocked" to blocked,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            createAlertInternal(
                familyId = familyId,
                childUid = child.childUid,
                parentUid = parentUid,
                type = AlertType.APP_BLOCKED,
                title = if (blocked) "Blocked $appLabel" else "Allowed $appLabel",
                message = if (blocked) "$appLabel was blocked by parent. Enforced on ${child.childName}'s phone."
                else "$appLabel is allowed again on ${child.childName}'s phone.",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Syncs a salted SHA-256 hash of the Parent Security PIN (never plaintext) to the
     * child document so the child cannot unpair, switch role, sign out, or bypass lock.
     */
    suspend fun syncParentPinHash(
        familyId: String,
        childUid: String,
        pinHash: String?,
        pinSalt: String?,
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid"
        return try {
            requireUserId()
            val payload = if (pinHash.isNullOrBlank() || pinSalt.isNullOrBlank()) {
                mapOf(
                    "parentPinHash" to FieldValue.delete(),
                    "parentPinSalt" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            } else {
                mapOf(
                    "parentPinHash" to pinHash,
                    "parentPinSalt" to pinSalt,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            }
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .update(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Device Owner Password Reset Actions ---

    fun observeSecurityActions(familyId: String, childUid: String, currentUid: String): Flow<List<SecurityAction>> = flow {
        val path = "families/$familyId/children/$childUid/securityActions"
        emitAll(
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("securityActions")
                .whereArrayContains("memberUids", currentUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(SecurityAction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                        .take(10)
                }
                .logAndRethrow(currentUid, OperationType.LIST, path)
        )
    }

    suspend fun requestPasswordReset(
        familyId: String,
        child: ChildDevice,
        tempPasscode: String,
    ): Result<Unit> {
        val cleanPass = tempPasscode.trim()
        if (cleanPass.length !in 4..24) {
            return Result.failure(IllegalArgumentException("Temporary lock PIN/password must be 4 to 24 characters."))
        }
        val path = "families/$familyId/children/${child.childUid}/securityActions"
        return try {
            val parentUid = requireUserId()
            val ref = db.collection("families").document(familyId)
                .collection("children").document(child.childUid)
                .collection("securityActions").document()
            ref.set(
                mapOf(
                    "parentUid" to parentUid,
                    "childUid" to child.childUid,
                    "memberUids" to listOf(parentUid, child.childUid),
                    "actionType" to "RESET_PASSWORD",
                    "status" to "PENDING",
                    "tempPasscode" to cleanPass,
                    "resultNote" to "Waiting for child device to apply resetPasswordWithToken",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            createAlertInternal(
                familyId = familyId,
                childUid = child.childUid,
                parentUid = parentUid,
                type = AlertType.PASSWORD_RESET,
                title = "Password reset requested",
                message = "Queued Device Owner screen-lock password reset for ${child.childName}.",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun completeSecurityAction(
        familyId: String,
        childUid: String,
        actionId: String,
        success: Boolean,
        note: String,
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid/securityActions/$actionId"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("securityActions").document(actionId)
                .update(
                    mapOf(
                        "status" to if (success) "COMPLETED" else "FAILED",
                        "tempPasscode" to "",
                        "resultNote" to note.take(160),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setAppDailyLimit(
        familyId: String,
        child: ChildDevice,
        rule: AppRule,
        dailyLimitMinutes: Long,
    ): Result<Unit> {
        val docId = rule.id.ifBlank { AppRule.toSafeDocId(rule.packageName) }
        val path = "families/$familyId/children/${child.childUid}/appRules/$docId"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(child.childUid)
                .collection("appRules").document(docId)
                .update(
                    mapOf(
                        "dailyLimitMinutes" to dailyLimitMinutes.coerceIn(0L, 1440L),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- SOS Emergency Alert ---

    suspend fun sendSosAlert(
        familyId: String,
        parentUid: String,
        childName: String,
        latitude: Double?,
        longitude: Double?,
        label: String?,
    ): Result<Unit> {
        val childUid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "families/$familyId/children/$childUid/alerts"
        return try {
            val coordsText = if (latitude != null && longitude != null) {
                " Location: ${label?.takeIf { it.isNotBlank() } ?: GeoHelper.formatCoords(latitude, longitude)} (${GeoHelper.formatCoords(latitude, longitude)})"
            } else {
                " Location unavailable."
            }
            createAlertInternal(
                familyId = familyId,
                childUid = childUid,
                parentUid = parentUid,
                type = AlertType.SOS,
                title = "SOS from $childName",
                message = "Urgent help requested by $childName.$coordsText",
                zoneName = label?.take(60),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // --- Extra Screen-Time Requests ---

    fun observeTimeRequests(familyId: String, childUid: String, currentUid: String): Flow<List<TimeRequest>> = flow {
        val path = "families/$familyId/children/$childUid/timeRequests"
        emitAll(
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("timeRequests")
                .whereArrayContains("memberUids", currentUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(TimeRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                        .take(15)
                }
                .logAndRethrow(currentUid, OperationType.LIST, path)
        )
    }

    suspend fun createTimeRequest(
        familyId: String,
        parentUid: String,
        childName: String,
        requestedMinutes: Long,
        reason: String,
    ): Result<Unit> {
        val childUid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "families/$familyId/children/$childUid/timeRequests"
        return try {
            val safeMins = requestedMinutes.coerceIn(5L, 120L)
            val safeReason = reason.trim().ifBlank { "Need a little more time" }.take(120)
            val ref = db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("timeRequests").document()
            ref.set(
                mapOf(
                    "parentUid" to parentUid,
                    "childUid" to childUid,
                    "memberUids" to listOf(parentUid, childUid),
                    "requestedMinutes" to safeMins,
                    "reason" to safeReason,
                    "status" to "PENDING",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "expiresAtMillis" to (System.currentTimeMillis() + THIRTY_DAYS_MILLIS),
                )
            ).await()
            createAlertInternal(
                familyId = familyId,
                childUid = childUid,
                parentUid = parentUid,
                type = AlertType.TIME_REQUEST,
                title = "$childName asked for +${safeMins}m",
                message = "Reason: $safeReason",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun respondToTimeRequest(
        familyId: String,
        child: ChildDevice,
        request: TimeRequest,
        approved: Boolean,
    ): Result<Unit> {
        val path = "families/$familyId/children/${child.childUid}/timeRequests/${request.id}"
        return try {
            val parentUid = requireUserId()
            val reqRef = db.collection("families").document(familyId)
                .collection("children").document(child.childUid)
                .collection("timeRequests").document(request.id)
            reqRef.update(
                mapOf(
                    "status" to if (approved) "APPROVED" else "DENIED",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            if (approved) {
                val updates = mutableMapOf<String, Any>(
                    "locked" to false,
                    "lockReason" to "",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (child.dailyLimitMinutes > 0L) {
                    val baseLimit = maxOf(child.dailyLimitMinutes, child.usedTodayMinutes)
                    updates["dailyLimitMinutes"] = (baseLimit + request.requestedMinutes).coerceIn(0L, 1440L)
                }
                if (child.isInBedtimeWindow) {
                    updates["bedtimeEnabled"] = false
                }
                if (child.isInSchoolModeWindow) {
                    updates["schoolModeEnabled"] = false
                }
                db.collection("families").document(familyId)
                    .collection("children").document(child.childUid)
                    .update(updates)
                    .await()
            }
            createAlertInternal(
                familyId = familyId,
                childUid = child.childUid,
                parentUid = parentUid,
                type = AlertType.TIME_REQUEST,
                title = if (approved) "Approved +${request.requestedMinutes}m" else "Extra time denied",
                message = if (approved) "Parent added +${request.requestedMinutes} min to today's limit."
                else "Parent declined the +${request.requestedMinutes} min request.",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Consented Live Screen View Handshake ---

    fun observeScreenRequests(familyId: String, childUid: String, currentUid: String): Flow<List<ScreenViewRequest>> = flow {
        val path = "families/$familyId/children/$childUid/screenRequests"
        emitAll(
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("screenRequests")
                .whereArrayContains("memberUids", currentUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ScreenViewRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                        .take(10)
                }
                .logAndRethrow(currentUid, OperationType.LIST, path)
        )
    }

    suspend fun requestScreenView(
        familyId: String,
        child: ChildDevice,
        note: String = "Parent asked to view your screen right now.",
    ): Result<Unit> {
        val path = "families/$familyId/children/${child.childUid}/screenRequests"
        return try {
            val parentUid = requireUserId()
            val ref = db.collection("families").document(familyId)
                .collection("children").document(child.childUid)
                .collection("screenRequests").document()
            ref.set(
                mapOf(
                    "parentUid" to parentUid,
                    "childUid" to child.childUid,
                    "memberUids" to listOf(parentUid, child.childUid),
                    "status" to "PENDING",
                    "note" to note.trim().take(160),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "expiresAtMillis" to (System.currentTimeMillis() + THIRTY_DAYS_MILLIS),
                )
            ).await()
            createAlertInternal(
                familyId = familyId,
                childUid = child.childUid,
                parentUid = parentUid,
                type = AlertType.SCREEN_SHARE,
                title = "Screen view requested",
                message = "Waiting for explicit approval on ${child.childName}'s phone.",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun respondToScreenRequest(
        familyId: String,
        childUid: String,
        requestId: String,
        accepted: Boolean,
        note: String,
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid/screenRequests/$requestId"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("screenRequests").document(requestId)
                .update(
                    mapOf(
                        "status" to if (accepted) "ACCEPTED" else "DECLINED",
                        "note" to note.trim().take(160),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun endScreenView(
        familyId: String,
        childUid: String,
        requestId: String,
        note: String = "Session ended",
    ): Result<Unit> {
        val path = "families/$familyId/children/$childUid/screenRequests/$requestId"
        return try {
            requireUserId()
            db.collection("families").document(familyId)
                .collection("children").document(childUid)
                .collection("screenRequests").document(requestId)
                .update(
                    mapOf(
                        "status" to "ENDED",
                        "note" to note.trim().take(160),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private suspend fun createAlertInternal(
        familyId: String,
        childUid: String,
        parentUid: String,
        type: AlertType,
        title: String,
        message: String,
        zoneName: String? = null,
    ) {
        val ref = db.collection("families").document(familyId)
            .collection("children").document(childUid)
            .collection("alerts").document()
        val payload = mapOf(
            "parentUid" to parentUid,
            "childUid" to childUid,
            "memberUids" to listOf(parentUid, childUid),
            "type" to type.name,
            "title" to title.take(80),
            "message" to message.take(240),
            "zoneName" to zoneName?.take(60),
            "acknowledged" to false,
            "createdAt" to FieldValue.serverTimestamp(),
            "expiresAtMillis" to (System.currentTimeMillis() + THIRTY_DAYS_MILLIS),
        ).filterValues { it != null }
        ref.set(payload).await()
    }
}
