package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.ForecastSource
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.weightGoalProgress
import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightGoalTrajectoryTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 22)
    private fun ts(day: LocalDate) = day.atStartOfDay().toEpochSecond(zone)
    private fun measurement(back: Long, kg: Double) = BodyMeasurement(ts(today.minusDays(back)), kg)
    private val now = ts(today) + 3600

    @Test
    fun planUsesActualDatesAndSeparateAnchor() {
        val goals = HealthLifestyleGoals(bodyDirection = BodyGoalDirection.LOSE, targetWeightKg = 90.0,
            paceKgPerWeek = .5, weightGoalStartedAt = ts(today.minusDays(14)))
        val readings = listOf(measurement(14, 100.0), measurement(1, 99.0))
        val progress = weightGoalProgress(goals, readings, now, zone, true)
        val chart = goalTrajectory(goals, readings, progress, now, zone)!!
        assertEquals(2, chart.points.size)
        assertEquals(today.minusDays(14), chart.first)
        val forecast = chart.projection!!
        assertEquals(ForecastSource.PLAN, forecast.source)
        assertEquals(today, forecast.anchor.date)
        assertTrue(forecast.earliest.isBefore(forecast.latest))
        assertTrue(chart.x(chart.points.last().date) < chart.x(forecast.earliest))
        assertTrue(chart.y(90.0) > chart.y(99.0))
    }

    @Test
    fun noFabricatedProjectionOrDatesWhenUnavailable() {
        val goals = HealthLifestyleGoals(bodyDirection = BodyGoalDirection.LOSE, targetWeightKg = 90.0,
            weightGoalStartedAt = ts(today))
        val readings = listOf(measurement(0, 100.0))
        val progress = weightGoalProgress(goals, readings, now, zone, true)
        val chart = goalTrajectory(goals, readings, progress, now, zone)!!
        assertNull(chart.projection)
        assertEquals(chart.first, chart.last)
        assertEquals(.5f, chart.x(today), .001f)
        assertNotNull(goalTrajectory(goals, readings, progress, now, zone))
        assertNull(goalTrajectory(goals.copy(targetWeightKg = null), readings, progress, now, zone))
    }
}
