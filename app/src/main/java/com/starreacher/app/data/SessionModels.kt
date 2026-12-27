package com.starreacher.app.data

import kotlinx.serialization.Serializable

@Serializable
data class SessionSet(
    val id: String,
    val label: String = "",
    val targetWeight: String = "",
    val targetReps: String = "",
    val weight: String = "",
    val reps: String = "",
    val rpe: String = "",
    val note: String = "",
    val completed: Boolean = false,
    val completedAt: Long = 0L,
)

@Serializable
data class SessionExercise(
    val id: String,
    val name: String,
    val scheme: String = "",
    val rest: String = "",
    val notes: String = "",
    val restSeconds: Int = 90,
    val lastSummary: String = "",
    val sets: List<SessionSet> = emptyList(),
)

@Serializable
enum class SessionPhase { WORKING, RESTING, TRANSITION, FINISHED }

/**
 * Why an exercise was skipped. [NOT_TODAY] means the user is deliberately not training it today
 * and must write a reason; [MACHINE_OCCUPIED] is a logistics skip with an optional note.
 */
@Serializable
enum class SkipReason { NOT_TODAY, MACHINE_OCCUPIED }

@Serializable
data class SkipRecord(
    val exerciseName: String = "",
    val exerciseId: String = "",
    val reason: SkipReason = SkipReason.MACHINE_OCCUPIED,
    val note: String = "",
    val at: Long = 0L,
)

data class UpcomingSet(
    val exerciseName: String,
    val setId: String,
    val label: String,
    val weight: String,
    val reps: String,
    val isCurrent: Boolean,
)

/**
 * An in-progress workout. Everything here is immutable; each action returns a new session so the
 * stepping logic can be unit tested without Android. Time is always passed in as [Long] epoch ms.
 *
 * Phases:
 *  - WORKING: the current set is the one to do; tap when it is done.
 *  - RESTING: resting between sets of the same exercise.
 *  - TRANSITION: resting between exercises; the next exercise is already selected.
 *  - FINISHED: no incomplete sets left (or the user ended it early).
 *
 * The rest timer is stored as (remaining, startedAt) rather than a fixed deadline, so pausing,
 * adding time and process death are all handled without drift.
 */
@Serializable
data class WorkoutSession(
    val id: String,
    val programId: String = "",
    val programName: String = "",
    val dayId: String = "",
    val dayTitle: String = "",
    val startedAt: Long = 0L,
    val exercises: List<SessionExercise> = emptyList(),
    val exerciseIndex: Int = 0,
    val setIndex: Int = 0,
    val phase: SessionPhase = SessionPhase.WORKING,
    val restRemainingMs: Long = 0L,
    val restStartedAt: Long? = null,
    val restTotalMs: Long = 0L,
    val finishedAt: Long = 0L,
    val autoAdvance: Boolean = true,
    val skipped: List<String> = emptyList(),
    val skipRecords: List<SkipRecord> = emptyList(),
    val note: String = "",
) {
    val currentExercise: SessionExercise? get() = exercises.getOrNull(exerciseIndex)
    val currentSet: SessionSet? get() = currentExercise?.sets?.getOrNull(setIndex)
    val totalSets: Int get() = exercises.sumOf { it.sets.size }
    val completedSets: Int get() = exercises.sumOf { e -> e.sets.count { it.completed } }
    val isFinished: Boolean get() = phase == SessionPhase.FINISHED
    val timerRunning: Boolean get() = restStartedAt != null

    fun restRemaining(now: Long): Long {
        val started = restStartedAt ?: return restRemainingMs.coerceAtLeast(0L)
        return (restRemainingMs - (now - started)).coerceAtLeast(0L)
    }

    /** Marks the current set as done and moves to the next set, a break, or the finish. */
    fun completeCurrentSet(
        now: Long,
        weight: String,
        reps: String,
        transitionExtraMs: Long,
        rpe: String = "",
    ): WorkoutSession {
        if (isFinished) return this
        val exIdx = exerciseIndex
        val ex = exercises.getOrNull(exIdx) ?: return forceFinish(now)
        val sIdx = setIndex
        val set = ex.sets.getOrNull(sIdx) ?: return skipExercise(now)

        val doneSet = set.copy(
            weight = weight.trim(),
            reps = reps.trim(),
            rpe = rpe.trim(),
            completed = true,
            completedAt = now,
        )
        val updatedEx = ex.copy(sets = ex.sets.toMutableList().also { it[sIdx] = doneSet })
        val updatedExercises = exercises.toMutableList().also { it[exIdx] = updatedEx }

        val nextSetIdx = updatedEx.sets.indices.firstOrNull { it > sIdx && !updatedEx.sets[it].completed } ?: -1
        if (nextSetIdx >= 0) {
            val restMs = updatedEx.restMs()
            return copy(
                exercises = updatedExercises,
                exerciseIndex = exIdx,
                setIndex = nextSetIdx,
                phase = SessionPhase.RESTING,
                restRemainingMs = restMs,
                restStartedAt = now,
                restTotalMs = restMs,
            )
        }

        val nextExIdx = updatedExercises.indices.firstOrNull { i ->
            i > exIdx && updatedExercises[i].sets.any { !it.completed }
        }
        if (nextExIdx != null) {
            val nextEx = updatedExercises[nextExIdx]
            val firstSet = nextEx.sets.indexOfFirst { !it.completed }.coerceAtLeast(0)
            val restMs = nextEx.restMs() + transitionExtraMs.coerceAtLeast(0L)
            return copy(
                exercises = updatedExercises,
                exerciseIndex = nextExIdx,
                setIndex = firstSet,
                phase = SessionPhase.TRANSITION,
                restRemainingMs = restMs,
                restStartedAt = now,
                restTotalMs = restMs,
            )
        }

        return copy(
            exercises = updatedExercises,
            phase = SessionPhase.FINISHED,
            restRemainingMs = 0L,
            restStartedAt = null,
            restTotalMs = 0L,
            finishedAt = now,
        )
    }

    /** Advances the rest timer; called from the UI tick. */
    fun tick(now: Long): WorkoutSession {
        if (phase != SessionPhase.RESTING && phase != SessionPhase.TRANSITION) return this
        if (restRemaining(now) > 0L) return this
        return if (autoAdvance) {
            copy(phase = SessionPhase.WORKING, restRemainingMs = 0L, restStartedAt = null, restTotalMs = 0L)
        } else {
            copy(restRemainingMs = 0L, restStartedAt = null)
        }
    }

    fun pauseRest(now: Long): WorkoutSession {
        if (restStartedAt == null) return this
        return copy(restRemainingMs = restRemaining(now), restStartedAt = null)
    }

    fun resumeRest(now: Long): WorkoutSession {
        if (restStartedAt != null) return this
        if (phase != SessionPhase.RESTING && phase != SessionPhase.TRANSITION) return this
        if (restRemainingMs <= 0L) return this
        return copy(restStartedAt = now)
    }

    fun addRestTime(now: Long, deltaMs: Long): WorkoutSession {
        if (phase != SessionPhase.RESTING && phase != SessionPhase.TRANSITION) return this
        val newRemaining = (restRemaining(now) + deltaMs).coerceAtLeast(5_000L)
        return copy(
            restRemainingMs = newRemaining,
            restStartedAt = now,
            restTotalMs = maxOf(restTotalMs, newRemaining),
        )
    }

    /** Ends the rest (whether running or not) and returns to the current set. */
    fun skipRest(): WorkoutSession {
        if (isFinished) return this
        return copy(
            phase = SessionPhase.WORKING,
            restRemainingMs = 0L,
            restStartedAt = null,
            restTotalMs = 0L,
        )
    }

    fun skipExercise(
        now: Long,
        reason: SkipReason = SkipReason.MACHINE_OCCUPIED,
        note: String = "",
    ): WorkoutSession {
        val exIdx = exerciseIndex
        val exercise = exercises.getOrNull(exIdx)
        val name = exercise?.name.orEmpty()
        val next = exercises.withIndex().firstOrNull { (i, e) ->
            i > exIdx && e.sets.any { !it.completed }
        }
        val skippedNames = if (name.isNotBlank() && !skipped.contains(name)) skipped + name else skipped
        val records = if (exercise == null) {
            skipRecords
        } else {
            skipRecords.filterNot { it.exerciseName.equals(name, ignoreCase = true) } +
                SkipRecord(
                    exerciseName = name.ifBlank { "Exercise" },
                    exerciseId = exercise.id,
                    reason = reason,
                    note = note.trim().take(300),
                    at = now,
                )
        }
        if (next == null) {
            return copy(
                phase = SessionPhase.FINISHED,
                restRemainingMs = 0L,
                restStartedAt = null,
                restTotalMs = 0L,
                finishedAt = now,
                skipped = skippedNames,
                skipRecords = records,
            )
        }
        val (index, nextExercise) = next
        val firstSet = nextExercise.sets.indexOfFirst { !it.completed }.coerceAtLeast(0)
        return copy(
            exerciseIndex = index,
            setIndex = firstSet,
            phase = SessionPhase.WORKING,
            restRemainingMs = 0L,
            restStartedAt = null,
            restTotalMs = 0L,
            skipped = skippedNames,
            skipRecords = records,
        )
    }

    /** Reorders exercises for this session only; the saved program keeps its original order. */
    fun moveExercise(fromIndex: Int, toIndex: Int): WorkoutSession {
        if (isFinished) return this
        if (fromIndex !in exercises.indices || toIndex !in exercises.indices) return this
        if (fromIndex == toIndex) return this
        val currentId = currentExercise?.id
        val reordered = exercises.toMutableList()
        val moved = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moved)
        val newIndex = currentId
            ?.let { id -> reordered.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: exerciseIndex.coerceIn(0, reordered.lastIndex)
        return copy(exercises = reordered, exerciseIndex = newIndex)
    }

    fun addSet(): WorkoutSession {
        val ex = currentExercise ?: return this
        val last = ex.sets.lastOrNull()
        val newSet = SessionSet(
            id = newId(),
            label = "Set ${ex.sets.size + 1}",
            targetWeight = last?.targetWeight.orEmpty(),
            targetReps = last?.targetReps.orEmpty(),
            weight = last?.weight.orEmpty(),
            reps = last?.reps.orEmpty(),
            rpe = last?.rpe.orEmpty(),
            note = "added during workout",
        )
        val updatedEx = ex.copy(sets = ex.sets + newSet)
        return copy(
            exercises = exercises.toMutableList().also { it[exerciseIndex] = updatedEx },
        )
    }

    fun undoLastSet(): WorkoutSession {
        data class Marked(val exIdx: Int, val setIdx: Int, val set: SessionSet)
        val marked = exercises.flatMapIndexed { ei, ex ->
            ex.sets.mapIndexed { si, s ->
                if (s.completed) Marked(ei, si, s) else null
            }
        }.filterNotNull()
        val last = marked.maxByOrNull { it.set.completedAt } ?: return this

        val updatedExercises = exercises.toMutableList()
        val ex = updatedExercises[last.exIdx]
        val sets = ex.sets.toMutableList()
        sets[last.setIdx] = last.set.copy(completed = false, completedAt = 0L)
        updatedExercises[last.exIdx] = ex.copy(sets = sets)

        return copy(
            exercises = updatedExercises,
            exerciseIndex = last.exIdx,
            setIndex = last.setIdx,
            phase = SessionPhase.WORKING,
            restRemainingMs = 0L,
            restStartedAt = null,
            restTotalMs = 0L,
            finishedAt = 0L,
        )
    }

    fun updateSet(exerciseId: String, set: SessionSet): WorkoutSession = copy(
        exercises = exercises.map { e ->
            if (e.id != exerciseId) e
            else e.copy(sets = e.sets.map { s -> if (s.id == set.id) set else s })
        },
    )

    /** Jumps directly to any set from the session tree. Going back reopens the target set. */
    fun jumpToSet(exerciseIdx: Int, setIdx: Int, reopen: Boolean): WorkoutSession {
        if (isFinished) return this
        val ex = exercises.getOrNull(exerciseIdx) ?: return this
        val target = ex.sets.getOrNull(setIdx) ?: return this
        val updatedExercises = if (reopen && target.completed) {
            exercises.toMutableList().also { list ->
                list[exerciseIdx] = ex.copy(
                    sets = ex.sets.toMutableList().also { sets ->
                        sets[setIdx] = target.copy(completed = false, completedAt = 0L)
                    },
                )
            }
        } else {
            exercises
        }
        return copy(
            exercises = updatedExercises,
            exerciseIndex = exerciseIdx,
            setIndex = setIdx,
            phase = SessionPhase.WORKING,
            restRemainingMs = 0L,
            restStartedAt = null,
            restTotalMs = 0L,
            finishedAt = 0L,
        )
    }

    fun updateExerciseNotes(exerciseId: String, notes: String): WorkoutSession = copy(
        exercises = exercises.map { e -> if (e.id == exerciseId) e.copy(notes = notes) else e },
    )

    /** Workout-level note typed during the session; carried into history and coach prompts. */
    fun updateNote(note: String): WorkoutSession = copy(note = note)

    fun forceFinish(now: Long): WorkoutSession {
        if (isFinished) return this
        return copy(
            phase = SessionPhase.FINISHED,
            restRemainingMs = 0L,
            restStartedAt = null,
            restTotalMs = 0L,
            finishedAt = now,
        )
    }

    /** The remaining sets in order, for the "up next" list. */
    fun upcoming(limit: Int = 8): List<UpcomingSet> {
        val out = mutableListOf<UpcomingSet>()
        for (ei in exerciseIndex until exercises.size) {
            val ex = exercises[ei]
            val startIdx = if (ei == exerciseIndex) setIndex else 0
            for (si in startIdx until ex.sets.size) {
                val s = ex.sets[si]
                if (s.completed) continue
                out += UpcomingSet(
                    exerciseName = ex.name,
                    setId = s.id,
                    label = s.label,
                    weight = s.weight.ifBlank { s.targetWeight },
                    reps = s.reps.ifBlank { s.targetReps },
                    isCurrent = ei == exerciseIndex && si == setIndex,
                )
                if (out.size >= limit) return out
            }
        }
        return out
    }
}

internal fun SessionExercise.restMs(): Long = restSeconds.coerceIn(10, 900) * 1000L

/** Builds a session from a program day. Returns null when the day has no sets to track. */
fun createSession(
    program: WorkoutProgram,
    day: WorkoutDay,
    now: Long,
    settings: AppSettings,
    history: List<HistoryEntry> = emptyList(),
): WorkoutSession? {
    val fallbackRest = settings.defaultRestSeconds.coerceIn(10, 900)
    val exercises = day.exercises.filter { it.sets.isNotEmpty() }.map { ex ->
        SessionExercise(
            id = ex.id,
            name = ex.name.ifBlank { "Exercise" },
            scheme = ex.scheme,
            rest = ex.rest,
            notes = ex.notes,
            restSeconds = RestTimes.parseSeconds(ex.rest) ?: fallbackRest,
            lastSummary = HistoryCalc.lastSummary(history, ex.name),
            sets = ex.sets.mapIndexed { i, s ->
                SessionSet(
                    id = s.id,
                    label = s.label.ifBlank { "Set ${i + 1}" },
                    targetWeight = s.weight,
                    targetReps = s.reps,
                    weight = s.weight,
                    reps = s.reps,
                    rpe = s.rpe,
                    note = s.note,
                )
            },
        )
    }
    if (exercises.isEmpty()) return null
    return WorkoutSession(
        id = newId(),
        programId = program.id,
        programName = program.name,
        dayId = day.id,
        dayTitle = day.title.ifBlank { "Workout" },
        startedAt = now,
        exercises = exercises,
        autoAdvance = settings.autoAdvanceRest,
    )
}
