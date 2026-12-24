package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.FatEstimateInputs
import club.touchtech.openmemeband.health.MeasurementSource
import club.touchtech.openmemeband.protocol.household.LegacyScaleFatEstimator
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
        assertTrue(bodyChartConnected(BodyMetric.WEIGHT, points[0], points[1]))
        assertTrue(bodyChartConnected(BodyMetric.WEIGHT, points[1], points[2]))
        assertFalse(bodyChartConnected(BodyMetric.WEIGHT, points[1], points[1]))
        assertEquals(7f / 39f, points[1].x, .001f)
    }

    @Test
    fun modelThresholdsYieldOnlySeparateEstimatePoints() {
        fun observation(timestamp: Long, weight: Double, resistance: Double, height: Int): BodyMeasurement {
            val input = LegacyScaleFatEstimator.Input(weight, resistance, height, 35, 2)
            val estimate = requireNotNull(LegacyScaleFatEstimator.estimate(input))
            return BodyMeasurement(timestamp, weight, estimate.fatPercent, resistance, MeasurementSource.BLE,
                fatEstimate = FatEstimateInputs(LegacyScaleFatEstimator.ALGORITHM_ID, height, 35, 2))
        }
        val water = bodyMetricPoints(listOf(observation(1L, 50.0, 459.0, 155), observation(2L, 50.0, 460.0, 155)), BodyMetric.WATER_PERCENT)
        assertEquals(49.00735294, water.first().value, 1e-8)
        assertEquals(50.99794266, water.last().value, 1e-8)
        assertFalse(bodyChartConnected(BodyMetric.WATER_PERCENT, water.first(), water.last()))
        val readings = listOf(observation(1L, 60.0, 366.0, 150), observation(2L, 60.0, 367.0, 150))
        val bone = bodyMetricPoints(readings, BodyMetric.BONE_MASS)
        assertEquals(2.300268692, bone.first().value, 1e-8)
        assertEquals(2.099917948, bone.last().value, 1e-8)
        assertFalse(bodyChartConnected(BodyMetric.BONE_MASS, bone.first(), bone.last()))
        val softLean = bodyMetricPoints(readings, BodyMetric.SOFT_LEAN_MASS)
        assertEquals(35.870431308, softLean.first().value, 1e-8)
        assertEquals(36.063982052, softLean.last().value, 1e-8)
        assertFalse(bodyChartConnected(BodyMetric.SOFT_LEAN_MASS, softLean.first(), softLean.last()))
        assertEquals(listOf(BodyMetric.WEIGHT, BodyMetric.FAT_PERCENT, BodyMetric.FAT_MASS, BodyMetric.FAT_FREE_MASS),
            BodyMetric.entries.filter(::bodyChartShowsChange))
    }
}
