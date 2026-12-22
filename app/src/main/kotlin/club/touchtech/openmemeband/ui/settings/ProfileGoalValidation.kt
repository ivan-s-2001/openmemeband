package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel

private fun optionalDecimal(text: String, range: ClosedFloatingPointRange<Double>): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in range }

/** Only real inputs to the shared estimate are edited here. The other (legacy) goal fields are
 * retained untouched. A user may leave these optional inputs blank, which disables estimation. */
internal fun parseBodyGoals(current: HealthLifestyleGoals, direction: BodyGoalDirection?,
    activity: LifestyleActivityLevel?, weight: String, pace: String): HealthLifestyleGoals? {
    val changesWeight = direction == BodyGoalDirection.LOSE || direction == BodyGoalDirection.GAIN
    val w = if (changesWeight) optionalDecimal(weight, 20.0..300.0) else null
    val speed = if (changesWeight) optionalDecimal(pace, 0.01..1.0) else null
    if (changesWeight && ((weight.isNotBlank() && w == null) || (pace.isNotBlank() && speed == null))) return null
    return current.copy(bodyDirection = direction, activityLevel = activity, targetWeightKg = w, paceKgPerWeek = speed)
}

/** The canonical store may contain legacy targets outside the ring editor's bounds.
 * Keep an unchanged legacy value intact, but validate any newly entered target against its kind. */
internal fun parseActivityTarget(input: String, previous: Int, range: IntRange): Int? =
    input.trim().toIntOrNull()?.takeIf { it in 1..100_000 && (it == previous || it in range) }
