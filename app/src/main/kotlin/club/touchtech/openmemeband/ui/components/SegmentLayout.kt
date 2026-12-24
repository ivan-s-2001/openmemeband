package club.touchtech.openmemeband.ui.components

/** Decided from measured label widths, not language or character count. */
internal enum class SegmentLayout { NATURAL, EQUAL, STACKED }

internal fun segmentLayout(availableDp: Float, widthsDp: List<Float>, forceEqual: Boolean, longestWordWidthsDp: List<Float> = emptyList()): SegmentLayout {
    if (widthsDp.isEmpty()) return SegmentLayout.NATURAL
    val usable = (availableDp - 8 - (widthsDp.size - 1) * 2).coerceAtLeast(0f)
    val equal = forceEqual || widthsDp.sum() + widthsDp.size * 36 > usable
    val perOption = usable / widthsDp.size
    return when {
        perOption < 64 || (equal && ((widthsDp.maxOrNull() ?: 0f) > (perOption - 16).coerceAtLeast(1f) * 1.65f ||
            (longestWordWidthsDp.maxOrNull() ?: 0f) > perOption - 16)) -> SegmentLayout.STACKED
        equal -> SegmentLayout.EQUAL
        else -> SegmentLayout.NATURAL
    }
}
