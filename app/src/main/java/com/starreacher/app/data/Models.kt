package com.starreacher.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

val AppJson: Json = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
}

fun newId(): String = UUID.randomUUID().toString()

@Serializable
data class SetEntry(
    val id: String = newId(),
    val label: String = "Set 1",
    val weight: String = "",
    val reps: String = "",
    /** Optional RPE ("8", "8.5", "@9") the user rates a set at. */
    val rpe: String = "",
    val done: Boolean = false,
    val note: String = "",
)

@Serializable
data class Exercise(
    val id: String = newId(),
    val name: String = "",
    val scheme: String = "",
    val rest: String = "",
    val notes: String = "",
    val sets: List<SetEntry> = emptyList(),
)

@Serializable
data class WorkoutDay(
    val id: String = newId(),
    val title: String = "",
    val exercises: List<Exercise> = emptyList(),
)

@Serializable
data class WorkoutProgram(
    val id: String = newId(),
    val name: String = "Workout",
    val days: List<WorkoutDay> = emptyList(),
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val parentId: String = "",
    val iteration: Int = 1,
) {
    val exerciseCount: Int get() = days.sumOf { it.exercises.size }
    val setCount: Int get() = days.sumOf { d -> d.exercises.sumOf { it.sets.size } }
    val isIteration: Boolean get() = parentId.isNotBlank()
}
