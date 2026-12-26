package com.starreacher.app

import com.starreacher.app.data.ProgramEdit
import com.starreacher.app.data.SetEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgramEditTest {
    @Test
    fun newSetsAreLabelledInOrderAndClamped() {
        assertEquals(
            listOf("Set 1", "Set 2", "Set 3", "Set 4"),
            ProgramEdit.newSets(4).map { it.label },
        )
        assertEquals(1, ProgramEdit.newSets(0).size)
        assertEquals(ProgramEdit.MAX_SETS, ProgramEdit.newSets(99).size)
    }

    @Test
    fun shrinkingKeepsTheEarliestSetsAndTheirValues() {
        val sets = listOf(
            SetEntry(label = "Warmup", weight = "135", reps = "8", note = "easy"),
            SetEntry(label = "Set 2", weight = "225", reps = "5"),
            SetEntry(label = "Set 3", weight = "245", reps = "3"),
        )
        val resized = ProgramEdit.resizeSets(sets, 2)
        assertEquals(2, resized.size)
        assertEquals("Warmup", resized.first().label)
        assertEquals("225", resized[1].weight)
        assertEquals("easy", resized.first().note)
    }

    @Test
    fun growingAppendsFreshSetsWithoutRenumberingExisting() {
        val sets = listOf(SetEntry(label = "Working", weight = "225", reps = "5"))
        val grown = ProgramEdit.resizeSets(sets, 3)
        assertEquals(3, grown.size)
        assertEquals("Working", grown.first().label)
        assertEquals("Set 2", grown[1].label)
        assertEquals("Set 3", grown[2].label)
        assertEquals("", grown[1].weight)
    }

    @Test
    fun resizeNeverDropsBelowOneOrExceedsTheCap() {
        val sets = ProgramEdit.newSets(3)
        assertEquals(1, ProgramEdit.resizeSets(sets, 0).size)
        assertEquals(ProgramEdit.MAX_SETS, ProgramEdit.resizeSets(sets, 500).size)
        assertEquals(3, ProgramEdit.resizeSets(sets, 3).size)
    }
}
