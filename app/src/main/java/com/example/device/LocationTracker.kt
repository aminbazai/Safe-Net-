package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale

data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val label: String,
    val source: String,
)

object LocationTracker {
    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(context: Context): LocationFix? {
        if (!hasLocationPermission(context)) return null
        val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val priority = if (hasFine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
        val location = try {
            val cts = CancellationTokenSource()
            client.getCurrentLocation(priority, cts.token).await() ?: client.lastLocation.await()
        } catch (_: Exception) {
            try {
                client.lastLocation.await()
            } catch (_: Exception) {
                null
            }
        } ?: return null

        val label = reverseGeocodeLabel(context, location.latitude, location.longitude)
        return LocationFix(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = location.accuracy.toDouble().coerceAtLeast(1.0),
            label = label,
            source = if (hasFine) "GPS" else "NETWORK",
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocodeLabel(context: Context, lat: Double, lon: Double): String =
        withContext(Dispatchers.IO) {
            try {
                if (!Geocoder.isPresent()) return@withContext "%.4f, %.4f".format(lat, lon)
                val geocoder = Geocoder(context.applicationContext, Locale.getDefault())
                val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    null // Avoid blocking API-33 callback inline; fallback formatted coords stay fast & deterministic
                } else {
                    geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
                }
                val text = listOfNotNull(addr?.featureName, addr?.locality).joinToString(", ")
                if (text.isNotBlank()) text.take(120) else "%.4f, %.4f".format(lat, lon)
            } catch (_: Exception) {
                "%.4f, %.4f".format(lat, lon)
            }
        }
}
