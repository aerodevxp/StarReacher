package com.starreacher.app.ai

import com.starreacher.app.data.CheckupDeferral
import com.starreacher.app.data.CoachProfile
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.ProgressDigest
import com.starreacher.app.data.ProgressPhoto
import com.starreacher.app.data.WorkoutProgram
import com.starreacher.app.data.newId
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One progress photo handed to the planner: metadata plus its base64 data URL. */
data class PlannerPhoto(
    val photo: ProgressPhoto,
    val dataUrl: String,
)

data class PlanRequest(
    val base: WorkoutProgram,
    val history: List<HistoryEntry> = emptyList(),
    val profile: CoachProfile = CoachProfile(),
    val photos: List<PlannerPhoto> = emptyList(),
    val userNote: String = "",
    val deferrals: List<CheckupDeferral> = emptyList(),
)

data class PlanResult(
    val program: WorkoutProgram,
    val summary: String,
    val usedPhotos: Boolean,
)

/**
 * Asks the model to design the next iteration of a program from what actually happened: logged
 * workouts (progression digest), the user's body-weight/look goals, and optionally recent progress
 * photos (sent as image parts when the model is vision-capable).
 *
 * The reply is parsed defensively: a JSON object (optionally wrapped in a code fence) containing
 * either {"program": {...}, "summary": "..."} or the program itself.
 */
class ProgramPlanner(private val client: AiClient) {

    suspend fun plan(request: PlanRequest): PlanResult {
        val photos = request.photos.take(MAX_PHOTOS)
        val promptText = buildPromptText(request, photos)
        val message = AiMessage(
            role = "user",
            content = promptText,
            imageDataUrls = photos.map { it.dataUrl },
        )
        val reply = client.chat(
            listOf(
                AiMessage(role = "system", content = SYSTEM_PROMPT),
                message,
            ),
            emptyList(),
        )
        val text = reply.content?.trim().orEmpty()
        if (text.isEmpty()) throw IOException("The coach returned an empty plan")

        val parsed = parseReply(text)
        val rawProgram = parsed.first
        val summary = parsed.second

        val program = normalizeIteration(rawProgram, request.base)
        return PlanResult(program = program, summary = summary, usedPhotos = photos.isNotEmpty())
    }

    /** Visible for tests. */
    fun buildPromptText(request: PlanRequest, photos: List<PlannerPhoto>): String {
        val sb = StringBuilder()
        sb.appendLine("Design the next iteration of the workout program below.")
        sb.appendLine()
        if (request.userNote.isNotBlank()) {
            sb.appendLine("User request for this iteration:")
            sb.appendLine(request.userNote.trim())
            sb.appendLine()
        }

        sb.appendLine("Current program (id ${request.base.id}, iteration ${request.base.iteration}):")
        sb.appendLine(AiJson.encodeToString(WorkoutProgram.serializer(), request.base))
        sb.appendLine()

        sb.appendLine("Progress from logged workouts:")
        sb.appendLine(ProgressDigest.build(request.history))
        sb.appendLine()

        sb.appendLine("User profile and goals: ${request.profile.summary()}")
        sb.appendLine()

        val deferrals = request.deferrals.sortedByDescending { it.at }.take(4)
        if (deferrals.isNotEmpty()) {
            sb.appendLine("Check-ups skipped (user-stated reasons):")
            for (d in deferrals) sb.appendLine("- ${d.dayKey}: ${d.reason.take(160)}")
            sb.appendLine()
        }

        if (photos.isNotEmpty()) {
            sb.appendLine(
                "Attached progress photos (${photos.size}, oldest first — the last one is the most recent):"
            )
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            for ((index, item) in photos.withIndex()) {
                val bits = mutableListOf<String>()
                bits += format.format(Date(item.photo.createdAt))
                if (item.photo.weight.isNotBlank()) bits += "body weight ${item.photo.weight}"
                if (item.photo.note.isNotBlank()) bits += item.photo.note.trim().take(120)
                sb.appendLine("- Photo ${index + 1}: ${bits.joinToString(" · ")}")
            }
            sb.appendLine(
                "Use the photos only for visible physique feedback (weak points, changes between photos). " +
                    "Do not estimate body-fat percentages from them."
            )
        } else {
            sb.appendLine("No progress photos were attached.")
        }
        sb.appendLine()
        sb.appendLine("Return the new program now.")
        return sb.toString()
    }

    /** Returns (program, summary). Accepts {"program":..,"summary":..} or a bare program object. */
    private fun parseReply(text: String): Pair<WorkoutProgram, String> {
        val jsonText = extractJsonObject(text)
            ?: throw IOException("Couldn't find a program in the reply")

        val root = runCatching { AiJson.parseToJsonElement(jsonText) as? JsonObject }
            .getOrNull()
            ?: throw IOException("The reply wasn't valid JSON")

        val programElement = root["program"] ?: root
        if (programElement !is JsonObject) throw IOException("The reply had no program object")
        val program = runCatching {
            AiJson.decodeFromJsonElement(WorkoutProgram.serializer(), programElement)
        }.getOrNull() ?: throw IOException("The program JSON didn't match the workout schema")

        val summary = (root["summary"] as? JsonPrimitive)?.content?.trim().orEmpty()
        return program to summary
    }

    /** Finds the largest balanced {...} block, preferring one that mentions "program". */
    private fun extractJsonObject(text: String): String? {
        val blocks = mutableListOf<String>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        for (i in text.indices) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = i
                    depth++
                }
                '}' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) {
                            blocks += text.substring(start, i + 1)
                            start = -1
                        }
                    }
                }
            }
        }
        return blocks.lastOrNull { it.contains("\"program\"") } ?: blocks.maxByOrNull { it.length }
    }

    /** Forces fresh ids/iteration metadata so the new plan never overwrites the base program. */
    private fun normalizeIteration(raw: WorkoutProgram, base: WorkoutProgram): WorkoutProgram {
        val nextIteration = base.iteration.coerceAtLeast(1) + 1
        val name = iterationName(base.name, nextIteration)
        val program = raw.copy(
            id = newId(),
            name = name,
            parentId = base.id,
            iteration = nextIteration,
            days = raw.days.map { day ->
                day.copy(
                    id = newId(),
                    exercises = day.exercises.map { ex ->
                        ex.copy(
                            id = newId(),
                            sets = ex.sets.map { set ->
                                set.copy(id = newId(), done = false)
                            },
                        )
                    },
                )
            },
        )
        if (program.days.isEmpty()) throw IOException("The plan had no workout days")
        if (program.days.none { d -> d.exercises.any { it.sets.isNotEmpty() } }) {
            throw IOException("The plan had no sets to track")
        }
        return program
    }

    companion object {
        private const val MAX_PHOTOS = 4

        /** \"November 2026\" + 2 -> \"November 2026 · v2\" (strips an existing \" · vN\" suffix). */
        fun iterationName(baseName: String, iteration: Int): String {
            val core = Regex("""\s*·\s*v\d+\s*$""").replace(baseName.trim(), "").ifBlank { "Workout" }
            return if (iteration <= 1) core else "$core · v$iteration"
        }

        private val SYSTEM_PROMPT = """
            You are the strength and physique coach inside the Star Reacher workout app. You are designing the NEXT ITERATION of an existing program.

            Ground rules:
            - Base progression on the logged workouts: beat the weights and reps the user actually hit, respect stalls and skipped exercises. Never suggest numbers that ignore the log.
            - Respect the user's profile and goals (body weight, goal weight, physique focus). Adjust volume, rep ranges and exercise selection toward the goal.
            - If progress photos are attached, use only what is visibly apparent (lagging or growing muscle groups, posture). Never estimate body-fat percentage or make medical claims.
            - Keep the program's structure (same days, same order of main lifts) unless the request clearly asks otherwise. Keep the user's exercise names and notes style; update weights/reps to the new targets.
            - Stay practical: 3-5 sets per exercise, realistic loads, no more volume than the previous iteration unless the user asked for more.
            - Every set is a new target: weights are free text in the user's units (usually lbs). Set "done" to false.

            Reply format: reply with ONE JSON object inside a ```json code fence and nothing else:
            {"program": {"id":"...","name":"...","days":[{"id":"...","title":"Day title","exercises":[{"id":"...","name":"Exercise","scheme":"4×6-8","rest":"2-3 min","notes":"","sets":[{"label":"Set 1","weight":"285","reps":"8","done":false,"note":""}]}]}],"notes":"..."}, "summary": "2-4 sentences on what changed and why"}
            The program must follow the WorkoutProgram schema: { id, name, days: [ { id, title, exercises: [ { id, name, scheme, rest, notes, sets: [ { id, label, weight, reps, done, note } ] } ] } ], notes, updatedAt }.
        """.trimIndent()
    }
}
