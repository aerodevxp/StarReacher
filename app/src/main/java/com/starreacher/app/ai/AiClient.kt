package com.starreacher.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Duration

interface AiClient {
    suspend fun chat(messages: List<AiMessage>, tools: List<AiTool>): AiMessage
}

class AiHttpException(val code: Int, message: String) : Exception(message)

/** OpenAI-compatible chat-completions client (Venice, OpenAI, OpenRouter, local llama.cpp, ...). */
class OpenAiClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val http: OkHttpClient = defaultHttpClient(),
) : AiClient {

    private val url: String = baseUrl.trim().trimEnd('/') + "/chat/completions"

    override suspend fun chat(messages: List<AiMessage>, tools: List<AiTool>): AiMessage = withContext(Dispatchers.IO) {
        val payload = AiJson.encodeToString(
            AiChatRequest.serializer(),
            AiChatRequest(
                model = model,
                messages = messages,
                tools = tools.ifEmpty { null },
                temperature = 0.4,
            ),
        )
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AiHttpException(response.code, describeError(response.code, text))
            }
            val parsed = runCatching {
                AiJson.decodeFromString(AiChatResponse.serializer(), text)
            }.getOrNull() ?: throw IOException("AI: unexpected response: ${text.take(300)}")
            parsed.choices.firstOrNull()?.message ?: throw IOException("AI: empty response")
        }
    }

    private fun describeError(code: Int, body: String): String {
        val detail = runCatching {
            val el = AiJson.parseToJsonElement(body)
            el.toString().takeIf { it.length < 300 }
        }.getOrNull()?.let { " — $it" }.orEmpty()
        return when (code) {
            401, 403 -> "AI: API key rejected ($code)$detail"
            404 -> "AI: model or endpoint not found ($code)$detail"
            429 -> "AI: rate limited ($code)$detail"
            else -> "AI: request failed ($code)$detail"
        }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(Duration.ofSeconds(15))
            .readTimeout(Duration.ofSeconds(180))
            .writeTimeout(Duration.ofSeconds(30))
            .callTimeout(Duration.ofSeconds(200))
            .build()
    }
}
