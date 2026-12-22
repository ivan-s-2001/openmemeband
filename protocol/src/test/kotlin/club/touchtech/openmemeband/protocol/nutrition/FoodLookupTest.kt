package club.touchtech.openmemeband.protocol.nutrition

import java.net.URI
import java.net.URLDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoodLookupTest {
    private val label = mapOf("product_name" to "Milk chocolate", "product_name_ru" to "Шоколад", "code" to "3017620422003")
    private val complete = mapOf("energy-kcal_100g" to 539.0, "proteins_100g" to 6.3, "fat_100g" to 30.9, "carbohydrates_100g" to 57.5)

    @Test fun `barcode goes to public barcode endpoint and preserves leading zeros`() {
        val lookup = foodLookupQuery(" 0123456789012 ", "ru")!!
        assertTrue(lookup.barcode)
        assertEquals("world.openfoodfacts.org", URI(lookup.url).host)
        assertEquals("/api/v2/product/0123456789012.json", URI(lookup.url).path)
        assertTrue(lookup.url.contains("fields="))
        assertTrue(lookup.url.contains("lc=ru"))
    }

    @Test fun `plain text uses documented v1 full text with bounded page and escaped query`() {
        val lookup = foodLookupQuery("кефир & brand", "ru")!!
        assertFalse(lookup.barcode)
        val uri = URI(lookup.url)
        assertEquals("/cgi/search.pl", uri.path)
        val params = uri.rawQuery.split("&").associate { pair ->
            val parts = pair.split("=", limit = 2)
            parts[0] to URLDecoder.decode(parts[1], "UTF-8")
        }
        assertEquals("кефир & brand", params["search_terms"])
        assertEquals("20", params["page_size"])
        assertEquals("1", params["json"])
        assertNull(foodLookupQuery("", "ru"))
        assertNull(foodLookupQuery("x".repeat(121), "ru"))
        assertNull(foodLookupQuery("abc\nxyz", "ru"))
    }

    @Test fun `Russian product name and complete standard nutrition survive`() {
        val draft = foodLookupDraft(label, complete, emptyList(), "ru")!!
        assertEquals("Шоколад", draft.name)
        assertEquals("3017620422003", draft.barcode)
        assertEquals(539.0, draft.kcal)
        assertEquals(6.3, draft.protein)
        assertEquals(30.9, draft.fat)
        assertEquals(57.5, draft.carbs)
        assertFalse(draft.possibleVolume)
    }

    @Test fun `unknown values stay null while reported zero stays zero`() {
        val draft = foodLookupDraft(label, mapOf("energy-kj_100g" to 418.4, "fat_100g" to 0, "proteins_serving" to 5,
            "carbohydrates_100g" to "missing"), emptyList(), "en")!!
        assertEquals(100.0, draft.kcal!!, 1e-8)
        assertEquals(0.0, draft.fat)
        assertNull(draft.protein)
        assertNull(draft.carbs)
        assertNull(foodLookupDraft(label, mapOf("energy-kcal_100g" to -10), emptyList(), "en")!!.kcal)
        assertNull(foodLookupDraft(label + ("no_nutrition_data" to "on"), complete, emptyList(), "en")!!.kcal)
    }

    @Test fun `liquid per 100 ml is never silently treated as per 100 g`() {
        val byUnit = foodLookupDraft(label + ("product_quantity_unit" to "ml"), complete, emptyList(), "ru")!!
        val byQuantity = foodLookupDraft(label + ("quantity" to "250 мл"), complete, emptyList(), "ru")!!
        val byCategory = foodLookupDraft(label, complete, listOf("en:beverages"), "ru")!!
        for (draft in listOf(byUnit, byQuantity, byCategory)) {
            assertTrue(draft.possibleVolume)
            assertNull(draft.kcal)
            assertNull(draft.protein)
            assertNull(draft.fat)
            assertNull(draft.carbs)
        }
        assertNull(foodLookupDraft(label + ("obsolete" to 1), complete, emptyList(), "ru"))
    }

    @Test fun `gate prevents rapid or concurrent requests and honors cooldown`() {
        val gate = FoodLookupGate()
        assertTrue(gate.enter(0))
        assertFalse(gate.enter(10_000)) // previous request still running
        gate.leave(10_000)
        assertTrue(gate.enter(10_000))
        gate.leave(10_100)
        assertFalse(gate.enter(16_999))
        assertTrue(gate.enter(17_000))
        gate.leave(20_000, 30_000)
        assertFalse(gate.enter(49_999))
        assertTrue(gate.enter(50_000))
    }
}
