package com.starreacher.app.nutrition

import com.starreacher.app.data.Food
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.time.Duration
import java.util.Locale
import kotlin.math.roundToInt

/**
 * OpenFoodFacts client: free, no API key. A barcode resolves through
 * `/api/v2/product/<code>.json`; a name search goes through the Search-a-licious endpoint
 * (`search.openfoodfacts.org/search`, with the legacy `/cgi/search.pl` as a fallback). Parsing is
 * pure so it can be unit-tested; [lookup] and [search] do the HTTP calls.
 *
 * OpenFoodFacts stores nutrition per 100 g. When the entry names its serving size, values are
 * scaled to that serving so one "serving" in the diary matches the pack; otherwise they stay per
 * 100 g. [Food.servingLabel] always says which one it is.
 */
object OpenFoodFacts {
    private const val BASE = "https://world.openfoodfacts.org"
    private const val SEARCH_BASE = "https://search.openfoodfacts.org/search"
    private const val USER_AGENT = "StarReacher (Android)"
    private const val FIELDS =
        "code,product_name,product_name_en,brands,serving_size,serving_quantity,nutriments"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(15))
        .readTimeout(Duration.ofSeconds(25))
        .callTimeout(Duration.ofSeconds(40))
        .build()

    /** One product by barcode, or null when OpenFoodFacts does not know the code. */
    suspend fun lookup(barcode: String): Food? = withContext(Dispatchers.IO) {
        val code = barcode.trim()
        if (code.isEmpty()) return@withContext null
        parseProduct(get("$BASE/api/v2/product/$code.json?fields=$FIELDS"), code)
    }

    /**
     * Name search; the results are ready to save to the library or log straight away.
     *
     * Queries Search-a-licious (plain text, a wide page) and then ranks the hits locally by how
     * the food name matches [query]: exact, prefix, contains, all words, then everything else.
     * The legacy `/cgi/search.pl` full-text search also matched brand and contributor fields,
     * which is why a query like "oats" came back with company entries; it is only used when the
     * newer endpoint returns nothing.
     */
    suspend fun search(query: String, limit: Int = 10): List<Food> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val cap = limit.coerceIn(1, 25)
        // Fetch a wider page than shown so the name ranking has something to sort; the endpoint
        // accepts 50 and the app only displays `limit`.
        val fetch = maxOf(cap, 40).coerceAtMost(50)
        val fields = URLEncoder.encode(FIELDS, "UTF-8").replace("+", "%20")
        val plain = URLEncoder.encode(q, "UTF-8").replace("+", "%20")

        val hits = searchRemote("$SEARCH_BASE?q=$plain&page_size=$fetch&fields=$fields", fetch)
        if (hits.isNotEmpty()) return@withContext rankByQuery(hits, q).take(cap)

        val legacy = searchRemote(
            "$BASE/cgi/search.pl?search_terms=$plain&search_simple=1&action=process" +
                "&json=1&page_size=$fetch&fields=$fields",
            fetch,
        )
        rankByQuery(legacy, q).take(cap)
    }

    /**
     * Sorts hits so a food whose name matches [query] comes first: exact name, prefix, contains,
     * all query words present, then the rest (brand-only hits and loose matches). Ties keep the
     * server order. The sort is stable, so the endpoint's own relevance still breaks ties.
     */
    fun rankByQuery(hits: List<Food>, query: String): List<Food> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return hits
        val tokens = q.split(' ').filter { it.isNotEmpty() }
        return hits.sortedBy { food ->
            val name = food.name.trim().lowercase(Locale.US)
            when {
                name == q -> 0
                name.startsWith(q) -> 1
                name.contains(q) -> 2
                tokens.isNotEmpty() && tokens.all { it in name } -> 3
                else -> 4
            }
        }
    }

    /** One search request; a network or server error is an empty result so the caller can fall back. */
    private fun searchRemote(url: String, limit: Int): List<Food> =
        runCatching { parseSearch(get(url), limit) }.getOrDefault(emptyList())

    /**
     * Parses one product payload: the v2 wrapper (`{"product": {...}}`) or the bare product object
     * the search endpoint returns. Null for the "not found" reply (`status: 0`), a missing name, or
     * a product with no energy value.
     */
    fun parseProduct(payload: String, fallbackBarcode: String = ""): Food? {
        val root = runCatching { json.parseToJsonElement(payload) }.getOrNull() as? JsonObject
            ?: return null
        val product = root["product"] as? JsonObject ?: root
        return productToFood(product, fallbackBarcode)
    }

    /**
     * Parses a search reply, skipping rows without usable nutrition. Search-a-licious wraps rows in
     * `hits`; the legacy endpoint uses `products`.
     */
    fun parseSearch(payload: String, limit: Int = 10): List<Food> {
        val root = runCatching { json.parseToJsonElement(payload) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val rows = (root["hits"] as? JsonArray) ?: (root["products"] as? JsonArray)
            ?: return emptyList()
        return rows.asSequence()
            .mapNotNull { (it as? JsonObject)?.let { p -> productToFood(p, "") } }
            .distinctBy { it.barcode.ifBlank { it.name.lowercase(Locale.US) } }
            .take(limit.coerceAtLeast(1))
            .toList()
    }

    private fun productToFood(product: JsonObject, fallbackBarcode: String): Food? {
        val code = text(product, "code")?.trim().orEmpty().ifBlank { fallbackBarcode }
        val name = text(product, "product_name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: text(product, "product_name_en")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val nutriments = product["nutriments"] as? JsonObject ?: return null
        val kcal100 = kcalPer100g(nutriments) ?: return null
        val protein100 = number(nutriments, "proteins_100g") ?: 0.0
        val carbs100 = number(nutriments, "carbohydrates_100g") ?: 0.0
        val fat100 = number(nutriments, "fat_100g") ?: 0.0

        val (grams, ml) = servingMeasure(product)
        // For scaling, treat ml as grams (1 ml ≈ 1 g for water-like foods).
        val scaleQty = grams.takeIf { it > 0.0 } ?: ml.takeIf { it > 0.0 } ?: 100.0
        val scale = scaleQty / 100.0
        val label = when {
            grams > 0.0 -> "${formatGrams(grams)} g"
            ml > 0.0 -> "${formatGrams(ml)} ml"
            else -> "100 g"
        }
        return Food(
            name = name.take(80),
            brand = brand(product).take(60),
            barcode = code,
            servingLabel = label,
            kcal = round1(kcal100 * scale),
            proteinG = round1(protein100 * scale),
            carbsG = round1(carbs100 * scale),
            fatG = round1(fat100 * scale),
            servingGrams = grams,
            volumeMl = ml,
        )
    }

    /** kcal per 100 g: the kcal field when present, otherwise kiloJoules / 4.184. */
    private fun kcalPer100g(nutriments: JsonObject): Double? {
        number(nutriments, "energy-kcal_100g")?.takeIf { it > 0.0 }?.let { return it }
        number(nutriments, "energy-kcal")?.takeIf { it > 0.0 }?.let { return it }
        number(nutriments, "energy-kj_100g")?.takeIf { it > 0.0 }?.let { return it / 4.184 }
        val energy = number(nutriments, "energy_100g")?.takeIf { it > 0.0 }
            ?: number(nutriments, "energy")?.takeIf { it > 0.0 }
            ?: return null
        val unit = text(nutriments, "energy_unit").orEmpty().lowercase(Locale.US)
        return if (unit == "kcal") energy else energy / 4.184
    }

    /** Serving size in grams and ml when the entry has one: `serving_quantity` or a "15 g" / "200 ml" label.
     * Exactly one of the two is non-zero; both are zero when no serving is named. */
    private fun servingMeasure(product: JsonObject): Pair<Double, Double> {
        number(product, "serving_quantity")?.takeIf { it > 0.0 }?.let { return it to 0.0 }
        val label = text(product, "serving_size") ?: return 0.0 to 0.0
        val match = Regex("""(\d+(?:[.,]\d+)?)\s*(g|ml)\b""", RegexOption.IGNORE_CASE).find(label)
            ?: return 0.0 to 0.0
        val qty = match.groupValues[1].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
            ?: return 0.0 to 0.0
        return if (match.groupValues[2].equals("ml", ignoreCase = true)) 0.0 to qty else qty to 0.0
    }

    private fun formatGrams(grams: Double): String =
        if (grams == grams.toLong().toDouble()) grams.toLong().toString()
        else String.format(Locale.US, "%.1f", grams)

    private fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0

    /** Search-a-licious sends brands as an array of tags like `["xx:kirkland"]`. */
    private fun brand(product: JsonObject): String {
        val raw = when (val element = product["brands"]) {
            is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.firstOrNull()
            is JsonPrimitive -> element.contentOrNull
            else -> null
        }.orEmpty()
        val first = raw.substringBefore(",").trim()
        val idx = first.indexOf(':')
        val prefixed = idx > 0 && first.substring(0, idx).matches(Regex("[a-z]{2}"))
        return if (prefixed) first.substring(idx + 1) else first
    }

    private fun number(obj: JsonObject, key: String): Double? =
        (obj[key] as? JsonPrimitive)?.doubleOrNull

    private fun text(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonPrimitive)?.contentOrNull

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("OpenFoodFacts returned ${response.code}")
            return body
        }
    }
}
