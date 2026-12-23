package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

internal enum class BodyRange(val days: Long?) { MONTH(30), QUARTER(90), YEAR(365), ALL(null) }

internal enum class BodyMetric {
    WEIGHT, FAT_MASS, FAT_PERCENT;

    fun value(reading: BodyMeasurement): Double? = when (this) {
        WEIGHT -> reading.weightKg
        FAT_MASS -> reading.fatMassKg
        FAT_PERCENT -> reading.bodyFatPercent
    }
}

/** Rolling calendar-day windows ending on the last recorded date, not fabricated daily samples. */
internal fun bodyReadingsInRange(readings: List<BodyMeasurement>, range: BodyRange, zone: ZoneId,
    now: Long = Instant.now().epochSecond): List<BodyMeasurement> {
    val sorted = readings.filter { it.timestamp <= now }.sortedBy { it.timestamp }
    val last = sorted.lastOrNull() ?: return emptyList()
    val start = range.days?.let { days ->
        Instant.ofEpochSecond(last.timestamp).atZone(zone).toLocalDate()
            .minusDays(days - 1).atStartOfDay(zone).toEpochSecond()
    }
    return if (start == null) sorted else sorted.filter { it.timestamp >= start }
}

internal data class BodyMetricPoint(val reading: BodyMeasurement, val value: Double, val x: Float)

/** Distinct observations keep actual time coordinates, including coincident readings. */
internal fun bodyMetricPoints(readings: List<BodyMeasurement>, metric: BodyMetric): List<BodyMetricPoint> {
    val actual = readings.sortedBy { it.timestamp }.mapNotNull { r -> metric.value(r)?.let { r to it } }
    val start = actual.firstOrNull()?.first?.timestamp ?: return emptyList()
    val end = actual.last().first.timestamp
    return actual.map { (reading, value) ->
        val fraction = if (start == end) 0.5f else ((reading.timestamp - start).toDouble() / (end - start)).toFloat()
        BodyMetricPoint(reading, value, fraction)
    }
}

internal fun nearestBodyPoint(points: List<BodyMetricPoint>, fraction: Float): Int =
    points.indices.minByOrNull { abs(points[it].x - fraction) } ?: 0
