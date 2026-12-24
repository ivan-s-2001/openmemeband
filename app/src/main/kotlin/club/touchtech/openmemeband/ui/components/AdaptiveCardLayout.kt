package club.touchtech.openmemeband.ui.components

/** Pixel or dp inputs must be in the same unit. An arrow-sized trailing affordance stays inline. */
internal fun shouldStackListAction(width: Float, leadingExtent: Float, trailingExtent: Float,
    minimumLabel: Float, inlineAffordance: Float): Boolean =
    trailingExtent > inlineAffordance && width - leadingExtent - trailingExtent < minimumLabel

/** Choose number of equal columns from actual available content width, not device category. */
internal fun adaptiveCardColumns(widthDp: Float, minCellDp: Float, fontScale: Float, gapDp: Float, maximum: Int): Int {
    val minimum = minCellDp * fontScale.coerceAtLeast(1f)
    return (maximum.coerceAtLeast(1) downTo 1).firstOrNull { count ->
        count * minimum + (count - 1) * gapDp <= widthDp
    } ?: 1
}

/** Keep all seven days tappable. On phones use two balanced rows, not a squeezed last day. */
internal fun repeatDayColumns(availableDp: Float, cellDp: Float = 48f): Int = when {
    availableDp >= 7 * cellDp + 6 * 4 -> 7
    availableDp >= 4 * cellDp + 3 * 4 -> 4
    else -> ((availableDp + 4) / (cellDp + 4)).toInt().coerceIn(1, 3)
}
