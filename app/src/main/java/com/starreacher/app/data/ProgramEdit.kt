package com.starreacher.app.data

/** Pure helpers for building a program by hand: sizing an exercise's set list. */
object ProgramEdit {
    /** A workout exercise always keeps at least one set, and we cap runaway taps. */
    const val MIN_SETS = 1
    const val MAX_SETS = 20

    /** Fresh sets for a brand new exercise, labelled Set 1 .. Set N. */
    fun newSets(count: Int): List<SetEntry> =
        (1..count.coerceIn(MIN_SETS, MAX_SETS)).map { SetEntry(label = "Set $it") }

    /**
     * Resizes [sets] to [count] sets. Existing sets keep their weight, reps and notes; growing adds
     * fresh sets at the end with sequential labels, shrinking drops them from the end. Surviving
     * sets are never renumbered, so a custom label or note is not trampled.
     */
    fun resizeSets(sets: List<SetEntry>, count: Int): List<SetEntry> {
        val target = count.coerceIn(MIN_SETS, MAX_SETS)
        if (target <= sets.size) return sets.take(target)
        val added = (sets.size until target).map { i -> SetEntry(label = "Set ${i + 1}") }
        return sets + added
    }

    /** A program always keeps at least one day so it can still be trained. */
    const val MIN_DAYS = 1

    /** Reorders days; out-of-range indices leave the list untouched. */
    fun moveDay(days: List<WorkoutDay>, fromIndex: Int, toIndex: Int): List<WorkoutDay> {
        if (fromIndex !in days.indices || toIndex !in days.indices) return days
        if (fromIndex == toIndex) return days
        val out = days.toMutableList()
        val moved = out.removeAt(fromIndex)
        out.add(toIndex, moved)
        return out
    }

    /** Drops a day by id, unless it is the only one left. */
    fun removeDay(days: List<WorkoutDay>, dayId: String): List<WorkoutDay> =
        if (days.size <= MIN_DAYS) days else days.filter { it.id != dayId }

    /** Renames a day; a blank title keeps the old one rather than leaving an empty header. */
    fun renameDay(days: List<WorkoutDay>, dayId: String, title: String): List<WorkoutDay> {
        val trimmed = title.trim()
        return days.map { d ->
            if (d.id != dayId) d
            else d.copy(title = trimmed.ifBlank { d.title })
        }
    }
}
