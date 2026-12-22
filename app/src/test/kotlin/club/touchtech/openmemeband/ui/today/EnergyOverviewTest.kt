package club.touchtech.openmemeband.ui.today

import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.GoalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnergyOverviewTest {
    @Test fun targetsBelongToTheirOwnRing() {
        val overview = energyOverview(300, listOf(DailyGoal(GoalKind.CALORIES, 600)), 1800.0, 2400.0)
        assertEquals(300.0, overview.active.amount)
        assertEquals(1800.0, overview.food.amount)
        assertEquals(0.5f, overview.active.fraction)
        assertEquals(0.75f, overview.food.fraction)
    }

    @Test fun unrecordedAndUnsetGoalsAreNotZeroProgress() {
        val missing = energyOverview(null, DailyGoal.DEFAULTS, null, 2200.0)
        assertNull(missing.active.amount)
        assertNull(missing.active.fraction)
        assertNull(missing.food.amount)
        assertNull(missing.food.fraction)
        val unconfigured = energyOverview(420, emptyList(), 1600.0, null)
        assertEquals(420.0, unconfigured.active.amount)
        assertEquals(1600.0, unconfigured.food.amount)
        assertNull(unconfigured.active.fraction)
        assertNull(unconfigured.food.fraction)
    }

    @Test fun zeroRecordedIsRealAndOverTargetClampsOnlyArc() {
        val overview = energyOverview(0, DailyGoal.DEFAULTS, 2500.0, 2000.0)
        assertEquals(0.0, overview.active.amount)
        assertEquals(0f, overview.active.fraction)
        assertEquals(2500.0, overview.food.amount)
        assertEquals(1f, overview.food.fraction)
        assertNull(EnergyMeasure(100.0, 0.0).fraction)
    }

    @Test fun historyDoesNotUseCurrentGoalRetroactively() {
        assertEquals(2200, targetForDay(true, 2200, 1800))
        assertEquals(1800, targetForDay(false, 2200, 1800))
        assertNull(targetForDay(false, 2200, null))
    }

    @Test fun missingRingObservationIsNotAnActualZero() {
        val missing = GoalInputs.EMPTY
        assertNull(missing.observedGoal(GoalKind.STEPS, false))
        assertNull(missing.observedGoal(GoalKind.SLEEP, false))
        assertNull(missing.observedGoal(GoalKind.WORKOUT, false))
        assertEquals(0.0, missing.observedGoal(GoalKind.WORKOUT, true))
        assertEquals(0.0, missing.copy(steps = 0).observedGoal(GoalKind.STEPS, true))
        assertEquals(1.5, missing.copy(distanceM = 1500).observedGoal(GoalKind.DISTANCE, true))
    }
}
