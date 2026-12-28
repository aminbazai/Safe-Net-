package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.UserRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.safeNestDataStore by preferencesDataStore(name = "safenest_prefs")

data class LocalSessionPrefs(
    val role: UserRole? = null,
    val familyId: String? = null,
    val parentUid: String? = null,
    val childName: String? = null,
    val usageDateKey: String = "",
    val usedTodayMinutes: Long = 0L,
    val lastSyncedAtMillis: Long = 0L,
    val hasParentPin: Boolean = false,
    val languageCode: String = "en",
)

class DevicePrefs(private val context: Context) {
    private val keyRole = stringPreferencesKey("device_role")
    private val keyFamilyId = stringPreferencesKey("family_id")
    private val keyParentUid = stringPreferencesKey("parent_uid")
    private val keyChildName = stringPreferencesKey("child_name")
    private val keyUsageDate = stringPreferencesKey("usage_date")
    private val keyUsedMinutes = longPreferencesKey("used_today_minutes")
    private val keyLastSync = longPreferencesKey("last_sync_millis")
    private val keyParentPinHash = stringPreferencesKey("parent_pin_hash")
    private val keyParentPinSalt = stringPreferencesKey("parent_pin_salt")
    private val keyLanguageCode = stringPreferencesKey("language_code")

    val sessionFlow: Flow<LocalSessionPrefs> = context.safeNestDataStore.data.map { prefs ->
        val today = currentDateKey()
        val storedDate = prefs[keyUsageDate].orEmpty()
        val pinHash = prefs[keyParentPinHash].orEmpty()
        LocalSessionPrefs(
            role = UserRole.safeParse(prefs[keyRole]),
            familyId = prefs[keyFamilyId]?.takeIf { it.isNotBlank() },
            parentUid = prefs[keyParentUid]?.takeIf { it.isNotBlank() },
            childName = prefs[keyChildName]?.takeIf { it.isNotBlank() },
            usageDateKey = today,
            usedTodayMinutes = if (storedDate == today) (prefs[keyUsedMinutes] ?: 0L) else 0L,
            lastSyncedAtMillis = prefs[keyLastSync] ?: 0L,
            hasParentPin = pinHash.isNotBlank(),
            languageCode = if (prefs[keyLanguageCode] == "ur") "ur" else "en",
        )
    }

    suspend fun saveRole(role: UserRole) {
        context.safeNestDataStore.edit { it[keyRole] = role.name }
    }

    suspend fun savePairing(familyId: String, parentUid: String, childName: String) {
        context.safeNestDataStore.edit {
            it[keyFamilyId] = familyId
            it[keyParentUid] = parentUid
            it[keyChildName] = childName
            it[keyLastSync] = System.currentTimeMillis()
        }
    }

    suspend fun clearPairing() {
        context.safeNestDataStore.edit {
            it.remove(keyFamilyId)
            it.remove(keyParentUid)
            it.remove(keyChildName)
        }
    }

    suspend fun setUsedTodayMinutes(minutes: Long) {
        val today = currentDateKey()
        context.safeNestDataStore.edit {
            it[keyUsageDate] = today
            it[keyUsedMinutes] = minutes.coerceIn(0L, 1440L)
        }
    }

    suspend fun setLastSync(millis: Long = System.currentTimeMillis()) {
        context.safeNestDataStore.edit { it[keyLastSync] = millis }
    }

    suspend fun setParentPin(pin: String?) {
        context.safeNestDataStore.edit { prefs ->
            val clean = pin?.trim().orEmpty()
            if (clean.isEmpty()) {
                prefs.remove(keyParentPinHash)
                prefs.remove(keyParentPinSalt)
            } else {
                val (hash, salt) = hashPinWithNewSalt(clean)
                prefs[keyParentPinSalt] = salt
                prefs[keyParentPinHash] = hash
            }
        }
    }

    suspend fun saveSyncedParentPinHash(hash: String?, salt: String?) {
        context.safeNestDataStore.edit { prefs ->
            if (hash.isNullOrBlank() || salt.isNullOrBlank()) {
                prefs.remove(keyParentPinHash)
                prefs.remove(keyParentPinSalt)
            } else {
                prefs[keyParentPinHash] = hash
                prefs[keyParentPinSalt] = salt
            }
        }
    }

    suspend fun getPinHashPair(): Pair<String?, String?> {
        val prefs = context.safeNestDataStore.data.first()
        val h = prefs[keyParentPinHash]?.takeIf { it.isNotBlank() }
        val s = prefs[keyParentPinSalt]?.takeIf { it.isNotBlank() }
        return h to s
    }

    suspend fun verifyParentPin(pin: String): Boolean {
        val prefs = context.safeNestDataStore.data.first()
        val storedHash = prefs[keyParentPinHash].orEmpty()
        val storedSalt = prefs[keyParentPinSalt].orEmpty()
        if (storedHash.isBlank() || storedSalt.isBlank()) return true
        return verifyPinHash(pin, storedHash, storedSalt)
    }

    suspend fun setLanguageCode(code: String) {
        val normalized = if (code == "ur") "ur" else "en"
        context.safeNestDataStore.edit { it[keyLanguageCode] = normalized }
    }

    suspend fun clearAll() {
        context.safeNestDataStore.edit { prefs ->
            val lang = prefs[keyLanguageCode]
            prefs.clear()
            if (lang != null) prefs[keyLanguageCode] = lang
        }
    }

    private fun currentDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    companion object {
        fun hashPinWithNewSalt(pin: String): Pair<String, String> {
            val saltBytes = ByteArray(16)
            SecureRandom().nextBytes(saltBytes)
            val saltHex = saltBytes.joinToString("") { "%02x".format(it) }
            return hashPin(pin.trim(), saltHex) to saltHex
        }

        fun hashPin(pin: String, salt: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest("$salt:$pin".toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun verifyPinHash(pin: String, storedHash: String, storedSalt: String): Boolean {
            if (storedHash.isBlank() || storedSalt.isBlank()) return true
            val candidate = hashPin(pin.trim(), storedSalt)
            return MessageDigest.isEqual(storedHash.toByteArray(), candidate.toByteArray())
        }
    }
}
