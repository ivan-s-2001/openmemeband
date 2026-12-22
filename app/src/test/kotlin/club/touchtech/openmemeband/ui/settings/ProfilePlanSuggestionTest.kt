package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.protocol.nutrition.NutritionProfileInput
import club.touchtech.openmemeband.protocol.nutrition.NutritionReferenceSex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfilePlanSuggestionTest {
    @Test
    fun milestoneOnlyAboveAdultReference() {
        val profile = NutritionProfileInput(30, NutritionReferenceSex.MALE, 180, 100.0)
        assertEquals(95.0, firstLossTarget(profile))
        assertNull(firstLossTarget(profile.copy(weightKg = 75.0)))
        assertNull(firstLossTarget(profile.copy(ageYears = 19)))
        assertNull(firstLossTarget(null))
    }

    @Test
    fun defaultRateIsConservativeAndCannotExceedDistanceToTarget() {
        val profile = NutritionProfileInput(30, NutritionReferenceSex.MALE, 180, 100.0)
        assertEquals(.5, suggestedLossPace(profile, LifestyleActivityLevel.ACTIVE, 95.0))
        assertEquals(.2, suggestedLossPace(profile, LifestyleActivityLevel.ACTIVE, 99.8))
        assertNull(suggestedLossPace(profile, null, 95.0))
        assertNull(suggestedLossPace(profile, LifestyleActivityLevel.LIGHT, 101.0))
        assertNull(suggestedLossPace(profile, LifestyleActivityLevel.LIGHT, 50.0))
    }

    @Test
    fun lowerEnergyEstimateProducesSlowerRateRatherThanInvalidCalories() {
        val profile = NutritionProfileInput(75, NutritionReferenceSex.FEMALE, 150, 58.0)
        assertEquals(.2, suggestedLossPace(profile, LifestyleActivityLevel.SEDENTARY, 55.0))
    }
}
