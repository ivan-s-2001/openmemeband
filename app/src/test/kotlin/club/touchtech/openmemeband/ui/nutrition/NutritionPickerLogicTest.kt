package club.touchtech.openmemeband.ui.nutrition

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
}
