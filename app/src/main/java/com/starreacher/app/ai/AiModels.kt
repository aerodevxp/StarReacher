package com.starreacher.app.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

val AiJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}

@Serializable
data class AiFunctionCall(
    val name: String,
    val arguments: String = "{}",
)

@Serializable
data class AiToolCall(
    val id: String = "",
    val type: String = "function",
    val function: AiFunctionCall,
)

@Serializable
data class AiMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<AiToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    val name: String? = null,
    /** Optional progress photo data URLs; encoded as OpenAI-style image content parts. */
    val imageDataUrls: List<String> = emptyList(),
)

@Serializable
data class AiToolFunction(
    val name: String,
    val description: String,
    val parameters: JsonElement,
)

@Serializable
data class AiTool(
    val type: String = "function",
    val function: AiToolFunction,
)

@Serializable
data class AiChatRequest(
    val model: String,
    val messages: List<AiMessage>,
    val tools: List<AiTool>? = null,
    val temperature: Double? = null,
)

@Serializable
data class AiChoice(
    val message: AiMessage,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
data class AiChatResponse(
    val choices: List<AiChoice> = emptyList(),
)


/**
 * Builds the JSON body for /chat/completions by hand so a message can carry either a plain text
 * string or an array with image parts (for vision models).
 */
fun buildChatRequestJson(
    model: String,
    messages: List<AiMessage>,
    tools: List<AiTool>?,
    temperature: Double?,
): String = buildJsonObject {
    put("model", model)
    putJsonArray("messages") { messages.forEach { add(messageToJson(it)) } }
    if (!tools.isNullOrEmpty()) {
        putJsonArray("tools") {
            tools.forEach { add(AiJson.encodeToJsonElement(AiTool.serializer(), it)) }
        }
    }
    if (temperature != null) put("temperature", temperature)
}.toString()

fun messageToJson(message: AiMessage): JsonObject = buildJsonObject {
    put("role", message.role)
    if (message.imageDataUrls.isNotEmpty()) {
        putJsonArray("content") {
            addJsonObject {
                put("type", "text")
                put("text", message.content.orEmpty())
            }
            message.imageDataUrls.forEach { url ->
                addJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") { put("url", url) }
                }
            }
        }
    } else {
        message.content?.let { put("content", it) }
    }
    message.toolCalls?.let {
        put("tool_calls", AiJson.encodeToJsonElement(ListSerializer(AiToolCall.serializer()), it))
    }
    message.toolCallId?.let { put("tool_call_id", it) }
    message.name?.let { put("name", it) }
}
