package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedMealSelectionTest {
    private val date = LocalDate.of(2026, 12, 22)
    private val facts = FoodFacts(Nutrients(100.0, 10.0, 4.0, 6.0))
    private fun entry(id: Long, grams: Double) = FoodEntry(id, date, Meal.BREAKFAST, 4, "Творог", facts, grams, 7,
        brand = "Бренд", catalogSource = "family_local", catalogSourceId = "remote")
    private val portions = listOf(entry(1, 100.0), entry(2, 100.0), entry(3, 250.0))

    @Test fun duplicatedItemNamesAreIndependentIndexedRows() {
        val lines = initialSharedMealLines(portions)
        assertEquals(listOf(0, 1, 2), lines.map { it.index })
        val selected = selectedSharedMeal(portions, lines.map {
            when (it.index) {
                0 -> it.copy(selected = false)
                1 -> it.copy(grams = "75,5")
                else -> it.copy(grams = "200")
            }
        })!!
        assertEquals(2, selected.size)
        assertEquals(listOf(75.5, 200.0), selected.map { it.grams })
        val total = sharedMealTotal(selected)
        assertEquals(275.5, total.kcal, 0.000001)
        assertEquals(27.55, total.protein, 0.000001)
        assertEquals(11.02, total.fat, 0.000001)
        assertEquals(16.53, total.carbs, 0.000001)
        assertEquals(listOf(100.0, 100.0, 250.0), portions.map { it.grams })
    }

    @Test fun invalidSelectedWeightRejectsWholeCopyButUnselectedInvalidWeightDoesNot() {
        val lines = initialSharedMealLines(portions)
        for (invalid in listOf("", "0", "-1", "NaN", "Infinity", "100001", "xyz")) {
            assertNull(selectedSharedMeal(portions, lines.map { if (it.index == 1) it.copy(grams = invalid) else it }))
        }
        assertEquals(2, selectedSharedMeal(portions, lines.map { if (it.index == 1) it.copy(selected = false, grams = "") else it })!!.size)
        assertNull(selectedSharedMeal(portions, lines.map { it.copy(selected = false) }))
    }

    @Test fun selectedSnapshotsNeverCarrySenderOrFamilyStockIdentifiers() {
        val copy = selectedSharedMeal(portions, initialSharedMealLines(portions))!!
        assertTrue(copy.all { it.id == 0L && it.productId == null && it.batchId == null && it.catalogSource == null && it.catalogSourceId == null })
        assertEquals(7L, portions[0].batchId)
        assertEquals(450.0, sharedMealTotal(copy).kcal, 0.000001)
    }

    @Test fun mismatchedIndicesCannotAccidentallyCopyWrongPortions() {
        val lines = initialSharedMealLines(portions)
        assertNull(selectedSharedMeal(portions, lines.reversed()))
        assertNull(selectedSharedMeal(portions, lines.take(1)))
        assertNull(selectedSharedMeal(portions, listOf(lines[0], lines[0], lines[2])))
    }
}
