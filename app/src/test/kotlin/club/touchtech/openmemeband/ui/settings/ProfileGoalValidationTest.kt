package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileGoalValidationTest {
    @Test
    fun sharedGoalEditingPreservesOtherPreviouslyStoredFields() {
        val old = HealthLifestyleGoals(workoutsPerWeek = 3, workoutGoal = "strength", experience = "new", equipment = "none",
            bloodPressureEveryDays = 7, systolicTarget = 120, diastolicTarget = 80, targetFatMassKg = 20.0, targetFatPercent = 25.0)
        val new = parseBodyGoals(old, BodyGoalDirection.LOSE, LifestyleActivityLevel.LIGHT, "85,5", "0,25")
        assertEquals(old.copy(bodyDirection = BodyGoalDirection.LOSE, activityLevel = LifestyleActivityLevel.LIGHT,
            targetWeightKg = 85.5, paceKgPerWeek = .25), new)
    }

    @Test
    fun maintenanceDoesNotKeepUsingFormerWeightChangeValues() {
        val old = HealthLifestyleGoals(bodyDirection = BodyGoalDirection.LOSE, paceKgPerWeek = .5, targetWeightKg = 70.0)
        val new = parseBodyGoals(old, BodyGoalDirection.MAINTAIN, LifestyleActivityLevel.ACTIVE, "bad", "bad")
        assertEquals(old.copy(bodyDirection = BodyGoalDirection.MAINTAIN, activityLevel = LifestyleActivityLevel.ACTIVE,
            paceKgPerWeek = null, targetWeightKg = null), new)
    }

    @Test
    fun optionalAndInvalidEstimateInputsAreDistinct() {
        assertEquals(HealthLifestyleGoals(bodyDirection = BodyGoalDirection.LOSE),
            parseBodyGoals(HealthLifestyleGoals(), BodyGoalDirection.LOSE, null, "", ""))
        listOf("0", "999", "NaN", "Infinity", "invalid").forEach {
            assertNull(parseBodyGoals(HealthLifestyleGoals(), BodyGoalDirection.GAIN, null, it, "0.5"))
        }
        listOf("0", "1.01", "-1", "NaN").forEach {
            assertNull(parseBodyGoals(HealthLifestyleGoals(), BodyGoalDirection.LOSE, null, "85", it))
        }
    }

    @Test
    fun dailyTargetsValidateNewValuesWithoutDiscardingUnchangedSavedValues() {
        val steps = GoalKind.STEPS
        assertEquals(8000, parseActivityTarget("8000", 7500, steps.min..steps.max))
        assertEquals(800, parseActivityTarget("800", 800, steps.min..steps.max))
        assertNull(parseActivityTarget("800", 7500, steps.min..steps.max))
        assertNull(parseActivityTarget("", 7500, steps.min..steps.max))
        assertNull(parseActivityTarget("800.5", 7500, steps.min..steps.max))
    }
}
