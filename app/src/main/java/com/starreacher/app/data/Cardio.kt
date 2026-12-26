package com.starreacher.app.data

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** A finished run (or walk/ride). Distance is in kilometres, calories are estimated. */
@Serializable
data class CardioEntry(
    val id: String = newId(),
    val kind: String = "Run",
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
    val distanceKm: Double = 0.0,
    val calories: Double = 0.0,
    val weightKg: Double = 0.0,
    val note: String = "",
) {
    val durationMs: Long get() = (finishedAt - startedAt).coerceAtLeast(0L)
}

/**
 * The run currently being timed, persisted so the timer survives the app being killed. The
 * GPS anchor ([lastLat]/[lastLon]/[lastFixAt]) is stored too so distance keeps accumulating from
 * the last accepted fix after a restart instead of jumping or double-counting.
 */
@Serializable
data class ActiveCardio(
    val startedAt: Long = 0L,
    val distanceKm: Double = 0.0,
    val kind: String = "Run",
    val autoTrack: Boolean = false,
    val lastLat: Double = 0.0,
    val lastLon: Double = 0.0,
    val lastFixAt: Long = 0L,
)

/**
 * Distance-based calorie estimates: MET (from the Compendium of Physical Activities pace bands)
 * times body mass in kilograms times hours.
 */
object CardioCalc {
    private val numberPattern = Regex("""(\d+(?:[.,]\d+)?)""")

    fun parseKm(raw: String): Double? =
        numberPattern.find(raw.trim())?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    /** Running MET by speed in km/h. */
    fun runMet(speedKmh: Double): Double = when {
        speedKmh < 6.5 -> 6.0
        speedKmh < 8.0 -> 8.3
        speedKmh < 9.7 -> 9.8
        speedKmh < 11.3 -> 11.0
        speedKmh < 12.9 -> 11.8
        speedKmh < 14.5 -> 12.3
        else -> 13.5
    }

    fun met(kind: String, speedKmh: Double): Double = when {
        kind.equals("Walk", true) -> if (speedKmh >= 6.0) 4.3 else 3.5
        kind.equals("Cycle", true) -> when {
            speedKmh < 16.0 -> 6.8
            speedKmh < 19.0 -> 8.0
            speedKmh < 22.0 -> 10.0
            else -> 12.0
        }
        kind.equals("Hike", true) -> 6.5
        else -> runMet(speedKmh)
    }

    fun speedKmh(durationMs: Long, distanceKm: Double): Double? {
        if (durationMs <= 0L || distanceKm <= 0.0) return null
        return distanceKm / (durationMs / 3_600_000.0)
    }

    /** Age assumed when a sex-neutral resting rate is derived from height (Mifflin-St Jeor). */
    private const val ASSUMED_AGE = 30.0

    /**
     * Estimated energy spend in kcal. Null when the weight or the distance is missing — without
     * both there is nothing honest to show.
     *
     * A MET is a multiple of resting metabolism, so the base rate is [restingKcalPerHour]: with a
     * height it is body-size aware (a taller person at the same weight burns a little more), without
     * one it falls back to the conventional 1 MET = 1 kcal/kg/h.
     */
    fun estimateKcal(
        weightKg: Double?,
        durationMs: Long,
        distanceKm: Double,
        kind: String = "Run",
        heightCm: Double? = null,
    ): Double? {
        val weight = weightKg?.takeIf { it > 20.0 } ?: return null
        val speed = speedKmh(durationMs, distanceKm) ?: return null
        val hours = durationMs / 3_600_000.0
        return met(kind, speed) * restingKcalPerHour(weight, heightCm) * hours
    }

    /**
     * Resting energy rate in kcal/h that the MET multiple is applied to. With a height this is
     * Mifflin-St Jeor (sex-neutral midpoint, [ASSUMED_AGE]); without one it is the plain
     * "1 MET = 1 kcal per kg per hour" convention.
     */
    fun restingKcalPerHour(weightKg: Double, heightCm: Double?): Double {
        if (heightCm == null || heightCm < 100.0 || heightCm > 250.0) return weightKg
        val daily = 10.0 * weightKg + 6.25 * heightCm - 5.0 * ASSUMED_AGE - 78.0
        return daily.coerceIn(weightKg * 12.0, weightKg * 40.0) / 24.0
    }

    /** Body mass index, for the check-up summary. Null when either number is missing. */
    fun bmi(weightKg: Double?, heightCm: Double?): Double? {
        val w = weightKg?.takeIf { it > 20.0 } ?: return null
        val h = heightCm?.takeIf { it >= 100.0 } ?: return null
        val metres = h / 100.0
        return w / (metres * metres)
    }

    fun paceSecondsPerKm(durationMs: Long, distanceKm: Double): Double? {
        if (durationMs <= 0L || distanceKm <= 0.0) return null
        return (durationMs / 1000.0) / distanceKm
    }

    /** 300 s/km -> "5:00 /km". */
    fun formatPace(durationMs: Long, distanceKm: Double): String? {
        val pace = paceSecondsPerKm(durationMs, distanceKm) ?: return null
        val total = pace.roundToInt()
        return "%d:%02d /km".format(total / 60, total % 60)
    }

    fun formatKm(km: Double): String = when {
        km <= 0.0 -> "no distance"
        else -> String.format(java.util.Locale.US, "%.2f km", km)
    }
}
