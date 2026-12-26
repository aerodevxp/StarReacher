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
}
