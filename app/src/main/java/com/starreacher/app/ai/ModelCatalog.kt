package com.starreacher.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** One model listed by an OpenAI-compatible endpoint's GET /models. */
@Serializable
data class AiModelOption(
    val id: String,
    /** Venice tags models ("text", "image", ...); plain OpenAI leaves this blank. */
    val type: String = "",
    val ownedBy: String = "",
)

/**
 * Reads the model list from any OpenAI-compatible endpoint so the user does not have to type a
 * model name from memory. Parsing is pure so it can be unit-tested; [fetch] does the HTTP call.
 */
object ModelCatalog {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** Parses `{"data":[{"id":...}]}` (or a bare array) into options, skipping malformed rows. */
    fun parse(payload: String): List<AiModelOption> {
        val root = runCatching { json.parseToJsonElement(payload) }.getOrNull() ?: return emptyList()
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> root["data"] as? JsonArray
            else -> null
        } ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val type = (obj["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val ownedBy = (obj["owned_by"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            AiModelOption(id = id, type = type, ownedBy = ownedBy)
        }
    }

    /**
     * Chat/text models only, de-duplicated and sorted. Venice labels non-text models ("image",
     * "audio", "embedding", ...); endpoints that do not label types keep everything.
     */
    fun textModels(options: List<AiModelOption>): List<AiModelOption> =
        options.asSequence()
            .filter { it.type.isBlank() || it.type.equals("text", ignoreCase = true) }
            .distinctBy { it.id }
            .sortedBy { it.id.lowercase() }
            .toList()

    suspend fun fetch(
        baseUrl: String,
        apiKey: String,
        http: OkHttpClient = OpenAiClient.defaultHttpClient(),
    ): List<AiModelOption> = withContext(Dispatchers.IO) {
        val url = baseUrl.trim().trimEnd('/') + "/models"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer ${apiKey.trim()}") }
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Models request failed (${response.code})")
            }
            val models = textModels(parse(body))
            if (models.isEmpty()) throw IOException("Endpoint returned no text models")
            models
        }
    }
}
