package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyMetricSeriesTest {
    private val zone = ZoneId.of("Europe/Moscow")

    private fun reading(date: LocalDate, weight: Double, fat: Double? = null) =
        BodyMeasurement(date.atStartOfDay(zone).toEpochSecond(), weight, fat)

    @Test
    fun rollingRangeUsesActualCalendarDaysAndDoesNotInventValues() {
        val newest = LocalDate.of(2026, 12, 22)
        val now = newest.atStartOfDay(zone).toEpochSecond()
        val readings = listOf(reading(newest, 90.0), reading(newest.minusDays(29), 91.0), reading(newest.minusDays(30), 92.0), reading(newest.minusDays(200), 100.0))
        assertEquals(listOf(91.0, 90.0), bodyReadingsInRange(readings, BodyRange.MONTH, zone, now).map { it.weightKg })
        assertEquals(3, bodyReadingsInRange(readings, BodyRange.QUARTER, zone, now).size)
        assertEquals(4, bodyReadingsInRange(readings, BodyRange.ALL, zone, now).size)
        assertTrue(bodyReadingsInRange(emptyList(), BodyRange.YEAR, zone).isEmpty())
    }

    @Test
    fun futureRecordsNeverShiftTheChartRange() {
        val today = LocalDate.of(2026, 12, 22)
        val now = today.atStartOfDay(zone).toEpochSecond()
        val rows = listOf(reading(today, 100.0), reading(today.plusDays(400), 70.0), reading(today.minusDays(2), 101.0))
        assertEquals(listOf(101.0, 100.0), bodyReadingsInRange(rows, BodyRange.MONTH, zone, now).map { it.weightKg })
        assertEquals(2, bodyReadingsInRange(rows, BodyRange.ALL, zone, now).size)
    }

    @Test
    fun chartUsesElapsedTimeRatherThanEvenlySpacedRecords() {
        val start = LocalDate.of(2026, 11, 1)
        val readings = listOf(reading(start, 100.0), reading(start.plusDays(2), 99.0), reading(start.plusDays(20), 95.0))
        val points = bodyMetricPoints(readings, BodyMetric.WEIGHT)
        assertEquals(0f, points[0].x, 0.0001f)
        assertEquals(0.1f, points[1].x, 0.0001f)
        assertEquals(1f, points[2].x, 0.0001f)
        assertEquals(1, nearestBodyPoint(points, 0.2f))
        assertEquals(2, nearestBodyPoint(points, 0.9f))
    }

    @Test
    fun missingBodyFatIsNeverZeroFilledAndFatWeightUsesActualReading() {
        val start = LocalDate.of(2026, 11, 1)
        val readings = listOf(reading(start, 100.0, 30.0), reading(start.plusDays(4), 98.0), reading(start.plusDays(10), 95.0, 25.0))
        assertEquals(listOf(30.0, 23.75), bodyMetricPoints(readings, BodyMetric.FAT_MASS).map { it.value })
        assertEquals(listOf(30.0, 25.0), bodyMetricPoints(readings, BodyMetric.FAT_PERCENT).map { it.value })
        assertEquals(3, bodyMetricPoints(readings, BodyMetric.WEIGHT).size)
    }

    @Test
    fun extraMetricsDoNotInventValuesForManualReadings() {
        val first = BodyMeasurement(1, 80.0, 25.0)
        val second = BodyMeasurement(2, 78.0)
        assertEquals(listOf(60.0), bodyMetricPoints(listOf(first, second), BodyMetric.FAT_FREE_MASS).map { it.value })
        assertEquals(emptyList<BodyMetricPoint>(), bodyMetricPoints(listOf(first, second), BodyMetric.WATER_PERCENT))
        assertEquals(emptyList<BodyMetricPoint>(), bodyMetricPoints(listOf(first, second), BodyMetric.BONE_MASS))
        assertEquals(emptyList<BodyMetricPoint>(), bodyMetricPoints(listOf(first, second), BodyMetric.SOFT_LEAN_MASS))
    }

    @Test
    fun simultaneousReadingsShareTimePositionWithoutInventingChronology() {
        val day = LocalDate.of(2026, 12, 22)
        val readings = listOf(reading(day, 100.0), reading(day, 99.5))
        assertEquals(listOf(0.5f, 0.5f), bodyMetricPoints(readings, BodyMetric.WEIGHT).map { it.x })
    }
}
