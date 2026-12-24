package club.touchtech.openmemeband.ui.measurements

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

internal data class BodyChartAxis(val bottom: Double, val top: Double) {
    val ticks: List<Double> get() = listOf(top, (top + bottom) / 2.0, bottom)
    fun y(value: Double): Float = (1.0 - (value - bottom) / (top - bottom)).coerceIn(0.0, 1.0).toFloat()
}

/** Include the actual value range with readable, nonzero domain and natural rounding. */
internal fun bodyChartAxis(values: List<Double>, metric: BodyMetric): BodyChartAxis? {
    val actual = values.filter { it.isFinite() }
    if (actual.isEmpty()) return null
    val lo = actual.min()
    val hi = actual.max()
    val pad = maxOf(.5, (hi - lo) * .10)
    val raw = (hi - lo + 2 * pad) / 2.0
    val magnitude = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 5.0, 10.0).first { it * magnitude >= raw } * magnitude
    val bottom = maxOf(0.0, floor((lo - pad) / step) * step)
    val ceiling = ceil((hi + pad) / step) * step
    val top = if (metric.percent) minOf(100.0, ceiling) else ceiling
    return BodyChartAxis(bottom, top)
}

/** These legacy-derived outputs have artificial discontinuities in their source formula.
 * Do not interpret successive model outputs as a measured physiological change. */
internal fun bodyChartShowsChange(metric: BodyMetric): Boolean = !metric.requiresLegacy

/** Connect observations at real time coordinates only when comparison is appropriate. */
internal fun bodyChartConnected(metric: BodyMetric, a: BodyMetricPoint, b: BodyMetricPoint): Boolean =
    bodyChartShowsChange(metric) && b.reading.timestamp > a.reading.timestamp
