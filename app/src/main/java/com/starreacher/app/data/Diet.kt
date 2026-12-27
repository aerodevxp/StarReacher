package com.starreacher.app.data

import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * One food in the user's library. Values are per [servingLabel] ("100 g", "1 bar") so a scanned
 * barcode can be scaled by servings when logged.
 */
@Serializable
data class Food(
    val id: String = newId(),
    val name: String = "",
    val brand: String = "",
    val barcode: String = "",
    val servingLabel: String = "100 g",
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
)

/** One logged food on a given day. Values are snapshotted so editing a food later does not
 * rewrite history. */
@Serializable
data class DiaryEntry(
    val id: String = newId(),
    val at: Long = System.currentTimeMillis(),
    val foodId: String = "",
    val name: String = "",
    val servings: Double = 1.0,
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
)

/** Totals for a day of diary entries. */
data class DayTotals(
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val entries: Int = 0,
)

object DietCalc {
    private val numberPattern = Regex("""(\d+(?:[.,]\d+)?)""")

    fun parseNumber(raw: String): Double? =
        numberPattern.find(raw.trim())?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    /** Scales a food's per-serving values by [servings]. */
    fun scale(food: Food, servings: Double): DiaryEntry {
        val s = servings.coerceAtLeast(0.0)
        return DiaryEntry(
            foodId = food.id,
            name = listOf(food.name, food.brand).filter { it.isNotBlank() }.joinToString(" · "),
            servings = s,
            kcal = food.kcal * s,
            proteinG = food.proteinG * s,
            carbsG = food.carbsG * s,
            fatG = food.fatG * s,
        )
    }

    fun totals(entries: List<DiaryEntry>): DayTotals = DayTotals(
        kcal = entries.sumOf { it.kcal },
        proteinG = entries.sumOf { it.proteinG },
        carbsG = entries.sumOf { it.carbsG },
        fatG = entries.sumOf { it.fatG },
        entries = entries.size,
    )

    /** Entry date keys, oldest first: "2026-12-26". */
    fun dayKey(millis: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(millis))

    fun entriesOn(entries: List<DiaryEntry>, millis: Long): List<DiaryEntry> {
        val key = dayKey(millis)
        return entries.filter { dayKey(it.at) == key }.sortedBy { it.at }
    }

    /** The last [limit] distinct foods logged, newest first, for the empty search state. Uses
     * the library copy when it still exists and falls back to the diary snapshot otherwise. */
    fun recentFoods(diary: List<DiaryEntry>, foods: List<Food>, limit: Int = 5): List<Food> {
        val byId = foods.associateBy { it.id }
        val seen = HashSet<String>()
        val out = ArrayList<Food>()
        for (entry in diary.sortedByDescending { it.at }) {
            val key = entry.foodId.ifBlank { entry.name.lowercase(Locale.US) }
            if (!seen.add(key)) continue
            out += byId[entry.foodId] ?: foodFromEntry(entry)
            if (out.size >= limit) break
        }
        return out
    }

    private fun foodFromEntry(entry: DiaryEntry): Food {
        val s = entry.servings.takeIf { it > 0.0 } ?: 1.0
        return Food(
            id = entry.foodId.ifBlank { "diary-" + entry.id },
            name = entry.name,
            servingLabel = "1 serving",
            kcal = entry.kcal / s,
            proteinG = entry.proteinG / s,
            carbsG = entry.carbsG / s,
            fatG = entry.fatG / s,
        )
    }

    /** Remote hits minus anything the local library already has (by barcode or by name). */
    fun dedupeRemote(local: List<Food>, remote: List<Food>): List<Food> {
        val codes = local.map { it.barcode.trim() }.filter { it.isNotEmpty() }.toSet()
        val names = local.map { it.name.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }.toSet()
        return remote.filter { f ->
            (f.barcode.isBlank() || f.barcode.trim() !in codes) &&
                f.name.trim().lowercase(Locale.US) !in names
        }
    }

    /**
     * A rough daily calorie target from the latest weight/height and the user's goal text:
     * Mifflin-St Jeor (sex-neutral midpoint, age 30) times an activity factor, then a cut/maintain
     * /gain shift based on the goal. Null when no weight is known.
     */
    fun suggestCalorieTarget(
        weightKg: Double?,
        heightCm: Double?,
        goal: String,
        profileGoalWeightKg: Double? = null,
    ): Int? {
        val w = weightKg?.takeIf { it > 20.0 } ?: return null
        val h = heightCm?.takeIf { it >= 100.0 } ?: 175.0
        val bmr = 10.0 * w + 6.25 * h - 5.0 * 30.0 - 78.0
        val tdee = bmr * 1.5
        val g = goal.lowercase()
        val shift = when {
            g.contains("cut") || g.contains("loss") || g.contains("lose") -> -0.2
            g.contains("bulk") || g.contains("gain") -> 0.12
            else -> 0.0
        }
        val target = tdee * (1.0 + shift)
        val goalW = profileGoalWeightKg?.takeIf { it > 20.0 }
        val shaped = if (goalW != null && goalW < w && shift == 0.0) target * 0.85 else target
        return shaped.coerceIn(1200.0, 5000.0).toInt()
    }
}
