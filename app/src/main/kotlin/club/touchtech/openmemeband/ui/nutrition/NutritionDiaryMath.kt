package club.touchtech.openmemeband.ui.nutrition

/** Null is missing, never a zero value. Clamp the visual progress, not the diary's amount. */
internal fun nutritionProgress(value: Double?, goal: Double?): Float? =
    if (value == null || goal == null || !value.isFinite() || !goal.isFinite() || value < 0 || goal <= 0) null
    else (value / goal).coerceIn(0.0, 1.0).toFloat()

/** Signed remainder rounded exactly as shown in the diary: positive remaining, negative above goal. */
internal fun diaryRemaining(value: Double?, goal: Double?): Int? {
    if (nutritionProgress(value, goal) == null) return null
    val amount = value ?: return null
    val target = goal ?: return null
    if (amount > Int.MAX_VALUE - 1.0 || target > Int.MAX_VALUE - 1.0) return null
    return kotlin.math.round(target).toInt() - kotlin.math.round(amount).toInt()
}
