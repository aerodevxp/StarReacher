package com.starreacher.app

import com.starreacher.app.ai.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {
    @Test
    fun parsesOpenAiStyleModelList() {
        val payload = """
            {"object":"list","data":[
              {"id":"gpt-4o-mini","object":"model","owned_by":"openai"},
              {"id":"venice-uncensored","type":"text","owned_by":"venice"}
            ]}
        """.trimIndent()
        val parsed = ModelCatalog.parse(payload)
        assertEquals(listOf("gpt-4o-mini", "venice-uncensored"), parsed.map { it.id })
        assertEquals("openai", parsed.first().ownedBy)
        assertEquals("text", parsed.last().type)
    }

    @Test
    fun acceptsABareArrayAndSkipsMalformedRows() {
        val payload = """
            [
              {"id":"a"},
              {"id":""},
              {"no_id":"x"},
              "nope",
              {"id":"b"}
            ]
        """.trimIndent()
        assertEquals(listOf("a", "b"), ModelCatalog.parse(payload).map { it.id })
        assertTrue(ModelCatalog.parse("not json").isEmpty())
        assertTrue(ModelCatalog.parse("{\"data\": \"oops\"}").isEmpty())
    }

    @Test
    fun textModelsKeepsUnlabelledOnesAndDropsNonTextTypes() {
        val payload = """
            {"data":[
              {"id":"zeta","type":"text"},
              {"id":"alpha","type":"text"},
              {"id":"img-model","type":"image"},
              {"id":"embed-model","type":"embedding"},
              {"id":"legacy-no-type"},
              {"id":"alpha","type":"text"}
            ]}
        """.trimIndent()
        val models = ModelCatalog.textModels(ModelCatalog.parse(payload))
        assertEquals(listOf("alpha", "legacy-no-type", "zeta"), models.map { it.id })
    }
}
