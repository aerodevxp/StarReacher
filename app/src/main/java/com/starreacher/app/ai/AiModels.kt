package com.starreacher.app.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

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
