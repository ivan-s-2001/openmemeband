package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import kotlin.math.abs
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyChartCollectorTest {
    @Test fun hundredThousandReadingsPreserveExtremaAndEndpoints() {
        val n = 100_000
        val start = 1_790_000_000L
        val last = start + (n - 1) * 60L
        val collector = BodyChartCollector(BodyMetric.WEIGHT, start, last)
        val rows = List(n) { i ->
            BodyMeasurement(start + i * 60L, when (i) {
                12345 -> 55.0
                45678 -> 190.0
                else -> 90.0 + (i % 5) * .1
            })
        }
        val elapsed = measureTimeMillis { rows.asReversed().forEach(collector::accept) }
        val snapshot = collector.finish()
        assertEquals(n, snapshot.count)
        assertTrue(snapshot.points.size <= 512)
        assertEquals(start, snapshot.points.first().reading.timestamp)
        assertEquals(last, snapshot.points.last().reading.timestamp)
        assertEquals(55.0, snapshot.points.minOf { it.value }, .001)
        assertEquals(190.0, snapshot.points.maxOf { it.value }, .001)
        val scrub = measureTimeMillis {
            for (i in 0..10000) {
                val x = i / 10000f
                val expected = snapshot.points.indices.minBy { abs(snapshot.points[it].x - x) }
                assertEquals(expected, nearestBodyPoint(snapshot.points, x))
            }
        }
        println("100000 points -> ${snapshot.points.size}, stream ${elapsed}ms, 10001 scrubs incl linear oracle ${scrub}ms")
    }

    @Test fun missingFatAndSameTimestampAreNotInterpolated() {
        val collector = BodyChartCollector(BodyMetric.FAT_PERCENT, 100L, 100L)
        collector.accept(BodyMeasurement(100L, 100.0, 25.0))
        collector.accept(BodyMeasurement(100L, 100.0))
        collector.accept(BodyMeasurement(100L, 100.0, 27.0))
        val snapshot = collector.finish()
        assertEquals(2, snapshot.count)
        assertEquals(listOf(.5f, .5f), snapshot.points.map { it.x })
        assertEquals(0, nearestBodyPoint(snapshot.points, .5f))
        assertEquals(0, nearestBodyPoint(snapshot.points, 1f))
    }
}
