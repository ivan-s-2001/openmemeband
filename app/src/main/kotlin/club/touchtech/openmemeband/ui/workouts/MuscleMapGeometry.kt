package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.TrainingMuscle

/** Mapping from licensed diagrams to our stable broad-group attribution. */
internal fun anatomyFigure(sex: Int?): String = when (sex) {
    1 -> "male"
    2 -> "female"
    else -> "neutral"
}

internal fun anatomyMuscle(group: String): TrainingMuscle? = when (group) {
    "TRAPEZIUS", "RHOMBOIDS" -> TrainingMuscle.UPPER_BACK
    "OBLIQUES", "BACK_LOWER", "CORE" -> TrainingMuscle.CORE
    "SHOULDERS_FRONT", "SHOULDERS_SIDE", "SHOULDERS_REAR" -> TrainingMuscle.SHOULDERS
    else -> TrainingMuscle.entries.firstOrNull { it.name == group }
}

/** One actual vector bounds transform for both painting and hit testing. */
internal data class AnatomyBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun padded(fraction: Float = .025f): AnatomyBounds {
        val pad = maxOf(width, height) * fraction
        return AnatomyBounds(left - pad, top - pad, right + pad, bottom + pad)
    }

    fun fit(widthPx: Float, heightPx: Float): AnatomyFit? {
        if (width <= 0f || height <= 0f || widthPx <= 0f || heightPx <= 0f) return null
        val scale = minOf(widthPx / width, heightPx / height)
        return AnatomyFit(scale, (widthPx - width * scale) / 2f - left * scale,
            (heightPx - height * scale) / 2f - top * scale)
    }
}

internal data class AnatomyFit(val scale: Float, val x: Float, val y: Float) {
    fun originalX(screen: Float): Float = (screen - x) / scale
    fun originalY(screen: Float): Float = (screen - y) / scale
}
