package club.touchtech.openmemeband.protocol.nutrition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NutritionStrategyTest {
    @Test
    fun eachAdultStrategyPreservesEnergyAndRespectsAmDr() {
        val profile = NutritionProfileInput(30, NutritionReferenceSex.MALE, 180, 95.0)
        var kcal: Double? = null
        for (strategy in NutritionMacroStrategy.entries) {
            assertEquals(100, strategy.proteinPercent + strategy.fatPercent + strategy.carbsPercent)
            assertTrue(strategy.proteinPercent in 10..35)
            assertTrue(strategy.fatPercent in 20..35)
            assertTrue(strategy.carbsPercent in 45..65)
            val targets = NutritionSettings(NutritionGoalMode.ESTIMATED, NutritionTargets(waterMl = 2000), strategy)
                .estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.MAINTAIN)!!
            val total = targets.kcal!!
            kcal?.let { assertEquals(it, total, 1e-8) }
            kcal = total
            assertEquals(total, targets.protein!! * 4 + targets.fat!! * 9 + targets.carbs!! * 4, 1e-8)
            assertEquals(strategy.proteinPercent.toDouble(), targets.protein * 4 * 100 / total, 1e-8)
            assertEquals(strategy.fatPercent.toDouble(), targets.fat * 9 * 100 / total, 1e-8)
            assertEquals(strategy.carbsPercent.toDouble(), targets.carbs * 4 * 100 / total, 1e-8)
            assertEquals(2000, targets.waterMl)
        }
    }

    @Test
    fun manualTargetsAndLegacyStrategyArePreservedWithoutStaleAutoFallback() {
        val manual = NutritionTargets(2100.0, 105.0, 70.0, 250.0, 1800)
        val config = NutritionSettings(NutritionGoalMode.MANUAL, manual, NutritionMacroStrategy.PROTEIN_EMPHASIS)
        assertEquals(manual, config.effective(null, null, null))
        assertEquals(NutritionTargets(waterMl = 1800), config.copy(mode = NutritionGoalMode.ESTIMATED).effective(null, null, null))
        assertEquals(NutritionMacroStrategy.BALANCED, NutritionMacroStrategy.fromStored(null))
        assertEquals(NutritionMacroStrategy.BALANCED, NutritionMacroStrategy.fromStored("UNKNOWN"))
        assertEquals(NutritionMacroStrategy.PROTEIN_EMPHASIS, NutritionMacroStrategy.fromStored("PROTEIN_EMPHASIS"))
        assertEquals(manual, config.copy(mode = NutritionGoalMode.ESTIMATED).manual)
    }

    @Test
    fun weightLossEstimateIsGuardedAndReducesWhenApproachingSelectedTarget() {
        val settings = NutritionSettings(NutritionGoalMode.ESTIMATED)
        val profile = NutritionProfileInput(40, NutritionReferenceSex.MALE, 180, 90.0)
        val maintenance = settings.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.MAINTAIN)!!.kcal!!
        val near = settings.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE, .5, 89.9)!!.kcal!!
        assertEquals(maintenance - 110, near, 1e-8)
        assertNull(settings.estimate(profile.copy(weightKg = 55.0), NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE, .5))
        assertNull(settings.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE, .5, 55.0))
        assertNull(settings.estimate(profile.copy(ageYears = 19), NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE, .5, 85.0))
    }
}
