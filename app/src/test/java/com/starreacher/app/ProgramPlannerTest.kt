package com.starreacher.app

import com.starreacher.app.ai.AiClient
import com.starreacher.app.ai.AiJson
import com.starreacher.app.ai.AiMessage
import com.starreacher.app.ai.AiTool
import com.starreacher.app.ai.PlannerPhoto
import com.starreacher.app.ai.PlanRequest
import com.starreacher.app.ai.ProgramPlanner
import com.starreacher.app.ai.buildChatRequestJson
import com.starreacher.app.ai.messageToJson
import com.starreacher.app.data.CoachProfile
import com.starreacher.app.data.Exercise
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.HistorySet
import com.starreacher.app.data.ProgressDigest
import com.starreacher.app.data.ProgressPhoto
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class PlanClient(private val reply: String) : AiClient {
    var sent: List<AiMessage> = emptyList()
    override suspend fun chat(messages: List<AiMessage>, tools: List<AiTool>): AiMessage {
        sent = messages
        return AiMessage(role = "assistant", content = reply)
    }
}

class ProgramPlannerTest {

    private fun baseProgram() = WorkoutProgram(
        id = "base-1",
        name = "November 2026",
        iteration = 1,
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
                ),
            ),
        ),
    )

    private fun programJson(program: WorkoutProgram = baseProgram()): String =
        AiJson.encodeToString(WorkoutProgram.serializer(), program)

    private fun history(vararg entries: HistoryEntry) = entries.toList()

    private fun entry(
        id: String,
        at: Long,
        exercise: String = "Front Squat",
        weight: String = "275",
        reps: String = "8",
        title: String = "Tuesday — Legs",
        pr: Boolean = false,
        skipped: List<String> = emptyList(),
        sets: List<HistorySet>? = null,
    ) = HistoryEntry(
        id = id,
        dayTitle = title,
        startedAt = at - 600_000L,
        finishedAt = at,
        sets = sets ?: listOf(HistorySet(exercise, "Set 1", weight, reps, completedAt = at, isPr = pr)),
        skipped = skipped,
    )

    @Test
    fun iterationNameAddsAndReplacesVersionSuffix() {
        assertEquals("November 2026", ProgramPlanner.iterationName("November 2026", 1))
        assertEquals("November 2026 · v2", ProgramPlanner.iterationName("November 2026", 2))
        assertEquals("November 2026 · v3", ProgramPlanner.iterationName("November 2026 · v2", 3))
        assertEquals("Workout · v2", ProgramPlanner.iterationName("   ", 2))
    }

    @Test
    fun planParsesFencedProgramAndNormalizesIt() = runTest {
        val reply = """
            Here is the next iteration:
            ```json
            {"program": ${programJson(baseProgram().copy(name = "whatever the model typed"))}, "summary": "Pushed front squat to 285."}
            ```
            Good luck!
        """.trimIndent()
        val client = PlanClient(reply)
        val planner = ProgramPlanner(client)

        val result = planner.plan(PlanRequest(base = baseProgram(), userNote = "push legs"))

        // Fresh ids, new iteration metadata, name from the base program rather than the model.
        assertNotEquals("base-1", result.program.id)
        assertEquals("base-1", result.program.parentId)
        assertEquals(2, result.program.iteration)
        assertEquals("November 2026 · v2", result.program.name)
        assertEquals("Pushed front squat to 285.", result.summary)

        val day = result.program.days.single()
        assertNotEquals(baseProgram().days.single().id, day.id)
        val exercise = day.exercises.single()
        assertEquals("Front Squat", exercise.name)
        assertEquals(2, exercise.sets.size)
        assertTrue(exercise.sets.none { it.done })
        assertTrue(exercise.sets.all { it.id != "" })
        assertFalse(result.usedPhotos)
    }

    @Test
    fun planAcceptsABareProgramObjectWithoutFence() = runTest {
        val client = PlanClient(programJson())
        val result = ProgramPlanner(client).plan(PlanRequest(base = baseProgram()))

        assertEquals("November 2026 · v2", result.program.name)
        assertEquals("", result.summary)
        assertEquals(1, result.program.days.size)
    }

    @Test
    fun planSendsPhotosToTheModel() = runTest {
        val client = PlanClient(programJson())
        val photo = ProgressPhoto(id = "p1", weight = "82 kg", note = "front relaxed")
        val request = PlanRequest(
            base = baseProgram(),
            photos = listOf(PlannerPhoto(photo, "data:image/jpeg;base64,AAAA")),
        )
        val result = ProgramPlanner(client).plan(request)

        // system + user, and the user message carries the image data URL.
        assertEquals(2, client.sent.size)
        val user = client.sent[1]
        assertEquals(listOf("data:image/jpeg;base64,AAAA"), user.imageDataUrls)
        assertTrue(user.content!!.contains("Photo 1:"))
        assertTrue(user.content!!.contains("body weight 82 kg"))
        assertTrue(user.content!!.contains("front relaxed"))
        assertTrue(result.usedPhotos)
    }

    @Test
    fun buildPromptTextIncludesDigestProfileAndNote() {
        val profile = CoachProfile(
            bodyWeight = "82 kg",
            goalWeight = "78 kg",
            goal = "cut",
            lookGoal = "bigger shoulders",
            notes = "old shoulder tweak",
        )
        val request = PlanRequest(
            base = baseProgram(),
            history = history(
                entry("a", 1_000L, weight = "265"),
                entry("b", 2_000L, weight = "275", pr = true),
            ),
            profile = profile,
            userNote = "more volume on arms",
        )
        val text = ProgramPlanner(PlanClient("x")).buildPromptText(request, emptyList())

        assertTrue(text.contains("more volume on arms"))
        assertTrue(text.contains("Front Squat"))
        assertTrue(text.contains("December") || text.contains("1970") || text.contains("Workouts logged: 2"))
        assertTrue(text.contains("current body weight 82 kg"))
        assertTrue(text.contains("goal weight 78 kg"))
        assertTrue(text.contains("goal: cut"))
        assertTrue(text.contains("physique focus: bigger shoulders"))
        assertTrue(text.contains("No progress photos were attached."))
    }

    @Test
    fun planThrowsWhenReplyHasNoProgram() = runTest {
        val client = PlanClient("I think you should do more squats. Good luck!")
        var caught: IOException? = null
        try {
            ProgramPlanner(client).plan(PlanRequest(base = baseProgram()))
        } catch (e: IOException) {
            caught = e
        }
        assertTrue(caught != null)
        assertTrue(caught!!.message!!.contains("program"))
    }

    @Test
    fun planThrowsWhenProgramHasNoSets() = runTest {
        val empty = WorkoutProgram(
            name = "Empty",
            days = listOf(WorkoutDay(title = "Day", exercises = listOf(Exercise(name = "Squat")))),
        )
        val client = PlanClient("{\"program\": ${programJson(empty)}, \"summary\": \"s\"}")
        var caught: IOException? = null
        try {
            ProgramPlanner(client).plan(PlanRequest(base = baseProgram()))
        } catch (e: IOException) {
            caught = e
        }
        assertTrue(caught != null)
    }

    @Test
    fun planThrowsOnEmptyReply() = runTest {
        var caught: IOException? = null
        try {
            ProgramPlanner(PlanClient("   ")).plan(PlanRequest(base = baseProgram()))
        } catch (e: IOException) {
            caught = e
        }
        assertTrue(caught != null)
        assertTrue(caught!!.message!!.contains("empty"))
    }
}

class ProgressDigestTest {

    private fun entry(
        id: String,
        at: Long,
        title: String,
        sets: List<HistorySet>,
        volumeWeight: List<Pair<String, String>> = emptyList(),
    ) = HistoryEntry(
        id = id,
        dayTitle = title,
        startedAt = at - 3_600_000L,
        finishedAt = at,
        sets = sets,
    )

    @Test
    fun emptyHistoryReportsNothingLogged() {
        val text = ProgressDigest.build(emptyList())
        assertEquals("No completed workouts logged yet.", text)
    }

    @Test
    fun digestListsRecentSessionsNewestFirst() {
        val history = listOf(
            entry("old", 1_700_000_000_000L, "Legs", listOf(HistorySet("Front Squat", "Set 1", "265", "8"))),
            entry(
                "new", 1_700_100_000_000L, "Chest",
                listOf(
                    HistorySet("Bench", "Set 1", "150", "8", isPr = true),
                    HistorySet("Bench", "Set 2", "160", "6"),
                ),
            ),
        )
        val text = ProgressDigest.build(history)

        assertTrue(text.contains("Workouts logged: 2"))
        val chestIdx = text.indexOf("Chest")
        val legsIdx = text.indexOf("Legs")
        assertTrue("Newest session should come first", chestIdx >= 0 && legsIdx >= 0 && chestIdx < legsIdx)
        assertTrue(text.contains("1 PR"))
        assertTrue(text.contains("150×8") || text.contains("160×6"))
    }

    @Test
    fun digestShowsPerExerciseBestSetTrendWithDelta() {
        val history = listOf(
            entry("a", 1_000L, "Legs", listOf(HistorySet("Front Squat", "Set 1", "265", "8"))),
            entry(
                "b", 2_000L, "Legs",
                listOf(
                    HistorySet("Front Squat", "Set 1", "275", "8"),
                    HistorySet("Front Squat", "Set 2", "285", "6"),
                ),
            ),
        )
        val text = ProgressDigest.build(history)

        assertTrue(text.contains("Exercise progress"))
        assertTrue(text.contains("Front Squat: 265×8 → 285×6, best 285, +20 since first"))
    }

    @Test
    fun digestIgnoresNonNumericWeightsForTrendDelta() {
        val history = listOf(
            entry("a", 1_000L, "Legs", listOf(HistorySet("Pull-Up", "Set 1", "BW", "10"))),
            entry("b", 2_000L, "Legs", listOf(HistorySet("Pull-Up", "Set 1", "BW", "12"))),
        )
        val text = ProgressDigest.build(history)
        assertTrue(text.contains("Pull-Up: BW×10 → BW×12"))
        assertFalse(text.contains(", best "))
        assertFalse(text.contains("since first"))
    }
}

class AiRequestJsonTest {

    @Test
    fun textOnlyMessageIsAPlainString() {
        val json = messageToJson(AiMessage(role = "user", content = "hello"))
        assertEquals("user", json["role"]!!.jsonPrimitive.content)
        assertEquals("hello", json["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun messageWithImagesBecomesContentParts() {
        val json = messageToJson(
            AiMessage(
                role = "user",
                content = "look at these",
                imageDataUrls = listOf("data:image/jpeg;base64,AAA", "data:image/jpeg;base64,BBB"),
            )
        )
        val parts = json["content"]!!.jsonArray
        assertEquals(3, parts.size)
        assertEquals("text", parts[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("look at these", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("image_url", parts[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,AAA",
            parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun toolMessageKeepsItsToolCallId() {
        val json = messageToJson(AiMessage(role = "tool", toolCallId = "call-9", content = "ok"))
        assertEquals("call-9", json["tool_call_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun chatRequestBodyCarriesToolsAndTemperature() {
        val payload = buildChatRequestJson(
            model = "venice-uncensored",
            messages = listOf(AiMessage(role = "user", content = "hi")),
            tools = listOf(
                com.starreacher.app.ai.AiTool(
                    function = com.starreacher.app.ai.AiToolFunction(
                        name = "noop",
                        description = "does nothing",
                        parameters = JsonObject(emptyMap()),
                    ),
                ),
            ),
            temperature = 0.4,
        )
        val root = AiJson.parseToJsonElement(payload).jsonObject
        assertEquals("venice-uncensored", root["model"]!!.jsonPrimitive.content)
        assertEquals(0.4, root["temperature"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        val tools = root["tools"]!!.jsonArray
        assertEquals(1, tools.size)
        assertEquals("noop", tools[0].jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(1, root["messages"]!!.jsonArray.size)
    }

    @Test
    fun chatRequestBodyOmitsToolsWhenNull() {
        val payload = buildChatRequestJson(
            model = "m",
            messages = listOf(AiMessage(role = "user", content = "hi")),
            tools = null,
            temperature = null,
        )
        val root = AiJson.parseToJsonElement(payload).jsonObject
        assertFalse(root.containsKey("tools"))
        assertFalse(root.containsKey("temperature"))
    }
}
