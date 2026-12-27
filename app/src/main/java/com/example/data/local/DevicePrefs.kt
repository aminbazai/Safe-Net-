package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.UserRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
)

class DevicePrefs(private val context: Context) {
    private val keyRole = stringPreferencesKey("device_role")
    private val keyFamilyId = stringPreferencesKey("family_id")
    private val keyParentUid = stringPreferencesKey("parent_uid")
    private val keyChildName = stringPreferencesKey("child_name")
    private val keyUsageDate = stringPreferencesKey("usage_date")
    private val keyUsedMinutes = longPreferencesKey("used_today_minutes")
    private val keyLastSync = longPreferencesKey("last_sync_millis")

    val sessionFlow: Flow<LocalSessionPrefs> = context.safeNestDataStore.data.map { prefs ->
        val today = currentDateKey()
        val storedDate = prefs[keyUsageDate].orEmpty()
        LocalSessionPrefs(
            role = UserRole.safeParse(prefs[keyRole]),
            familyId = prefs[keyFamilyId]?.takeIf { it.isNotBlank() },
            parentUid = prefs[keyParentUid]?.takeIf { it.isNotBlank() },
            childName = prefs[keyChildName]?.takeIf { it.isNotBlank() },
            usageDateKey = today,
            usedTodayMinutes = if (storedDate == today) (prefs[keyUsedMinutes] ?: 0L) else 0L,
            lastSyncedAtMillis = prefs[keyLastSync] ?: 0L,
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

    suspend fun clearAll() {
        context.safeNestDataStore.edit { it.clear() }
    }

    private fun currentDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}
