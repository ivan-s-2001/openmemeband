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
    fun autoSearchAvoidsShortPartialBarcodeDuplicateAndCachedRequests() {
        assertTrue(shouldAutoFoodLookup("кефир", false, null, false))
        assertFalse(shouldAutoFoodLookup("ке", false, null, false))
        assertFalse(shouldAutoFoodLookup("461009", false, null, false))
        assertFalse(shouldAutoFoodLookup("кефир", true, null, false))
        assertFalse(shouldAutoFoodLookup("кефир", false, "кефир", false))
        assertFalse(shouldAutoFoodLookup("кефир", false, null, true))
    }
}
