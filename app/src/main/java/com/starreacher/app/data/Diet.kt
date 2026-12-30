package com.starreacher.app.data

import kotlinx.serialization.Serializable
import java.util.Calendar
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
    /** Gram weight of one serving (0 when unknown, disabling grams input). */
    val servingGrams: Double = 0.0,
    /** Volume in ml when known (read-only display; not used for scaling). */
    val volumeMl: Double = 0.0,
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
    /** Snapshotted from the Food at log time so the food can be reconstructed (with a real
     *  serving measure) even after the library copy is deleted. Defaults cover old entries. */
    val servingLabel: String = "",
    val servingGrams: Double = 0.0,
    val volumeMl: Double = 0.0,
)

/** Totals for a day of diary entries. */
data class DayTotals(
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val entries: Int = 0,
)

/** Per-day nutrition gate. When [logged] is true the day counts toward the weight timeline;
 * unlogged days are skipped so streaks reflect only days the user actually tracked food. */
@Serializable
data class DayLog(
    val id: String = DietCalc.todayKey(),
    val dayKey: String = "",
    val logged: Boolean = false,
    val at: Long = System.currentTimeMillis(),
)

object DietCalc {
    private val numberPattern = Regex("""(\d+(?:[.,]\d+)?)""")

    fun parseNumber(raw: String): Double? =
        numberPattern.find(raw.trim())?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    /** Scales a food's per-serving values by [servings]. Snapshots the serving label/grams/ml
     *  so the food can be reconstructed from the diary even after the library copy is deleted. */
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
            servingLabel = food.servingLabel,
            servingGrams = food.servingGrams,
            volumeMl = food.volumeMl,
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
            servingLabel = entry.servingLabel.ifBlank { "1 serving" },
            kcal = entry.kcal / s,
            proteinG = entry.proteinG / s,
            carbsG = entry.carbsG / s,
            fatG = entry.fatG / s,
            servingGrams = entry.servingGrams,
            volumeMl = entry.volumeMl,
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

    /** Parses a serving label like "100 g", "200 ml", "1.5 oz" into (grams, ml).
     * Exactly one of the two is non-zero; both are zero when no weight/volume is recognized,
     * which is what blocks saving a food with a unit-less label like "1 serving". */
    fun parseServing(label: String): Pair<Double, Double> {
        val match = Regex("""(\d+(?:[.,]\d+)?)\s*(g|ml)\b""", RegexOption.IGNORE_CASE).find(label)
            ?: return 0.0 to 0.0
        val qty = match.groupValues[1].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
            ?: return 0.0 to 0.0
        return if (match.groupValues[2].equals("ml", ignoreCase = true)) 0.0 to qty else qty to 0.0
    }

    /** True when [label] names a concrete weight or volume ("100 g", "200 ml"), false for
     *  unit-less labels like "1 serving" or "1 bar". Foods must have one so servings↔grams
     *  conversion works. */
    fun hasServingMeasure(label: String): Boolean = parseServing(label).let { it.first > 0.0 || it.second > 0.0 }

    /** Grams for a given servings count, when the food has a known serving weight. */
    fun servingsToGrams(food: Food, servings: Double): Double {
        if (food.servingGrams <= 0.0) return 0.0
        return (servings.coerceAtLeast(0.0) * food.servingGrams)
    }

    /** Servings for a given gram weight, when the food has a known serving weight. */
    fun gramsToServings(food: Food, grams: Double): Double {
        if (food.servingGrams <= 0.0) return 0.0
        return (grams.coerceAtLeast(0.0) / food.servingGrams)
    }

    /** Scales a food by a gram weight, falling back to [scale] when no serving weight is known. */
    fun scaleByGrams(food: Food, grams: Double): DiaryEntry {
        if (food.servingGrams <= 0.0) return scale(food, 1.0)
        val s = gramsToServings(food, grams)
        return scale(food, s)
    }

    /** Grams for [servings] of a logged entry; 0 when the entry has no serving weight. */
    fun entryGrams(entry: DiaryEntry, servings: Double): Double {
        if (entry.servingGrams <= 0.0) return 0.0
        return servings.coerceAtLeast(0.0) * entry.servingGrams
    }

    /** Servings for a [grams] weight of a logged entry; 0 when it has no serving weight. */
    fun entryServingsForGrams(entry: DiaryEntry, grams: Double): Double {
        if (entry.servingGrams <= 0.0) return 0.0
        return grams.coerceAtLeast(0.0) / entry.servingGrams
    }

    /**
     * Re-scales an already-logged entry to [servings], keeping its id and timestamp so the file is
     * rewritten in place instead of logging a second copy. Values scale by the ratio to the entry's
     * current servings, so it still works after the library food was edited or deleted.
     */
    fun rescale(entry: DiaryEntry, servings: Double): DiaryEntry {
        val s = servings.coerceAtLeast(0.0)
        val base = entry.servings.takeIf { it > 0.0 } ?: 1.0
        val factor = s / base
        return entry.copy(
            servings = s,
            kcal = entry.kcal * factor,
            proteinG = entry.proteinG * factor,
            carbsG = entry.carbsG * factor,
            fatG = entry.fatG * factor,
        )
    }

    /** Today's key in the device's default time zone. */
    fun todayKey(): String = dayKey(System.currentTimeMillis())

    /** Short human label for a day key: "Today", "Yesterday", or "Mon, Dec 29". */
    fun dayLabel(dayKey: String, now: Long = System.currentTimeMillis()): String =
        relativeDay(dayKey, now) ?: formatDay(dayKey, "EEE, MMM d")

    /** "Today" / "Yesterday" when [dayKey] is one of them, else null. */
    fun relativeDay(dayKey: String, now: Long = System.currentTimeMillis()): String? = when (dayKey) {
        dayKey(now) -> "Today"
        dayKeyPlus(now, -1) -> "Yesterday"
        else -> null
    }

    /** Formats [dayKey] with [pattern] in the device time zone; falls back to the raw key. */
    fun formatDay(dayKey: String, pattern: String): String {
        val ms = parseDayKey(dayKey) ?: return dayKey
        return java.text.SimpleDateFormat(pattern, Locale.US).format(java.util.Date(ms))
    }

    /** Shifts a yyyy-MM-dd [dayKey] by [days] days; unchanged when it cannot be parsed. */
    fun shiftDayKey(dayKey: String, days: Int): String {
        val ms = parseDayKey(dayKey) ?: return dayKey
        return dayKeyPlus(ms, days)
    }

    /** Millis for the first moment of [dayKey], or null when it is not a yyyy-MM-dd date. */
    fun parseDayKey(dayKey: String): Long? = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .apply { isLenient = false }
            .parse(dayKey)?.time
    }.getOrNull()

    /** Timestamp to store a diary entry logged for [dayKey]: now for today, midday otherwise so the
     *  entry lands on the right calendar day regardless of the current clock time. */
    fun logTimestamp(dayKey: String, now: Long = System.currentTimeMillis()): Long {
        if (dayKey == dayKey(now)) return now
        val start = parseDayKey(dayKey) ?: return now
        return start + 12L * 60L * 60L * 1000L
    }

    /** Monday-based weekday index (0 = Monday … 6 = Sunday) of [millis]. */
    fun mondayIndex(millis: Long): Int {
        val dow = Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.DAY_OF_WEEK)
        return if (dow == Calendar.SUNDAY) 6 else dow - Calendar.MONDAY
    }

    /** First millisecond of the month [months] away from the month containing [millis]. */
    fun monthStartPlus(millis: Long, months: Int): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = startOfMonth(millis)
        c.add(Calendar.MONTH, months)
        return c.timeInMillis
    }

    /** Totals for each calendar day that has entries, keyed by day key ("2026-12-29"). */
    fun totalsByDay(diary: List<DiaryEntry>): Map<String, DayTotals> =
        diary.groupBy { dayKey(it.at) }.mapValues { (_, entries) -> totals(entries) }

    /** Calendar days that have at least one diary entry. */
    fun entryDayKeys(diary: List<DiaryEntry>): Set<String> = diary.map { dayKey(it.at) }.toSet()

    /** Calendar days marked as fully logged. */
    fun loggedDayKeys(dayLogs: List<DayLog>): Set<String> =
        dayLogs.filter { it.logged }.map { it.dayKey }.toSet()

    /** Returns the day key for [millis] offset by [days] days. */
    fun dayKeyPlus(millis: Long, days: Int): String {
        val c = Calendar.getInstance()
        c.timeInMillis = millis
        c.add(Calendar.DAY_OF_YEAR, days)
        return dayKey(c.timeInMillis)
    }

    /** Range of day keys, inclusive, oldest first. */
    fun dayKeyRange(startMillis: Long, endMillis: Long): List<String> {
        val out = ArrayList<String>()
        val c = Calendar.getInstance()
        c.timeInMillis = minOf(startMillis, endMillis)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val end = maxOf(startMillis, endMillis)
        while (c.timeInMillis <= end) {
            out += dayKey(c.timeInMillis)
            c.add(Calendar.DAY_OF_YEAR, 1)
        }
        return out
    }

    /** First millisecond of the day containing [millis]. */
    fun startOfDay(millis: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** First millisecond of the week (Monday) containing [millis]. */
    fun startOfWeek(millis: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val dow = c.get(Calendar.DAY_OF_WEEK)
        // Calendar.SUNDAY=1, MONDAY=2 … shift so Monday is the start.
        val offset = if (dow == Calendar.SUNDAY) 6 else dow - Calendar.MONDAY
        c.add(Calendar.DAY_OF_YEAR, -offset)
        return c.timeInMillis
    }

    /** First millisecond of the month containing [millis]. */
    fun startOfMonth(millis: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.set(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }

    /** First millisecond of the year containing [millis]. */
    fun startOfYear(millis: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.MONTH, Calendar.JANUARY)
        return c.timeInMillis
    }

    /** Day keys for the week (7 days, Monday-Sunday) containing [millis]. */
    fun weekKeys(millis: Long): List<String> {
        val start = startOfWeek(millis)
        return dayKeyRange(start, start + 6L * 24L * 60L * 60L * 1000L)
    }

    /** Day keys for the month containing [millis]. */
    fun monthKeys(millis: Long): List<String> {
        val start = startOfMonth(millis)
        val c = Calendar.getInstance()
        c.timeInMillis = start
        c.add(Calendar.MONTH, 1)
        c.add(Calendar.DAY_OF_YEAR, -1)
        return dayKeyRange(start, c.timeInMillis)
    }

    /** Day keys for the year containing [millis]. */
    fun yearKeys(millis: Long): List<String> {
        val start = startOfYear(millis)
        val c = Calendar.getInstance()
        c.timeInMillis = start
        c.add(Calendar.YEAR, 1)
        c.add(Calendar.DAY_OF_YEAR, -1)
        return dayKeyRange(start, c.timeInMillis)
    }

    /** Calorie surplus/deficit vs target for each logged day. Negative = deficit (good for a cut).
     * Days with no diary entries are omitted. */
    fun calorieDeltas(
        diary: List<DiaryEntry>,
        target: Int,
    ): Map<String, Double> {
        val byDay = HashMap<String, Double>()
        for (entry in diary) {
            val key = dayKey(entry.at)
            byDay[key] = (byDay[key] ?: 0.0) + entry.kcal
        }
        val out = LinkedHashMap<String, Double>()
        for ((key, kcal) in byDay) {
            out[key] = kcal - target
        }
        return out
    }

    /** Heatmap bucket, 0..4, where 0 = neutral (no data or within ±50 kcal), 1 = small deficit,
     * 2 = large deficit, 3 = small surplus, 4 = large surplus. */
    fun heatBucket(delta: Double?): Int {
        if (delta == null) return 0
        return when {
            delta <= -500 -> 2
            delta <= -150 -> 1
            delta >= 500 -> 4
            delta >= 150 -> 3
            else -> 0
        }
    }
}
