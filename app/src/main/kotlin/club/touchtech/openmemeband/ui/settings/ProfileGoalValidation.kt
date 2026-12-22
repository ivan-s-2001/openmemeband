package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.features.nutritionActivity
import club.touchtech.openmemeband.protocol.nutrition.NutritionProfileInput
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionWeightGoal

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

/** A first ~5% loss milestone only above the adult BMI reference, not an ideal-weight formula. */
internal fun firstLossTarget(profile: NutritionProfileInput?): Double? {
    val p = profile ?: return null
    val reference = adultWeightReference(p.heightCm, p.weightKg, p.ageYears, BodyGoalDirection.LOSE) ?: return null
    return reference.firstMilestoneKg?.let { kotlin.math.round(it * 10) / 10 }
}

/** CDC's general gradual rate is about 0.45–0.9 kg/week. Offer the conservative rounded
 * starting choice of 0.5 or a smaller increment, constrained by distance to target and
 * the existing adult energy estimate. No rate prescribed for gain or unsupported profiles. */
internal fun suggestedLossPace(profile: NutritionProfileInput?, level: LifestyleActivityLevel?, targetWeight: Double?): Double? {
    val p = profile ?: return null
    val reference = adultWeightReference(p.heightCm, p.weightKg, p.ageYears, BodyGoalDirection.LOSE) ?: return null
    if (reference.position != BmiRangePosition.ABOVE) return null
    val activity = level.nutritionActivity() ?: return null
    val target = targetWeight?.takeIf { it.isFinite() && it >= reference.minKg && it < p.weightKg } ?: return null
    val remaining = p.weightKg - target
    return listOf(.5, .4, .3, .25, .2, .15, .1, .05, .01).firstOrNull { pace ->
        pace <= remaining + 1e-8 && NutritionSettings().estimate(p, activity, NutritionWeightGoal.LOSE, pace, target) != null
    }
}
