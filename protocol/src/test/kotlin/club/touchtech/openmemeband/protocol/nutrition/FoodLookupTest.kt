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

    @Test fun `escaped catalog names and brands are plain readable text`() {
        val draft = foodLookupDraft(label + mapOf(
            "product_name_ru" to "Творог &quot;Домик&quot; 5%",
            "brands" to "Бренд &amp; Ко &laquo;Молоко&raquo;",
        ), complete, emptyList(), "ru")!!
        assertEquals("""Творог "Домик" 5%""", draft.name)
        assertEquals("Бренд & Ко «Молоко»", draft.brand)
        assertEquals("3017620422003", draft.barcode)
        assertEquals(539.0, draft.kcal)
        val generic = stebiFoodDraft(mapOf("name" to "Каша &quot;овсяная&quot;", "slug" to "oats"))!!
        assertEquals("""Каша "овсяная" """.trim(), generic.name)
    }

    @Test fun `legacy label decoding handles numeric and double escaped quotes without interpreting unknown markup`() {
        assertEquals("""Молоко "А" 'Б' & В""", decodeCatalogLabel("Молоко &amp;quot;А&amp;quot; &#39;Б&#x27; &amp; В"))
        assertEquals("A B", decodeCatalogLabel("A&nbsp;B"))
        assertEquals("&unknown; &#0; &quot", decodeCatalogLabel("&unknown; &#0; &quot"))
        assertEquals("A & B", decodeCatalogLabel("A & B"))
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

    @Test fun `cache keys coalesce search case and whitespace without mixing markets or languages`() {
        val key = foodLookupCacheKey("  КЕФИР  2.5% ", "ru")
        assertEquals(key, foodLookupCacheKey("кефир 2.5%", "ru"))
        assertTrue(key != foodLookupCacheKey("кефир 2.5%", "ru", true))
        assertTrue(foodLookupCacheKey("yogurt", "en") != foodLookupCacheKey("yogurt", "ru"))
        assertEquals(foodLookupCacheKey("4610093675007", "ru"), foodLookupCacheKey("04610093675007", "ru", true))
        assertNull(foodLookupCacheKey("x", "ru"))
    }

    @Test fun `bounded LRU keeps positive and authoritative misses for different times`() {
        val cache = FoodLookupCache<String, List<Int>>(maxEntries = 2, positiveTtlMs = 100L, negativeTtlMs = 10L)
        cache.put("x", listOf(1), false, -100L)
        cache.put("missing", emptyList(), true, -100L)
        assertEquals(emptyList(), cache.get("missing", -91L))
        assertNull(cache.get("missing", -90L))
        cache.put("y", listOf(2), false, -89L)
        assertEquals(listOf(1), cache.get("x", -88L)) // x most recently used
        cache.put("z", listOf(3), false, -87L)
        assertNull(cache.get("y", -86L))
        assertEquals(listOf(1), cache.get("x", -1L))
        assertNull(cache.get("x", 0L))
    }

    @Test fun `partial numeric code does not become a name search`() {
        for (invalid in listOf("12", "461009", "123456789", "12345678901", "123456789012345", "12345678901234567890123456789012")) {
            assertNull(foodLookupQuery(invalid, "ru"))
        }
        for (valid in listOf("12345678", "123456789012", "1234567890123", "01234567890123")) {
            assertTrue(foodLookupQuery(valid, "ru")!!.barcode)
        }
        assertTrue(foodLookupQuery("кефир 2.5%", "ru")?.barcode == false)
        assertTrue(prefersRussianFoodMarket("кефир"))
        assertFalse(prefersRussianFoodMarket("Nutella"))
    }

    @Test fun `stale positive snapshots remain bounded and negative data never survives freshness`() {
        val cache = FoodLookupCache<String, List<Int>>(maxEntries = 2, positiveTtlMs = 100L, negativeTtlMs = 20L, stalePositiveTtlMs = 500L)
        cache.put("x", listOf(1), false, 0L)
        cache.put("empty", emptyList(), true, 0L)
        assertEquals(emptyList(), cache.get("empty", 19L))
        assertNull(cache.get("empty", 20L))
        assertNull(cache.get("x", 100L))
        assertEquals(listOf(listOf(1)), cache.positiveValues(599L))
        assertTrue(cache.positiveValues(600L).isEmpty())
    }

    @Test fun `network failure backoff escalates independently of request quota and resets on success`() {
        val gate = FoodLookupBackoff()
        assertEquals(0L, gate.waitMillis(100L))
        assertEquals(5_000L, gate.failed(100L))
        assertEquals(1L, gate.waitMillis(5_099L))
        assertEquals(0L, gate.waitMillis(5_100L))
        assertEquals(10_000L, gate.failed(5_100L))
        assertEquals(20_000L, gate.failed(15_100L))
        assertEquals(40_000L, gate.failed(35_100L))
        assertEquals(60_000L, gate.failed(75_100L))
        gate.succeeded()
        assertEquals(0L, gate.waitMillis(75_101L))
        assertEquals(5_000L, gate.failed(75_101L))
    }

    @Test fun `retry-after handles seconds and HTTP date`() {
        assertEquals(2_000L, foodRetryAfterMillis("2", 0))
        assertEquals(0L, foodRetryAfterMillis("0", 0))
        assertEquals(30_000L, foodRetryAfterMillis(null, 0))
        assertEquals(30_000L, foodRetryAfterMillis("bogus", 0))
        val wall = java.time.Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()
        assertEquals(5_000L, foodRetryAfterMillis("Tue, 22 Dec 2026 12:00:05 GMT", wall))
        assertEquals(0L, foodRetryAfterMillis("Tue, 22 Dec 2026 11:59:55 GMT", wall))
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

    @Test fun `search quota allows rapid clicks until actual official limit and reports precise wait`() {
        val search = FoodLookupRequestWindow(maximum = 10)
        repeat(10) { assertEquals(0L, search.reserve(it * 100L - 1_000L)) }
        assertEquals(59_000L, search.reserve(0L))
        assertEquals(1L, search.reserve(58_999L))
        assertEquals(0L, search.reserve(59_000L))
        search.coolDown(59_000L, 30_000L)
        assertEquals(1L, search.reserve(88_999L))
        assertEquals(0L, search.reserve(89_000L))
    }

    @Test fun `barcode quota independent of text search and rolling denied waits consume no requests`() {
        val text = FoodLookupRequestWindow(maximum = 10)
        val barcode = FoodLookupRequestWindow(maximum = 15)
        repeat(10) { assertEquals(0L, text.reserve(100L)) }
        repeat(5) { assertEquals(60_000L, text.reserve(100L)) }
        repeat(15) { assertEquals(0L, barcode.reserve(100L)) }
        assertEquals(1L, barcode.reserve(60_099L))
        repeat(10) { assertEquals(0L, text.reserve(60_100L)) }
        repeat(15) { assertEquals(0L, barcode.reserve(60_100L)) }
    }

    @Test
    fun bundledReferenceMatchesRussianFilletAndKeepsPreparationDistinct() {
        val reference = bundledReferenceFoods("ru")
        assertEquals(196, reference.size)
        assertEquals(196, bundledReferenceFoods("en").size)
        val rows = mergeFoodCatalogs("Курица филе", "ru", searchReferenceFoods(reference, "Курица филе"))
        assertTrue(rows.isNotEmpty())
        assertEquals("Куриная грудка (сырая)", rows.first().name)
        assertEquals(110.0, rows.first().kcal)
        assertEquals(23.0, rows.first().protein)
        assertTrue(rows.any { it.name.contains("на гриле") && it.preparation == FoodPreparation.COOKED })
        assertTrue(searchReferenceFoods(reference, "филе грудки").any { it.sourceId == "vistienos-krutinele" })
        assertTrue(searchReferenceFoods(reference, "грудка куриная").any { it.sourceId == "vistienos-krutinele" })
        assertTrue(searchReferenceFoods(reference, "4610093675007").isEmpty())
        assertNull(exactRecipeReference(reference, "Курица филе")) // ambiguous cooking state: never auto-confirm
        assertTrue(rows.all { it.barcode == null && it.brand == null })
    }

    @Test
    fun fullTextSearchKeepsRussianDecimalAndIngredientWords() {
        val percent = requireNotNull(foodFullTextQuery("кефир 2.5%", "ru"))
        assertTrue(percent.modernSearch)
        assertTrue(percent.url.contains("q=%D0%BA%D0%B5%D1%84%D0%B8%D1%80+2%2C5%25"))
        assertEquals(foodFullTextQuery("филе курица", "ru"), foodFullTextQuery("курица филе", "ru"))
        assertTrue(requireNotNull(foodFullTextQuery("4610093675007", "ru")).barcode)
    }
}
