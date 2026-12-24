package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

internal enum class BodyRange(val days: Long?) { MONTH(30), QUARTER(90), YEAR(365), ALL(null) }

internal enum class BodyMetric(val percent: Boolean = false, val requiresLegacy: Boolean = false) {
    WEIGHT, FAT_PERCENT(percent = true), FAT_MASS, FAT_FREE_MASS,
    WATER_PERCENT(percent = true, requiresLegacy = true), BONE_MASS(requiresLegacy = true), SOFT_LEAN_MASS(requiresLegacy = true);

    fun value(reading: BodyMeasurement): Double? = when (this) {
        WEIGHT -> reading.weightKg
        FAT_PERCENT -> reading.bodyFatPercent
        FAT_MASS -> reading.fatMassKg
        FAT_FREE_MASS -> compositionMasses(reading)?.fatFreeKg
        WATER_PERCENT -> legacyComposition(reading)?.waterPercent
        BONE_MASS -> legacyComposition(reading)?.boneMassKg
        SOFT_LEAN_MASS -> legacyComposition(reading)?.softLeanMassKg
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

/** Sorted coordinates; ties (including coincident times) choose the first, as before. */
internal fun nearestBodyPoint(points: List<BodyMetricPoint>, fraction: Float): Int {
    if (points.isEmpty()) return 0
    var low = 0
    var high = points.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (points[mid].x < fraction) low = mid + 1 else high = mid
    }
    val right = low.coerceAtMost(points.lastIndex)
    val left = (low - 1).coerceAtLeast(0)
    val chosen = if (abs(points[left].x - fraction) <= abs(points[right].x - fraction)) left else right
    // Find first coincident coordinate without a linear walk.
    low = 0
    high = chosen
    while (low < high) {
        val mid = (low + high) ushr 1
        if (points[mid].x < points[chosen].x) low = mid + 1 else high = mid
    }
    return low
}

/** Render a bounded subset of actual observations. Each time bucket retains first, last,
 * minimum and maximum. */
internal data class BodyChartSnapshot(val points: List<BodyMetricPoint>, val count: Int, val failed: Boolean = false)

internal class BodyChartCollector(private val metric: BodyMetric, private val first: Long, private val last: Long,
    bucketCount: Int = 128) {
    private data class Pick(val sequence: Int, val point: BodyMetricPoint)
    private data class Bucket(var newest: Pick? = null, var oldest: Pick? = null, var low: Pick? = null, var high: Pick? = null)
    private val buckets = Array(bucketCount.coerceIn(1, 256)) { Bucket() }
    private var count = 0
    private val small = ArrayList<Pick>()

    /** Feed newest to oldest, matching the database's stable timestamp/id cursor order. */
    fun accept(reading: BodyMeasurement) {
        val value = metric.value(reading) ?: return
        val ts = reading.timestamp
        if (ts !in first..last) return
        val x = if (first == last) .5f else ((ts - first).toDouble() / (last - first)).toFloat()
        val bucket = buckets[(x * buckets.size).toInt().coerceIn(0, buckets.lastIndex)]
        val item = Pick(count++, BodyMetricPoint(reading, value, x))
        if (count <= buckets.size * 4) small.add(item)
        else if (small.isNotEmpty()) small.clear()
        if (bucket.newest == null) bucket.newest = item
        bucket.oldest = item
        if (bucket.low?.point?.value?.let { value < it } != false) bucket.low = item
        if (bucket.high?.point?.value?.let { value > it } != false) bucket.high = item
    }

    fun finish(): BodyChartSnapshot = BodyChartSnapshot(
        if (small.isNotEmpty()) small.asReversed().map { it.point } else
            buckets.flatMap { listOfNotNull(it.oldest, it.low, it.high, it.newest) }
                .distinctBy { it.sequence }.sortedByDescending { it.sequence }.map { it.point }, count,
    )
}
