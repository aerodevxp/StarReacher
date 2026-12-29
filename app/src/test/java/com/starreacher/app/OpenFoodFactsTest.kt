package com.starreacher.app

import com.starreacher.app.data.Food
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
    fun servingSizePopulatesServingGramsNotVolume() {
        val food = OpenFoodFacts.parseProduct(nutella)!!
        assertEquals(15.0, food.servingGrams, 0.001)
        assertEquals(0.0, food.volumeMl, 0.001)
    }

    @Test
    fun aVolumeLabelPopulatesVolumeMlNotServingGrams() {
        val payload = """
            {"product":{"product_name":"Cola","serving_size":"330 ml",
            "nutriments":{"energy-kcal_100g":42}}}
        """.trimIndent()
        val food = OpenFoodFacts.parseProduct(payload)!!
        assertEquals("330 ml", food.servingLabel)
        assertEquals(330.0, food.volumeMl, 0.001)
        assertEquals(0.0, food.servingGrams, 0.001)
    }

    @Test
    fun aServingSizeWithNoRecognisableMeasureLeavesBothAtZero() {
        val payload = """
            {"product":{"product_name":"Bar","serving_size":"1 bar",
            "nutriments":{"energy-kcal_100g":400}}}
        """.trimIndent()
        val food = OpenFoodFacts.parseProduct(payload)!!
        assertEquals(0.0, food.servingGrams, 0.001)
        assertEquals(0.0, food.volumeMl, 0.001)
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
    fun parsesSearchALiciousHitsAndStripsBrandTags() {
        val payload = """
            {"count":3,"hits":[
              {"code":"0008820835931","product_name":"Chicken Breast","brands":["xx:Meijer"],
               "serving_size":"1 serving (113 g)","serving_quantity":113,
               "nutriments":{"energy-kcal_100g":107,"proteins_100g":22,"fat_100g":2}},
              {"code":"2","product_name":"","brands":["xx:Fresh"],"nutriments":{"energy-kcal_100g":100}},
              {"code":"3","product_name":"No energy","brands":null,"nutriments":{}}
            ]}
        """.trimIndent()
        val hits = OpenFoodFacts.parseSearch(payload)
        assertEquals(1, hits.size)
        val food = hits[0]
        assertEquals("Chicken Breast", food.name)
        assertEquals("Meijer", food.brand)
        assertEquals("0008820835931", food.barcode)
        assertEquals("113 g", food.servingLabel)
        // 107 kcal / 100 g scaled to a 113 g serving.
        assertEquals(120.9, food.kcal, 0.05)
        assertEquals(24.9, food.proteinG, 0.05)
    }

    @Test
    fun readsEnergyKjFromSearchALiciousWhenKcalIsMissing() {
        val payload = """
            {"hits":[{"code":"9","product_name":"Bar","nutriments":{"energy-kj_100g":1000}}]}
        """.trimIndent()
        val hits = OpenFoodFacts.parseSearch(payload)
        assertEquals(1, hits.size)
        assertEquals(239.0, hits[0].kcal, 1.0)
    }

    @Test
    fun ranksFoodNameMatchesAheadOfBrandAndPartials() {
        val hits = listOf(
            Food(name = "Chocolate Wafer", brand = "Oats Co"),
            Food(name = "Protein Bar Oats", brand = "Big Co"),
            Food(name = "Oats"),
            Food(name = "Oats and oat bran"),
            Food(name = "Banana Oatmeal"),
        )
        val ranked = OpenFoodFacts.rankByQuery(hits, "oats")
        assertEquals(
            listOf("Oats", "Oats and oat bran", "Protein Bar Oats", "Chocolate Wafer", "Banana Oatmeal"),
            ranked.map { it.name },
        )
    }

    @Test
    fun ranksMultiWordMatchesAndKeepsServerOrderInsideABand() {
        val hits = listOf(
            Food(name = "Almond Butter"),
            Food(name = "Peanut Proud Butter"),
            Food(name = "Creamy Peanut Butter"),
            Food(name = "Peanut Butter Cups"),
            Food(name = "Peanut Butter"),
            Food(name = "Peanut Butter"),
        )
        val ranked = OpenFoodFacts.rankByQuery(hits, "peanut butter")
        assertEquals(
            listOf(
                "Peanut Butter",
                "Peanut Butter",
                "Peanut Butter Cups",
                "Creamy Peanut Butter",
                "Peanut Proud Butter",
                "Almond Butter",
            ),
            ranked.map { it.name },
        )
    }

    @Test
    fun rankByQueryWithBlankQueryLeavesTheListAlone() {
        val hits = listOf(Food(name = "B"), Food(name = "A"))
        assertEquals(listOf("B", "A"), OpenFoodFacts.rankByQuery(hits, "  ").map { it.name })
    }

    @Test
    fun searchOfGarbageIsEmptyNotAnException() {
        assertTrue(OpenFoodFacts.parseSearch("not json").isEmpty())
        assertTrue(OpenFoodFacts.parseSearch("{\"products\":\"nope\"}").isEmpty())
    }
}
