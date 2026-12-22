package club.touchtech.openmemeband.ui.nutrition

/** Null is missing, never a zero value. Clamp the visual progress, not the diary's amount. */
internal fun nutritionProgress(value: Double?, goal: Double?): Float? =
    if (value == null || goal == null || !value.isFinite() || !goal.isFinite() || value < 0 || goal <= 0) null
    else (value / goal).coerceIn(0.0, 1.0).toFloat()
