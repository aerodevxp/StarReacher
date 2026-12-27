package com.starreacher.app.data

import kotlinx.serialization.Serializable

/**
 * The user's body/look goals. Sent to the AI when planning a new program iteration and used as
 * context for coach notes. Everything is free text so units and phrasing stay whatever the user
 * types (e.g. "82 kg", "cut to 12%", "bigger shoulders").
 */
@Serializable
data class CoachProfile(
    /** What the user wants to be called on their profile screen. */
    val name: String = "",
    val bodyWeight: String = "",
    val height: String = "",
    val goalWeight: String = "",
    val goal: String = "",
    val lookGoal: String = "",
    val notes: String = "",
    val updatedAt: Long = 0L,
) {
    val isEmpty: Boolean
        get() = name.isBlank() && bodyWeight.isBlank() && height.isBlank() &&
            goalWeight.isBlank() && goal.isBlank() && lookGoal.isBlank() && notes.isBlank()

    val displayName: String get() = name.trim().ifBlank { "Your profile" }

    fun summary(): String = buildList {
        if (bodyWeight.isNotBlank()) add("current body weight $bodyWeight")
        if (height.isNotBlank()) add("height $height")
        if (goalWeight.isNotBlank()) add("goal weight $goalWeight")
        if (goal.isNotBlank()) add("goal: $goal")
        if (lookGoal.isNotBlank()) add("physique focus: $lookGoal")
        if (notes.isNotBlank()) add("notes: $notes")
    }.joinToString("; ").ifBlank { "nothing set yet" }
}

/** A progress picture. The image lives in photos/<id>.jpg; metadata in photos/<id>.json. */
@Serializable
data class ProgressPhoto(
    val id: String = newId(),
    val createdAt: Long = System.currentTimeMillis(),
    val note: String = "",
    val weight: String = "",
    /** Check-up this picture belongs to, or blank for a standalone progress photo. */
    val checkupId: String = "",
) {
    val imageFileName: String get() = "$id.jpg"
    val metaFileName: String get() = "$id.json"
}
