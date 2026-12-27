package com.starreacher.app.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure GPS distance math, kept free of Android types so it can be unit-tested: haversine distance
 * plus the filter that decides whether a new fix adds distance or only moves the anchor.
 */
object TrackMath {
    private const val EARTH_RADIUS_M = 6_371_000.0

    /** Fixes less accurate than this (metres) are ignored and leave the anchor alone. */
    const val MAX_ACCURACY_M = 60.0

    /** Movements smaller than this (metres) are GPS jitter. */
    const val MIN_STEP_M = 3.0

    /** Faster than this (metres/second) between two fixes is a jump, not a runner. */
    const val MAX_SPEED_MPS = 20.0

    /** A longer gap between fixes (seconds) restarts the track at the new point. */
    const val MAX_GAP_SECONDS = 60.0

    /** No real movement for this long while auto-tracking pauses the run automatically. */
    const val AUTO_PAUSE_MS = 25_000L

    /** What to do with one incoming fix. */
    data class Decision(
        /** Metres to add to the run; 0 when the fix was rejected or only re-anchored. */
        val addMetres: Double = 0.0,
        /** True when the anchor should move to this fix. */
        val moveAnchor: Boolean = false,
    )

    fun haversineMetres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /**
     * Decides what a new fix is worth. Jitter is ignored without moving the anchor (so small
     * errors do not accumulate); a long gap or an impossible jump re-anchors without adding
     * distance; anything else adds the haversine step.
     */
    fun decide(
        prevLat: Double,
        prevLon: Double,
        prevAt: Long,
        lat: Double,
        lon: Double,
        at: Long,
        accuracyM: Double,
    ): Decision {
        if (accuracyM > MAX_ACCURACY_M) return Decision()
        if (prevAt <= 0L) return Decision(moveAnchor = true)
        if (at <= prevAt) return Decision()
        val seconds = (at - prevAt) / 1000.0
        val metres = haversineMetres(prevLat, prevLon, lat, lon)
        if (seconds > MAX_GAP_SECONDS) return Decision(moveAnchor = true)
        if (metres < MIN_STEP_M) return Decision()
        if (metres / seconds > MAX_SPEED_MPS) return Decision(moveAnchor = true)
        return Decision(addMetres = metres, moveAnchor = true)
    }
}
