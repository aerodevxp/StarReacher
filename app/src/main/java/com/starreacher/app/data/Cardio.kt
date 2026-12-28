package com.starreacher.app.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

/** One recorded GPS fix on a run's route. */
@Serializable
data class TrackPoint(
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val at: Long = 0L,
)

/** A route projected into a 0..1 square, north up, aspect preserved. */
data class ProjectedPoint(val x: Float, val y: Float)

/**
 * Pure route helpers kept free of Android types so they can be unit-tested: appending GPS fixes
 * (deduped and capped) and projecting them to a unit square for the in-app map. Longitude is
 * shrunk by cos(latitude) so a route does not look stretched east-west.
 */
object RouteMath {
    /** Points kept per run; older fixes are dropped once the cap is reached. */
    const val MAX_POINTS = 2000

    /** Two fixes closer than this (~1 m) count as the same spot. */
    private const val MIN_MOVE_DEG = 0.00001

    fun append(points: List<TrackPoint>, lat: Double, lon: Double, at: Long): List<TrackPoint> {
        val last = points.lastOrNull()
        if (last != null &&
            kotlin.math.abs(last.lat - lat) < MIN_MOVE_DEG &&
            kotlin.math.abs(last.lon - lon) < MIN_MOVE_DEG
        ) {
            return points
        }
        val next = points + TrackPoint(lat = lat, lon = lon, at = at)
        return if (next.size > MAX_POINTS) next.takeLast(MAX_POINTS) else next
    }

    fun toGpx(points: List<TrackPoint>, name: String, kind: String = "Run"): String {
        val fmt = java.time.format.DateTimeFormatter.ISO_INSTANT
        val startedAt = points.firstOrNull { it.at > 0L }?.at ?: System.currentTimeMillis()
        val sb = StringBuilder()
        sb.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.appendLine("<gpx version=\"1.1\" creator=\"Star Reacher\" xmlns=\"http://www.topografix.com/GPX/1/1\">")
        sb.appendLine("  <metadata><time>" + fmt.format(java.time.Instant.ofEpochMilli(startedAt)) + "</time></metadata>")
        sb.appendLine("  <trk>")
        sb.appendLine("    <name>" + xmlEscape(name.ifBlank { kind }) + "</name>")
        sb.appendLine("    <type>" + xmlEscape(kind) + "</type>")
        sb.appendLine("    <trkseg>")
        for (p in points) {
            sb.appendLine("      <trkpt lat=\"" + p.lat + "\" lon=\"" + p.lon + "\">")
            if (p.at > 0L) {
                sb.appendLine("        <time>" + fmt.format(java.time.Instant.ofEpochMilli(p.at)) + "</time>")
            }
            sb.appendLine("      </trkpt>")
        }
        sb.appendLine("    </trkseg>")
        sb.appendLine("  </trk>")
        sb.appendLine("</gpx>")
        return sb.toString()
    }

    /** Escapes the XML entities a GPX name or type can contain. */
    private fun xmlEscape(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun project(points: List<TrackPoint>): List<ProjectedPoint> {
        if (points.isEmpty()) return emptyList()
        val meanLat = points.sumOf { it.lat } / points.size
        val lonScale = cos(Math.toRadians(meanLat)).coerceAtLeast(0.01)
        val xs = points.map { it.lon * lonScale }
        val ys = points.map { it.lat }
        val minX = xs.min()
        val maxX = xs.max()
        val minY = ys.min()
        val maxY = ys.max()
        val span = maxOf(maxX - minX, maxY - minY)
        if (span <= 1e-12) return points.map { ProjectedPoint(0.5f, 0.5f) }
        return points.indices.map { i ->
            ProjectedPoint(
                x = ((xs[i] - minX) / span).toFloat(),
                // North at the top.
                y = ((maxY - ys[i]) / span).toFloat(),
            )
        }
    }
}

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
    /** GPS fixes recorded during the run, when auto-tracking was on. */
    val route: List<TrackPoint> = emptyList(),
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
    /** Wall-clock time the run was paused at, or 0 when running. */
    val pausedAt: Long = 0L,
    /** Total time already spent paused, so resuming does not count it. */
    val pausedMs: Long = 0L,
    /** True when the pause came from auto-pause, so a GPS fix can resume it. */
    val autoPaused: Boolean = false,
    /** GPS fixes recorded so far (only when [autoTrack] is on). */
    val route: List<TrackPoint> = emptyList(),
) {
    val isPaused: Boolean get() = pausedAt > 0L

    /** Elapsed running time at [now], excluding paused stretches. */
    fun elapsedMs(now: Long): Long {
        val end = if (isPaused) pausedAt else now
        return (end - startedAt - pausedMs).coerceAtLeast(0L)
    }
}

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

    /** Distance (km) and estimated kcal logged in the ISO week containing [now]. */
    fun weekTotals(entries: List<CardioEntry>, now: Long): Pair<Double, Double> {
        val zone = ZoneId.systemDefault()
        val key = weekKey(now, zone)
        var km = 0.0
        var kcal = 0.0
        for (entry in entries) {
            if (weekKey(entry.startedAt, zone) != key) continue
            km += entry.distanceKm
            kcal += entry.calories
        }
        return km to kcal
    }

    private fun weekKey(millis: Long, zone: ZoneId): String {
        val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val year = date.get(WeekFields.ISO.weekBasedYear())
        val week = date.get(WeekFields.ISO.weekOfWeekBasedYear())
        return String.format(Locale.US, "%d-W%02d", year, week)
    }
}
