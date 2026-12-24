package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionPickerLogicTest {
    @Test
    fun typingSearchesAllUnlessRecentWasExplicitlyChosen() {
        assertTrue(recentScopeAfterQuery(true, true, false, ""))
        assertFalse(recentScopeAfterQuery(true, true, false, "кефир"))
        assertTrue(recentScopeAfterQuery(true, true, true, "кефир"))
        assertFalse(recentScopeAfterQuery(false, false, false, ""))
    }

    @Test
    fun explicitSearchDoesNotRestartSamePendingOrCoolingDownTerm() {
        assertTrue(canSubmitFoodLookup("кефир", true, false, null, 0))
        assertTrue(canSubmitFoodLookup("4610093675007", true, false, null, 0))
        assertFalse(canSubmitFoodLookup("461009", true, false, null, 0))
        assertFalse(canSubmitFoodLookup("4610093675", true, false, null, 0))
        assertFalse(canSubmitFoodLookup("к", true, false, null, 0))
        assertFalse(canSubmitFoodLookup("ке", true, false, null, 0))
        assertTrue(canSubmitFoodLookup("кеф", true, false, null, 0))
        assertFalse(canSubmitFoodLookup("кефир", false, false, null, 0))
        assertFalse(canSubmitFoodLookup("кефир", true, true, "кефир", 0))
        assertFalse(canSubmitFoodLookup("кефир", true, false, "кефир", 5))
        assertTrue(canSubmitFoodLookup("кефир", true, false, "кефир", 0))
        assertTrue(canSubmitFoodLookup("гречка", true, true, "кефир", 0))
    }

    @Test
    fun retryCountdownRoundsUpWithoutNegativeOrOverflow() {
        org.junit.Assert.assertEquals(0, foodRetrySeconds(null))
        org.junit.Assert.assertEquals(0, foodRetrySeconds(-1))
        org.junit.Assert.assertEquals(1, foodRetrySeconds(1))
        org.junit.Assert.assertEquals(2, foodRetrySeconds(1_001))
        org.junit.Assert.assertEquals(Int.MAX_VALUE, foodRetrySeconds(Long.MAX_VALUE))
    }

    @Test
    fun mergedRowsKeepSavedBarcodeIdentityAndPriority() {
        val facts = FoodFacts(Nutrients(110.0, 7.0, 5.0, 9.0))
        val exact = FoodProduct(1, "Молоко", facts, "4610093675007")
        val prefix = FoodProduct(2, "Молоко пастеризованное", facts)
        val remote = CatalogFoodDraft("Молоко", "04610093675007", null, 110.0, 7.0, 5.0, 9.0, false)
        val rows = foodPickerRows("молоко", listOf(prefix, exact), listOf(prefix, exact), listOf(remote), false)
        assertEquals(listOf(exact, prefix), rows.map { it.saved })
        assertEquals(remote, rows.first().draft)
        assertEquals(2, rows.map { it.key }.distinct().size)
        assertEquals(listOf(prefix, exact), foodPickerRows("молоко", listOf(prefix, exact), listOf(prefix, exact), emptyList(), true).map { it.saved })
    }

    @Test(expected = java.util.concurrent.CancellationException::class)
    fun supersededPickerMergeStopsBeforeProcessingRemainingResults() {
        val draft = CatalogFoodDraft("Молоко", "4610093675007", null, 110.0, 7.0, 5.0, 9.0, false)
        foodPickerRows("молоко", emptyList(), emptyList(), List(30) { draft }, false) {
            throw java.util.concurrent.CancellationException()
        }
    }
}
