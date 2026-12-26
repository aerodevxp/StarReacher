package com.starreacher.app.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Streams location fixes for the active cardio run using the platform [LocationManager] (no Play
 * Services dependency). Fixes are filtered and accumulated by [com.starreacher.app.data.TrackMath].
 * Tracking is best-effort: without the location permission or an enabled provider it silently
 * produces nothing rather than failing the run.
 */
class LocationTracker(
    context: Context,
    private val onFix: (lat: Double, lon: Double, at: Long, accuracyM: Double) -> Unit,
) {
    private val app: Context = context.applicationContext
    private val manager: LocationManager? = app.getSystemService(LocationManager::class.java)
    private var started = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            onFix(location.latitude, location.longitude, location.time, location.accuracy.toDouble())
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun isProviderReady(): Boolean {
        val m = manager ?: return false
        return PROVIDERS.any { runCatching { m.isProviderEnabled(it) }.getOrDefault(false) }
    }

    fun start() {
        if (started || !hasPermission()) return
        val m = manager ?: return
        val providers = PROVIDERS.filter { runCatching { m.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return
        for (provider in providers) {
            runCatching {
                m.requestLocationUpdates(provider, 2_000L, 0f, listener, Looper.getMainLooper())
            }
        }
        // Seed with the most recent cached fix so the first real lock does not lose the opening
        // stretch; TrackMath rejects it as a step if it is stale.
        providers
            .mapNotNull { p -> runCatching { m.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
            ?.let { onFix(it.latitude, it.longitude, it.time, it.accuracy.toDouble()) }
        started = true
    }

    fun stop() {
        if (!started) return
        runCatching { manager?.removeUpdates(listener) }
        started = false
    }

    companion object {
        private val PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
        )
    }
}
