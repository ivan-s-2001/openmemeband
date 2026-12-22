package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.features.selectedGoalRings
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileAssessmentTest {
    @Test
    fun bmiReferencesAreAdultOnlyAndExcludeUpperBoundary() {
        assertNull(adultWeightReference(200, 80.0, 19, null))
        assertEquals(BmiRangePosition.BELOW, adultWeightReference(200, 73.9, 20, null)?.position)
        assertEquals(BmiRangePosition.WITHIN, adultWeightReference(200, 74.0, 20, null)?.position)
        assertEquals(BmiRangePosition.WITHIN, adultWeightReference(200, 99.9, 20, null)?.position)
        assertEquals(BmiRangePosition.ABOVE, adultWeightReference(200, 100.0, 20, null)?.position)
    }

    @Test
    fun bmiRangeAndWeightDeviationUseActualHeightAndWeight() {
        val above = requireNotNull(adultWeightReference(180, 90.0, 30, null))
        assertEquals(27.7777778, above.bmi, .000001)
        assertEquals(59.94, above.minKg, .000001)
        assertEquals(81.0, above.upperExclusiveKg, .000001)
        assertEquals(9.0, above.distanceKg, .000001)
        assertEquals(4.0, requireNotNull(adultWeightReference(200, 70.0, 30, null)).distanceKg, .000001)
        assertEquals(0.0, requireNotNull(adultWeightReference(180, 75.0, 30, null)).distanceKg, .000001)
    }

    @Test
    fun milestoneOnlyAboveRangeAndWhenLossChosen() {
        assertEquals(95.0, requireNotNull(adultWeightReference(180, 100.0, 30, BodyGoalDirection.LOSE)).firstMilestoneKg!!, .000001)
        assertNull(requireNotNull(adultWeightReference(180, 100.0, 30, BodyGoalDirection.MAINTAIN)).firstMilestoneKg)
        assertNull(requireNotNull(adultWeightReference(180, 75.0, 30, BodyGoalDirection.LOSE)).firstMilestoneKg)
    }

    @Test
    fun invalidOrMissingProfileCannotProduceWeightReference() {
        assertNull(adultWeightReference(null, 80.0, 40, null))
        assertNull(adultWeightReference(180, Double.NaN, 40, null))
        assertNull(adultWeightReference(400, 80.0, 40, null))
        assertNull(adultWeightReference(180, 600.0, 40, null))
        assertNull(adultWeightReference(180, 80.0, null, null))
        assertNull(ageYears(LocalDate.of(2028, 1, 1), LocalDate.of(2026, 12, 22)))
        assertEquals(18, ageYears(LocalDate.of(2007, 12, 23), LocalDate.of(2026, 12, 22)))
    }

    @Test
    fun activityAdultCutoffAndOlderAdultGuidanceDifferFromBmi() {
        assertNull(adultActivityReference(17))
        assertEquals(AdultActivityReference.ADULT, adultActivityReference(18))
        assertEquals(AdultActivityReference.ADULT, adultActivityReference(64))
        assertEquals(AdultActivityReference.OLDER_ADULT, adultActivityReference(65))
        assertNull(adultActivityReference(null))
    }

    @Test
    fun stepBaselineExcludesUnknownDaysButIncludesRecordedZero() {
        val baseline = recentStepBaseline(listOf(4_000, null, 0, 6_000, null, 2_000, null))
        assertEquals(4, baseline.recordedDays)
        assertEquals(3_000, baseline.mean)
        assertEquals(3_500, baseline.gradualGoal)
        assertEquals(StepBaseline(2, null), recentStepBaseline(listOf(null, 1_000, null, null, 5_000, null, null)))
        assertNull(recentStepBaseline(List(7) { null }).gradualGoal)
    }

    @Test
    fun optionalStepGoalIsCappedAndNeverForcesAnIncrease() {
        assertEquals(7000, recentStepBaseline(List(7) { 6800 }).gradualGoal)
        assertNull(recentStepBaseline(List(7) { 7000 }).gradualGoal)
        assertNull(recentStepBaseline(List(7) { 8000 }).gradualGoal)
        assertNull(recentStepBaseline(List(7) { 0 }).gradualGoal)
    }

    @Test
    fun applyingStepsRequiresAValidDistinctSuggestion() {
        val history = recentStepBaseline(List(7) { 4000 })
        assertEquals(4500, suggestedStepTarget(history, 8000))
        assertNull(suggestedStepTarget(history, 4500))
        assertNull(suggestedStepTarget(null, 8000))
        assertNull(suggestedStepTarget(recentStepBaseline(List(7) { 100 }), 8000))
        assertNull(suggestedStepTarget(recentStepBaseline(List(7) { 8000 }), 8000))
    }

    @Test
    fun ringSelectionUsesLatestCanonicalTargetsAndPreservesOrder() {
        val targets = mapOf(GoalKind.STEPS to 4500, GoalKind.CALORIES to 475, GoalKind.SLEEP to 7, GoalKind.WORKOUT to 2)
        assertEquals(listOf(DailyGoal(GoalKind.SLEEP, 7), DailyGoal(GoalKind.STEPS, 4500), DailyGoal(GoalKind.CALORIES, 475)),
            selectedGoalRings(listOf(GoalKind.SLEEP, GoalKind.STEPS, GoalKind.SLEEP, GoalKind.CALORIES, GoalKind.WORKOUT), targets))
        assertEquals(2, targets[GoalKind.WORKOUT])
        assertEquals(listOf(DailyGoal(GoalKind.STEPS, 8000)), selectedGoalRings(listOf(GoalKind.STEPS), emptyMap()))
    }
}
