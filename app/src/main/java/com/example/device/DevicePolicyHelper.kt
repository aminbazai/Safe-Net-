package com.example.device

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.util.Base64
import android.util.Log
import com.example.security.CryptoHelper
import java.security.SecureRandom

object DevicePolicyHelper {
    private const val TAG = "DevicePolicyHelper"
    private const val PREFS_NAME = "safenest_dp_secure"
    private const val KEY_RESET_TOKEN_ENC = "reset_token_enc"

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, SafeNestDeviceAdminReceiver::class.java)

    fun isAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        return dpm.isAdminActive(adminComponent(context))
    }

    fun isDeviceOwner(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        return dpm.isDeviceOwnerApp(context.packageName)
    }

    fun buildEnableAdminIntent(context: Context): Intent =
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Enables instant lock during bedtime, daily screen-time limits, or parent pause. Supervision always stays visible.",
            )
        }

    fun isEmulator(): Boolean {
        val fingerprint = Build.FINGERPRINT.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().lowercase()
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val device = Build.DEVICE.orEmpty().lowercase()
        val product = Build.PRODUCT.orEmpty().lowercase()
        val hardware = Build.HARDWARE.orEmpty().lowercase()
        return fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            fingerprint.contains("emulator") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            manufacturer.contains("genymotion") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            product.contains("sdk") ||
            product.contains("emulator") ||
            (brand.startsWith("generic") && device.startsWith("generic"))
    }

    fun lockDeviceIfAllowed(context: Context): Boolean {
        if (isEmulator()) {
            Log.i(TAG, "Skipping hardware lockNow() on emulator; using visible pause overlay instead.")
            return false
        }
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        return if (dpm.isAdminActive(adminComponent(context))) {
            try {
                dpm.lockNow()
                true
            } catch (e: SecurityException) {
                Log.w(TAG, "Unable to lock device: ${e.message}")
                false
            }
        } else {
            false
        }
    }

    /**
     * Suspends or unsuspends apps when SafeNest runs in Device Owner mode.
     * Returns packages that could not be modified (empty if applied or not Device Owner).
     */
    fun applyBlockedPackages(
        context: Context,
        blockedPackages: List<String>,
        allowedPackages: List<String>,
    ): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        if (!dpm.isDeviceOwnerApp(context.packageName)) return false
        return try {
            val admin = adminComponent(context)
            val safeBlocked = blockedPackages.filter { it != context.packageName }.toTypedArray()
            val safeAllowed = allowedPackages.filter { it != context.packageName }.toTypedArray()
            if (safeBlocked.isNotEmpty()) {
                dpm.setPackagesSuspended(admin, safeBlocked, true)
            }
            if (safeAllowed.isNotEmpty()) {
                dpm.setPackagesSuspended(admin, safeAllowed, false)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "setPackagesSuspended failed: ${e.message}")
            false
        }
    }

    /**
     * Registers a 32-byte random reset token with Android DevicePolicyManager (API 26+ Device Owner),
     * storing it encrypted with Android Keystore AES-256-GCM.
     */
    fun ensureResetPasswordToken(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        if (!dpm.isDeviceOwnerApp(context.packageName)) return false
        val admin = adminComponent(context)
        return try {
            val tokenBytes = loadOrCreateResetToken(context)
            val registered = dpm.setResetPasswordToken(admin, tokenBytes)
            val active = if (registered) dpm.isResetPasswordTokenActive(admin) else false
            registered && active
        } catch (e: Exception) {
            Log.w(TAG, "ensureResetPasswordToken failed: ${e.message}")
            false
        }
    }

    fun isResetPasswordTokenReady(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        if (!dpm.isDeviceOwnerApp(context.packageName)) return false
        return try {
            dpm.isResetPasswordTokenActive(adminComponent(context))
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Executes DevicePolicyManager.resetPasswordWithToken on API 26+ Device Owner devices.
     */
    fun resetPasswordWithEscrowedToken(context: Context, newPasscode: String): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false to "Android 8.0+ is required for resetPasswordWithToken."
        }
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false to "DevicePolicyManager unavailable."
        if (!dpm.isDeviceOwnerApp(context.packageName)) {
            return false to "Device Owner mode is not provisioned on this phone yet."
        }
        val admin = adminComponent(context)
        return try {
            val token = loadOrCreateResetToken(context)
            if (!dpm.isResetPasswordTokenActive(admin)) {
                return false to "Reset token is registered but waiting for one unlock to activate."
            }
            val ok = dpm.resetPasswordWithToken(admin, newPasscode, token, 0)
            if (ok) true to "Screen lock password reset successfully via Device Owner token."
            else false to "System rejected the new password (check device complexity rules)."
        } catch (e: Exception) {
            Log.w(TAG, "resetPasswordWithToken failed: ${e.message}")
            false to (e.localizedMessage ?: "Reset password failed.")
        }
    }

    private fun loadOrCreateResetToken(context: Context): ByteArray {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY_RESET_TOKEN_ENC, null)
        if (!stored.isNullOrBlank()) {
            val decryptedB64 = CryptoHelper.decrypt(stored)
            runCatching { Base64.decode(decryptedB64, Base64.NO_WRAP) }.getOrNull()?.let {
                if (it.size >= 32) return it
            }
        }
        val fresh = ByteArray(32)
        SecureRandom().nextBytes(fresh)
        val b64 = Base64.encodeToString(fresh, Base64.NO_WRAP)
        prefs.edit().putString(KEY_RESET_TOKEN_ENC, CryptoHelper.encrypt(b64)).apply()
        return fresh
    }

    fun readBatteryPercent(context: Context): Int {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100
    }
}
