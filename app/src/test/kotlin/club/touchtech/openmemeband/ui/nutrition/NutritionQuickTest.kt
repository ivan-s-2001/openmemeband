package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.canTransferDiaryEntry
import club.touchtech.openmemeband.health.detachedDiaryCopy
import club.touchtech.openmemeband.health.measureGrams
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

class NutritionQuickTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val yesterday = today.minusDays(1)
    private val facts = FoodFacts(Nutrients(110.0, 12.0, 4.0, 6.0))
    private fun entry(id: Long, grams: Double = 60.0) =
        FoodEntry(id, yesterday, Meal.DINNER, 2, "Творог", facts, grams, brand = "Село")

    @Test fun noUnknownServingOrDensityGuess() {
        val unknown = ProductPreferences()
        assertEquals(listOf(PortionMeasure.GRAMS), unknown.measures)
        for (measure in PortionMeasure.entries.filter { it != PortionMeasure.GRAMS }) {
            assertNull(measureGrams(2.0, measure, unknown))
        }
        assertEquals(2.0, measureGrams(2.0, PortionMeasure.GRAMS, unknown))
    }

    @Test fun confirmedPackPieceServingAndDensityConvertOnlyRealMass() {
        val preferences = ProductPreferences(true, 180.0, 58.0, 350.0, 1.04)
        assertEquals(listOf(PortionMeasure.GRAMS, PortionMeasure.SERVING, PortionMeasure.PIECE, PortionMeasure.PACKAGE, PortionMeasure.ML), preferences.measures)
        assertEquals(175.0, measureGrams(.5, PortionMeasure.PACKAGE, preferences))
        assertEquals(116.0, measureGrams(2.0, PortionMeasure.PIECE, preferences))
        assertEquals(90.0, measureGrams(.5, PortionMeasure.SERVING, preferences))
        assertEquals(208.0, measureGrams(200.0, PortionMeasure.ML, preferences)!!, 1e-8)
        val changed = preferences.withMeasure(PortionMeasure.PACKAGE, null)
        assertTrue(changed.favorite)
        assertNull(changed.packageGrams)
        assertEquals(58.0, changed.pieceGrams)
    }

    @Test fun cupsGlassesSpoonsAndCustomUnitsAreProductSpecificAndOptional() {
        val first = ProductPreferences(cupGrams = 180.0, glassGrams = 230.0, tablespoonGrams = 14.0, teaspoonGrams = 4.5)
            .withCustom("Половник", 75.0)
        val second = ProductPreferences(cupGrams = 95.0)
        assertEquals(360.0, measureGrams(2.0, PortionMeasure.CUP, first))
        assertEquals(190.0, measureGrams(2.0, PortionMeasure.CUP, second))
        assertEquals(115.0, measureGrams(.5, PortionMeasure.GLASS, first))
        assertEquals(28.0, measureGrams(2.0, PortionMeasure.TABLESPOON, first))
        assertEquals(9.0, measureGrams(2.0, PortionMeasure.TEASPOON, first))
        assertEquals(75.0, measureGrams(1.0, PortionMeasure.CUSTOM, first))
        assertNull(measureGrams(1.0, PortionMeasure.CUSTOM, second))
        assertNull(first.withMeasure(PortionMeasure.CUSTOM, null).customName)
        assertNull(first.withMeasure(PortionMeasure.CUP, null).cupGrams)
        assertTrue(runCatching { ProductPreferences(customName = "Половник") }.isFailure)
        assertTrue(runCatching { ProductPreferences(customName = "", customGrams = 10.0) }.isFailure)
    }

    @Test fun mergingImportedMeasuresNeverOverwritesLocalWeightOrFavorite() {
        val local = ProductPreferences(favorite = true, cupGrams = 180.0).withCustom("Мерка", 30.0)
        val remote = ProductPreferences(cupGrams = 95.0, glassGrams = 230.0).withCustom("Половник", 75.0)
        val merged = local.mergeMissing(remote)
        assertTrue(merged.favorite)
        assertEquals(180.0, merged.cupGrams)
        assertEquals(230.0, merged.glassGrams)
        assertEquals("Мерка", merged.customName)
        assertEquals(30.0, merged.customGrams)
    }

    @Test fun invalidMassCannotBeSaved() {
        val pref = ProductPreferences(packageGrams = 350.0)
        for (value in listOf(null, 0.0, -1.0, 1e12, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(measureGrams(value, PortionMeasure.PACKAGE, pref))
        }
        for (invalid in listOf(0.0, -1.0, 1000001.0, Double.NaN)) {
            assertTrue(runCatching { ProductPreferences(pieceGrams = invalid) }.isFailure)
        }
    }

    @Test fun repeatSelectionRetainsSourceEntryIdentityUntilAtomicCopy() {
        val originals = listOf(entry(5), entry(6), entry(7))
        val lines = initialSharedMealLines(originals)
        val selected = selectedRepeatedEntries(originals, lines.map {
            when (it.index) {
                0 -> it.copy(selected = false)
                1 -> it.copy(grams = "12,5")
                else -> it.copy(grams = "100")
            }
        })!!
        assertEquals(listOf(6L, 7L), selected.map { it.id })
        assertEquals(listOf(12.5, 100.0), selected.map { it.grams })
        assertEquals(listOf(60.0, 60.0, 60.0), originals.map { it.grams })
        val detached = selected.map { detachedDiaryCopy(it, today, Meal.BREAKFAST) }
        assertTrue(detached.all { it.id == 0L && it.productId == 2L && it.day == today && it.meal == Meal.BREAKFAST })
        assertEquals(123.75, sharedMealTotal(detached).kcal, 1e-8)
    }

    @Test fun invalidOrEmptySelectionCannotPartiallyCopy() {
        val originals = listOf(entry(5), entry(6))
        val lines = initialSharedMealLines(originals)
        assertNull(selectedRepeatedEntries(originals, lines.map { it.copy(selected = false) }))
        assertNull(selectedRepeatedEntries(originals, listOf(lines[0], lines[1].copy(grams = "0"))))
        assertNull(selectedRepeatedEntries(originals, lines.reversed()))
        assertNull(selectedRepeatedEntries(listOf(entry(5), entry(5)), lines))
        assertNull(selectedRepeatedEntries(listOf(entry(0), entry(6)), lines))
    }

    @Test fun historyCopyNeverDuplicatesBatchOrFamilyReceipt() {
        val batch = entry(4).copy(batchId = 78, catalogSource = "family_local", catalogSourceId = "receipt-id")
        val duplicate = detachedDiaryCopy(batch, today, Meal.LUNCH, 25.0)
        assertNull(duplicate.batchId)
        assertNull(duplicate.productId)
        assertNull(duplicate.catalogSource)
        assertNull(duplicate.catalogSourceId)
        assertEquals(facts, duplicate.facts)
        assertEquals(27.5, duplicate.nutrients.kcal, 1e-8)
        assertEquals(78L, batch.batchId)
        assertEquals("receipt-id", batch.catalogSourceId)
    }

    @Test fun transferDisallowsSameSlotAndFutureButAllowsCorrection() {
        val e = entry(43)
        assertFalse(canTransferDiaryEntry(e, e.day, e.meal, today))
        assertFalse(canTransferDiaryEntry(e, today.plusDays(1), Meal.BREAKFAST, today))
        assertFalse(canTransferDiaryEntry(e.copy(id = 0), today, Meal.BREAKFAST, today))
        assertTrue(canTransferDiaryEntry(e, today, e.meal, today))
        assertTrue(canTransferDiaryEntry(e, e.day, Meal.BREAKFAST, today))
    }
}
