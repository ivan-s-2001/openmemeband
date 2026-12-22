package club.touchtech.openmemeband.features

import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightGoalProgressTest {
    private val now = 1760000000L
    private val day = 86400L
    private val zone = ZoneOffset.UTC

    private fun loss(start: Long = now - 42 * day, target: Double = 90.0, pace: Double? = .5) =
        HealthLifestyleGoals().reviseWeightGoal(BodyGoalDirection.LOSE, target, pace, start, WeightGoalBaseline(100.0, start))

    private fun progress(goal: HealthLifestyleGoals, readings: List<BodyMeasurement>, adult: Boolean = true) =
        weightGoalProgress(goal, readings, now, zone, adult)

    @Test fun baselineOnlyChangesWhenTargetOrDirectionIsRevised() {
        val original = loss().copy(workoutsPerWeek = 3, weightMotivationEnabled = false)
        val editedPace = original.reviseWeightGoal(BodyGoalDirection.LOSE, 90.0, .3, now, WeightGoalBaseline(96.0, now))
        assertEquals(original.weightGoalStartedAt, editedPace.weightGoalStartedAt)
        assertEquals(100.0, editedPace.weightGoalBaselineKg!!, .0001)
        val revised = original.reviseWeightGoal(BodyGoalDirection.LOSE, 85.0, .3, now, WeightGoalBaseline(96.0, now))
        assertEquals(now, revised.weightGoalStartedAt)
        assertEquals(96.0, revised.weightGoalBaselineKg!!, .0001)
        assertEquals(3, revised.workoutsPerWeek)
        assertFalse(revised.weightMotivationEnabled)
        assertNull(revised.reviseWeightGoal(null, null, null, now, null).weightGoalBaselineKg)
        assertNull(revised.reviseWeightGoal(BodyGoalDirection.GAIN, 104.0, .5, now, WeightGoalBaseline(96.0, now - 30 * day)).weightGoalBaselineKg)
    }

    @Test fun persistedGoalKeepsNewFieldsAndLegacyGoalsDoNotInventDates() {
        val goal = loss().copy(weightMotivationEnabled = false)
        assertEquals(goal, HealthLifestyleGoals.decode(HealthLifestyleGoals.encode(goal)))
        val legacy = HealthLifestyleGoals.decode("LOSE|80|0.5|LIGHT|3")
        assertNull(legacy.weightGoalStartedAt)
        assertNull(legacy.weightGoalBaselineKg)
        assertTrue(legacy.weightMotivationEnabled)
        assertNull(progress(legacy, listOf(BodyMeasurement(now, 90.0))).progress)
    }

    @Test fun firstActualMeasurementIsBaselineWhenNoWeightWasKnownAtCreation() {
        val start = now - 20 * day
        val goal = HealthLifestyleGoals().reviseWeightGoal(BodyGoalDirection.LOSE, 90.0, null, start, null)
        assertNull(progress(goal, listOf(BodyMeasurement(start - day, 100.0))).baseline)
        val data = progress(goal, listOf(BodyMeasurement(start - day, 100.0), BodyMeasurement(start + day, 98.0), BodyMeasurement(now, 96.0)))
        assertEquals(98.0, data.baseline!!.kg, .0001)
        assertEquals(.25, data.progress!!, .0001)
        assertEquals(6.0, data.remainingKg!!, .0001)
    }

    @Test fun measuredForecastRequiresLongConsistentSeriesAndHandlesGain() {
        val readings = (0..5).map { BodyMeasurement(now - (5 - it) * 7 * day, 100.0 - it * .5) }
        val moving = progress(loss(), readings)
        assertEquals(ForecastSource.TREND, moving.forecast!!.source)
        assertTrue(moving.forecast.minWeeks <= moving.forecast.maxWeeks)
        assertEquals(6, moving.distinctDays)
        val goal = HealthLifestyleGoals().reviseWeightGoal(BodyGoalDirection.GAIN, 75.0, .4, now - 42 * day, WeightGoalBaseline(70.0, now - 42 * day))
        val gain = progress(goal, (0..5).map { BodyMeasurement(now - (5 - it) * 7 * day, 70.0 + it * .4) })
        assertEquals(ForecastSource.TREND, gain.forecast!!.source)
        assertTrue(gain.progress!! > .2)
        assertNull(progress(loss(), readings, adult = false).forecast)
    }

    @Test fun stalledOppositeAndTooRapidSeriesNeverPromiseDate() {
        val flat = (0..5).map { BodyMeasurement(now - (5 - it) * 7 * day, 100.0) }
        val reverse = flat.mapIndexed { i, reading -> reading.copy(weightKg = reading.weightKg + i * .5) }
        val tooFast = flat.mapIndexed { i, reading -> reading.copy(weightKg = reading.weightKg - i * 1.8) }
        assertNull(progress(loss(), flat).forecast)
        assertNull(progress(loss(), reverse).forecast)
        assertNull(progress(loss(target = 80.0), tooFast).forecast)
        assertNull(progress(loss(), flat.map { it.copy(timestamp = it.timestamp - 25 * day) }).forecast)
    }

    @Test fun planEstimateIsClearlySeparateAndDuplicatesDoNotPretendToBeDays() {
        val reading = BodyMeasurement(now, 100.0)
        val result = progress(loss(), listOf(reading, reading.copy(timestamp = now - 10)))
        assertEquals(1, result.distinctDays)
        assertEquals(ForecastSource.PLAN, result.forecast!!.source)
        assertNull(progress(loss(pace = null), listOf(reading)).forecast)
        assertNull(progress(loss(), listOf(reading), adult = false).forecast)
    }

    @Test fun progressClampsAndEncouragementDoesNotShameSetbacks() {
        assertEquals(0.0, progress(loss(), listOf(BodyMeasurement(now, 102.0))).progress!!, .0001)
        val reached = progress(loss(), listOf(BodyMeasurement(now, 89.0)))
        assertEquals(1.0, reached.progress!!, .0001)
        assertEquals(WeightEncouragement.REACHED, reached.encouragement)
        assertNull(reached.forecast)
        val near = progress(loss(), listOf(BodyMeasurement(now, 92.0)))
        assertEquals(WeightEncouragement.NEAR, near.encouragement)
        assertNotNull(near.nextMilestoneKg)
    }

    @Test fun ageHeightAndGoalDirectionGuardAgainstInappropriateTargets() {
        val empty = HealthLifestyleGoals()
        assertFalse(weightTargetAllowed(BodyGoalDirection.LOSE, 65.0, 17, 180, 90.0, empty))
        assertFalse(weightTargetAllowed(BodyGoalDirection.LOSE, 50.0, 30, 180, 90.0, empty))
        assertFalse(weightTargetAllowed(BodyGoalDirection.GAIN, 70.0, 30, 180, 90.0, empty))
        assertTrue(weightTargetAllowed(BodyGoalDirection.LOSE, 80.0, 30, 180, 90.0, empty))
        assertTrue(weightTargetAllowed(BodyGoalDirection.MAINTAIN, null, 17, 160, 50.0, empty))
    }
}
