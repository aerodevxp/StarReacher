package com.starreacher.app.ai

import com.starreacher.app.data.CheckupDeferral
import com.starreacher.app.data.CoachProfile
import com.starreacher.app.data.HistoryCalc
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.SkipReason
import com.starreacher.app.data.WorkoutProgram
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Decides whether a finished session is due for an automatic coach note. */
object CoachCadence {
    /**
     * True when the number of sessions finished since the last coach note reaches
     * [everySessions]. With a cadence of 2, notes land on the 2nd, 4th, 6th... session.
     */
    fun isDue(history: List<HistoryEntry>, everySessions: Int): Boolean {
        val every = everySessions.coerceIn(1, 50)
        val lastAdvised = history.filter { it.advice.isNotBlank() }.maxOfOrNull { it.finishedAt } ?: 0L
        val sinceLast = history.count { it.finishedAt > lastAdvised }
        return sinceLast >= every
    }
}

/**
 * Turns a finished session (plus the last few for context) into a short coaching note using the
 * configured chat model. No tools: the advice is plain text stored on the history entry.
 */
class CoachAdvisor(private val client: AiClient) {

    suspend fun advise(
        last: HistoryEntry,
        recent: List<HistoryEntry> = emptyList(),
        program: WorkoutProgram? = null,
        profile: CoachProfile = CoachProfile(),
        deferrals: List<CheckupDeferral> = emptyList(),
    ): String {
        val messages = listOf(
            AiMessage(role = "system", content = SYSTEM_PROMPT),
            AiMessage(role = "user", content = buildPrompt(last, recent, program, profile, deferrals)),
        )
        val reply = client.chat(messages, emptyList())
        return reply.content?.trim().orEmpty().ifBlank {
            throw IOException("The coach returned an empty reply")
        }
    }

    /** Visible for tests so the prompt can be asserted on. */
    fun buildPrompt(
        last: HistoryEntry,
        recent: List<HistoryEntry>,
        program: WorkoutProgram?,
        profile: CoachProfile = CoachProfile(),
        deferrals: List<CheckupDeferral> = emptyList(),
    ): String {
        val sb = StringBuilder()
        val heading = last.dayTitle.ifBlank { "Workout" } +
            (if (last.programName.isNotBlank()) " (${last.programName})" else "")
        sb.appendLine("Session: $heading")
        sb.appendLine("Finished: ${formatDate(last.finishedAt)}")

        val stats = buildList {
            add("Duration ${duration(last.durationMs)}")
            add(setsLabel(last.sets.size))
            add("${last.totalReps} reps")
            if (last.volume > 0) add("Volume ${String.format(Locale.US, "%,.0f", last.volume)} lbs")
            if (last.prCount > 0) add("${last.prCount} PR${if (last.prCount > 1) "s" else ""}")
        }.joinToString(" · ")
        sb.appendLine("Totals: $stats")
        val skipLine = skipSummary(last)
        if (skipLine.isNotBlank()) sb.appendLine("Skipped: $skipLine")
        if (last.note.isNotBlank()) sb.appendLine("Workout note: ${last.note.take(400)}")

        sb.appendLine()
        sb.appendLine("Sets in order:")
        for ((name, sets) in last.sets.groupBy { it.exerciseName }) {
            val parts = sets.joinToString(", ") { s ->
                val base = HistoryCalc.setLabel(s.weight, s.reps)
                if (s.isPr) "$base (PR)" else base
            }
            sb.appendLine("- ${name.ifBlank { "Exercise" }}: $parts")
            val notes = sets.map { it.note.trim() }.filter { it.isNotBlank() }.distinct()
            if (notes.isNotEmpty()) {
                sb.appendLine("  notes: ${notes.joinToString(" | ").take(200)}")
            }
        }

        val day = program?.days?.firstOrNull { it.id == last.dayId }
            ?: program?.days?.firstOrNull { it.title.equals(last.dayTitle, ignoreCase = true) }
        if (day != null && day.exercises.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Planned session (${day.title}):")
            for (ex in day.exercises) {
                val bits = listOfNotNull(
                    ex.name.ifBlank { "Exercise" },
                    ex.scheme.takeIf { it.isNotBlank() },
                    ex.rest.takeIf { it.isNotBlank() }?.let { "rest $it" },
                )
                sb.appendLine("- ${bits.joinToString(" · ")}")
            }
        }

        if (recent.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Earlier sessions (most recent first):")
            for (e in recent.sortedByDescending { it.finishedAt }.take(3)) {
                val bits = buildList {
                    add(formatDate(e.finishedAt))
                    if (e.dayTitle.isNotBlank()) add(e.dayTitle)
                    add(setsLabel(e.sets.size))
                    if (e.volume > 0) add(String.format(Locale.US, "%,.0f lbs", e.volume))
                    if (e.prCount > 0) add("${e.prCount} PR${if (e.prCount > 1) "s" else ""}")
                    if (e.skipped.isNotEmpty()) add("skipped ${e.skipped.size}")
                }
                sb.appendLine("- ${bits.joinToString(" · ")}")
            }
        }

        if (!profile.isEmpty) {
            sb.appendLine()
            sb.appendLine("User profile and goals: ${profile.summary()}")
        }

        val recentDeferrals = deferrals.sortedByDescending { it.at }.take(4)
        if (recentDeferrals.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Check-ups skipped (user-stated reasons):")
            for (d in recentDeferrals) {
                sb.appendLine("- ${d.dayKey}: ${d.reason.take(160)}")
            }
            sb.appendLine(
                "If a reason is a recurring blocker (no scale, travelling, injury), mention how to " +
                    "work around it in the note without dwelling on it.",
            )
        }

        sb.appendLine()
        sb.append("Write the coaching note for this session.")
        return sb.toString()
    }

    private fun setsLabel(count: Int): String = "$count set${if (count == 1) "" else "s"}"

    /** "Bench (not doing it today: shoulder pain); Leg Curls (machine occupied)". */
    private fun skipSummary(entry: HistoryEntry): String {
        if (entry.skipRecords.isEmpty()) return entry.skipped.joinToString(", ")
        val covered = entry.skipRecords.map { it.exerciseName }.toSet()
        val parts = entry.skipRecords.map { rec ->
            val why = when (rec.reason) {
                SkipReason.NOT_TODAY ->
                    "not doing it today" + if (rec.note.isNotBlank()) ": ${rec.note.take(160)}" else ""
                SkipReason.MACHINE_OCCUPIED ->
                    "machine occupied" + if (rec.note.isNotBlank()) " (${rec.note.take(80)})" else ""
            }
            "${rec.exerciseName.ifBlank { "Exercise" }} ($why)"
        }
        val leftovers = entry.skipped.filter { it !in covered }
        return (parts + leftovers).joinToString("; ")
    }

    private fun formatDate(millis: Long): String =
        SimpleDateFormat("EEE MMM d, yyyy", Locale.US).format(Date(millis))

    private fun duration(ms: Long): String {
        val minutes = ms.coerceAtLeast(0L) / 60_000L
        return when {
            minutes <= 0L -> "<1 min"
            minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
            else -> "$minutes min"
        }
    }

    companion object {
        private val SYSTEM_PROMPT = """
            You are the strength coach inside the Star Reacher workout app. The user just finished the workout below.

            Rules:
            - 2 to 4 bullets, each on its own line starting with "• ". 110 words max in total.
            - Only use numbers that appear in the log. Never invent a weight, rep count or exercise.
            - Be concrete about next session: what to load, what rep target to hit, which lift to push or back off, what to fix.
            - If an exercise was skipped, use the stated reason: "not doing it today" comes with the user's own note — acknowledge it and say whether or when to make it up instead of pushing; "machine occupied" is a logistics issue — suggest a swap or retrying next session. If sets were cut, say whether to make them up and how.
            - If a lift regressed compared with the earlier sessions or stalled, name it and say why it probably happened.
            - No greetings, no disclaimers, no restating the whole log, no generic motivation.
        """.trimIndent()
    }
}
