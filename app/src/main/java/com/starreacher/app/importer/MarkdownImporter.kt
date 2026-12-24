package com.starreacher.app.importer

import com.starreacher.app.data.Exercise
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram

/**
 * Imports the hand-written markdown workout notes (per-set checklist style, or the older
 * one-line-per-exercise style) into structured programs. The parser is intentionally tolerant:
 * anything it cannot classify ends up in a note rather than being dropped.
 */
object MarkdownImporter {

    data class ParseResult(val program: WorkoutProgram, val warnings: List<String> = emptyList())

    private val weekdayRegex = Regex("""\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""", RegexOption.IGNORE_CASE)
    private val headingRegex = Regex("""^(#{1,6})\s+(.+?)\s*$""")
    private val boldPrefixRegex = Regex("""^\*\*(.+?)\*\*(.*)$""")
    private val checkboxRegex = Regex("""^\s*[-*]\s+\[([ xX])]\s*(.*)$""")
    private val plainBulletRegex = Regex("""^\s*[-*]\s+(.*)$""")
    private val horizontalRuleRegex = Regex("""^[-*_]{3,}$""")
    private val setLabelRegex = Regex("""^(Drop set|Burn-?out|Ramp-?up set|Set\s*\d+)\s*(?::|[—–-])?\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val multSeparatorRegex = Regex("""\s*×\s*|\s+[xX]\s+""")
    private val leadingNumberRegex = Regex("""^(\d+(?:\s*[-–]\s*\d+)?)\s*(reps?|secs?|seconds?|minutes?|mins?|s)?\b\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val schemeInSentenceRegex = Regex("""(\d+)\s*(?:sets?\s*)?[×x]\s*(\d+(?:\s*[-–]\s*\d+)?(?:\s*/\s*(?:side|leg|legs))?)""", RegexOption.IGNORE_CASE)
    private val setsOfRegex = Regex("""(\d+)\s*sets?\s+of\s+(\d+(?:\s*[-–]\s*\d+)?)""", RegexOption.IGNORE_CASE)
    private val headingSchemeRegex = Regex("""\d+\s*[×x]\s*\d+(?:\s*[-–]\s*\d+)?(?:\s*/\s*(?:side|leg|legs))?(?:\s*(?:sec|secs|seconds|min|mins|minutes))?""", RegexOption.IGNORE_CASE)
    private val weightTokenRegex = Regex("""^~?\d+(?:\.\d+)?(?:\s*[-–]\s*\d+)?\s*(?:lbs?|s|/hand|/leg|/side)?(?:\s*\([^)]*\))?(?:\s*[x×]\s*\d+(?:\+\d+)?)?""", RegexOption.IGNORE_CASE)
    private val atWeightRegex = Regex("""@\s*(~?\d+(?:\.\d+)?(?:\s*lbs?)?)""", RegexOption.IGNORE_CASE)
    private val weightPrefixRegex = Regex("""(?:weight|wt)\s*:?\s*""", RegexOption.IGNORE_CASE)
    private val durationPrefixRegex = Regex("""^(\d+(?:\s*[-–]\s*\d+)?\s*(?:min|mins|minutes|sec|secs|seconds))\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val italicRegex = Regex("""\*([^*]+)\*""")
    private val dashSplitRegex = Regex("""\s+[—–-]\s+""")
    private val bodyweightPrefixRegex = Regex("""^(BW|bodyweight|body\s*weight)\s+(\d+(?:\s*[-–]\s*\d+)?)\s*(reps?)?\b\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val unitSuffixRegex = Regex("""\s*(?:lbs?|kg)\s*$""", RegexOption.IGNORE_CASE)

    private class ExerciseBuilder(
        var name: String,
        var scheme: String = "",
        var rest: String = "",
        var notes: String = "",
        val sets: MutableList<SetEntry> = mutableListOf(),
    ) {
        fun toExercise(): Exercise = Exercise(name = name, scheme = scheme, rest = rest, notes = notes, sets = sets.toList())

        companion object {
            fun from(exercise: Exercise): ExerciseBuilder =
                ExerciseBuilder(
                    name = exercise.name,
                    scheme = exercise.scheme,
                    rest = exercise.rest,
                    notes = exercise.notes,
                ).also { it.sets.addAll(exercise.sets) }
        }
    }

    private class DayBuilder(
        var title: String,
        val exercises: MutableList<ExerciseBuilder> = mutableListOf(),
    ) {
        fun toDay(): WorkoutDay = WorkoutDay(title = title, exercises = exercises.map { it.toExercise() })
    }

    fun parse(markdown: String, name: String? = null): ParseResult {
        val notes = StringBuilder()
        val days = mutableListOf<DayBuilder>()
        var programTitle: String? = null
        var currentDay: DayBuilder? = null
        var currentExercise: ExerciseBuilder? = null
        var currentFromHeading = false
        var inNotes = false

        fun addNote(text: String) {
            val t = text.trim()
            if (t.isEmpty()) return
            if (notes.isNotEmpty()) notes.append('\n')
            notes.append(t)
        }

        for (rawLine in markdown.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            if (horizontalRuleRegex.matches(trimmed)) continue

            // Headings: # title, ## day or notes section, ### exercise, #### notes
            val hm = headingRegex.matchEntire(trimmed)
            if (hm != null) {
                val level = hm.groupValues[1].length
                val text = cleanInline(hm.groupValues[2])
                when {
                    weekdayRegex.containsMatchIn(text) -> {
                        val day = DayBuilder(stripLeadingDecorations(text))
                        days += day
                        currentDay = day
                        currentExercise = null
                        currentFromHeading = false
                        inNotes = false
                    }
                    level == 1 -> programTitle = text
                    currentDay != null && level == 3 && !looksLikeNotesHeading(text) -> {
                        val ex = parseExerciseHeading(text)
                        currentDay!!.exercises += ex
                        currentExercise = ex
                        currentFromHeading = true
                        inNotes = false
                    }
                    else -> {
                        inNotes = true
                        currentExercise = null
                    }
                }
                continue
            }

            // Bold standalone lines: day headers in the older files, or a "Notes" header
            val bm = boldPrefixRegex.matchEntire(trimmed)
            if (bm != null) {
                val full = cleanInline(trimmed)
                if (weekdayRegex.containsMatchIn(full)) {
                    val day = DayBuilder(stripLeadingDecorations(full))
                    days += day
                    currentDay = day
                    currentExercise = null
                    currentFromHeading = false
                    inNotes = false
                } else {
                    inNotes = true
                    currentExercise = null
                    addNote(full)
                }
                continue
            }

            // Checkbox bullets
            val cm = checkboxRegex.matchEntire(trimmed)
            if (cm != null) {
                val done = cm.groupValues[1].equals("x", ignoreCase = true)
                val content = cm.groupValues[2].trim()
                val day = currentDay
                if (inNotes || day == null) {
                    addNote(cleanInline(content))
                    continue
                }
                val ex = currentExercise
                if (ex != null && setLabelRegex.containsMatchIn(content)) {
                    ex.sets += parseSetLine(content, done)
                    continue
                }
                if (ex != null && currentFromHeading) {
                    ex.sets += SetEntry(label = "", note = cleanInline(content), done = done)
                    continue
                }
                val exercise = ExerciseBuilder.from(parseExerciseBullet(content, done))
                day.exercises += exercise
                currentExercise = exercise
                currentFromHeading = false
                continue
            }

            // Plain bullet without checkbox
            val pm = plainBulletRegex.matchEntire(trimmed)
            if (pm != null) {
                val content = cleanInline(pm.groupValues[1])
                val day = currentDay
                if (inNotes || day == null) {
                    addNote(content)
                    continue
                }
                val ex = currentExercise
                if (ex != null && currentFromHeading && ex.sets.isNotEmpty()) {
                    val last = ex.sets.last()
                    ex.sets[ex.sets.lastIndex] = last.copy(note = joinText(last.note, content))
                } else if (ex != null && currentFromHeading) {
                    ex.sets += SetEntry(label = "", note = content, done = false)
                } else {
                    val exercise = ExerciseBuilder.from(parseExerciseBullet(content, false))
                    day.exercises += exercise
                    currentExercise = exercise
                    currentFromHeading = false
                }
                continue
            }

            // Free text line: note, or a continuation of the last set/exercise
            val clean = cleanInline(trimmed)
            val day = currentDay
            if (inNotes || day == null) {
                addNote(clean)
            } else {
                val ex = currentExercise
                when {
                    ex != null && ex.sets.isNotEmpty() -> {
                        val last = ex.sets.last()
                        ex.sets[ex.sets.lastIndex] = last.copy(note = joinText(last.note, clean))
                    }
                    ex != null -> ex.notes = joinText(ex.notes, clean)
                    else -> addNote(clean)
                }
            }
        }

        val program = WorkoutProgram(
            name = name?.takeIf { it.isNotBlank() }
                ?: programTitle?.takeIf { it.isNotBlank() }
                ?: "Imported Workout",
            days = days.map { it.toDay() },
            notes = notes.toString().trim(),
        )
        return ParseResult(program)
    }

    // ---- helpers -------------------------------------------------------------------------

    private fun joinText(a: String, b: String): String =
        listOf(a, b).filter { it.isNotBlank() }.joinToString(" ")

    private fun cleanInline(s: String): String =
        s.replace("**", "").replace("__", "").trim()

    private fun stripLeadingDecorations(s: String): String =
        s.trim().replace(Regex("""^[^\p{L}\p{N}]+\s*"""), "").trim()

    private fun looksLikeNotesHeading(text: String): Boolean =
        text.startsWith("Notes", ignoreCase = true) ||
            text.contains("Progression", ignoreCase = true) ||
            text.startsWith("General", ignoreCase = true) ||
            text.startsWith("For general", ignoreCase = true)

    private fun parseExerciseHeading(text: String): ExerciseBuilder {
        val clean = cleanInline(text)
        val segments = clean.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        var name = segments.firstOrNull().orEmpty()
        if (name.contains(" — ") || name.contains(" – ")) {
            val sub = name.split(Regex("""\s+[—–]\s+"""))
            if (sub.size > 1 && sub.first().contains("Main Lift", ignoreCase = true)) {
                name = sub.drop(1).joinToString(" — ")
            }
        }
        name = stripLeadingDecorations(name)
        var scheme = ""
        var rest = ""
        val notes = mutableListOf<String>()
        for (part in segments.drop(1)) {
            val restMatch = Regex("""^Rest\b\s*(.*)$""", RegexOption.IGNORE_CASE).find(part)
            if (restMatch != null) {
                rest = restMatch.groupValues[1].trim()
                continue
            }
            val schemeMatch = headingSchemeRegex.find(part)
            if (schemeMatch != null && scheme.isEmpty()) {
                scheme = normalizeScheme(schemeMatch.value)
                val leftover = part.removeRange(schemeMatch.range).trim(' ', ',', '·')
                if (leftover.isNotEmpty()) notes += leftover.trimStart('@', ' ').trim()
                continue
            }
            notes += part.trimStart('@', ' ').trim()
        }
        return ExerciseBuilder(
            name = name,
            scheme = scheme,
            rest = rest,
            notes = notes.filter { it.isNotEmpty() }.joinToString(" · "),
        )
    }

    private fun parseExerciseBullet(raw: String, done: Boolean): Exercise {
        var text = cleanInline(raw)
        val italicSegments = mutableListOf<String>()
        text = italicRegex.replace(text) { m ->
            italicSegments += m.groupValues[1].trim()
            " "
        }.replace(Regex("""\s+"""), " ").trim()

        var rest = ""
        val notesParts = mutableListOf<String>()
        for (seg in italicSegments) {
            for (rawPiece in seg.split("·")) {
                val piece = rawPiece.trim().trim('(', ')').trim()
                if (piece.isEmpty()) continue
                val restMatch = Regex("""^Rest\s+(.+)$""", RegexOption.IGNORE_CASE).find(piece)
                if (restMatch != null) {
                    if (rest.isEmpty()) rest = restMatch.groupValues[1].trim().trimEnd(',')
                    continue
                }
                val restAfter = Regex("""^(.+?)\s+rest$""", RegexOption.IGNORE_CASE).find(piece)
                if (restAfter != null) {
                    if (rest.isEmpty()) rest = restAfter.groupValues[1].trim()
                    continue
                }
                notesParts += piece
            }
        }

        val parts = text.split(dashSplitRegex).map { it.trim() }.filter { it.isNotEmpty() }
        var namePart = stripLeadingDecorations(parts.firstOrNull().orEmpty())
        var scheme = ""
        var weight = ""
        var setsCount = 0
        var repsFromScheme = ""

        val dm = durationPrefixRegex.find(namePart)
        if (dm != null) {
            scheme = dm.groupValues[1].replace(Regex("""\s+"""), " ").trim()
            namePart = stripLeadingDecorations(dm.groupValues[2])
        }

        for (rawPart in parts.drop(1)) {
            var p = rawPart.trim()
            if (p.isEmpty()) continue

            val lower = p.lowercase()
            if (lower.contains("warmup")) {
                val idx = lower.indexOf("then")
                if (idx >= 0) {
                    val warm = p.substring(0, idx).trim().trimEnd(',', ';', '·').trim()
                    if (warm.isNotEmpty()) notesParts += warm
                    p = p.substring(idx + 4).trim()
                } else {
                    notesParts += p
                    continue
                }
            }
            if (p.isEmpty()) continue

            val countScheme = schemeInSentenceRegex.find(p)
            val setsOf = if (countScheme == null) setsOfRegex.find(p) else null
            val sm = countScheme ?: setsOf
            if (sm != null) {
                val c = sm.groupValues[1].toIntOrNull() ?: 0
                val r = normalizeReps(sm.groupValues[2])
                if (scheme.isEmpty()) {
                    scheme = "${c}×$r"
                    setsCount = c
                    repsFromScheme = r
                } else {
                    notesParts += sm.value
                }
                p = p.removeRange(sm.range).trim()
                    .replace(Regex("""^reps?\b\s*""", RegexOption.IGNORE_CASE), "")
                    .trim().trimStart(',', '·').trim()
            }
            if (p.isEmpty()) continue

            val am = atWeightRegex.find(p)
            if (am != null) {
                if (weight.isEmpty()) weight = am.groupValues[1].trim()
                p = p.removeRange(am.range).trim()
            }
            if (p.isEmpty()) continue

            if (weight.isEmpty()) {
                val wp = weightPrefixRegex.find(p)
                if (wp != null) {
                    val after = p.substring(wp.range.last + 1).trim()
                    val wm = weightTokenRegex.find(after)
                    if (wm != null && wm.value.isNotBlank()) {
                        weight = wm.value.trim()
                        val before = p.substring(0, wp.range.first).trim()
                        val leftover = after.removeRange(wm.range).trim()
                        p = joinText(before, leftover).trim().trimStart(',', '·').trim()
                    }
                }
            }
            if (p.isEmpty()) continue

            if (weight.isEmpty() && scheme.isNotEmpty() && Regex("""^~?\d""").containsMatchIn(p)) {
                val wm = weightTokenRegex.find(p)
                if (wm != null && wm.value.isNotBlank()) {
                    weight = wm.value.trim()
                    p = p.removeRange(wm.range).trim().trimStart(',', '·').trim()
                }
            }
            if (p.isNotEmpty()) notesParts += p
        }

        val notesOut = notesParts.joinToString(" · ")
        val sets = mutableListOf<SetEntry>()
        if (setsCount in 1..12) {
            for (i in 1..setsCount) {
                sets += SetEntry(label = "Set $i", weight = weight, reps = repsFromScheme, done = done)
            }
        } else {
            sets += SetEntry(label = "", weight = weight, reps = repsFromScheme, done = done)
        }
        return Exercise(name = namePart, scheme = scheme, rest = rest, notes = notesOut, sets = sets)
    }

    private fun parseSetLine(content: String, done: Boolean): SetEntry {
        val m = setLabelRegex.find(content) ?: return SetEntry(note = content, done = done)
        val label = m.groupValues[1].trim()
        val rest = m.groupValues[2].trim()
        if (label.equals("Ramp-up set", ignoreCase = true)) {
            val rm = Regex("""^(.*?)(\d+(?:\.\d+)?)\s*[×x]\s*(\d+)\b\s*(.*)$""", RegexOption.IGNORE_CASE).find(rest)
            if (rm != null) {
                val prefix = rm.groupValues[1].trim()
                val weight = rm.groupValues[2]
                val reps = rm.groupValues[3]
                val suffix = rm.groupValues[4].trim()
                return SetEntry(
                    label = "Ramp-up set",
                    weight = weight,
                    reps = reps,
                    done = done,
                    note = listOf(prefix, suffix).filter { it.isNotBlank() }.joinToString(" "),
                )
            }
        }
        val (weight, reps, note) = splitWeightReps(rest)
        return SetEntry(label = label, weight = weight, reps = reps, done = done, note = note)
    }

    private fun splitWeightReps(rest: String): Triple<String, String, String> {
        val text = rest.trim()
        if (text.isEmpty()) return Triple("", "", "")

        val sep = multSeparatorRegex.find(text)
        if (sep != null) {
            var left = text.substring(0, sep.range.first).trim()
            val right = text.substring(sep.range.last + 1).trim()
            val extraNotes = mutableListOf<String>()
            // Pull parenthetical plate math / form cues out of the weight portion.
            val parenRegex = Regex("""\(([^)]*)\)""")
            left = parenRegex.replace(left) { m ->
                extraNotes += "(" + m.groupValues[1].trim() + ")"
                " "
            }.replace(Regex("""\s+"""), " ").trim()
            left = left.replace(unitSuffixRegex, "").trim()
            val (reps, note) = parseRepsAndNote(right)
            val combined = (extraNotes + listOf(note)).filter { it.isNotBlank() }.joinToString(" ")
            return Triple(left, reps, combined)
        }

        val bw = bodyweightPrefixRegex.find(text)
        if (bw != null) {
            val num = bw.groupValues[2].replace(" ", "")
            return Triple("BW", num, bw.groupValues[4].trim())
        }

        val lead = leadingNumberRegex.find(text)
        if (lead != null) {
            val num = lead.groupValues[1].replace(" ", "")
            val unit = lead.groupValues[2].lowercase()
            val tail = lead.groupValues[3].trim()
            val reps = when (unit) {
                "", "rep", "reps" -> num
                else -> "$num $unit".trim()
            }
            return Triple("", reps, tail)
        }
        return Triple("", "", text)
    }

    private fun parseRepsAndNote(right: String): Pair<String, String> {
        val r = right.trim()
        if (r.isEmpty()) return "" to ""
        val lead = leadingNumberRegex.find(r)
        if (lead != null && lead.range.first == 0) {
            val num = lead.groupValues[1].replace(" ", "")
            val unit = lead.groupValues[2].lowercase()
            val tail = lead.groupValues[3].trim()
            val reps = when (unit) {
                "", "rep", "reps" -> num
                else -> "$num $unit"
            }
            return reps to tail
        }
        return "" to r
    }

    private fun normalizeScheme(raw: String): String {
        var s = raw.replace(Regex("""\s+"""), " ").trim()
        s = s.replace(Regex("""\s*sets?\s*""", RegexOption.IGNORE_CASE), " ")
        s = s.replace(Regex("""(\d)\s*[xX×]\s*(\d)""")) { it.groupValues[1] + "×" + it.groupValues[2] }
        s = s.replace(Regex("""\s*/\s*"""), "/")
        s = s.replace(Regex("""\s+"""), " ").trim()
        return s
    }

    private fun normalizeReps(raw: String): String =
        raw.replace(Regex("""\s+"""), "").replace('–', '-')
}
