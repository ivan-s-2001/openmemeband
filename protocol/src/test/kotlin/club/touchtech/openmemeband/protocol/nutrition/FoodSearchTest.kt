package club.touchtech.openmemeband.protocol.nutrition

import java.net.URI
import java.net.URLDecoder
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoodSearchTest {
    private val facts = FoodFacts(Nutrients(110.0, 7.0, 5.0, 9.0))
    private fun product(id: Long, name: String, brand: String? = null, code: String? = null) =
        FoodProduct(id, name, facts, code, brand = brand)
    private fun draft(item: FoodProduct) = CatalogFoodDraft(
        item.name, item.barcode, item.brand, facts.per100.kcal, facts.per100.protein, facts.per100.fat, facts.per100.carbs, false,
    )

    @Test
    fun exactNameThenPrefixInteriorAndCorrections() {
        val exact = product(1, "Молоко")
        val prefix = product(2, "Молоко пастеризованное")
        val brand = product(3, "Напиток", "Молоко")
        val part = product(4, "Кисломолоко")
        val typo = product(5, "Малако")
        val unrelated = product(6, "Чай")
        val result = rankSavedCatalogMatches(listOf(unrelated, typo, part, brand, prefix, exact), "молоко")
        assertEquals(listOf(exact, prefix, brand, part), result)
        assertTrue(catalogMatchPriority("малако", "молоко", null, null) == 0) // two edits in six letters not guessed
        assertTrue(catalogMatchPriority("локо", "молоко", null, null) > 0)
    }

    @Test
    fun insertionDeletionSubstitutionAndAdjacentSwapRussianAndEnglish() {
        for (misspelling in listOf("молокко", "молко", "малоко", "молкоо")) {
            assertTrue(catalogMatchPriority(misspelling, "Молоко", null, null) > 0, misspelling)
        }
        for (misspelling in listOf("nuttela", "nutela", "nutalla", "nutlela")) {
            assertTrue(catalogMatchPriority(misspelling, "Nutella", null, null) > 0, misspelling)
        }
        assertTrue(catalogMatchPriority("прстоквашно", "Простоквашино", null, null) > 0)
        assertTrue(catalogMatchPriority("nestle", "Шоколад", "Nestlé", null) > 0)
        assertEquals(catalogMatchPriority("йогурт", "Йогурт", null, null), catalogMatchPriority("и\u0306огурт", "Йогурт", null, null))
    }

    @Test
    fun everyWordAndExactNumericVariantAreRequired() {
        val exact = product(1, "Творог 5%", "Простоквашино")
        val anotherFat = exact.copy(id = 2L, name = "Творог 50%")
        val anotherName = exact.copy(id = 3L, name = "Молоко 5%")
        val anotherBrand = exact.copy(id = 4L, brand = "Савушкин")
        val products = listOf(anotherFat, anotherName, anotherBrand, exact)
        assertEquals(listOf(exact), rankSavedCatalogMatches(products, "твроог простоквашено 5 %"))
        assertEquals(listOf(anotherBrand, exact), rankSavedCatalogMatches(products, "творог 5"))
        assertTrue(rankSavedCatalogMatches(products, "творог 2,5%").isEmpty())
        assertEquals(exact, rankSavedCatalogMatches(listOf(anotherFat, exact), "творог 5,0%").single())
        assertTrue(rankSavedCatalogMatches(products, "творог 1e1%").isEmpty())
    }

    @Test
    fun shortQueriesPrefixOnlyAndCodesNeverFuzzy() {
        val rice = product(1, "Рис", code = "4610093675007")
        val candy = product(2, "Ирис", code = "4610093675008")
        val cheese = product(3, "Сыр")
        val rows = listOf(candy, rice, cheese)
        assertEquals(listOf(rice), rankSavedCatalogMatches(rows, "р"))
        assertEquals(listOf(rice), rankSavedCatalogMatches(rows, "ри"))
        assertEquals(listOf(rice), rankSavedCatalogMatches(rows, "рис"))
        assertEquals(listOf(cheese), rankSavedCatalogMatches(rows, "сры"))
        assertTrue(rankSavedCatalogMatches(rows, "сор").isEmpty())
        assertEquals(listOf(rice), rankSavedCatalogMatches(rows, "04610093675007"))
        assertTrue(rankSavedCatalogMatches(rows, "4610093675009").isEmpty())
        assertEquals(listOf(candy, rice), rankSavedCatalogMatches(rows, "46100"))
        assertNull(foodLookupQuery("ри", "ru"))
        assertNull(foodFuzzyTextQuery("ри", "ru"))
        assertNull(foodFuzzyTextQuery("4610093675007", "ru"))
    }

    @Test
    fun localAndProviderUseSameRankAndUnrelatedHitsAreDiscarded() {
        val exact = product(1, "Кефир")
        val corrected = product(2, "Кефр")
        val unrelated = product(3, "Чай")
        val saved = rankSavedCatalogMatches(listOf(unrelated, exact, corrected), "кефр")
        val merged = mergeFoodCatalogs("кефр", "ru", listOf(unrelated, exact, corrected).map(::draft))
        assertEquals(saved.map { it.name }, merged.map { it.name })
        assertEquals(listOf("Кефр", "Кефир"), merged.map { it.name })
        assertEquals(listOf("Кефир"), searchReferenceFoods(listOf(draft(unrelated), draft(exact)), "кеифр").map { it.name })
    }

    @Test
    fun queryFallbackIsGeneratedWithBoundedLuceneAndNumericTermsRemainLiteral() {
        val fallback = assertNotNull(foodFuzzyTextQuery("кефр 2,5%", "ru"))
        val query = URI(fallback.url).rawQuery.split('&').associate {
            val (key, value) = it.split('=', limit = 2)
            key to URLDecoder.decode(value, "UTF-8")
        }.getValue("q")
        assertEquals("(кефр OR кефр* OR кефр~1) AND 2,5%", query)
        assertTrue(fallback.modernSearch)
        assertFalse(fallback.barcode)
        assertNull(foodFuzzyTextQuery("one two three four five six seven", "en"))
        assertNull(foodFuzzyTextQuery("200", "en"))
        val literal = assertNotNull(foodFuzzyTextQuery("brand:* AND NOT (milk)", "en")).url
        assertFalse(literal.contains("brand%3A"))
        assertFalse(literal.contains("brand%3A%2A"))
    }

    @Test
    fun boundedEditDistanceAgreesWithUnboundedReferenceIncludingTranspositions() {
        fun reference(a: String, b: String): Int {
            val d = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) d[i][0] = i
            for (j in 0..b.length) d[0][j] = j
            for (i in 1..a.length) for (j in 1..b.length) {
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1])
                    d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
            }
            return d[a.length][b.length]
        }
        val rng = Random(23)
        fun word() = (1..rng.nextInt(0, 14)).map { "abcдё"[rng.nextInt(5)] }.joinToString("")
        repeat(2_000) {
            val a = word(); val b = word()
            for (limit in 0..2) assertEquals(reference(a, b).coerceAtMost(limit + 1), boundedFoodEditDistance(a, b, limit), "$a / $b / $limit")
        }
    }
}
