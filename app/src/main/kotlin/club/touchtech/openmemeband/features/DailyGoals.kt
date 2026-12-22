package club.touchtech.openmemeband.features

/** The app's look: follow the system, or always light / dark. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** What a daily goal counts, in the unit the goal is set in. */
enum class GoalKind(val step: Int, val min: Int, val max: Int) {
    /** Active kcal burnt. */
    CALORIES(step = 50, min = 50, max = 5_000),

    /** Hours slept (the night ending that morning). */
    SLEEP(step = 1, min = 4, max = 12),

    /** Workouts recorded that day. */
    WORKOUT(step = 1, min = 1, max = 10),
    STEPS(step = 500, min = 1_000, max = 50_000),
    STANDING(step = 1, min = 1, max = 16),

    /** Kilometres. */
    DISTANCE(step = 1, min = 1, max = 50),
}

/** One goal: [target] is in [kind]'s unit (kcal, hours, sessions, steps, hours, minutes, km). */
data class DailyGoal(val kind: GoalKind, val target: Int) {
    companion object {
        const val MAX = 3

        val DEFAULTS = listOf(DailyGoal(GoalKind.CALORIES, 600), DailyGoal(GoalKind.SLEEP, 8), DailyGoal(GoalKind.WORKOUT, 1))

        fun defaultTarget(kind: GoalKind): Int = when (kind) {
            GoalKind.CALORIES -> 600
            GoalKind.SLEEP -> 8
            GoalKind.WORKOUT -> 1
            GoalKind.STEPS -> 8_000
            GoalKind.STANDING -> 12
            GoalKind.DISTANCE -> 5
        }

        fun encode(goals: List<DailyGoal>): String = goals.joinToString(",") { "${it.kind.name}:${it.target}" }

        fun decode(raw: String): List<DailyGoal> = raw.split(',').mapNotNull { part ->
            val (k, v) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val kind = runCatching { GoalKind.valueOf(k) }.getOrNull() ?: return@mapNotNull null
            DailyGoal(kind, v.toIntOrNull()?.coerceIn(kind.min, kind.max) ?: return@mapNotNull null)
        }.distinctBy { it.kind }.take(MAX)
    }
}

/** A ring is a display preference, not another target store. Resolve values at save time
 * against the latest canonical targets, including hidden rings. */
internal fun selectedGoalRings(kinds: List<GoalKind>, targets: Map<GoalKind, Int>): List<DailyGoal> =
    kinds.distinct().take(DailyGoal.MAX).map { DailyGoal(it, targets[it] ?: DailyGoal.defaultTarget(it)) }

/** One editable draft; visibility and target values are independent. Only actual edits are
 * merged into the latest canonical values on save, so unrelated background edits survive. */
internal data class DailyGoalsDraft(
    val selected: List<GoalKind>,
    val edits: Map<GoalKind, Int> = emptyMap(),
) {
    fun toggle(kind: GoalKind): DailyGoalsDraft = when {
        kind in selected && selected.size > 1 -> copy(selected = selected - kind)
        kind !in selected && selected.size < DailyGoal.MAX -> copy(selected = selected + kind)
        else -> this
    }

    fun moveEarlier(kind: GoalKind): DailyGoalsDraft {
        val i = selected.indexOf(kind)
        if (i <= 0) return this
        return copy(selected = selected.toMutableList().apply { add(i - 1, removeAt(i)) })
    }

    fun edit(kind: GoalKind, value: Int): DailyGoalsDraft =
        if (value in kind.min..kind.max) copy(edits = edits + (kind to value)) else this

    fun targets(latest: Map<GoalKind, Int>): Map<GoalKind, Int> = latest + edits
}
