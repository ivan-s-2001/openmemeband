package club.touchtech.openmemeband.protocol.nutrition

public enum class NutritionGoalMode { MANUAL, ESTIMATED }
public enum class NutritionReferenceSex { MALE, FEMALE }
public enum class NutritionActivity { SEDENTARY, LOW_ACTIVE, ACTIVE, VERY_ACTIVE }
public enum class NutritionWeightGoal { LOSE, MAINTAIN, GAIN }

public data class NutritionProfileInput(
    public val ageYears: Int,
    public val sex: NutritionReferenceSex,
    public val heightCm: Int,
    public val weightKg: Double,
)

/**
 * Activity is usual daily activity (including typical exercise). Do not add a band's calorie
 * estimate or a duplicate manually logged workout to these targets.
 * Source: OpenNutriTracker Calculations wiki, IOM 2005, doi:10.17226/10490, p.204.
 * A population-level estimate for adults, not a medical prescription.
 */
public data class NutritionSettings(
    public val mode: NutritionGoalMode = NutritionGoalMode.MANUAL,
    public val manual: NutritionTargets = NutritionTargets(),
) {
    public fun estimate(profile: NutritionProfileInput?, activity: NutritionActivity?, weightGoal: NutritionWeightGoal?,
        paceKgPerWeek: Double? = null, targetWeightKg: Double? = null): NutritionTargets? {
        val p = profile ?: return null
        if (activity == null || weightGoal == null) return null
        if (p.ageYears !in 19..120 || p.heightCm !in 100..250 || !p.weightKg.isFinite() || p.weightKg !in 20.0..300.0)
            return null
        val male = p.sex == NutritionReferenceSex.MALE
        val pa = when (activity) {
            NutritionActivity.SEDENTARY -> 1.0
            NutritionActivity.LOW_ACTIVE -> if (male) 1.12 else 1.14
            NutritionActivity.ACTIVE -> 1.27
            NutritionActivity.VERY_ACTIVE -> if (male) 1.54 else 1.45
        }
        val height = p.heightCm / 100.0
        val maintenance = if (male) 864 - 9.72 * p.ageYears + pa * (14.2 * p.weightKg + 503 * height)
        else 387 - 7.31 * p.ageYears + pa * (10.9 * p.weightKg + 660.7 * height)
        if (targetWeightKg != null && (!targetWeightKg.isFinite() || targetWeightKg !in 20.0..300.0)) return null
        val reached = targetWeightKg != null && when (weightGoal) {
            NutritionWeightGoal.LOSE -> p.weightKg <= targetWeightKg
            NutritionWeightGoal.GAIN -> p.weightKg >= targetWeightKg
            NutritionWeightGoal.MAINTAIN -> true
        }
        // Only use a deficit/surplus when the shared profile explicitly records the desired pace.
        // The wiki's 1100 kcal/day per kg/week conversion is an approximation, not a prediction.
        val adjustment = if (reached || weightGoal == NutritionWeightGoal.MAINTAIN) 0.0 else {
            val pace = paceKgPerWeek?.takeIf { it.isFinite() && it in 0.01..1.0 } ?: return null
            pace * 1100 * if (weightGoal == NutritionWeightGoal.LOSE) -1 else 1
        }
        val kcal = maintenance + adjustment
        // Do not generate very low recommendations; manual tracking remains independent.
        if (kcal < (if (male) 1500 else 1200) || kcal > 10_000) return null
        return NutritionTargets(kcal, kcal * .15 / 4, kcal * .25 / 9, kcal * .60 / 4, manual.waterMl)
    }

    public fun effective(profile: NutritionProfileInput?, activity: NutritionActivity?, weightGoal: NutritionWeightGoal?,
        paceKgPerWeek: Double? = null, targetWeightKg: Double? = null): NutritionTargets =
        if (mode == NutritionGoalMode.ESTIMATED) estimate(profile, activity, weightGoal, paceKgPerWeek, targetWeightKg) ?: manual else manual
}
