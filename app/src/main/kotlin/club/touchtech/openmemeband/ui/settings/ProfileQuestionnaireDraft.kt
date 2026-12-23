package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.features.nutritionActivity
import club.touchtech.openmemeband.features.weightTargetAllowed
import club.touchtech.openmemeband.protocol.features.UserProfile
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionMacroStrategy
import club.touchtech.openmemeband.protocol.nutrition.NutritionProfileInput
import club.touchtech.openmemeband.protocol.nutrition.NutritionReferenceSex
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.NutritionWeightGoal
import java.time.LocalDate

internal enum class ProfileQuestion { GOAL, SEX, BIRTHDAY, HEIGHT, WEIGHT, ACTIVITY, TARGET, PACE, STRATEGY, REVIEW }
internal enum class WizardWeightSource { EXISTING, MANUAL, SCALE }
internal enum class WizardScaleRequest { NONE, REGISTERING, WEIGHING }

internal data class QuestionnaireDraft(
    val direction: BodyGoalDirection? = null,
    val sex: Int? = null,
    val birthDay: String = "",
    val birthMonth: String = "",
    val birthYear: String = "",
    val height: String = "",
    val weight: String = "",
    val weightSource: WizardWeightSource = WizardWeightSource.MANUAL,
    val activity: LifestyleActivityLevel? = null,
    val target: String = "",
    val pace: String = "",
    val mode: NutritionGoalMode = NutritionGoalMode.ESTIMATED,
    val strategy: NutritionMacroStrategy = NutritionMacroStrategy.BALANCED,
    val existingGoals: HealthLifestyleGoals = HealthLifestyleGoals(),
    val existingNutrition: NutritionSettings = NutritionSettings(NutritionGoalMode.ESTIMATED),
) {
    val steps: List<ProfileQuestion> get() = ProfileQuestion.entries.filter {
        direction != BodyGoalDirection.MAINTAIN || it !in setOf(ProfileQuestion.TARGET, ProfileQuestion.PACE)
    }

    val birth: LocalDate? get() = runCatching { LocalDate.of(birthYear.toInt(), birthMonth.toInt(), birthDay.toInt()) }.getOrNull()
    val heightCm: Int? get() = height.toIntOrNull()?.takeIf { it in 100..250 }
    val weightKg: Double? get() = decimal(weight, 20.0..300.0)
    val paceKg: Double? get() = decimal(pace, 0.01..1.0)
    val targetKg: Double? get() = decimal(target, 20.0..300.0)

    fun validTarget(today: LocalDate = LocalDate.now()): Boolean =
        weightTargetAllowed(direction, targetKg, ageYears(birth, today), heightCm, weightKg, existingGoals) &&
            (direction == BodyGoalDirection.LOSE || direction == BodyGoalDirection.GAIN) &&
            ageYears(birth, today)?.let { it in 20..120 } == true && heightCm != null && weightKg != null

    fun profileInput(today: LocalDate): NutritionProfileInput? {
        val age = ageYears(birth, today) ?: return null
        val reference = when (sex) {
            1 -> NutritionReferenceSex.MALE
            2 -> NutritionReferenceSex.FEMALE
            else -> return null
        }
        return NutritionProfileInput(age, reference, heightCm ?: return null, weightKg ?: return null)
    }

    fun goals(): HealthLifestyleGoals = existingGoals.copy(
        bodyDirection = direction, activityLevel = activity,
        targetWeightKg = if (direction != BodyGoalDirection.MAINTAIN) targetKg else null,
        paceKgPerWeek = if (direction != BodyGoalDirection.MAINTAIN) paceKg else null,
    )

    fun config(): NutritionSettings = existingNutrition.copy(mode = mode, strategy = strategy)

    fun preview(today: LocalDate): NutritionTargets {
        val goals = goals()
        return config().effective(profileInput(today), activity.nutritionActivity(),
            NutritionWeightGoal.entries.firstOrNull { it.name == direction?.name },
            goals.paceKgPerWeek, goals.targetWeightKg)
    }

    fun valid(question: ProfileQuestion, today: LocalDate): Boolean = when (question) {
        ProfileQuestion.GOAL -> direction != null
        ProfileQuestion.SEX -> sex == 1 || sex == 2
        ProfileQuestion.BIRTHDAY -> birth?.let { it.year >= 1900 && ageYears(it, today) != null } == true
        ProfileQuestion.HEIGHT -> heightCm != null
        ProfileQuestion.WEIGHT -> weightKg != null
        ProfileQuestion.ACTIVITY -> activity != null
        ProfileQuestion.TARGET -> validTarget(today)
        ProfileQuestion.PACE -> paceKg != null
        ProfileQuestion.STRATEGY -> true
        ProfileQuestion.REVIEW -> steps.filter { it !in setOf(ProfileQuestion.TARGET, ProfileQuestion.PACE, ProfileQuestion.REVIEW) }.all { valid(it, today) } &&
            (direction == BodyGoalDirection.MAINTAIN || (ageYears(birth, today)?.let { it in 20..120 } == true &&
                (target.isBlank() || validTarget(today)) && (pace.isBlank() || paceKg != null)))
    }

    fun changing(newDirection: BodyGoalDirection): QuestionnaireDraft =
        if (direction == newDirection) this else copy(direction = newDirection, target = "", pace = "")

    fun measured(kg: Double): QuestionnaireDraft {
        require(kg.isFinite() && kg in 20.0..300.0)
        return copy(weight = decimalString(kg), weightSource = WizardWeightSource.SCALE)
    }

    companion object {
        fun from(profile: UserProfile?, observedWeight: Double?, goals: HealthLifestyleGoals, nutrition: NutritionSettings): QuestionnaireDraft {
            val value = observedWeight ?: profile?.weightKg?.toString()?.toDoubleOrNull()
            return QuestionnaireDraft(
                direction = goals.bodyDirection, sex = profile?.sex?.takeIf { it in 1..2 },
                birthDay = profile?.birthday?.dayOfMonth?.toString().orEmpty(),
                birthMonth = profile?.birthday?.monthValue?.toString().orEmpty(),
                birthYear = profile?.birthday?.year?.toString().orEmpty(),
                height = profile?.heightCm?.toString().orEmpty(), weight = value?.let(::decimalString).orEmpty(),
                weightSource = if (value == null) WizardWeightSource.MANUAL else WizardWeightSource.EXISTING,
                activity = goals.activityLevel, target = goals.targetWeightKg?.let(::decimalString).orEmpty(),
                pace = goals.paceKgPerWeek?.takeIf { it in 0.01..1.0 }?.let(::decimalString).orEmpty(),
                mode = nutrition.mode, strategy = nutrition.strategy, existingGoals = goals, existingNutrition = nutrition,
            )
        }
    }
}

private fun decimal(value: String, bounds: ClosedFloatingPointRange<Double>): Double? =
    value.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in bounds }

internal fun decimalString(value: Double): String = java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
