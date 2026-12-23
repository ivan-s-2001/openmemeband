package club.touchtech.openmemeband.health

internal const val MAX_WATER_ML = 20_000

/** Exact update or rejection, no silent rounding, clipping or negative daily total. */
internal fun waterTotalAfterChange(current: Int, delta: Int): Int? {
    if (current !in 0..MAX_WATER_ML || delta == 0) return null
    val total = current.toLong() + delta
    return total.takeIf { it in 0L..MAX_WATER_ML.toLong() }?.toInt()
}

/** Absolute correction with an optimistic check against the amount the user actually edited. */
internal fun waterTotalAfterCorrection(current: Int, expected: Int, total: Int): Int? =
    total.takeIf { current == expected && current in 0..MAX_WATER_ML && it in 0..MAX_WATER_ML && it != current }
