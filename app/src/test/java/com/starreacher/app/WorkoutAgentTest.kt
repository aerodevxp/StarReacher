package com.starreacher.app

import com.starreacher.app.ai.AiClient
import com.starreacher.app.ai.AiFunctionCall
import com.starreacher.app.ai.AiMessage
import com.starreacher.app.ai.AiTool
import com.starreacher.app.ai.AiToolCall
import com.starreacher.app.ai.AgentHost
import com.starreacher.app.ai.WorkoutAgent
import com.starreacher.app.data.Exercise
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class ScriptedClient(private val replies: MutableList<AiMessage>) : AiClient {
    val seen = mutableListOf<List<AiMessage>>()
    override suspend fun chat(messages: List<AiMessage>, tools: List<AiTool>): AiMessage {
        seen += messages.toList()
        return replies.removeAt(0)
    }
}

private class FakeHost(var program: WorkoutProgram?) : AgentHost {
    var savedCount = 0
    var importedMarkdown: String? = null

    override suspend fun currentProgram(): WorkoutProgram? = program

    override suspend fun saveProgram(program: WorkoutProgram): WorkoutProgram {
        savedCount++
        this.program = program
        return program
    }

    override suspend fun importMarkdown(markdown: String, name: String?): WorkoutProgram {
        importedMarkdown = markdown
        val created = WorkoutProgram(name = name ?: "Imported")
        program = created
        savedCount++
        return created
    }
}

class WorkoutAgentTest {

    private fun program() = WorkoutProgram(
        name = "November",
        days = listOf(
            WorkoutDay(
                title = "Tuesday — Legs",
                exercises = listOf(
                    Exercise(
                        name = "Front Squat",
                        scheme = "4×6-8",
                        sets = listOf(SetEntry(label = "Set 1", weight = "275", reps = "8")),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun plainAnswerUsesNoTools() = runTest {
        val client = ScriptedClient(mutableListOf(AiMessage(role = "assistant", content = "Add 5 lbs next week.")))
        val host = FakeHost(program())
        val reply = WorkoutAgent(client, host).send(emptyList(), host.program!!.id, "How do I progress?") 

        assertEquals("Add 5 lbs next week.", reply.text)
        assertFalse(reply.programChanged)
        assertEquals(0, host.savedCount)
        // System prompt + user turn
        assertEquals(2, client.seen.first().size)
        assertEquals("system", client.seen.first().first().role)
    }

    @Test
    fun updateProgramToolEditsTheProgram() = runTest {
        val edited = program().let { p ->
            p.copy(name = "November — edited", days = p.days.map { d ->
                d.copy(exercises = d.exercises.map { it.copy(scheme = "5×5") })
            })
        }
        val args = buildJsonObject {
            put("program", com.starreacher.app.ai.AiJson.encodeToJsonElement(WorkoutProgram.serializer(), edited))
        }
        val toolCall = AiToolCall(
            id = "call-1",
            function = AiFunctionCall(name = "update_program", arguments = args.toString()),
        )
        val client = ScriptedClient(
            mutableListOf(
                AiMessage(role = "assistant", content = null, toolCalls = listOf(toolCall)),
                AiMessage(role = "assistant", content = "Front squat is now 5×5."),
            ),
        )
        val host = FakeHost(program())
        val reply = WorkoutAgent(client, host).send(emptyList(), host.program!!.id, "Make front squat 5x5") 

        assertTrue(reply.programChanged)
        assertEquals("Front squat is now 5×5.", reply.text)
        assertEquals(1, host.savedCount)
        assertEquals("5×5", host.program!!.days[0].exercises[0].scheme)
        // The tool result was fed back to the model before the final answer.
        assertEquals("tool", client.seen[1].last().role)
        assertTrue(client.seen[1].last().content!!.contains("Saved"))
    }

    @Test
    fun importMarkdownToolHandsTextToImporter() = runTest {
        val args = buildJsonObject {
            put("markdown", JsonPrimitive("**FRIDAY — CHEST**\n\n- [x] Bench Press – 3 sets × 6-8 reps – Weight: 165lbs"))
            put("name", JsonPrimitive("October Import"))
        }
        val toolCall = AiToolCall(
            id = "call-2",
            function = AiFunctionCall(name = "import_markdown", arguments = args.toString()),
        )
        val client = ScriptedClient(
            mutableListOf(
                AiMessage(role = "assistant", content = null, toolCalls = listOf(toolCall)),
                AiMessage(role = "assistant", content = "Imported October Import."),
            ),
        )
        val host = FakeHost(null)
        val reply = WorkoutAgent(client, host).send(emptyList(), null, "Import this markdown") 

        assertTrue(reply.programChanged)
        assertTrue(host.importedMarkdown!!.contains("Bench Press"))
        assertEquals("October Import", host.program!!.name)
    }

    @Test
    fun historyToolCallMessagesAreNotReplayed() = runTest {
        val staleToolCall = AiToolCall(
            id = "old-1",
            function = AiFunctionCall(name = "update_program", arguments = "{}"),
        )
        val history = listOf(
            AiMessage(role = "user", content = "Make front squat 5x5"),
            AiMessage(role = "assistant", content = null, toolCalls = listOf(staleToolCall)),
            AiMessage(role = "tool", toolCallId = "old-1", content = "Saved"),
            AiMessage(role = "assistant", content = "Done, front squat is 5x5."),
        )
        val client = ScriptedClient(mutableListOf(AiMessage(role = "assistant", content = "Anything else?")))
        val host = FakeHost(program())
        WorkoutAgent(client, host).send(history, host.program!!.id, "Now make it 4x6")

        val sent = client.seen.first()
        // system + user + assistant(plain) + new user — no tool-call assistant, no tool messages
        assertEquals(4, sent.size)
        assertEquals(listOf("system", "user", "assistant", "user"), sent.map { it.role })
        assertTrue(sent.none { it.toolCalls != null })
        assertEquals("Now make it 4x6", sent.last().content)
    }

    @Test
    fun unknownToolReportsErrorWithoutCrashing() = runTest {
        val toolCall = AiToolCall(
            id = "call-3",
            function = AiFunctionCall(name = "delete_everything", arguments = "{}"),
        )
        val client = ScriptedClient(
            mutableListOf(
                AiMessage(role = "assistant", content = null, toolCalls = listOf(toolCall)),
                AiMessage(role = "assistant", content = "Sorry, trying again."),
            ),
        )
        val host = FakeHost(program())
        val reply = WorkoutAgent(client, host).send(emptyList(), host.program!!.id, "do the thing") 
        assertFalse(reply.programChanged)
        assertTrue(client.seen[1].last().content!!.contains("unknown tool"))
    }
}
