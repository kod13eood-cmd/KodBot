package com.kodbot.companion

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductCardsTest {
    @Test
    fun productImagesMustBePublicHttps() {
        assertEquals("https://cdn.example/item.jpg", safeImageUrl("https://cdn.example/item.jpg"))
        assertEquals("https://fcdn.example/item.jpg", safeImageUrl("https://fcdn.example/item.jpg"))
        assertNull(safeImageUrl("http://cdn.example/item.jpg"))
        assertNull(safeImageUrl("https://localhost/item.jpg"))
        assertNull(safeImageUrl("https://192.168.1.10/item.jpg"))
        assertNull(safeImageUrl("https://user:pass@cdn.example/item.jpg"))
        assertNull(safeImageUrl("file:///etc/passwd"))
    }

    @Test
    fun productCardsCarryTheImageButDropUnsafeOnes() {
        val items = parseProductCards(
            """
            [
              {"title":"Headphones","url":"https://shop.example/item","image":"https://cdn.example/item.jpg","price":"199 BGN"},
              {"title":"Local","url":"https://shop.example/local","image":"https://127.0.0.1/item.jpg"}
            ]
            """.trimIndent(),
        )
        assertEquals(2, items?.size)
        assertEquals("https://cdn.example/item.jpg", items?.get(0)?.image)
        assertNull(items?.get(1)?.image)
    }

    @Test
    fun productFenceKeepsTheImageInsideTheBlock() {
        val block = extractProductCards(
            """
            Found one part.
            ```products
            [{"title":"Motor","url":"https://shop.example/motor","image":"https://cdn.example/motor.jpg"}]
            ```
            """.trimIndent(),
        )
        assertEquals("Found one part.", block.text)
        assertEquals("https://cdn.example/motor.jpg", block.items.single().image)
    }

    @Test
    fun cachedListingPreviewIsParsedForTheReader() {
        val preview = parseListingPreview(
            JSONObject(
                """
                {"id":"0123456789abcdef0123456789abcdef","url":"https://shop.example/item",
                 "title":"Worm gear motor","description":"24 V, 500 rpm","price":"24.39 EUR",
                 "store":"shop.example","image":"/api/listings/0123456789abcdef0123456789abcdef/image",
                 "fetchedAt":1796661265915,"cached":true}
                """.trimIndent(),
            ),
        )
        assertEquals("Worm gear motor", preview?.title)
        assertEquals("24.39 EUR", preview?.price)
        assertEquals("/api/listings/0123456789abcdef0123456789abcdef/image", preview?.image)
        assertTrue(preview?.cached == true)
    }

    @Test
    fun listingPreviewRejectsArbitraryImagesAndMissingTitles() {
        val arbitrary = parseListingPreview(
            JSONObject(
                """{"id":"abc","title":"Item","image":"https://tracker.example/pixel.png"}""",
            ),
        )
        assertNull(arbitrary?.image)
        assertNull(parseListingPreview(JSONObject("""{"id":"abc"}""")))
        assertNull(parseListingPreview(JSONObject("""{"title":"No id"}""")))
    }
}
