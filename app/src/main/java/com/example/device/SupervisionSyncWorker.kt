package com.example.device

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.DailyUsageEntity
import com.example.data.local.DevicePrefs
import com.example.data.local.SafeNestDatabase
import com.example.data.model.AppRule
import com.example.data.model.THIRTY_DAYS_MILLIS
import com.example.data.remote.SafeNestRepository
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Periodic 15-minute background worker that keeps child device usage, battery,
 * per-app limit enforcement, and 30-day retention cleanup running even when the app
 * is not open on screen.
 */
class SupervisionSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (FirebaseApp.getApps(applicationContext).isEmpty()) return Result.success()
        val uid = Firebase.auth.currentUser?.uid ?: return Result.success()

        val prefs = DevicePrefs(applicationContext)
        val session = prefs.sessionFlow.first()
        val familyId = session.familyId ?: return Result.success()
        val parentUid = session.parentUid ?: return Result.success()

        val dao = SafeNestDatabase.getInstance(applicationContext).supervisionDao()
        val repository = SafeNestRepository(applicationContext)
        val now = System.currentTimeMillis()
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

        return try {
            val (collectedTotal, apps) = AppUsageHelper.collectTodayAppUsage(applicationContext)
            val effectiveMinutes = if (collectedTotal > 0L) collectedTotal else session.usedTodayMinutes
            prefs.setUsedTodayMinutes(effectiveMinutes)
            dao.upsertDailyUsage(
                DailyUsageEntity(
                    childUid = uid,
                    dateKey = todayKey,
                    usedMinutes = effectiveMinutes.coerceIn(0L, 1440L),
                    updatedAtMillis = now,
                )
            )
            dao.purgeExpiredPendingLocations(now)
            dao.purgeExpiredDailyUsage(now - THIRTY_DAYS_MILLIS)

            val battery = DevicePolicyHelper.readBatteryPercent(applicationContext)
            val adminActive = DevicePolicyHelper.isAdminActive(applicationContext)
            val tokenReady = DevicePolicyHelper.isResetPasswordTokenReady(applicationContext)

            repository.updateChildTelemetry(
                familyId = familyId,
                childUid = uid,
                batteryPercent = battery,
                usedTodayMinutes = effectiveMinutes,
                deviceAdminActive = adminActive,
                onlineStatus = "ONLINE",
                resetTokenReady = tokenReady,
            )

            if (apps.isNotEmpty()) {
                repository.syncAppUsageStats(
                    familyId = familyId,
                    parentUid = parentUid,
                    apps = apps,
                )
            }

            // Enforce blocked + over-limit apps locally when running as Device Owner
            val rules = repository.observeAppRules(familyId, uid, uid).first()
            if (rules.isNotEmpty()) {
                val blockedPkgs = rules
                    .filter { it.blocked || it.isLimitReached }
                    .map { it.packageName }
                val allowedPkgs = rules
                    .filter { !it.blocked && !it.isLimitReached }
                    .map { it.packageName }
                DevicePolicyHelper.applyBlockedPackages(
                    context = applicationContext,
                    blockedPackages = blockedPkgs,
                    allowedPackages = allowedPkgs,
                )
            }

            repository.purgeExpiredHistory30Days(familyId, uid)
            prefs.setLastSync(now)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "safenest_supervision_sync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<SupervisionSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
