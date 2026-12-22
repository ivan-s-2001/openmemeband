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

class FoodCatalogMergeTest {
    private val nutrients = mapOf("energy-kcal_100g" to 250, "proteins_100g" to 22, "fat_100g" to 15, "carbohydrates_100g" to 0)
    private fun draft(name: String, barcode: String?, brand: String?, market: Boolean = false): CatalogFoodDraft =
        foodLookupDraft(mapOf("product_name" to name, "code" to barcode, "brands" to brand), nutrients,
            emptyList(), "ru", if (market) listOf("en:russia") else emptyList())!!

    @Test fun `country filter is only used for name and Russian name brand are separate`() {
        val query = foodLookupQuery("дубки & колбаса", "en", russianMarket = true)!!
        assertTrue(query.url.contains("tagtype_0=countries"))
        assertTrue(query.url.contains("tag_0=Russia"))
        assertTrue(query.url.contains("lc=ru"))
        assertFalse(foodLookupQuery("4610093675007", "ru", russianMarket = true)!!.url.contains("tag_0"))
        val product = draft("Колбаса", "4610093675007", "Дубки", true)
        assertEquals("Колбаса", product.name)
        assertEquals("Дубки", product.brand)
        assertTrue(product.marketRussia)
        assertEquals("4610093675007", product.sourceId)
        assertEquals(FoodCatalogSource.OPEN_FOOD_FACTS, product.source)
    }

    @Test fun `barcode variants are one result and incomplete record never overwrites complete nutrition`() {
        val complete = draft("Колбаса", "4610093675007", "Дубки", true)
        val incomplete = complete.copy(barcode = "04610093675007", fat = null, protein = null)
        val another = complete.copy(barcode = "4607016243276")
        val merged = mergeFoodCatalogs("4610093675007", "ru", listOf(incomplete, complete, another))
        assertEquals(listOf(complete), merged)
    }

    @Test fun `different products and brands survive name dedup`() {
        val plain = draft("Кефир 2,5%", null, "Дубки")
        val otherBrand = plain.copy(brand = "Простоквашино")
        val variant = plain.copy(name = "Кефир 1%")
        val differentFacts = plain.copy(fat = 5.0)
        val equivalent = plain.copy(name = "КЕФИР 2.5%")
        assertEquals(4, mergeFoodCatalogs("кефир", "ru", listOf(plain, otherBrand, variant, differentFacts, equivalent)).size)
    }

    @Test fun `Russia market ranking and real barcode preferred over generic duplicate`() {
        val ru = draft("Кефир 2,5%", "4610093675007", "Дубки", true)
        val world = draft("Кефир 2,5%", "4607016243276", "Другое")
        val generic = stebiFoodDraft(mapOf("slug" to "kefyras", "name" to "Кефир 2,5 %", "kcal" to 51, "protein_g" to 3, "fat_g" to 2.5, "carbs_g" to 4))!!
        assertEquals(ru, mergeFoodCatalogs("кефир", "ru", listOf(world, generic, ru)).first())
        assertNull(generic.barcode)
        assertNull(generic.brand)
        assertEquals(FoodCatalogSource.STEBI, generic.source)
        assertEquals("kefyras", generic.sourceId)
        assertEquals(51.0, generic.kcal)
        assertFalse(generic.marketRussia)
        assertEquals(emptyList(), searchReferenceFoods(listOf(generic), "4607016243276"))
        assertEquals(listOf(generic), searchReferenceFoods(listOf(generic), "кефир"))
    }

    @Test fun `reference source cannot conjure missing nutrition`() {
        val item = stebiFoodDraft(mapOf("slug" to "buckwheat", "name" to "Гречка", "kcal" to 90, "fat_g" to "0"))!!
        assertEquals(0.0, item.fat)
        assertNull(item.protein)
        assertNull(item.carbs)
        assertNull(stebiFoodDraft(mapOf("name" to "Unknown")))
    }

    @Test fun `per provider limit covers regional plus global requests`() {
        val window = FoodLookupRequestWindow()
        repeat(9) { assertTrue(window.enter(it * 100L)) }
        assertFalse(window.enter(59_999))
        assertTrue(window.enter(60_000))
        window.coolDown(60_000, 30_000)
        assertFalse(window.enter(89_999))
        assertTrue(window.enter(90_000))
    }
}
