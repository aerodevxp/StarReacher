package com.starreacher.app.ai

import com.starreacher.app.data.Exercise
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import com.starreacher.app.data.newId
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** What the agent is allowed to do to the app's data. */
interface AgentHost {
    suspend fun currentProgram(): WorkoutProgram?
    suspend fun saveProgram(program: WorkoutProgram): WorkoutProgram
    suspend fun importMarkdown(markdown: String, name: String?): WorkoutProgram
}

data class AgentReply(
    val text: String,
    val messages: List<AiMessage>,
    val programChanged: Boolean,
)

/**
 * Small tool-calling agent over an OpenAI-compatible chat API. The model can rewrite the selected
 * program, create a new one, or convert pasted markdown into a program. Conversation state is
 * passed in and returned so the UI can keep it across turns.
 */
class WorkoutAgent(
    private val client: AiClient,
    private val host: AgentHost,
    private val maxToolRounds: Int = 6,
) {

    suspend fun send(
        history: List<AiMessage>,
        programId: String?,
        userText: String,
    ): AgentReply {
        val program = host.currentProgram()
        val conversation = mutableListOf<AiMessage>()
        conversation += AiMessage(role = "system", content = systemPrompt(program, programId))
        // Replay only plain user/assistant turns. Assistant messages that carried tool calls are
        // dropped because their tool replies are not part of the replayable history, and an
        // OpenAI-compatible API rejects a tool-call message with no matching tool response.
        conversation += history.filter {
            (it.role == "user" || it.role == "assistant") &&
                it.toolCalls.isNullOrEmpty() &&
                !it.content.isNullOrBlank()
        }
        conversation += AiMessage(role = "user", content = userText)

        var changed = false
        var rounds = 0

        while (rounds < maxToolRounds) {
            rounds++
            val reply = client.chat(conversation, tools())
            conversation += reply
            val calls = reply.toolCalls.orEmpty()
            if (calls.isEmpty()) {
                return AgentReply(
                    text = reply.content?.trim().orEmpty().ifEmpty { "Done." },
                    messages = conversation.drop(1),
                    programChanged = changed,
                )
            }
            for (call in calls) {
                val (result, didChange) = runTool(call.function.name, call.function.arguments)
                if (didChange) changed = true
                conversation += AiMessage(role = "tool", toolCallId = call.id, content = result)
            }
        }

        return AgentReply(
            text = "I stopped after $maxToolRounds tool steps. The last changes were applied; ask me to continue if something looks unfinished.",
            messages = conversation.drop(1),
            programChanged = changed,
        )
    }

    private suspend fun runTool(name: String, arguments: String): Pair<String, Boolean> {
        val args = runCatching { AiJson.parseToJsonElement(arguments).jsonObject }
            .getOrDefault(JsonObject(emptyMap()))

        return when (name) {
            "update_program" -> {
                val program = decodeProgram(args)
                if (program == null) {
                    "error: could not parse the program JSON; nothing was saved" to false
                } else {
                    val saved = host.saveProgram(program)
                    "Saved \"${saved.name}\" (${saved.days.size} days, ${saved.exerciseCount} exercises, ${saved.setCount} sets)." to true
                }
            }

            "create_program" -> {
                val program = decodeProgram(args)
                if (program == null) {
                    "error: could not parse the program JSON; nothing was created" to false
                } else {
                    val saved = host.saveProgram(program.copy(id = newId()))
                    "Created \"${saved.name}\" (${saved.days.size} days, ${saved.exerciseCount} exercises)." to true
                }
            }

            "import_markdown" -> {
                val markdown = args.string("markdown")
                if (markdown.isNullOrBlank()) {
                    "error: markdown was empty" to false
                } else {
                    val saved = host.importMarkdown(markdown, args.string("name")?.takeIf { it.isNotBlank() })
                    "Imported \"${saved.name}\" (${saved.days.size} days, ${saved.exerciseCount} exercises)." to true
                }
            }

            else -> "error: unknown tool \"$name\"" to false
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun decodeProgram(args: JsonObject): WorkoutProgram? {
        val element = args["program"]?.takeIf { it is JsonObject }
            ?: args.string("program_json")?.let { raw ->
                runCatching { AiJson.parseToJsonElement(raw) }.getOrNull()
            }
        val obj = element as? JsonObject ?: return null
        return runCatching {
            AiJson.decodeFromJsonElement(WorkoutProgram.serializer(), obj)
        }.getOrNull()
    }

    private fun tools(): List<AiTool> = listOf(
        AiTool(
            function = AiToolFunction(
                name = "update_program",
                description = "Replace the currently selected workout program with a new version. " +
                    "Pass the complete program, preserving ids of everything you did not mean to change.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("program") {
                            put("type", "object")
                            put("description", "Complete WorkoutProgram JSON object")
                        }
                        putJsonObject("program_json") {
                            put("type", "string")
                            put("description", "Alternative: complete WorkoutProgram as a JSON string")
                        }
                    }
                },
            ),
        ),
        AiTool(
            function = AiToolFunction(
                name = "create_program",
                description = "Create a brand new workout program alongside the existing ones.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("program") {
                            put("type", "object")
                            put("description", "Complete WorkoutProgram JSON object")
                        }
                        putJsonObject("program_json") {
                            put("type", "string")
                            put("description", "Alternative: complete WorkoutProgram as a JSON string")
                        }
                    }
                },
            ),
        ),
        AiTool(
            function = AiToolFunction(
                name = "import_markdown",
                description = "Parse a markdown workout note (checklist or one-line-per-exercise style) " +
                    "into a new program and save it on the device.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonArray("required") { add(JsonPrimitive("markdown")) }
                    putJsonObject("properties") {
                        putJsonObject("markdown") {
                            put("type", "string")
                            put("description", "The raw markdown text of the workout")
                        }
                        putJsonObject("name") {
                            put("type", "string")
                            put("description", "Optional program name")
                        }
                    }
                },
            ),
        ),
    )

    private fun systemPrompt(program: WorkoutProgram?, programId: String?): String {
        val current = if (program == null) {
            "No program is currently selected. If the user asks for changes, either ask which program " +
                "they mean, create a new one with create_program, or import markdown with import_markdown."
        } else {
            "Selected program (id $programId):\n" +
                AiJson.encodeToString(WorkoutProgram.serializer(), program)
        }

        return buildString {
            appendLine("You are the Starreacher training assistant inside an Android workout app.")
            appendLine("You help the user review, adjust and expand their strength training programs.")
            appendLine()
            appendLine("How to act:")
            appendLine("- To change the selected program, call update_program with the full modified program.")
            appendLine("- To make a new program, call create_program. To turn markdown notes into a program, call import_markdown.")
            appendLine("- Keep every existing id (program, day, exercise, set) for things you are not changing, so edits merge cleanly.")
            appendLine("- Do not remove exercises or sets the user did not ask to remove. Keep their notes and cues.")
            appendLine("- Weights are free-text strings in whatever units the user uses (usually lbs). Never convert silently.")
            appendLine("- After using a tool, answer with a short summary of what changed. Never dump the whole JSON.")
            appendLine("- If a request is ambiguous in a way that would meaningfully change the plan, ask one short question first.")
            appendLine("- Plain questions (form tips, progression advice, what to swap) can be answered without tools.")
            appendLine()
            appendLine("WorkoutProgram schema: { id, name, days: [ { id, title, exercises: [ { id, name, scheme, rest, notes, sets: [ { id, label, weight, reps, done, note } ] } ] } ], notes, updatedAt }")
            appendLine()
            appendLine(current)
        }
    }

    companion object {
        fun emptyProgramPlaceholder(): WorkoutProgram = WorkoutProgram(
            name = "",
            days = listOf(WorkoutDay(title = "", exercises = listOf(Exercise(name = "")))),
        )
    }
}
