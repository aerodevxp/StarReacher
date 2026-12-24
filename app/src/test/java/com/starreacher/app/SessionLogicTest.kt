package com.starreacher.app

import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.Exercise
import com.starreacher.app.data.HistoryCalc
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.HistorySet
import com.starreacher.app.data.RestTimes
import com.starreacher.app.data.SessionPhase
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.SkipReason
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import com.starreacher.app.data.createSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestTimesTest {
    @Test
    fun parsesRangesAtMidpoint() {
        assertEquals(150, RestTimes.parseSeconds("2-3 min"))
        assertEquals(75, RestTimes.parseSeconds("60-90 sec"))
        assertEquals(53, RestTimes.parseSeconds("45-60 sec"))
    }

    @Test
    fun parsesSingleValuesAndUnits() {
        assertEquals(90, RestTimes.parseSeconds("90 sec"))
        assertEquals(120, RestTimes.parseSeconds("Rest 2 min"))
        assertEquals(60, RestTimes.parseSeconds("60 sec (low pos)"))
        assertEquals(90, RestTimes.parseSeconds("1.5 min"))
    }

    @Test
    fun returnsNullWhenNothingUsable() {
        assertNull(RestTimes.parseSeconds(""))
        assertNull(RestTimes.parseSeconds("as needed"))
        assertEquals(53, RestTimes.parseSeconds("45-60 sec or other core exercises"))
    }
}

class WorkoutSessionTest {

    private fun program(): WorkoutProgram = WorkoutProgram(
        name = "November",
        days = listOf(
            WorkoutDay(
                title = "Tuesday — Legs",
                exercises = listOf(
                    Exercise(
                        name = "Front Squat",
                        scheme = "4×6-8",
                        rest = "2-3 min",
                        sets = listOf(
                            SetEntry(label = "Set 1", weight = "275", reps = "8"),
                            SetEntry(label = "Set 2", weight = "275", reps = "8"),
                        ),
                    ),
                    Exercise(
                        name = "Leg Curls",
                        rest = "60 sec",
                        sets = listOf(
                            SetEntry(label = "Set 1", weight = "115", reps = "15"),
                        ),
                    ),
                ),
            ),
        ),
    )

    private fun session(settings: AppSettings = AppSettings()) = createSession(
        program = program(),
        day = program().days[0],
        now = 1_000L,
        settings = settings,
        history = emptyList(),
    )!!

    @Test
    fun createSessionUsesExerciseRestAndFallback() {
        val s = session(AppSettings(defaultRestSeconds = 100))
        assertEquals(SessionPhase.WORKING, s.phase)
        assertEquals("Front Squat", s.currentExercise!!.name)
        assertEquals("Set 1", s.currentSet!!.label)
        assertEquals(3, s.totalSets)
        assertEquals(0, s.completedSets)
        // "2-3 min" -> 150s; "60 sec" -> 60s
        assertEquals(150, s.exercises[0].restSeconds)
        assertEquals(60, s.exercises[1].restSeconds)

        // a day with exercises but no sets has nothing to track
        val emptyDay = WorkoutDay(title = "Empty", exercises = listOf(Exercise(name = "X")))
        assertNull(createSession(program(), emptyDay, 1_000L, AppSettings()))
    }

    @Test
    fun createSessionUsesFallbackWhenRestUnparseable() {
        val day = WorkoutDay(
            title = "Day",
            exercises = listOf(
                Exercise(
                    name = "Face Pulls",
                    rest = "whenever",
                    sets = listOf(SetEntry(label = "Set 1")),
                ),
            ),
        )
        val s = createSession(program(), day, 1_000L, AppSettings(defaultRestSeconds = 110))!!
        assertEquals(110, s.exercises[0].restSeconds)
    }

    @Test
    fun completingSetStartsRestThenAdvancesToNextSet() {
        val s = session()
        val now = 10_000L

        val afterSet1 = s.completeCurrentSet(now, weight = "280", reps = "8", transitionExtraMs = 60_000L)
        assertEquals(SessionPhase.RESTING, afterSet1.phase)
        assertEquals(1, afterSet1.completedSets)
        assertEquals(0, afterSet1.exerciseIndex)
        assertEquals(1, afterSet1.setIndex)
        assertEquals("280", afterSet1.exercises[0].sets[0].weight)
        assertEquals(now, afterSet1.exercises[0].sets[0].completedAt)
        assertEquals(150_000L, afterSet1.restRemainingMs)
        assertEquals(150_000L, afterSet1.restTotalMs)
        assertEquals(10_000L, afterSet1.restStartedAt)

        // Time passes: remaining counts down from the wall clock.
        assertEquals(130_000L, afterSet1.restRemaining(30_000L))
        assertEquals(0L, afterSet1.restRemaining(10_000_000L))

        // Before the rest is over, tick does nothing.
        val early = afterSet1.tick(30_000L)
        assertEquals(SessionPhase.RESTING, early.phase)

        // After the rest is over, tick returns to WORKING.
        val done = afterSet1.tick(now + 150_000L)
        assertEquals(SessionPhase.WORKING, done.phase)
        assertEquals(0L, done.restRemainingMs)
        assertNull(done.restStartedAt)
        assertEquals(1, done.setIndex)
    }

    @Test
    fun tickWithAutoAdvanceOffClearsTimerButKeepsPhase() {
        val s = session(AppSettings(autoAdvanceRest = false))
        val afterSet1 = s.completeCurrentSet(10_000L, "275", "8", 0L)
        assertFalse(afterSet1.autoAdvance)
        val done = afterSet1.tick(10_000_000L)
        assertEquals(SessionPhase.RESTING, done.phase)
        assertEquals(0L, done.restRemainingMs)
        assertNull(done.restStartedAt)
        // The user must dismiss the finished timer themselves.
        assertEquals(SessionPhase.WORKING, done.skipRest().phase)
    }

    @Test
    fun lastSetOfExerciseMovesToTransitionWithExtraTime() {
        val s = session()
        // Finish both front squat sets.
        val a = s.completeCurrentSet(1_000L, "275", "8", 60_000L)
        val b = a.skipRest().completeCurrentSet(2_000L, "275", "8", 60_000L)

        assertEquals(SessionPhase.TRANSITION, b.phase)
        assertEquals(1, b.exerciseIndex)
        assertEquals("Leg Curls", b.currentExercise!!.name)
        assertEquals(0, b.setIndex)
        // 60s rest for the next exercise + 60s transition extra.
        assertEquals(120_000L, b.restRemainingMs)
        assertEquals(2, b.completedSets)
    }

    @Test
    fun lastSetOfLastExerciseFinishesTheWorkout() {
        val s = session()
        val a = s.completeCurrentSet(1_000L, "275", "8", 0L)
        val b = a.skipRest().completeCurrentSet(2_000L, "275", "8", 0L)
        val c = b.skipRest().completeCurrentSet(3_000L, "115", "15", 0L)

        assertEquals(SessionPhase.FINISHED, c.phase)
        assertTrue(c.isFinished)
        assertEquals(3_000L, c.finishedAt)
        assertEquals(0L, c.restRemainingMs)
        assertNull(c.restStartedAt)
        assertEquals(3, c.completedSets)
    }

    @Test
    fun pauseResumeAndAddTimeAffectRemaining() {
        val s = session()
        val resting = s.completeCurrentSet(10_000L, "275", "8", 0L)
        // 20s into a 150s rest.
        assertEquals(130_000L, resting.restRemaining(30_000L))

        val paused = resting.pauseRest(30_000L)
        assertEquals(130_000L, paused.restRemainingMs)
        assertNull(paused.restStartedAt)
        // Frozen while paused, no matter how much time passes.
        assertEquals(130_000L, paused.restRemaining(999_999L))
        assertEquals(SessionPhase.RESTING, paused.tick(999_999L).phase)

        val resumed = paused.resumeRest(500_000L)
        assertEquals(500_000L, resumed.restStartedAt)
        assertEquals(130_000L, resumed.restRemaining(500_000L))

        val plus30 = resumed.addRestTime(510_000L, 30_000L)
        assertEquals(150_000L, plus30.restRemaining(510_000L))

        val skipped = plus30.skipRest()
        assertEquals(SessionPhase.WORKING, skipped.phase)
        assertEquals(0L, skipped.restRemainingMs)
    }

    @Test
    fun upcomingListsRemainingSetsInOrder() {
        val s = session()
        val up = s.upcoming()
        assertEquals(3, up.size)
        assertTrue(up[0].isCurrent)
        assertEquals("Front Squat", up[0].exerciseName)
        assertEquals("Set 1", up[0].label)
        assertEquals("Set 2", up[1].label)
        assertFalse(up[1].isCurrent)
        assertEquals("Leg Curls", up[2].exerciseName)
        assertEquals("115", up[2].weight)
        assertEquals("15", up[2].reps)
    }

    @Test
    fun skipExerciseMovesOnAndRecordsName() {
        val s = session()
        val skipped = s.skipExercise(5_000L)
        assertEquals(1, skipped.exerciseIndex)
        assertEquals("Leg Curls", skipped.currentExercise!!.name)
        assertEquals(SessionPhase.WORKING, skipped.phase)
        assertEquals(listOf("Front Squat"), skipped.skipped)

        val finished = skipped.skipExercise(6_000L)
        assertEquals(SessionPhase.FINISHED, finished.phase)
        assertEquals(listOf("Front Squat", "Leg Curls"), finished.skipped)
    }

    @Test
    fun addSetAndUndoLastSet() {
        val s = session()
        val added = s.addSet()
        assertEquals(3, added.currentExercise!!.sets.size)
        assertEquals("Set 3", added.currentExercise!!.sets.last().label)
        assertEquals("275", added.currentExercise!!.sets.last().targetWeight)

        // Complete set 1 then undo it: we are back on set 1, marked not done.
        val done = s.completeCurrentSet(10_000L, "275", "8", 0L).tick(10_000_000L)
        val undone = done.undoLastSet()
        assertEquals(SessionPhase.WORKING, undone.phase)
        assertEquals(0, undone.setIndex)
        assertEquals(0, undone.completedSets)
        assertFalse(undone.exercises[0].sets[0].completed)
        assertEquals(0L, undone.exercises[0].sets[0].completedAt)

        // With nothing completed, undo is a no-op.
        assertEquals(s, s.undoLastSet())
    }

    @Test
    fun undoAfterFinishingReopensTheLastSet() {
        val s = session()
        val a = s.completeCurrentSet(1_000L, "275", "8", 0L).skipRest()
        val b = a.completeCurrentSet(2_000L, "275", "8", 0L).skipRest()
        val c = b.completeCurrentSet(3_000L, "115", "15", 0L)
        assertTrue(c.isFinished)

        val reopened = c.undoLastSet()
        assertEquals(SessionPhase.WORKING, reopened.phase)
        assertEquals(0L, reopened.finishedAt)
        assertEquals(2, reopened.completedSets)
        assertEquals(1, reopened.exerciseIndex)
        assertEquals(0, reopened.setIndex)
        assertFalse(reopened.currentSet!!.completed)
    }

    @Test
    fun forceFinishKeepsCompletedSets() {
        val s = session()
        val one = s.completeCurrentSet(10_000L, "275", "8", 0L)
        val ended = one.forceFinish(20_000L)
        assertEquals(SessionPhase.FINISHED, ended.phase)
        assertEquals(20_000L, ended.finishedAt)
        assertEquals(1, ended.completedSets)
        // Finishing an already finished session is a no-op.
        assertEquals(ended, ended.forceFinish(30_000L))
    }

    @Test
    fun jumpToSetMovesAndReopensPastSets() {
        val s = session()
        val done = s.completeCurrentSet(10_000L, "275", "8", 0L).skipRest()
        val ahead = done.jumpToSet(1, 0, reopen = false)
        assertEquals(SessionPhase.WORKING, ahead.phase)
        assertEquals(1, ahead.exerciseIndex)
        assertEquals(0, ahead.setIndex)
        assertEquals("Leg Curls", ahead.currentExercise!!.name)

        val back = ahead.jumpToSet(0, 0, reopen = true)
        assertEquals(0, back.exerciseIndex)
        assertEquals(0, back.setIndex)
        assertFalse(back.exercises[0].sets[0].completed)
        assertEquals(0, back.completedSets)
    }

    @Test
    fun editingNotesPersistsOnTheSession() {
        val s = session()
        val exId = s.exercises[0].id
        val set = s.exercises[0].sets[0]
        val withExNote = s.updateExerciseNotes(exId, "keep elbows tucked")
        assertEquals("keep elbows tucked", withExNote.exercises[0].notes)
        val withSetNote = withExNote.updateSet(exId, set.copy(note = "felt easy"))
        assertEquals("felt easy", withSetNote.exercises[0].sets[0].note)
    }

    @Test
    fun completingAfterJumpingAheadMovesForwardNotBack() {
        val s = session()
        val jumped = s.jumpToSet(0, 1, reopen = false)
        val done = jumped.completeCurrentSet(10_000L, "275", "8", 0L)
        assertEquals(1, done.exerciseIndex)
        assertEquals("Leg Curls", done.currentExercise!!.name)
    }

    @Test
    fun skipExerciseRecordsReasonAndNote() {
        val s = session()
        val skipped = s.skipExercise(5_000L, SkipReason.NOT_TODAY, "shoulder is sore")
        assertEquals(1, skipped.skipRecords.size)
        val rec = skipped.skipRecords.first()
        assertEquals("Front Squat", rec.exerciseName)
        assertEquals(SkipReason.NOT_TODAY, rec.reason)
        assertEquals("shoulder is sore", rec.note)
        assertEquals(5_000L, rec.at)

        // Machine occupied needs no note.
        val second = skipped.skipExercise(6_000L, SkipReason.MACHINE_OCCUPIED, "")
        assertEquals(2, second.skipRecords.size)
        assertEquals(SkipReason.MACHINE_OCCUPIED, second.skipRecords.last().reason)
        assertEquals("", second.skipRecords.last().note)
    }

    @Test
    fun finishedHistoryEntryKeepsSkipRecords() {
        val s = session().skipExercise(5_000L, SkipReason.NOT_TODAY, "traveling")
        val entry = HistoryCalc.historyEntryFor(s, emptyList())
        assertEquals(listOf("Front Squat"), entry.skipped)
        assertEquals(1, entry.skipRecords.size)
        assertEquals("traveling", entry.skipRecords.first().note)
        assertEquals(SkipReason.NOT_TODAY, entry.skipRecords.first().reason)
    }

    @Test
    fun moveExerciseReordersWithoutLosingTheCurrentSet() {
        val s = session()
        val resting = s.completeCurrentSet(10_000L, "275", "8", 60_000L)
        val moved = resting.moveExercise(1, 0)
        assertEquals(listOf("Leg Curls", "Front Squat"), moved.exercises.map { it.name })
        // Still on the same exercise and set, just at a new index.
        assertEquals("Front Squat", moved.currentExercise!!.name)
        assertEquals(1, moved.exerciseIndex)
        assertEquals(1, moved.setIndex)
        assertEquals(1, moved.completedSets)
        // Out-of-range moves are ignored.
        assertEquals(moved, moved.moveExercise(0, 9))
        assertEquals(moved, moved.moveExercise(1, 1))
    }

    @Test
    fun updateSetEditsOneSetOnly() {
        val s = session()
        val set = s.exercises[0].sets[0].copy(weight = "300", reps = "6", note = "heavy")
        val updated = s.updateSet(s.exercises[0].id, set)
        assertEquals("300", updated.exercises[0].sets[0].weight)
        assertEquals("6", updated.exercises[0].sets[0].reps)
        assertEquals("heavy", updated.exercises[0].sets[0].note)
        // The other set and the other exercise are untouched.
        assertEquals("8", updated.exercises[0].sets[1].reps)
        assertEquals("115", updated.exercises[1].sets[0].weight)
    }
}

class HistoryCalcTest {

    private fun set(name: String, weight: String, reps: String, at: Long, isPr: Boolean = false) =
        HistorySet(exerciseName = name, weight = weight, reps = reps, completedAt = at, isPr = isPr)

    private fun entry(id: String, finishedAt: Long, vararg sets: HistorySet) =
        HistoryEntry(
            id = id,
            dayTitle = "Day",
            startedAt = finishedAt - 3_600_000L,
            finishedAt = finishedAt,
            sets = sets.toList(),
        )

    @Test
    fun parsesOnlyCleanNumericWeights() {
        assertEquals(160.0, HistoryCalc.parseWeightLbs("160lbs")!!, 0.001)
        assertEquals(275.0, HistoryCalc.parseWeightLbs(" 275 ")!!, 0.001)
        assertEquals(115.0, HistoryCalc.parseWeightLbs("115 lbs")!!, 0.001)
        assertEquals(70.5, HistoryCalc.parseWeightLbs("70.5")!!, 0.001)
        assertNull(HistoryCalc.parseWeightLbs("BW"))
        assertNull(HistoryCalc.parseWeightLbs("plate10"))
        assertNull(HistoryCalc.parseWeightLbs("45-50"))
        assertNull(HistoryCalc.parseWeightLbs(""))
    }

    @Test
    fun parsesRepsFromFreeText() {
        assertEquals(8, HistoryCalc.parseReps("8"))
        assertEquals(12, HistoryCalc.parseReps("12 reps"))
        assertEquals(15, HistoryCalc.parseReps("15-20"))
        assertEquals(0, HistoryCalc.parseReps("failure"))
    }

    @Test
    fun lastSummaryShowsTheMostRecentSessionForThatExercise() {
        val history = listOf(
            entry("old", 1_000L, set("Front Squat", "265", "8", 900L)),
            entry(
                "new", 2_000L,
                set("Front Squat", "275", "8", 1_900L),
                set("Leg Curls", "115", "15", 1_950L),
            ),
        )
        assertEquals("275×8", HistoryCalc.lastSummary(history, "front squat"))
        assertEquals("115×15", HistoryCalc.lastSummary(history, "Leg Curls"))
        assertEquals("", HistoryCalc.lastSummary(history, "Bench Press"))
    }

    @Test
    fun lastSummaryJoinsMultipleSets() {
        val history = listOf(
            entry(
                "a", 2_000L,
                set("Bench", "150", "8", 1_900L),
                set("Bench", "160", "8", 1_950L),
            ),
        )
        assertEquals("150×8 · 160×8", HistoryCalc.lastSummary(history, "Bench"))
    }

    @Test
    fun bestWeightsUsesNormalisedNames() {
        val history = listOf(
            entry("a", 1_000L, set("Front  Squat", "265", "8", 900L)),
            entry("b", 2_000L, set("front squat", "275", "8", 1_900L)),
            entry("c", 3_000L, set("Front Squat", "BW", "10", 2_900L)),
        )
        assertEquals(mapOf("front squat" to 275.0), HistoryCalc.bestWeights(history))
    }

    @Test
    fun markPrsFlagsOnlyBeatsOfAPreviousBest() {
        val previous = listOf(
            entry("p", 1_000L, set("Bench", "150", "8", 900L)),
        )
        val fresh = entry(
            "n", 2_000L,
            set("Bench", "150", "8", 1_900L), // equal: not a PR
            set("Bench", "155", "8", 1_950L), // beats 150: PR
            set("Bench", "160", "8", 1_960L), // beats 155: PR too
            set("Squat", "225", "5", 1_970L), // first ever: baseline, not a PR
        )
        val marked = HistoryCalc.markPrs(fresh, previous)
        assertEquals(listOf(false, true, true, false), marked.sets.map { it.isPr })
        assertEquals(2, marked.prCount)
    }

    @Test
    fun markPrsIsSequentialWithinASession() {
        val fresh = entry(
            "n", 2_000L,
            set("Bench", "100", "8", 1_900L), // first ever: baseline
            set("Bench", "90", "8", 1_950L), // below the session's own 100: no PR
            set("Bench", "110", "8", 1_960L), // beats the session's 100: PR
        )
        val marked = HistoryCalc.markPrs(fresh, emptyList())
        assertEquals(listOf(false, false, true), marked.sets.map { it.isPr })
    }

    @Test
    fun historyEntryForBuildsSetsInCompletionOrderWithPrFlags() {
        val prior = listOf(entry("prior", 1_000L, set("Front Squat", "270", "8", 900L)))
        val program = WorkoutProgram(
            name = "P",
            days = listOf(
                WorkoutDay(
                    title = "Legs",
                    exercises = listOf(
                        Exercise(
                            name = "Front Squat",
                            rest = "2 min",
                            sets = listOf(
                                SetEntry(label = "Set 1", weight = "275", reps = "8"),
                                SetEntry(label = "Set 2", weight = "275", reps = "8"),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val s = createSession(program, program.days[0], 10_000L, AppSettings(), prior)!!
        val a = s.completeCurrentSet(20_000L, "275", "8", 0L)
        val finished = a.skipRest().completeCurrentSet(30_000L, "285", "8", 0L)
        assertTrue(finished.isFinished)

        val history = HistoryCalc.historyEntryFor(finished, prior)
        assertEquals(listOf("275", "285"), history.sets.map { it.weight })
        assertEquals(listOf(true, true), history.sets.map { it.isPr })
        assertEquals(10_000L, history.startedAt)
        assertEquals(30_000L, history.finishedAt)
        assertEquals(2, history.sets.size)
        // 275*8 + 285*8
        assertEquals(4480.0, history.volume, 0.01)
    }

    @Test
    fun firstEverWorkoutHasNoPrsButCountsVolume() {
        val program = WorkoutProgram(
            name = "P",
            days = listOf(
                WorkoutDay(
                    title = "Day",
                    exercises = listOf(
                        Exercise(
                            name = "Bench",
                            sets = listOf(SetEntry(label = "Set 1", weight = "150", reps = "8")),
                        ),
                    ),
                ),
            ),
        )
        val s = createSession(program, program.days[0], 1_000L, AppSettings())!!
        val done = s.completeCurrentSet(2_000L, "150", "8", 0L)
        val history = HistoryCalc.historyEntryFor(done, emptyList())
        assertEquals(0, history.prCount)
        assertEquals(1200.0, history.volume, 0.01)
        assertEquals(8, history.totalReps)
    }
}

class FinishedSessionGuardsTest {
    @Test
    fun finishedSessionIgnoresFurtherSetAndRestActions() {
        val program = WorkoutProgram(
            name = "P",
            days = listOf(
                WorkoutDay(
                    title = "Day",
                    exercises = listOf(
                        Exercise(
                            name = "Bench",
                            rest = "60 sec",
                            sets = listOf(SetEntry(label = "Set 1", weight = "150", reps = "8")),
                        ),
                    ),
                ),
            ),
        )
        val s = createSession(program, program.days[0], 1_000L, AppSettings())!!
        val done = s.completeCurrentSet(2_000L, "150", "8", 0L)
        assertTrue(done.isFinished)

        // Neither skipping rest nor completing again resurrects or re-marks the session.
        assertEquals(done, done.skipRest())
        assertEquals(done, done.completeCurrentSet(3_000L, "999", "1", 0L))
        assertEquals("150", done.exercises[0].sets[0].weight)
        assertEquals(SessionPhase.FINISHED, done.skipRest().phase)
        assertTrue(done.skipRest().isFinished)
    }
}
