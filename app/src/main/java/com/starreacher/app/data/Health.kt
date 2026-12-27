package com.starreacher.app.data

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A check-up: the body measurements taken every few weeks. Everything is free text (like the rest
 * of the app) so the user can write "182 lbs" or "82 kg", "5'11" or "180 cm", "17%" etc.
 * [HealthCalc] normalises the values when a real number is needed (calorie estimates, graphs).
 */
@Serializable
data class Checkup(
    val id: String = newId(),
    val createdAt: Long = System.currentTimeMillis(),
    val weight: String = "",
    val height: String = "",
    val bodyFat: String = "",
    val restingHr: String = "",
    val waist: String = "",
    val chest: String = "",
    val notes: String = "",
    /** Progress photo attached to this check-up (its file id), or blank when there is none. */
    val photoId: String = "",
) {
    /** Numeric value for one of [HealthCalc.METRICS], or null when it is missing/unparseable. */
    fun metric(name: String): Double? = when (name) {
        HealthCalc.METRIC_WEIGHT -> HealthCalc.parseWeightLbs(weight)
        HealthCalc.METRIC_BODY_FAT -> HealthCalc.parsePercent(bodyFat)
        HealthCalc.METRIC_RESTING_HR -> HealthCalc.parseNumber(restingHr)
        HealthCalc.METRIC_WAIST -> HealthCalc.parseInches(waist)
        else -> null
    }
}

/** Parsing helpers for the free-text body measurements and the values they feed. */
object HealthCalc {
    const val METRIC_WEIGHT = "Weight"
    const val METRIC_BODY_FAT = "Body fat %"
    const val METRIC_RESTING_HR = "Resting HR"
    const val METRIC_WAIST = "Waist"

    val METRICS = listOf(METRIC_WEIGHT, METRIC_BODY_FAT, METRIC_RESTING_HR, METRIC_WAIST)

    fun unitOf(metric: String): String = when (metric) {
        METRIC_WEIGHT -> "lbs"
        METRIC_BODY_FAT -> "%"
        METRIC_RESTING_HR -> "bpm"
        METRIC_WAIST -> "in"
        else -> ""
    }

    const val LB_PER_KG = 2.2046226218

    private val numberPattern = Regex("""(-?\d+(?:[.,]\d+)?)""")
    private val feetInchesPattern = Regex("""(\d+)\s*(?:'|ft|feet)\s*(\d+)?(?:\.(\d+))?""")

    fun parseNumber(raw: String): Double? =
        numberPattern.find(raw.trim())?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    fun parsePercent(raw: String): Double? = parseNumber(raw)

    /**
     * Body weight in kilograms. Understands "82 kg", "180 lbs", "12 st"; a bare number is treated
     * as pounds because that is the unit the rest of the app works in.
     */
    fun parseKg(raw: String): Double? {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return null
        val value = parseNumber(text) ?: return null
        return when {
            text.contains("kg") || text.contains("kilo") -> value
            text.contains("st") && !text.contains("lb") -> value * 6.35029318
            else -> value / LB_PER_KG
        }
    }

    /** Body weight in pounds; the display unit used by the progress graph. */
    fun parseWeightLbs(raw: String): Double? = parseKg(raw)?.times(LB_PER_KG)

    /**
     * Height in centimetres. Understands "180 cm", "1.8 m", "5'11", "71 in" and a bare number
     * (>= 100 is cm, >= 30 is inches, otherwise metres).
     */
    fun parseHeightCm(raw: String): Double? {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return null
        feetInchesPattern.find(text)?.let { m ->
            val feet = m.groupValues[1].toDoubleOrNull() ?: return null
            val inches = m.groupValues[2].toDoubleOrNull() ?: 0.0
            val frac = m.groupValues[3].takeIf { it.isNotEmpty() }
                ?.let { "0.$it".toDoubleOrNull() } ?: 0.0
            return (feet * 12 + inches + frac) * 2.54
        }
        val value = parseNumber(text) ?: return null
        return when {
            text.contains("cm") -> value
            text.contains("mm") -> value / 10.0
            text.contains("in") -> value * 2.54
            text.contains("ft") -> value * 30.48
            text.contains("m") -> value * 100.0
            value >= 100.0 -> value
            value >= 30.0 -> value * 2.54
            value >= 1.0 -> value * 100.0
            else -> null
        }
    }

    /** Circumference in inches; bare numbers are inches, "85 cm" is converted. */
    fun parseInches(raw: String): Double? {
        val text = raw.trim().lowercase()
        val value = parseNumber(text) ?: return null
        return when {
            text.contains("cm") -> value / 2.54
            text.contains("mm") -> value / 25.4
            else -> value
        }
    }

    /**
     * Weight and height used for calorie estimates. The most recent check-up wins; the profile in
     * Settings is the fallback.
     */
    fun resolve(
        profile: CoachProfile,
        checkups: List<Checkup>,
        weighIns: List<WeighIn> = emptyList(),
    ): HealthBaseline {
        val latest = checkups.maxByOrNull { it.createdAt }
        val latestWeighIn = weighIns.maxByOrNull { it.at }
        val weighInKg = latestWeighIn?.let { parseKg(it.weight) }
        val checkupWeight = latest?.let { parseKg(it.weight) }
        val settingWeight = parseKg(profile.bodyWeight)
        val weightKg = weighInKg ?: checkupWeight ?: settingWeight
        val weightFrom = when {
            weighInKg != null -> "weigh-in ${shortDate(latestWeighIn!!.at)}"
            checkupWeight != null -> "check-up ${shortDate(latest!!.createdAt)}"
            settingWeight != null -> "Settings"
            else -> ""
        }
        val checkupHeight = latest?.let { parseHeightCm(it.height) }
        val settingHeight = parseHeightCm(profile.height)
        val heightCm = checkupHeight ?: settingHeight
        val heightFrom = when {
            checkupHeight != null -> "check-up ${shortDate(latest!!.createdAt)}"
            settingHeight != null -> "Settings"
            else -> ""
        }
        return HealthBaseline(weightKg, heightCm, weightFrom, heightFrom)
    }

    fun shortDate(millis: Long): String =
        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))
}

/** Resolved weight/height plus where each number came from, for the calories estimate UI. */
data class HealthBaseline(
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    val weightFrom: String = "",
    val heightFrom: String = "",
) {
    val isReady: Boolean get() = weightKg != null

    fun weightLabel(): String = when {
        weightKg == null -> "not set"
        else -> String.format(Locale.US, "%.1f lbs (%.1f kg)", weightKg * HealthCalc.LB_PER_KG, weightKg)
    }
}

/** When the next check-up reminder is due. */
object CheckupCadence {
    private const val DAY_MS = 86_400_000L

    fun daysSince(millis: Long, now: Long): Int =
        ((now - millis).coerceAtLeast(0L) / DAY_MS).toInt()

    /**
     * Next reminder time: the later of the newest check-up and the previous reminder, plus the
     * cadence — so ignoring a reminder does not silence the next one, which also keeps the alarm
     * from being re-armed in the past. With neither yet it counts from [startedAt].
     */
    fun nextDueAt(
        checkups: List<Checkup>,
        everyDays: Int,
        lastNotifiedAt: Long = 0L,
        startedAt: Long = 0L,
    ): Long? {
        val interval = everyDays.coerceIn(1, 365) * DAY_MS
        val latest = checkups.maxOfOrNull { it.createdAt } ?: 0L
        val anchor = maxOf(latest, lastNotifiedAt)
        if (anchor > 0L) return anchor + interval
        if (startedAt <= 0L) return null
        return startedAt + interval
    }

    /**
     * True when a reminder should be posted now: the cadence has elapsed since the newest check-up
     * (or since reminders started, when there is none yet) and nothing was posted for that period.
     */
    fun isDue(
        checkups: List<Checkup>,
        everyDays: Int,
        lastNotifiedAt: Long,
        now: Long,
        startedAt: Long = 0L,
    ): Boolean {
        val dueAt = nextDueAt(checkups, everyDays, lastNotifiedAt, startedAt) ?: return false
        return now >= dueAt && lastNotifiedAt < dueAt
    }
}
