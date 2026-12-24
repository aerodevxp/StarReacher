package com.starreacher.app

import com.starreacher.app.importer.MarkdownImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownImporterTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource(name)!!.readText()

    private fun dump(label: String, md: String) {
        val result = MarkdownImporter.parse(md)
        println("===== $label =====")
        println("Name: ${result.program.name} | days=${result.program.days.size} exercises=${result.program.exerciseCount} sets=${result.program.setCount}")
        result.program.days.forEach { d ->
            println("DAY: ${d.title} (${d.exercises.size} exercises)")
            d.exercises.forEach { e ->
                println("  EX: ${e.name} | scheme=${e.scheme} | rest=${e.rest} | notes=${e.notes}")
                e.sets.forEach { s ->
                    println("    SET [${s.label}] w=${s.weight} r=${s.reps} done=${s.done} note=${s.note}")
                }
            }
        }
        if (result.program.notes.isNotBlank()) println("NOTES:\n${result.program.notes}")
    }

    @Test
    fun parseNovember() {
        val md = fixture("fixtures/november.md")
        dump("NOVEMBER", md)
        val p = MarkdownImporter.parse(md).program
        assertEquals(4, p.days.size)
        val legs = p.days[0]
        assertTrue(legs.title.contains("Legs"))
        // Front squat exercise should carry scheme 4x6-8 and 4 sets of 275 x 8
        val fs = legs.exercises.first { it.name.contains("Front Squat") }
        assertEquals("4×6-8", fs.scheme)
        assertEquals(4, fs.sets.size)
        assertEquals("275", fs.sets[0].weight)
        assertEquals("8", fs.sets[0].reps)
    }

    @Test
    fun parseOctober() {
        val md = fixture("fixtures/october.md")
        dump("OCTOBER", md)
        val p = MarkdownImporter.parse(md).program
        assertEquals(5, p.days.size)
        val chest = p.days[0]
        val bench = chest.exercises.first { it.name.contains("Bench Press") }
        assertEquals("3×6-8", bench.scheme)
        assertEquals("165", bench.sets.first().weight)
    }

    @Test
    fun parseAugust() {
        val md = fixture("fixtures/august.md")
        dump("AUGUST", md)
        val p = MarkdownImporter.parse(md).program
        assertEquals(5, p.days.size)
        val friday = p.days[0]
        val bench = friday.exercises.first { it.name.contains("Bench Press") }
        assertEquals("3×6-8", bench.scheme)
        assertEquals("160lbs", bench.sets.first().weight)
        assertEquals("3", bench.sets.size.toString())
    }
}
