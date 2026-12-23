package club.touchtech.openmemeband.protocol.nutrition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogPortionMassTest {
    private fun draft(vararg fields: Pair<String, Any?>): CatalogFoodDraft =
        foodLookupDraft(mapOf("product_name" to "Продукт", *fields), emptyMap(), emptyList(), "ru")!!

    @Test fun explicitLabelGramsAndKilograms() {
        val a = draft("quantity" to "0,35 кг", "serving_size" to "30 г")
        assertEquals(350.0, a.packageGrams)
        assertEquals(30.0, a.servingGrams)
        val b = draft("product_quantity" to 350, "product_quantity_unit" to "g", "quantity" to "350 g",
            "serving_quantity" to "40", "serving_quantity_unit" to "g")
        assertEquals(350.0, b.packageGrams)
        assertEquals(40.0, b.servingGrams)
    }

    @Test fun ambiguousMassVolumeAndConflictsAreNotGuessed() {
        for (text in listOf("2 x 150 г", "500 мл", "12 шт", "300–400 г", "100 г + 50 г", "0 г", "100001 г")) {
            assertNull(draft("quantity" to text).packageGrams, text)
        }
        assertNull(draft("product_quantity" to 500, "product_quantity_unit" to "ml", "quantity" to "500 g").packageGrams)
        assertNull(draft("product_quantity" to 200, "product_quantity_unit" to "g", "quantity" to "300 g").packageGrams)
        assertNull(draft("product_quantity" to 200).packageGrams)
        assertNull(draft().servingGrams)
    }
}
