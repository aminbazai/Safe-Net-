package com.example.device

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class SafeNestDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        Log.i(TAG, "SafeNest Device Admin enabled transparently by user.")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Log.i(TAG, "SafeNest Device Admin disabled by user.")
    }

    companion object {
        private const val TAG = "SafeNestDeviceAdmin"
    }
}
