package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Cached supervision rules persisted locally so the child device continues
 * enforcing lock, screen-time limits, and bedtime even while completely offline.
 */
@Entity(tableName = "offline_policies")
data class OfflinePolicyEntity(
    @PrimaryKey val childUid: String,
    val familyId: String,
    val parentUid: String,
    val childName: String,
    val locked: Boolean,
    val encryptedLockReason: String,
    val dailyLimitMinutes: Long,
    val usedTodayMinutes: Long,
    val bedtimeEnabled: Boolean,
    val bedtimeStartHour: Int,
    val bedtimeStartMinute: Int,
    val bedtimeEndHour: Int,
    val bedtimeEndMinute: Int,
    val locationSharingEnabled: Boolean,
    val lastSyncedAtMillis: Long,
)

/**
 * Queued location points collected while offline and synced automatically when online.
 * Automatically purged after 30 days.
 */
@Entity(tableName = "pending_locations")
data class PendingLocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val familyId: String,
    val childUid: String,
    val parentUid: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val label: String,
    val source: String,
    val recordedAtMillis: Long,
    val expiresAtMillis: Long,
)

@Dao
interface SupervisionDao {
    @Query("SELECT * FROM offline_policies WHERE childUid = :childUid LIMIT 1")
    fun observePolicy(childUid: String): Flow<OfflinePolicyEntity?>

    @Query("SELECT * FROM offline_policies WHERE childUid = :childUid LIMIT 1")
    suspend fun getPolicy(childUid: String): OfflinePolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPolicy(policy: OfflinePolicyEntity)

    @Query("DELETE FROM offline_policies WHERE childUid = :childUid")
    suspend fun clearPolicy(childUid: String)

    @Query("SELECT * FROM pending_locations WHERE childUid = :childUid ORDER BY recordedAtMillis ASC")
    fun observePendingLocations(childUid: String): Flow<List<PendingLocationEntity>>

    @Query("SELECT * FROM pending_locations WHERE childUid = :childUid ORDER BY recordedAtMillis ASC")
    suspend fun getPendingLocations(childUid: String): List<PendingLocationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingLocation(point: PendingLocationEntity)

    @Query("DELETE FROM pending_locations WHERE id = :id")
    suspend fun deletePendingLocation(id: Long)

    @Query("DELETE FROM pending_locations WHERE expiresAtMillis < :nowMillis")
    suspend fun purgeExpiredPendingLocations(nowMillis: Long)
}

@Database(
    entities = [OfflinePolicyEntity::class, PendingLocationEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class SafeNestDatabase : RoomDatabase() {
    abstract fun supervisionDao(): SupervisionDao

    companion object {
        @Volatile
        private var instance: SafeNestDatabase? = null

        fun getInstance(context: Context): SafeNestDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SafeNestDatabase::class.java,
                    "safenest_offline.db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
