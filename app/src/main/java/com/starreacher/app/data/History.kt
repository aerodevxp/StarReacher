package com.starreacher.app.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

@Serializable
data class HistorySet(
    val exerciseName: String,
    val label: String = "",
    val weight: String = "",
    val reps: String = "",
    val rpe: String = "",
    val note: String = "",
    val completedAt: Long = 0L,
    val isPr: Boolean = false,
)

@Serializable
data class HistoryEntry(
    val id: String,
    val programId: String = "",
    val programName: String = "",
    val dayId: String = "",
    val dayTitle: String = "",
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
    val sets: List<HistorySet> = emptyList(),
    val skipped: List<String> = emptyList(),
    val skipRecords: List<SkipRecord> = emptyList(),
    val note: String = "",
    val advice: String = "",
    val advisedAt: Long = 0L,
) {
    val durationMs: Long get() = (finishedAt - startedAt).coerceAtLeast(0L)
    val totalReps: Int get() = sets.sumOf { HistoryCalc.parseReps(it.reps) }
    val volume: Double
        get() = sets.sumOf { (HistoryCalc.parseWeightLbs(it.weight) ?: 0.0) * HistoryCalc.parseReps(it.reps) }
    val prCount: Int get() = sets.count { it.isPr }
}

object HistoryCalc {
    private val weightPattern = Regex("""^~?(\d+(?:\.\d+)?)(?:\s*[x×]\s*\d+)?\s*(?:lbs?|kg)?$""", RegexOption.IGNORE_CASE)
    private val anyNumber = Regex("""(\d+)""")
    private val spaces = Regex("""\s+""")

    /** Only clean numeric weights count toward volume and PRs. "BW", "plate10" etc. return null. */
    fun parseWeightLbs(raw: String): Double? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val m = weightPattern.matchEntire(t) ?: return null
        return m.groupValues[1].toDoubleOrNull()
    }

    fun parseReps(raw: String): Int =
        anyNumber.find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    fun normalizeName(name: String): String = spaces.replace(name.trim().lowercase(), " ")

    fun setLabel(weight: String, reps: String): String {
        val w = weight.trim()
        val r = reps.trim()
        return when {
            w.isNotEmpty() && r.isNotEmpty() -> "$w×$r"
            w.isNotEmpty() -> w
            r.isNotEmpty() -> "×$r"
            else -> "done"
        }
    }

    /** "150×8 · 160×8" from the most recent session containing this exercise. */
    fun lastSummary(history: List<HistoryEntry>, exerciseName: String, maxSets: Int = 5): String {
        val key = normalizeName(exerciseName)
        if (key.isEmpty()) return ""
        val entry = history.sortedByDescending { it.finishedAt }
            .firstOrNull { e -> e.sets.any { normalizeName(it.exerciseName) == key } } ?: return ""
        val sets = entry.sets.filter { normalizeName(it.exerciseName) == key }.take(maxSets)
        return sets.joinToString(" · ") { setLabel(it.weight, it.reps) }
    }

    /** Highest numeric weight ever recorded per exercise (normalised name). */
    fun bestWeights(history: List<HistoryEntry>): Map<String, Double> {
        val out = mutableMapOf<String, Double>()
        for (e in history) {
            for (s in e.sets) {
                val w = parseWeightLbs(s.weight) ?: continue
                val key = normalizeName(s.exerciseName)
                if (key.isEmpty()) continue
                if (w > (out[key] ?: Double.NEGATIVE_INFINITY)) out[key] = w
            }
        }
        return out
    }

    /**
     * Flags sets that beat the previous best weight for the same exercise. The first ever weight
     * for an exercise is a baseline, not a PR. Within a session the best so far keeps climbing.
     */
    fun markPrs(entry: HistoryEntry, priorHistory: List<HistoryEntry>): HistoryEntry {
        val prior = bestWeights(priorHistory.filter { it.id != entry.id }).toMutableMap()
        val order = entry.sets.indices.sortedBy { entry.sets[it].completedAt }
        val flags = BooleanArray(entry.sets.size)
        for (i in order) {
            val s = entry.sets[i]
            val w = parseWeightLbs(s.weight) ?: continue
            val key = normalizeName(s.exerciseName)
            if (key.isEmpty()) continue
            val best = prior[key]
            if (best != null && w > best) {
                flags[i] = true
                prior[key] = w
            } else if (best == null) {
                prior[key] = w
            }
        }
        if (flags.none { it }) return entry
        return entry.copy(
            sets = entry.sets.mapIndexed { i, s -> if (flags[i]) s.copy(isPr = true) else s },
        )
    }

    /** Small aggregate helpers for the Profile training card. */
    object Stats {
        fun totalWorkouts(history: List<HistoryEntry>): Int = history.size

        fun totalPrs(history: List<HistoryEntry>): Int = history.sumOf { it.prCount }

        fun totalVolume(history: List<HistoryEntry>): Double = history.sumOf { it.volume }

        fun workoutsThisWeek(history: List<HistoryEntry>, now: Long): Int {
            val key = weekKey(now)
            return history.count { weekKey(it.finishedAt) == key }
        }

        fun volumeThisWeek(history: List<HistoryEntry>, now: Long): Double {
            val key = weekKey(now)
            return history.filter { weekKey(it.finishedAt) == key }.sumOf { it.volume }
        }

        /** Average session volume in pounds over the last [limit] sessions (0 when none). */
        fun averageVolume(history: List<HistoryEntry>, limit: Int = 10): Double {
            val recent = history.sortedByDescending { it.finishedAt }.take(limit.coerceAtLeast(1))
            if (recent.isEmpty()) return 0.0
            return recent.sumOf { it.volume } / recent.size
        }

        private fun weekKey(millis: Long): String {
            val date = java.time.Instant.ofEpochMilli(millis)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            val year = date.get(java.time.temporal.WeekFields.ISO.weekBasedYear())
            val week = date.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())
            return String.format(java.util.Locale.US, "%d-W%02d", year, week)
        }
    }

    /**
     * This-week vs last-week snapshot for the Profile review card: workouts, volume, PRs, cardio
     * kilometres/kcal and weigh-ins, bucketed by ISO week so the two columns line up.
     */
    object WeeklyReview {
        data class Snapshot(
            val workouts: Int = 0,
            val volumeLbs: Double = 0.0,
            val prs: Int = 0,
            val cardioKm: Double = 0.0,
            val cardioKcal: Double = 0.0,
            val weighIns: Int = 0,
        ) {
            val isEmpty: Boolean
                get() = workouts == 0 && volumeLbs == 0.0 && cardioKm == 0.0 && weighIns == 0
        }

        private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

        /** [weeksAgo] 0 is the current ISO week, 1 the previous one. */
        fun snapshot(
            history: List<HistoryEntry>,
            cardio: List<CardioEntry>,
            weighIns: List<WeighIn>,
            now: Long,
            weeksAgo: Int = 0,
        ): Snapshot {
            val key = weekKey(now - weeksAgo.coerceAtLeast(0) * WEEK_MS)
            val h = history.filter { weekKey(it.finishedAt) == key }
            val c = cardio.filter { weekKey(it.startedAt) == key }
            return Snapshot(
                workouts = h.size,
                volumeLbs = h.sumOf { it.volume },
                prs = h.sumOf { it.prCount },
                cardioKm = c.sumOf { it.distanceKm },
                cardioKcal = c.sumOf { it.calories },
                weighIns = weighIns.count { weekKey(it.at) == key },
            )
        }

        private fun weekKey(millis: Long): String {
            val date = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
            val year = date.get(WeekFields.ISO.weekBasedYear())
            val week = date.get(WeekFields.ISO.weekOfWeekBasedYear())
            return String.format(Locale.US, "%d-W%02d", year, week)
        }
    }

    fun historyEntryFor(session: WorkoutSession, priorHistory: List<HistoryEntry>): HistoryEntry {
        val sets = session.exercises.flatMap { ex ->
            ex.sets.filter { it.completed }.map { s ->
                HistorySet(
                    exerciseName = ex.name,
                    label = s.label,
                    weight = s.weight.trim(),
                    reps = s.reps.trim(),
                    rpe = s.rpe.trim(),
                    note = s.note,
                    completedAt = s.completedAt,
                )
            }
        }.sortedBy { it.completedAt }
        return markPrs(
            HistoryEntry(
                id = session.id,
                programId = session.programId,
                programName = session.programName,
                dayId = session.dayId,
                dayTitle = session.dayTitle,
                startedAt = session.startedAt,
                finishedAt = session.finishedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                sets = sets,
                skipped = session.skipped,
                skipRecords = session.skipRecords,
                note = session.note,
            ),
            priorHistory,
        )
    }
}
