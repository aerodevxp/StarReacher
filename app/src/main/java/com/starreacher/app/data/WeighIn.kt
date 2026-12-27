package com.starreacher.app.data

import kotlinx.serialization.Serializable

/**
 * A single scale reading. Weight is free text like everywhere else ("182 lbs", "82 kg") so the
 * user never has to pick a unit; [HealthCalc] normalises it when a number is needed.
 */
@Serializable
data class WeighIn(
    val id: String = newId(),
    val at: Long = System.currentTimeMillis(),
    val weight: String = "",
    val note: String = "",
) {
    /** Weight in pounds, or null when the text has no usable number. */
    val weightLbs: Double? get() = HealthCalc.parseWeightLbs(weight)
}

/** One point on the profile weight graph, optionally carrying the nearest progress photo. */
data class WeightPoint(
    val at: Long,
    val lbs: Double,
    val photo: ProgressPhoto? = null,
)

/**
 * Pure helpers that turn weigh-ins (and legacy check-up weights) into the series the profile graph
 * draws. Photos are matched to the nearest weight entry so a progress picture is always correlated
 * with a weight reading rather than floating on its own.
 */
object WeighInSeries {
    /** How far a photo may sit from a weight entry and still be shown on that point. */
    const val PHOTO_WINDOW_MS = 3L * 24 * 60 * 60 * 1000

    /** Every weight reading from weigh-ins plus check-up weights, oldest first, de-duplicated. */
    fun rawPoints(weighIns: List<WeighIn>, checkups: List<Checkup>): List<Pair<Long, Double>> {
        val out = mutableListOf<Pair<Long, Double>>()
        weighIns.forEach { w ->
            val lbs = w.weightLbs ?: return@forEach
            if (lbs > 20.0) out += w.at to lbs
        }
        checkups.forEach { c ->
            val lbs = c.metric(HealthCalc.METRIC_WEIGHT) ?: return@forEach
            if (lbs > 20.0) out += c.createdAt to lbs
        }
        return out.sortedBy { it.first }
    }

    /** Weight points with the nearest progress photo attached to each, oldest first. */
    fun points(
        weighIns: List<WeighIn>,
        checkups: List<Checkup>,
        photos: List<ProgressPhoto>,
        windowMs: Long = PHOTO_WINDOW_MS,
    ): List<WeightPoint> =
        rawPoints(weighIns, checkups).map { (at, lbs) ->
            WeightPoint(at = at, lbs = lbs, photo = nearestPhoto(at, photos, windowMs))
        }

    /** The progress photo closest in time to [at], within [windowMs]; null when there is none. */
    fun nearestPhoto(at: Long, photos: List<ProgressPhoto>, windowMs: Long = PHOTO_WINDOW_MS): ProgressPhoto? =
        photos.minByOrNull { kotlin.math.abs(it.createdAt - at) }
            ?.takeIf { kotlin.math.abs(it.createdAt - at) <= windowMs }

    /** Most recent weigh-in / check-up weight in pounds, or null when nothing is logged. */
    fun latestLbs(weighIns: List<WeighIn>, checkups: List<Checkup>): Double? =
        rawPoints(weighIns, checkups).lastOrNull()?.second

    /** Change between the newest and the previous reading in pounds, or null when there is only one. */
    fun deltaLbs(weighIns: List<WeighIn>, checkups: List<Checkup>): Double? {
        val pts = rawPoints(weighIns, checkups)
        if (pts.size < 2) return null
        return pts.last().second - pts[pts.size - 2].second
    }

    /** Average weight per ISO week over the last [weeks] weeks, oldest first, for totals captions. */
    fun weeklyAverages(
        weighIns: List<WeighIn>,
        checkups: List<Checkup>,
        now: Long,
        weeks: Int = 8,
    ): List<Double> {
        if (weeks <= 0) return emptyList()
        val pts = rawPoints(weighIns, checkups).filter { it.first <= now }
        if (pts.isEmpty()) return emptyList()
        val week = 7L * 24 * 60 * 60 * 1000
        val buckets = mutableMapOf<Long, MutableList<Double>>()
        for ((at, lbs) in pts) {
            val idx = ((now - at) / week).coerceAtLeast(0L)
            if (idx < weeks) buckets.getOrPut(idx) { mutableListOf() } += lbs
        }
        return (weeks - 1 downTo 0).mapNotNull { idx ->
            buckets[idx.toLong()]?.takeIf { it.isNotEmpty() }?.average()
        }
    }
}
