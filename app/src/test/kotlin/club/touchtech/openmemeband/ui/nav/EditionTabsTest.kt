package club.touchtech.openmemeband.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EditionTabsTest {
    @Test fun standaloneHasNutritionWeightManualTrainingProfile() {
        assertEquals(listOf(Tab.NUTRITION, Tab.TRENDS, Tab.WORKOUTS, Tab.PROFILE), editionTabs(true))
        assertFalse(Tab.DEVICES in editionTabs(true))
    }

    @Test fun fullAppRetainsOriginalFiveTabsAndOrder() {
        assertEquals(listOf(Tab.TODAY, Tab.TRENDS, Tab.WORKOUTS, Tab.NUTRITION, Tab.DEVICES), editionTabs(false))
        assertFalse(Tab.PROFILE in editionTabs(false))
    }

    @Test fun navigationUsesOnlyTabsVisibleInEachEdition() {
        assertEquals(Tab.PROFILE, editionTab(Tab.DEVICES, true))
        assertEquals(Tab.NUTRITION, editionTab(Tab.TODAY, true))
        assertEquals(Tab.PROFILE, editionTab(Tab.PROFILE, true))
        assertEquals(Tab.TRENDS, editionTab(Tab.TRENDS, true))
        assertEquals(Tab.WORKOUTS, editionTab(Tab.WORKOUTS, true))
        assertEquals(Tab.DEVICES, editionTab(Tab.DEVICES, false))
        assertEquals(Tab.TODAY, editionTab(Tab.PROFILE, false))
    }
}
