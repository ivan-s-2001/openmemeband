package club.touchtech.openmemeband.health

internal const val MAX_WATER_ML = 20_000

/** Exact update or rejection, no silent rounding, clipping or negative daily total. */
internal fun waterTotalAfterChange(current: Int, delta: Int): Int? {
    if (current !in 0..MAX_WATER_ML || delta == 0) return null
    val total = current.toLong() + delta
    return total.takeIf { it in 0L..MAX_WATER_ML.toLong() }?.toInt()
}
