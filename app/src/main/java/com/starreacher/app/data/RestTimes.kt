package com.starreacher.app.data

import kotlin.math.roundToInt

/** Pulls a usable rest duration out of the free-text rest column in imported workouts. */
object RestTimes {
    private val pattern = Regex(
        """(\d+(?:\.\d+)?)(?:\s*[-–]\s*(\d+(?:\.\d+)?))?\s*(min|mins|minute|minutes|sec|secs|second|seconds)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * "2-3 min" -> 150, "60-90 sec" -> 75, "90 sec" -> 90, "45-60 sec" -> 53.
     * Ranges use the midpoint. Returns null when there is nothing usable.
     */
    fun parseSeconds(rest: String): Int? {
        val match = pattern.find(rest) ?: return null
        val low = match.groupValues[1].toDoubleOrNull() ?: return null
        val high = match.groupValues[2].toDoubleOrNull()
        val unit = match.groupValues[3].lowercase()
        val mid = if (high != null) (low + high) / 2.0 else low
        val seconds = if (unit.startsWith("min")) mid * 60.0 else mid
        return seconds.roundToInt().coerceIn(10, 900)
    }
}
