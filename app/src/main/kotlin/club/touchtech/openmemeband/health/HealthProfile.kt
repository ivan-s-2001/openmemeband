package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.protocol.features.UserProfile

/** One profile from existing band settings. Latest observed weight is used by
 * all local lifestyle modules; the saved band fallback is never an invented measurement. */
data class HealthProfile(val user: UserProfile?, val latestBody: BodyMeasurement?) {
    val currentWeightKg: Double? get() = latestBody?.weightKg ?: user?.weightKg?.toDouble()
    val heightCm: Int? get() = user?.heightCm

    /** Wire-only projection: canonical daily targets and newest real observation.
     * No user profile is fabricated from a weight reading alone. */
    fun forBand(activityTargets: Map<GoalKind, Int>): UserProfile? = user?.let { baseline ->
        val weight = currentWeightKg?.takeIf { it in 20.0..300.0 } ?: return null
        baseline.copy(
            weightKg = weight.toFloat(),
            goalSteps = activityTargets[GoalKind.STEPS] ?: baseline.goalSteps,
            goalCalories = activityTargets[GoalKind.CALORIES] ?: baseline.goalCalories,
            goalStandingHours = activityTargets[GoalKind.STANDING] ?: baseline.goalStandingHours,
        )
    }

    /** An unchanged profile edit must not fabricate another history item. */
    fun manualWeightChange(newWeightKg: Double, timestamp: Long): BodyMeasurement? {
        val current = currentWeightKg
        if (current != null && kotlin.math.abs(current - newWeightKg) < 0.05) return null
        return BodyMeasurement(timestamp, newWeightKg)
    }
}
