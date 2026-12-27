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
 * `/api/v2/product/<code>.json` and a name search through `/cgi/search.pl`. Parsing is pure so it
 * can be unit-tested; [lookup] and [search] do the HTTP calls.
 *
 * OpenFoodFacts stores nutrition per 100 g. When the entry names its serving size, values are
 * scaled to that serving so one "serving" in the diary matches the pack; otherwise they stay per
 * 100 g. [Food.servingLabel] always says which one it is.
 */
object OpenFoodFacts {
    private const val BASE = "https://world.openfoodfacts.org"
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

    /** Name search; the results are ready to save to the library or log straight away. */
    suspend fun search(query: String, limit: Int = 10): List<Food> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val encoded = URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        val url = "$BASE/cgi/search.pl?search_terms=$encoded&search_simple=1&action=process" +
            "&json=1&page_size=${limit.coerceIn(1, 25)}&fields=$FIELDS"
        parseSearch(get(url), limit)
    }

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

    /** Parses the search endpoint's `products` array, skipping rows without usable nutrition. */
    fun parseSearch(payload: String, limit: Int = 10): List<Food> {
        val root = runCatching { json.parseToJsonElement(payload) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val products = root["products"] as? JsonArray ?: return emptyList()
        return products.asSequence()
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

        val servingGrams = servingGrams(product)
        val scale = (servingGrams ?: 100.0) / 100.0
        val label = servingGrams?.let { "${formatGrams(it)} g" } ?: "100 g"
        return Food(
            name = name.take(80),
            brand = text(product, "brands")?.substringBefore(",")?.trim().orEmpty().take(60),
            barcode = code,
            servingLabel = label,
            kcal = round1(kcal100 * scale),
            proteinG = round1(protein100 * scale),
            carbsG = round1(carbs100 * scale),
            fatG = round1(fat100 * scale),
        )
    }

    /** kcal per 100 g: the kcal field when present, otherwise kiloJoules / 4.184. */
    private fun kcalPer100g(nutriments: JsonObject): Double? {
        number(nutriments, "energy-kcal_100g")?.takeIf { it > 0.0 }?.let { return it }
        number(nutriments, "energy-kcal")?.takeIf { it > 0.0 }?.let { return it }
        val energy = number(nutriments, "energy_100g")?.takeIf { it > 0.0 }
            ?: number(nutriments, "energy")?.takeIf { it > 0.0 }
            ?: return null
        val unit = text(nutriments, "energy_unit").orEmpty().lowercase(Locale.US)
        return if (unit == "kcal") energy else energy / 4.184
    }

    /** Serving size in grams when the entry has one: `serving_quantity` or a "15 g" label. */
    private fun servingGrams(product: JsonObject): Double? {
        number(product, "serving_quantity")?.takeIf { it > 0.0 }?.let { return it }
        val label = text(product, "serving_size") ?: return null
        val match = Regex("""(\d+(?:[.,]\d+)?)\s*(?:g|ml)\b""", RegexOption.IGNORE_CASE).find(label)
            ?: return null
        return match.groupValues[1].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    private fun formatGrams(grams: Double): String =
        if (grams == grams.toLong().toDouble()) grams.toLong().toString()
        else String.format(Locale.US, "%.1f", grams)

    private fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0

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
