package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyChartAxisTest {
    @Test
    fun readableDomainIncludesValuesAndNormalizesTicks() {
        val axis = bodyChartAxis(listOf(98.3, 100.2), BodyMetric.WEIGHT)!!
        assertTrue(axis.bottom < 98.3 && axis.top > 100.2)
        assertEquals(0f, axis.y(axis.top), .001f)
        assertEquals(.5f, axis.y(axis.ticks[1]), .001f)
        assertEquals(1f, axis.y(axis.bottom), .001f)
        assertTrue(bodyChartAxis(listOf(100.0), BodyMetric.FAT_PERCENT)!!.top == 100.0)
    }

    @Test
    fun irregularDatesAreConnectedAtTheirActualPositions() {
        val day = 86400L
        val points = bodyMetricPoints(listOf(BodyMeasurement(day, 100.0), BodyMeasurement(day * 8, 99.0),
            BodyMeasurement(day * 40, 98.0)), BodyMetric.WEIGHT)
        assertTrue(bodyChartConnected(points[0], points[1]))
        assertTrue(bodyChartConnected(points[1], points[2]))
        assertFalse(bodyChartConnected(points[1], points[1]))
        assertEquals(7f / 39f, points[1].x, .001f)
    }
}
