package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogSnapshotTest {
    @Test
    fun brandAndInternalProvenanceTravelWithTheOriginalDiarySnapshot() {
        val product = FoodProduct(
            id = 1, name = "Кефир", facts = FoodFacts(Nutrients(52.0, 3.0, 2.5, 4.0)),
            barcode = "4601234567890", brand = "Марка", catalogSource = "OPEN_FOOD_FACTS", catalogSourceId = "4601234567890",
        )
        val entry = product.entry(LocalDate.of(2026, 12, 22), Meal.BREAKFAST, 200.0)
        val edited = product.copy(name = "Другой кефир", brand = "Новая марка", catalogSource = null, catalogSourceId = null)
        assertEquals("Кефир", entry.name)
        assertEquals("Марка", entry.brand)
        assertEquals("OPEN_FOOD_FACTS", entry.catalogSource)
        assertEquals("4601234567890", entry.catalogSourceId)
        assertEquals(104.0, entry.nutrients.kcal)
        assertNull(edited.catalogSource)
    }
}
