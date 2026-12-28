package com.starreacher.app.data

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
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

/** Structured reasons a check-up was skipped, so the coach can act on a recurring blocker. */
object CheckupSkipReasons {
    const val NO_SCALE = "no_scale"
    const val TRAVELLING = "travelling"
    const val INJURED = "injured"
    const val BUSY = "busy"
    const val OTHER = "other"

    /** Codes and labels shown as chips, in the check-ups list and in the coach prompt. */
    val OPTIONS: List<Pair<String, String>> = listOf(
        NO_SCALE to "No scale",
        TRAVELLING to "Travelling",
        INJURED to "Injured / unwell",
        BUSY to "Too busy",
        OTHER to "Other",
    )

    fun label(code: String): String = OPTIONS.firstOrNull { it.first == code }?.second.orEmpty()
}

/** A logged reason for not doing the check-up on a reminder day. The coach reads these. */
@Serializable
data class CheckupDeferral(
    val id: String = newId(),
    val dayKey: String = "",
    /** Structured reason code (see [CheckupSkipReasons]), or blank when only free text. */
    val code: String = "",
    val reason: String = "",
    val at: Long = System.currentTimeMillis(),
) {
    /** One line for the check-ups list and the coach: "Travelling — visiting family". */
    val summary: String
        get() = listOf(CheckupSkipReasons.label(code), reason.trim())
            .filter { it.isNotBlank() }
            .joinToString(" — ")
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

    /**
     * When the next check-up has been due since: the newest check-up (or when reminders started)
     * plus the cadence. Independent of the last nudge, so an ignored reminder stays overdue and
     * the persistent nudge keeps coming back each day until a check-up is logged.
     */
    fun overdueAt(
        checkups: List<Checkup>,
        everyDays: Int,
        startedAt: Long = 0L,
    ): Long? {
        val interval = everyDays.coerceIn(1, 365) * DAY_MS
        val latest = checkups.maxOfOrNull { it.createdAt } ?: 0L
        val anchor = if (latest > 0L) latest else startedAt
        if (anchor <= 0L) return null
        return anchor + interval
    }

    /** True once the cadence has elapsed since the newest check-up (or since reminders started). */
    fun overdue(
        checkups: List<Checkup>,
        everyDays: Int,
        now: Long,
        startedAt: Long = 0L,
    ): Boolean {
        val dueAt = overdueAt(checkups, everyDays, startedAt) ?: return false
        return now >= dueAt
    }

    /** 09:00 local time on the day after [now]; used when today is already handled. */
    fun nextMorning(now: Long, hour: Int = 9): Long {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
        return date.atTime(hour.coerceIn(0, 23), 0).atZone(zone).toInstant().toEpochMilli()
    }

    /** Local calendar day key ("2026-12-28"). */
    fun dayKey(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

    /** True when a check-up was logged on the same local day as [now]. */
    fun loggedOn(checkups: List<Checkup>, now: Long): Boolean {
        val today = dayKey(now)
        return checkups.any { dayKey(it.createdAt) == today }
    }

    /** True when the user gave a reason for skipping the check-up today. */
    fun deferredOn(deferrals: List<CheckupDeferral>, now: Long): Boolean {
        val today = dayKey(now)
        return deferrals.any { it.dayKey == today }
    }

    /**
     * The day key of the persistent nudge that should still be showing at [now]: set when a
     * reminder fired today and cleared once a check-up is logged, a reason is given, reminders are
     * turned off, or the day has passed.
     */
    fun activeNudgeDay(
        settings: AppSettings,
        checkups: List<Checkup>,
        deferrals: List<CheckupDeferral>,
        now: Long,
    ): String? {
        if (!settings.checkupReminderEnabled) return null
        if (now < settings.checkupSnoozeUntil) return null
        val today = dayKey(now)
        if (settings.checkupNudgeDayKey != today) return null
        if (loggedOn(checkups, now) || deferredOn(deferrals, now)) return null
        return today
    }

    /**
     * "Remind me tonight": 19:00 today when that is still ahead, otherwise two hours from [now].
     * The nudge comes back once this passes, still on the same check-up day.
     */
    fun eveningSnoozeUntil(now: Long): Long {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val evening = date.atTime(19, 0).atZone(zone).toInstant().toEpochMilli()
        return if (evening > now + 15 * 60_000L) evening else now + 2 * 60 * 60_000L
    }
}
