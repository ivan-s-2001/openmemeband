package club.touchtech.openmemeband.features

import club.touchtech.openmemeband.protocol.features.UserProfile
import java.time.LocalDate

/** Durable SQLite intent. The SQLite nutrition and weight changes have already committed
 * when this record exists. Recovery must NEVER replay those changes or rewrite diary dates. */
internal data class HealthPlanJournal(
    val id: String,
    val expectedProfile: UserProfile?,
    val expectedGoals: HealthLifestyleGoals,
    val desiredProfile: UserProfile,
    val desiredGoals: HealthLifestyleGoals,
    val conflicted: Boolean = false,
)

internal enum class HealthPlanApply { APPLIED, ALREADY_APPLIED, CONFLICT }

internal data class HealthPlanDecision(val result: HealthPlanApply, val profile: UserProfile?, val goals: HealthLifestyleGoals)

/** Compare only fields this operation owns. Preserve later/unrelated profile goals and motivation. */
internal fun decideHealthPlan(journal: HealthPlanJournal, profile: UserProfile?, goals: HealthLifestyleGoals): HealthPlanDecision {
    fun personal(p: UserProfile?) = p?.let { Triple(it.heightCm, it.birthday, it.sex) }
    fun body(g: HealthLifestyleGoals) = listOf(g.bodyDirection, g.targetWeightKg, g.paceKgPerWeek, g.activityLevel,
        g.weightGoalStartedAt, g.weightGoalBaselineKg, g.weightGoalBaselineAt)
    val existing = personal(profile) to body(goals)
    val expected = personal(journal.expectedProfile) to body(journal.expectedGoals)
    val desired = personal(journal.desiredProfile) to body(journal.desiredGoals)
    if (existing == desired) return HealthPlanDecision(HealthPlanApply.ALREADY_APPLIED, profile, goals)
    if (existing != expected) return HealthPlanDecision(HealthPlanApply.CONFLICT, profile, goals)
    val p = journal.desiredProfile
    val g = journal.desiredGoals
    return HealthPlanDecision(HealthPlanApply.APPLIED,
        profile?.copy(heightCm = p.heightCm, birthday = p.birthday, sex = p.sex) ?: p,
        goals.copy(bodyDirection = g.bodyDirection, targetWeightKg = g.targetWeightKg, paceKgPerWeek = g.paceKgPerWeek,
            activityLevel = g.activityLevel, weightGoalStartedAt = g.weightGoalStartedAt,
            weightGoalBaselineKg = g.weightGoalBaselineKg, weightGoalBaselineAt = g.weightGoalBaselineAt))
}

/** Same stable wire-independent profile fields used in the existing preferences store. */
internal fun encodeJournalProfile(p: UserProfile): String =
    listOf(p.heightCm, p.weightKg, p.birthday.toEpochDay(), p.sex, p.goalSteps, p.goalCalories, p.goalStandingHours,
        p.goalMovingMinutes, p.maxHeartRateOverride ?: 0).joinToString(";")

internal fun decodeJournalProfile(raw: String): UserProfile {
    val f = raw.split(';')
    require(f.size == 9)
    return UserProfile(f[0].toInt(), f[1].toFloat(), LocalDate.ofEpochDay(f[2].toLong()),
        f[3].toInt(), f[4].toInt(), f[5].toInt(), f[6].toInt(), f[7].toInt(), f[8].toInt().takeIf { it > 0 })
}

/** Journal already proves SQLite committed. Never replay previous weight/nutrition writes. */
internal suspend fun completePendingHealthPlan(read: suspend () -> HealthPlanJournal?,
    apply: suspend (HealthPlanJournal) -> HealthPlanApply, acknowledge: suspend (String) -> Unit,
    markConflict: suspend (String) -> Unit): String? {
    val pending = read() ?: return null
    if (pending.conflicted) return pending.id
    if (apply(pending) == HealthPlanApply.CONFLICT) {
        markConflict(pending.id)
        return pending.id
    }
    acknowledge(pending.id)
    return null
}
