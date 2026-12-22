package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.BodyGoalDirection
import java.time.LocalDate
import java.time.Period

internal enum class BmiRangePosition { BELOW, WITHIN, ABOVE }

internal data class AdultWeightReference(
    val bmi: Double,
    val minKg: Double,
    /** BMI 25 is already outside the reference range. */
    val upperExclusiveKg: Double,
    val position: BmiRangePosition,
    /** Distance to the nearest BMI boundary; zero in range and exactly at the upper boundary. */
    val distanceKg: Double,
    /** Optional, not a prescribed target; offered only for an explicitly chosen loss goal. */
    val firstMilestoneKg: Double?,
)

internal fun ageYears(birthday: LocalDate?, today: LocalDate): Int? =
    birthday?.takeUnless { it.isAfter(today) }?.let { Period.between(it, today).years }?.takeIf { it in 0..120 }

/**
 * CDC adult BMI screening reference: 18.5 <= BMI < 25 at age 20+.
 * No diagnosis, no personalized ideal weight or imposed goal; do not infer body composition.
 */
internal fun adultWeightReference(heightCm: Int?, weightKg: Double?, age: Int?, direction: BodyGoalDirection?): AdultWeightReference? {
    if (age == null || age !in 20..120 || heightCm == null || heightCm !in 100..250 ||
        weightKg == null || !weightKg.isFinite() || weightKg !in 20.0..300.0) return null
    val heightM = heightCm / 100.0
    val scale = heightM * heightM
    val bmi = weightKg / scale
    val min = 18.5 * scale
    val upper = 25.0 * scale
    val position = when {
        weightKg < min -> BmiRangePosition.BELOW
        weightKg >= upper -> BmiRangePosition.ABOVE
        else -> BmiRangePosition.WITHIN
    }
    val distance = when (position) {
        BmiRangePosition.BELOW -> min - weightKg
        BmiRangePosition.ABOVE -> weightKg - upper
        BmiRangePosition.WITHIN -> 0.0
    }
    val milestone = if (position == BmiRangePosition.ABOVE && direction == BodyGoalDirection.LOSE) weightKg * .95 else null
    return AdultWeightReference(bmi, min, upper, position, distance, milestone)
}

internal enum class AdultActivityReference { ADULT, OLDER_ADULT }

/** WHO adult guidelines start at age 18, unlike CDC adult BMI screening. */
internal fun adultActivityReference(age: Int?): AdultActivityReference? {
    if (age == null) return null
    return when (age) {
        in 18..64 -> AdultActivityReference.ADULT
        in 65..120 -> AdultActivityReference.OLDER_ADULT
        else -> null
    }
}

internal data class StepBaseline(val recordedDays: Int, val mean: Int?) {
    /** Optional small practical increment from observed movement, not a medical threshold. */
    val gradualGoal: Int? get() = mean?.takeIf { it in 1 until 7_000 }?.let { minOf(it + 500, 7_000) }
        ?.takeIf { it >= club.touchtech.openmemeband.features.GoalKind.STEPS.min }
}

/** The last seven finished calendar days, with unknown/invalid entries omitted, not zero-filled.
 * A minimum of four recorded days avoids portraying sparse data as a representative weekly mean.
 * Explicit recorded zero values are real observations, but a day may still cover only part of wear. */
internal fun recentStepBaseline(days: List<Int?>): StepBaseline {
    val recorded = days.takeLast(7).mapNotNull { it?.takeIf { steps -> steps >= 0 } }
    val mean = if (recorded.size >= 4) kotlin.math.round(recorded.average()).toInt() else null
    return StepBaseline(recorded.size, mean)
}

/** Applying the recommendation is available only for a valid new target.
 * A caller must still wait for an explicit user tap. */
internal fun suggestedStepTarget(baseline: StepBaseline?, currentTarget: Int?): Int? =
    baseline?.gradualGoal?.takeIf { it != currentTarget }
