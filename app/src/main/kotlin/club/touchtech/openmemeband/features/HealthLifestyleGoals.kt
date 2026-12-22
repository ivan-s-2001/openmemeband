package club.touchtech.openmemeband.features

enum class BodyGoalDirection { LOSE, MAINTAIN, GAIN }
enum class LifestyleActivityLevel { SEDENTARY, LIGHT, MODERATE, ACTIVE }

/** The shared profile activity category feeds all calorie estimates in the same way. */
internal fun LifestyleActivityLevel?.nutritionActivity(): club.touchtech.openmemeband.protocol.nutrition.NutritionActivity? = when (this) {
    LifestyleActivityLevel.SEDENTARY -> club.touchtech.openmemeband.protocol.nutrition.NutritionActivity.SEDENTARY
    LifestyleActivityLevel.LIGHT -> club.touchtech.openmemeband.protocol.nutrition.NutritionActivity.LOW_ACTIVE
    LifestyleActivityLevel.MODERATE -> club.touchtech.openmemeband.protocol.nutrition.NutritionActivity.ACTIVE
    LifestyleActivityLevel.ACTIVE -> club.touchtech.openmemeband.protocol.nutrition.NutritionActivity.VERY_ACTIVE
    null -> null
}

/** Optional goals attached to the existing single personal profile, not new profiles. */
data class HealthLifestyleGoals(
    val bodyDirection: BodyGoalDirection? = null,
    val targetWeightKg: Double? = null,
    val paceKgPerWeek: Double? = null,
    val activityLevel: LifestyleActivityLevel? = null,
    val workoutsPerWeek: Int? = null,
    val workoutGoal: String? = null,
    val experience: String? = null,
    val equipment: String? = null,
    val bloodPressureEveryDays: Int? = null,
    val systolicTarget: Int? = null,
    val diastolicTarget: Int? = null,
    /** Personal body-composition targets only; never used to invent a calorie budget. */
    val targetFatMassKg: Double? = null,
    val targetFatPercent: Double? = null,
    /** Explicit goal revision and observed/confirmed baseline; absent on legacy goals. */
    val weightGoalStartedAt: Long? = null,
    val weightGoalBaselineKg: Double? = null,
    val weightGoalBaselineAt: Long? = null,
    val weightMotivationEnabled: Boolean = true,
) {
    companion object {
        // A delimiter encoding for typed values and optional short text with escaping;
        // preferences are included in the existing backup.
        fun encode(g: HealthLifestyleGoals): String = listOf(
            g.bodyDirection?.name, g.targetWeightKg, g.paceKgPerWeek, g.activityLevel?.name,
            g.workoutsPerWeek, g.workoutGoal, g.experience, g.equipment,
            g.bloodPressureEveryDays, g.systolicTarget, g.diastolicTarget, g.targetFatMassKg, g.targetFatPercent,
            g.weightGoalStartedAt, g.weightGoalBaselineKg, g.weightGoalBaselineAt, g.weightMotivationEnabled,
        ).joinToString("|") { value ->
            value?.toString()?.replace("%", "%25")?.replace("|", "%7C").orEmpty()
        }

        fun decode(raw: String): HealthLifestyleGoals {
            val f = raw.split('|').map { it.replace("%7C", "|").replace("%25", "%").ifBlank { null } }
            fun text(index: Int) = f.getOrNull(index)?.take(100)
            fun int(index: Int, range: IntRange) = text(index)?.toIntOrNull()?.takeIf { it in range }
            fun decimal(index: Int, min: Double, max: Double) = text(index)?.toDoubleOrNull()?.takeIf { it in min..max }
            return HealthLifestyleGoals(
                text(0)?.let { runCatching { BodyGoalDirection.valueOf(it) }.getOrNull() },
                decimal(1, 1.0, 1000.0), decimal(2, 0.01, 20.0),
                text(3)?.let { runCatching { LifestyleActivityLevel.valueOf(it) }.getOrNull() },
                int(4, 1..21), text(5), text(6), text(7), int(8, 1..365),
                int(9, 1..1000), int(10, 1..1000),
                decimal(11, 0.1, 1000.0), decimal(12, 0.1, 100.0),
                text(13)?.toLongOrNull()?.takeIf { it > 0 },
                decimal(14, 20.0, 300.0), text(15)?.toLongOrNull()?.takeIf { it > 0 },
                text(16)?.toBooleanStrictOrNull() ?: true,
            )
        }
    }
}

/** All canonical activity targets remain saved even when their ring is hidden. */
fun initialActivityTargets(profile: club.touchtech.openmemeband.protocol.features.UserProfile?,
    visible: List<DailyGoal>): Map<GoalKind, Int> = buildMap {
    GoalKind.entries.forEach { put(it, DailyGoal.defaultTarget(it)) }
    profile?.let {
        put(GoalKind.STEPS, it.goalSteps)
        put(GoalKind.CALORIES, it.goalCalories)
        put(GoalKind.STANDING, it.goalStandingHours)
    }
    visible.forEach { put(it.kind, it.target) }
}

internal fun encodeActivityTargets(targets: Map<GoalKind, Int>): String =
    targets.entries.joinToString(",") { "${it.key.name}:${it.value}" }

internal fun decodeActivityTargets(raw: String): Map<GoalKind, Int> = raw.split(',').mapNotNull { item ->
    val parts = item.split(':')
    if (parts.size != 2) return@mapNotNull null
    val kind = runCatching { GoalKind.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
    val target = parts[1].toIntOrNull()?.takeIf { it in 1..100_000 } ?: return@mapNotNull null
    kind to target
}.toMap()
