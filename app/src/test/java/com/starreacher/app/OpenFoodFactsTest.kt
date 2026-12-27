package com.starreacher.app

import com.starreacher.app.nutrition.OpenFoodFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenFoodFactsTest {
    private val nutella = """
        {"code":"3017620422003","product":{
          "code":"3017620422003",
          "product_name":"Nutella",
          "brands":"Ferrero, Nutella",
          "serving_size":"15 g",
          "serving_quantity":15,
          "nutriments":{
            "energy-kcal_100g":539,
            "carbohydrates_100g":57.5,
            "proteins_100g":6.3,
            "fat_100g":30.9
          }
        }}
    """.trimIndent()

    @Test
    fun parsesAV2ProductAndScalesToItsServingSize() {
        val food = OpenFoodFacts.parseProduct(nutella)
        assertNotNull(food)
        assertEquals("Nutella", food!!.name)
        assertEquals("Ferrero", food.brand)
        assertEquals("3017620422003", food.barcode)
        assertEquals("15 g", food.servingLabel)
        // 539 kcal / 100 g scaled to a 15 g serving.
        assertEquals(80.9, food.kcal, 0.05)
        assertEquals(0.9, food.proteinG, 0.05)
        assertEquals(8.6, food.carbsG, 0.05)
        assertEquals(4.6, food.fatG, 0.05)
    }

    @Test
    fun fallsBackTo100gWhenNoServingSize() {
        val payload = """
            {"product":{"product_name":"Oats","nutriments":{"energy-kcal_100g":370}}}
        """.trimIndent()
        val food = OpenFoodFacts.parseProduct(payload, fallbackBarcode = "12345")
        assertNotNull(food)
        assertEquals("100 g", food!!.servingLabel)
        assertEquals(370.0, food.kcal, 0.01)
        assertEquals("12345", food.barcode)
    }

    @Test
    fun convertsKiloJoulesWhenKcalIsMissing() {
        val payload = """
            {"product":{"product_name":"Bar","nutriments":{"energy_100g":1000}}}
        """.trimIndent()
        val food = OpenFoodFacts.parseProduct(payload)
        assertNotNull(food)
        assertEquals(239.0, food!!.kcal, 1.0)
    }

    @Test
    fun rejectsTheNotFoundReply() {
        assertNull(OpenFoodFacts.parseProduct("{\"status\":0,\"status_verbose\":\"product not found\"}"))
    }

    @Test
    fun rejectsAProductWithNoNameOrNoEnergy() {
        assertNull(OpenFoodFacts.parseProduct("{\"product\":{\"nutriments\":{\"energy-kcal_100g\":100}}}"))
        assertNull(OpenFoodFacts.parseProduct("{\"product\":{\"product_name\":\"X\"}}"))
    }

    @Test
    fun parsesSearchResultsAndSkipsRowsWithoutNutrition() {
        val payload = """
            {"count":4,"products":[
              {"code":"1","product_name":"Nutella","nutriments":{"energy-kcal_100g":539}},
              {"code":"2","product_name":"No energy","nutriments":{}},
              {"code":"1","product_name":"Nutella","nutriments":{"energy-kcal_100g":539}},
              {"code":"3","product_name":"Nutella","nutriments":{"energy-kcal_100g":539}}
            ]}
        """.trimIndent()
        val hits = OpenFoodFacts.parseSearch(payload)
        // Rows without energy are dropped and duplicate barcodes collapse, but different codes stay.
        assertEquals(2, hits.size)
        assertEquals(listOf("1", "3"), hits.map { it.barcode })
        assertTrue(hits.all { it.name == "Nutella" })
    }

    @Test
    fun searchOfGarbageIsEmptyNotAnException() {
        assertTrue(OpenFoodFacts.parseSearch("not json").isEmpty())
        assertTrue(OpenFoodFacts.parseSearch("{\"products\":\"nope\"}").isEmpty())
    }
}
