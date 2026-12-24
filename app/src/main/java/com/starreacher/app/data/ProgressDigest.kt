package com.starreacher.app.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Compact, bounded text summary of logged workouts for AI prompts: recent sessions plus a
 * per-exercise progression line (best set per session, oldest to newest) with the best weight and
 * change since the first shown session. Only numbers that appear in the history are emitted.
 */
object ProgressDigest {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private data class TrendPoint(val label: String, val weight: Double?)

    private data class ExerciseTrend(
        val displayName: String,
        val points: MutableList<TrendPoint> = mutableListOf(),
        var lastAt: Long = 0L,
    )

    fun build(
        history: List<HistoryEntry>,
        maxSessions: Int = 6,
        maxExercises: Int = 20,
        maxTrendPoints: Int = 5,
    ): String {
        val entries = history.filter { it.sets.isNotEmpty() }.sortedBy { it.finishedAt }
        if (entries.isEmpty()) return "No completed workouts logged yet."

        val sb = StringBuilder()
        sb.append("Workouts logged: ${entries.size} ")
        sb.append("(first ${formatDate(entries.first().finishedAt)}, last ${formatDate(entries.last().finishedAt)}).\n")

        sb.append("Recent sessions (newest first):\n")
        for (e in entries.takeLast(maxSessions).reversed()) {
            val bits = mutableListOf<String>()
            bits += formatDate(e.finishedAt)
            if (e.dayTitle.isNotBlank()) bits += e.dayTitle
            bits += if (e.sets.size == 1) "1 set" else "${e.sets.size} sets"
            if (e.volume > 0) bits += String.format(Locale.US, "%,.0f lbs volume", e.volume)
            if (e.prCount > 0) bits += "${e.prCount} PR${if (e.prCount > 1) "s" else ""}"
            if (e.skipped.isNotEmpty()) {
                val withReason = e.skipRecords.map { rec ->
                    val label = when (rec.reason) {
                        SkipReason.NOT_TODAY -> "not doing it today"
                        SkipReason.MACHINE_OCCUPIED -> "machine occupied"
                    }
                    "${rec.exerciseName} ($label)"
                }
                bits += "skipped " + (withReason.ifEmpty { e.skipped }).joinToString(", ")
            }
            if (e.note.isNotBlank()) bits += "note: ${e.note.take(80)}"
            sb.append("- ${bits.joinToString(" · ")}\n")
        }

        val trends = linkedMapOf<String, ExerciseTrend>()
        for (e in entries) {
            val byName = e.sets.groupBy { HistoryCalc.normalizeName(it.exerciseName) }
            for ((key, sets) in byName) {
                if (key.isEmpty()) continue
                val best = sets.maxByOrNull { HistoryCalc.parseWeightLbs(it.weight) ?: -1.0 } ?: continue
                val trend = trends.getOrPut(key) {
                    ExerciseTrend(sets.first().exerciseName.trim().ifBlank { "Exercise" })
                }
                trend.points += TrendPoint(
                    label = HistoryCalc.setLabel(best.weight, best.reps),
                    weight = HistoryCalc.parseWeightLbs(best.weight),
                )
                trend.lastAt = e.finishedAt
            }
        }

        if (trends.isNotEmpty()) {
            sb.append("Exercise progress (best set per session, oldest → newest):\n")
            for (t in trends.values.sortedByDescending { it.lastAt }.take(maxExercises)) {
                val points = t.points.takeLast(maxTrendPoints)
                val labels = points.joinToString(" → ") { it.label }
                val numeric = points.mapNotNull { it.weight }
                val best = numeric.maxOrNull()
                val delta = if (numeric.size >= 2) numeric.last() - numeric.first() else null
                val suffix = buildString {
                    if (best != null) append(", best ${fmt(best)}")
                    if (delta != null) {
                        append(if (delta >= 0) ", +${fmt(delta)} since first" else ", ${fmt(delta)} since first")
                    }
                }
                sb.append("- ${t.displayName}: $labels$suffix\n")
            }
        }
        return sb.toString().trim()
    }

    private fun formatDate(millis: Long): String = dateFormat.format(Date(millis))

    private fun fmt(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else String.format(Locale.US, "%.1f", value)
}
