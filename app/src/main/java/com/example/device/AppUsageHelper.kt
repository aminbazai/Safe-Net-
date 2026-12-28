package com.example.device

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Calendar

data class InstalledAppUsage(
    val packageName: String,
    val appLabel: String,
    val usageMinutesToday: Long,
)

object AppUsageHelper {
    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun buildUsageAccessSettingsIntent(context: Context? = null): Intent {
        if (context != null) {
            val specific = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (specific.resolveActivity(context.packageManager) != null) {
                return specific
            }
        }
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Reads launchable apps (via Play-compliant <queries> MAIN/LAUNCHER intent)
     * paired with today's foreground usage duration from UsageStatsManager.
     */
    fun collectTodayAppUsage(context: Context, maxApps: Int = 30): Pair<Long, List<InstalledAppUsage>> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val usageByPackage = queryTodayUsageMillis(context)
        val apps = resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                val minutes = ((usageByPackage[pkg] ?: 0L) / 60_000L).coerceIn(0L, 1440L)
                InstalledAppUsage(
                    packageName = pkg.take(160),
                    appLabel = label.take(80),
                    usageMinutesToday = minutes,
                )
            }
            .distinctBy { it.packageName }
            .sortedWith(compareByDescending<InstalledAppUsage> { it.usageMinutesToday }.thenBy { it.appLabel.lowercase() })
            .take(maxApps)

        val totalMinutes = apps.sumOf { it.usageMinutesToday }.coerceIn(0L, 1440L)
        return totalMinutes to apps
    }

    private fun queryTodayUsageMillis(context: Context): Map<String, Long> {
        if (!hasUsageStatsPermission(context)) return emptyMap()
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMillis = cal.timeInMillis
        val endMillis = System.currentTimeMillis()
        val stats = try {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMillis, endMillis)
        } catch (_: Exception) {
            emptyList()
        }
        val map = mutableMapOf<String, Long>()
        for (item in stats) {
            if (item.totalTimeInForeground > 0L) {
                map[item.packageName] = (map[item.packageName] ?: 0L) + item.totalTimeInForeground
            }
        }
        return map
    }
}
