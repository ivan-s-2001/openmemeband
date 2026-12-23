package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.MealCopyLine
import club.touchtech.openmemeband.health.MealCopySlot
import club.touchtech.openmemeband.health.canCopyMeal
import club.touchtech.openmemeband.health.detachedDiaryCopy
import club.touchtech.openmemeband.health.uncopiedMealLines
import club.touchtech.openmemeband.health.validateMealCopy
import club.touchtech.openmemeband.health.validateMealCopySource
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MealCopyTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val source = MealCopySlot(today.minusDays(1), Meal.BREAKFAST)
    private val target = MealCopySlot(today, Meal.LUNCH)
    private val facts = FoodFacts(Nutrients(150.0, 5.0, 3.0, 22.0))
    private fun entry(id: Long, grams: Double = 60.0): FoodEntry =
        FoodEntry(id, source.day, source.meal, 4L, "Каша", facts, grams, brand = "Село")

    @Test fun eitherDirectionAndSameDayDifferentMealButNotSameSlotOrFuture() {
        assertTrue(canCopyMeal(source, target, today))
        assertTrue(canCopyMeal(target, source, today))
        assertTrue(canCopyMeal(target, MealCopySlot(today, Meal.DINNER), today))
        assertFalse(canCopyMeal(source, source, today))
        assertFalse(canCopyMeal(source, target.copy(day = today.plusDays(1)), today))
        assertFalse(canCopyMeal(source.copy(day = today.plusDays(1)), target, today))
    }

    @Test fun checkedLinesKeepOriginalFactsAndIndependentEditableQuantity() {
        val entries = listOf(entry(1), entry(2), entry(3))
        val lines = initialSharedMealLines(entries).map {
            when (it.index) {
                1 -> it.copy(grams = "12,5")
                2 -> it.copy(selected = false)
                else -> it
            }
        }
        val selection = selectedMealCopyLines(entries, lines)!!
        assertEquals(listOf(1L, 2L), selection.map { it.original.id })
        assertEquals(12.5, selection.last().grams, 0.0)
        assertEquals(60.0, selection.last().original.grams, 0.0)
        assertEquals(facts, selection.last().original.facts)
        validateMealCopy(source, target, today, selection)
        validateMealCopySource(selection, entries)
        assertNull(selectedMealCopyLines(entries, lines.map { it.copy(grams = "0") }))
        assertNull(selectedMealCopyLines(entries, lines.map { it.copy(selected = false) }))
    }

    @Test fun exactExistingPortionsSkippedButIntentionalRepeatedSourcePortionsRetainMultiplicity() {
        val copies = listOf(MealCopyLine(entry(1), 60.0), MealCopyLine(entry(2), 60.0), MealCopyLine(entry(3), 85.0))
        val existing = detachedDiaryCopy(entry(9), target.day, target.meal).copy(id = 9)
        assertEquals(listOf(2L, 3L), uncopiedMealLines(copies, listOf(existing)).map { it.original.id })
        assertEquals(copies, uncopiedMealLines(copies, emptyList()))
        // A second copy of the same selection skips all matching portions.
        val eventual = copies.map { detachedDiaryCopy(it.original, target.day, target.meal, it.grams) }
        assertTrue(uncopiedMealLines(copies, eventual).isEmpty())
    }

    @Test fun distinguishDifferentAmountsAndNutritionAndBrands() {
        val chosen = MealCopyLine(entry(1), 75.0)
        val matching = detachedDiaryCopy(entry(8), target.day, target.meal, 75.0)
        val other = listOf(matching.copy(grams = 70.0), matching.copy(brand = "Другой бренд"),
            matching.copy(facts = FoodFacts(Nutrients(151.0, 5.0, 3.0, 22.0))))
        assertEquals(listOf(chosen), uncopiedMealLines(listOf(chosen), other))
        assertTrue(uncopiedMealLines(listOf(chosen), listOf(matching.copy(productId = null, name = "КАША"))).isEmpty())
    }

    @Test fun staleSourceOrDuplicateIdsFailEntireTransactionGuard() {
        val e = entry(1)
        val selection = listOf(MealCopyLine(e, 75.0))
        for (invalid in listOf(emptyList(), listOf(e.copy(grams = 80.0)), listOf(e.copy(meal = Meal.DINNER)))) {
            assertTrue(runCatching { validateMealCopySource(selection, invalid) }.isFailure)
        }
        assertTrue(runCatching { validateMealCopy(source, target, today, selection + selection) }.isFailure)
        assertTrue(runCatching { validateMealCopy(source, source, today, selection) }.isFailure)
        assertTrue(runCatching { validateMealCopy(source, target, today, listOf(MealCopyLine(e.copy(day = today), 75.0))) }.isFailure)
    }

    @Test fun copiedPreparedOrFamilyDishIsDetachedFromAnyReceiptAndInventory() {
        val e = entry(1).copy(batchId = 42, catalogSource = "family_local", catalogSourceId = "receipt-id")
        val copied = detachedDiaryCopy(e, target.day, target.meal, 40.0)
        assertNull(copied.batchId)
        assertNull(copied.productId)
        assertNull(copied.catalogSource)
        assertNull(copied.catalogSourceId)
        assertEquals(e.facts, copied.facts)
        assertEquals(40.0, copied.grams, 0.0)
        assertEquals(60.0, e.grams, 0.0)
        assertEquals(42L, e.batchId)
        assertTrue(uncopiedMealLines(listOf(MealCopyLine(e, 40.0)), listOf(copied)).isEmpty())
    }
}
