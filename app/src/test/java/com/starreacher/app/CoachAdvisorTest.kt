package com.starreacher.app

import com.starreacher.app.ai.AiClient
import com.starreacher.app.ai.AiMessage
import com.starreacher.app.ai.AiTool
import com.starreacher.app.ai.CoachAdvisor
import com.starreacher.app.ai.CoachCadence
import com.starreacher.app.data.Exercise
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.HistorySet
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.SkipReason
import com.starreacher.app.data.SkipRecord
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class RecorderClient(private val reply: String) : AiClient {
    var sent: List<AiMessage> = emptyList()
    var sentTools: List<AiTool> = emptyList()
    var throwOnCall: Exception? = null

    override suspend fun chat(messages: List<AiMessage>, tools: List<AiTool>): AiMessage {
        sent = messages
        sentTools = tools
        throwOnCall?.let { throw it }
        return AiMessage(role = "assistant", content = reply)
    }
}

class CoachAdvisorTest {

    private fun session(
        id: String = "s1",
        title: String = "Tuesday — Legs",
        finishedAt: Long = 1_700_000_000_000L,
        sets: List<HistorySet> = defaultSets(),
        skipped: List<String> = emptyList(),
        skipRecords: List<SkipRecord> = emptyList(),
        advice: String = "",
    ) = HistoryEntry(
        id = id,
        programId = "p1",
        programName = "November 2026",
        dayId = "d1",
        dayTitle = title,
        startedAt = finishedAt - 3_600_000L,
        finishedAt = finishedAt,
        sets = sets,
        skipped = skipped,
        skipRecords = skipRecords,
        advice = advice,
    )

    private fun defaultSets() = listOf(
        HistorySet("Front Squat", "Set 1", "275", "8", completedAt = 1L),
        HistorySet("Front Squat", "Set 2", "285", "8", completedAt = 2L, isPr = true),
        HistorySet("Leg Curls", "Set 1", "115", "15", completedAt = 3L),
    )

    @Test
    fun promptContainsOnlyNumbersFromTheLog() {
        val advisor = CoachAdvisor(RecorderClient("x"))
        val prompt = advisor.buildPrompt(session(), emptyList(), null)

        // Session totals and set lines are present.
        assertTrue(prompt.contains("Tuesday — Legs"))
        assertTrue(prompt.contains("November 2026"))
        assertTrue(prompt.contains("Front Squat: 275×8, 285×8 (PR)"))
        assertTrue(prompt.contains("Leg Curls: 115×15"))
        assertTrue(prompt.contains("3 sets"))
        assertTrue(prompt.contains("31 reps"))
        assertTrue(prompt.contains("6,205 lbs"))
        assertTrue(prompt.contains("1 PR"))

        // Every number in the body comes from the log (date line excluded).
        val body = prompt.lines().filterNot { it.startsWith("Finished:") }.joinToString("\n")
        val numbers = Regex("""\d+(?:,\d+)*""").findAll(body).map { it.value }.toSet()
        val allowed = setOf("275", "285", "115", "8", "15", "3", "31", "6,205", "1", "0", "2026")
        assertEquals(allowed, numbers)
    }

    @Test
    fun promptMentionsSkippedExercisesAndNotes() {
        val advisor = CoachAdvisor(RecorderClient("x"))
        val withNote = session(
            sets = listOf(
                HistorySet("Bench", "Set 1", "150", "8", note = "go up 160", completedAt = 1L),
            ),
            skipped = listOf("Tricep Pushdowns"),
        )
        val prompt = advisor.buildPrompt(withNote, emptyList(), null)
        assertTrue(prompt.contains("Skipped: Tricep Pushdowns"))
        assertTrue(prompt.contains("notes: go up 160"))
        assertFalse(prompt.contains("PR"))
    }

    @Test
    fun promptExplainsSkipReasons() {
        val advisor = CoachAdvisor(RecorderClient("x"))
        val entry = session(
            skipped = listOf("Bench", "Leg Curls"),
            skipRecords = listOf(
                SkipRecord(
                    exerciseName = "Bench",
                    exerciseId = "e1",
                    reason = SkipReason.NOT_TODAY,
                    note = "left shoulder pain",
                    at = 1L,
                ),
                SkipRecord(
                    exerciseName = "Leg Curls",
                    exerciseId = "e2",
                    reason = SkipReason.MACHINE_OCCUPIED,
                    note = "",
                    at = 2L,
                ),
            ),
        )
        val prompt = advisor.buildPrompt(entry, emptyList(), null)
        assertTrue(
            prompt.contains(
                "Skipped: Bench (not doing it today: left shoulder pain); Leg Curls (machine occupied)"
            )
        )
    }

    @Test
    fun promptIncludesThePlannedDayAndEarlierSessions() {
        val program = WorkoutProgram(
            name = "November 2026",
            days = listOf(
                WorkoutDay(
                    title = "Tuesday — Legs",
                    exercises = listOf(
                        Exercise(
                            name = "Front Squat",
                            scheme = "4×6-8",
                            rest = "2-3 min",
                            sets = listOf(SetEntry(label = "Set 1")),
                        ),
                        Exercise(
                            name = "Leg Press",
                            scheme = "3×10-12",
                            sets = listOf(SetEntry(label = "Set 1")),
                        ),
                    ),
                ),
            ),
        )
        val earlier = session(
            id = "old",
            finishedAt = 1_699_000_000_000L,
            sets = listOf(HistorySet("Front Squat", "Set 1", "270", "8", completedAt = 1L)),
        )
        val advisor = CoachAdvisor(RecorderClient("x"))
        val prompt = advisor.buildPrompt(session(), listOf(earlier), program)

        assertTrue(prompt.contains("Planned session (Tuesday — Legs):"))
        assertTrue(prompt.contains("Front Squat · 4×6-8 · rest 2-3 min"))
        assertTrue(prompt.contains("Leg Press · 3×10-12"))
        assertTrue(prompt.contains("Earlier sessions (most recent first):"))
        assertTrue(prompt.contains("2,160 lbs"))
        assertTrue(prompt.contains("1 set ·"))
    }

    @Test
    fun adviseCallsTheModelWithoutToolsAndReturnsTrimmedText() = runTest {
        val client = RecorderClient("  Hold 275 next week.\n  ")
        val advisor = CoachAdvisor(client)
        val reply = advisor.advise(session())

        assertEquals("Hold 275 next week.", reply)
        assertEquals(2, client.sent.size)
        assertEquals("system", client.sent[0].role)
        assertEquals("user", client.sent[1].role)
        assertTrue(client.sent[1].content!!.contains("Front Squat"))
        assertTrue(client.sentTools.isEmpty())
    }

    @Test
    fun adviseThrowsOnEmptyReply() = runTest {
        val advisor = CoachAdvisor(RecorderClient("   "))
        var caught: Exception? = null
        try {
            advisor.advise(session())
        } catch (e: IOException) {
            caught = e
        }
        assertTrue(caught != null)
        assertTrue(caught!!.message!!.contains("empty"))
    }

    @Test
    fun advisePropagatesClientErrors() = runTest {
        val client = RecorderClient("ignored").apply {
            throwOnCall = IOException("AI: API key rejected (401)")
        }
        var caught: Exception? = null
        try {
            CoachAdvisor(client).advise(session())
        } catch (e: IOException) {
            caught = e
        }
        assertTrue(caught!!.message!!.contains("401"))
    }
}

class CoachCadenceTest {

    private fun entry(id: String, finishedAt: Long, advice: String = "") = HistoryEntry(
        id = id,
        finishedAt = finishedAt,
        sets = listOf(HistorySet("Bench", "Set 1", "150", "8")),
        advice = advice,
    )

    @Test
    fun firstSessionIsDueOnlyAtCadenceOne() {
        val history = listOf(entry("a", 1_000L))
        assertTrue(CoachCadence.isDue(history, everySessions = 1))
        assertFalse(CoachCadence.isDue(history, everySessions = 2))
    }

    @Test
    fun secondSessionMakesItDueWithCadenceTwo() {
        val history = listOf(entry("a", 1_000L), entry("b", 2_000L))
        assertTrue(CoachCadence.isDue(history, everySessions = 2))
        assertFalse(CoachCadence.isDue(history, everySessions = 3))
    }

    @Test
    fun cadenceCountsOnlySessionsSinceTheLastNote() {
        val history = listOf(
            entry("a", 1_000L),
            entry("b", 2_000L, advice = "solid work"),
            entry("c", 3_000L),
        )
        // One session since the note: due only at cadence 1 or 2.
        assertTrue(CoachCadence.isDue(history, everySessions = 1))
        assertFalse(CoachCadence.isDue(history, everySessions = 2))

        val more = history + entry("d", 4_000L)
        assertTrue(CoachCadence.isDue(more, everySessions = 2))
        assertFalse(CoachCadence.isDue(more, everySessions = 3))
    }

    @Test
    fun cadenceIsClampedToASaneRange() {
        val history = listOf(entry("a", 1_000L))
        // 0 clamps to 1 (always due), negative too.
        assertTrue(CoachCadence.isDue(history, everySessions = 0))
        assertTrue(CoachCadence.isDue(history, everySessions = -5))
        // Huge values clamp to 50; one session is not enough.
        assertFalse(CoachCadence.isDue(history, everySessions = 1000))
    }

    @Test
    fun emptyHistoryIsNeverDue() {
        assertFalse(CoachCadence.isDue(emptyList(), everySessions = 1))
    }
}
