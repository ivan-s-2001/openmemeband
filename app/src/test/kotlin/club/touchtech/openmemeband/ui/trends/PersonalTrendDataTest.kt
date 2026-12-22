package club.touchtech.openmemeband.ui.trends

import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalTrendDataTest {
    private val zone = ZoneId.of("UTC")
    private val first = LocalDate.of(2026, 12, 1)
    private fun ts(d: Long, hour: Long = 0) = first.plusDays(d).atStartOfDay(zone).toEpochSecond() + hour * 3600

    @Test fun irregularMeasurementsOnlyUseLatestPerObservedDay() {
        val records = listOf(BodyMeasurement(ts(0), 100.0), BodyMeasurement(ts(0, 3), 101.0),
            BodyMeasurement(ts(10), 98.0), BodyMeasurement(ts(34), 96.0))
        val days = dailyLatest(records, first, first.plusDays(29), zone) { it.timestamp }
        assertEquals(2, days.size)
        assertEquals(-3.0, weightChange(days)!!, 0.001)
        assertNull(weightChange(days.take(1)))
    }

    @Test fun waterOnlyUsesObservedDaysAndMatchedSavedTargets() {
        val water = PersonalTrendData(water = listOf(WaterTrendDay(first, 1000, 1000),
            WaterTrendDay(first.plusDays(2), 500, null), WaterTrendDay(first.plusDays(4), 0, 1500)))
        assertEquals(500, water.waterMean)
        assertEquals(2, water.waterGoalDays)
        assertEquals(1, water.waterGoalMet)
        assertTrue(water.hasData)
        assertNull(PersonalTrendData().waterMean)
        assertFalse(PersonalTrendData().hasData)
    }
}
