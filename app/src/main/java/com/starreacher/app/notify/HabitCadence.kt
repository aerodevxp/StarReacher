package com.starreacher.app.notify

import com.starreacher.app.data.WeighIn
import java.util.Calendar

/** Pure scheduling math for the weekly gym nudge and the weigh-in reminder. */
object HabitCadence {
    private const val DAY_MS = 86_400_000L

    /** ISO weekday number (1 = Monday .. 7 = Sunday) for [millis]. */
    fun isoWeekday(millis: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1
    }

    /**
     * Next gym reminder after [now]. [days] are ISO weekdays; an empty list means every day.
     * The time of day comes from [hour]/[minute]. Null when no day fits.
     */
    fun nextGymAt(now: Long, days: List<Int>, hour: Int, minute: Int): Long? {
        val wanted = days.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() }
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_MONTH, 1)
        repeat(8) {
            if (isoWeekday(cal.timeInMillis) in wanted) return cal.timeInMillis
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return null
    }

    /** Next weigh-in reminder: the newest weigh-in plus the cadence, like check-ups. */
    fun nextWeighInAt(
        weighIns: List<WeighIn>,
        everyDays: Int,
        lastNotifiedAt: Long = 0L,
        startedAt: Long = 0L,
    ): Long? {
        val interval = everyDays.coerceIn(1, 365) * DAY_MS
        val latest = weighIns.maxOfOrNull { it.at } ?: 0L
        val anchor = maxOf(latest, lastNotifiedAt)
        if (anchor > 0L) return anchor + interval
        if (startedAt <= 0L) return null
        return startedAt + interval
    }

    /** True when the weigh-in reminder should be posted now. */
    fun isWeighInDue(
        weighIns: List<WeighIn>,
        everyDays: Int,
        lastNotifiedAt: Long,
        now: Long,
        startedAt: Long = 0L,
    ): Boolean {
        val dueAt = nextWeighInAt(weighIns, everyDays, lastNotifiedAt, startedAt) ?: return false
        return now >= dueAt && lastNotifiedAt < dueAt
    }
}
