package club.touchtech.openmemeband.protocol.nutrition

/** A day-level plan: enabled stable meal keys and positive relative calorie shares. */
public data class MealPlan(public val weights: Map<Meal, Int>) {
    init { require(weights.isNotEmpty() && weights.values.all { it in 1..100 }) }

    public val enabled: List<Meal> get() = Meal.entries.filter { it in weights }

    /** Keep recorded meals even after disabling the slot; historical amounts are never hidden. */
    public fun visible(recorded: Collection<Meal>): List<Meal> = Meal.entries.filter { it in weights || it in recorded }

    /** Largest remainder allocation, using integer arithmetic to preserve the rounded daily total exactly. */
    public fun calories(dailyKcal: Double?): Map<Meal, Int> {
        if (dailyKcal == null || !dailyKcal.isFinite() || dailyKcal <= 0.0 || dailyKcal > 10_000.0) return emptyMap()
        return distribute(Math.rint(dailyKcal).toInt())
    }

    public fun percentages(): Map<Meal, Int> = distribute(100)

    private fun distribute(total: Int): Map<Meal, Int> {
        val sum = weights.values.sum()
        val shares = enabled.associateWith { total * weights.getValue(it) / sum }.toMutableMap()
        val remainder = total - shares.values.sum()
        val priority = enabled.sortedByDescending { total * weights.getValue(it) % sum }
        for (meal in priority.take(remainder)) shares[meal] = shares.getValue(meal) + 1
        return shares
    }

    public companion object {
        public val DEFAULT: MealPlan = automatic(setOf(Meal.BREAKFAST, Meal.LUNCH, Meal.DINNER, Meal.SNACK))

        /** Optional practical example, not a medical prescription. Extra snacks share the same 15% pool. */
        public fun automatic(enabled: Set<Meal>): MealPlan {
            require(enabled.isNotEmpty())
            val snacks = Meal.entries.filter { it in enabled && it in setOf(Meal.SNACK, Meal.SNACK_2, Meal.SNACK_3) }
            return MealPlan(Meal.entries.filter { it in enabled }.associateWith { meal ->
                when (meal) {
                    Meal.BREAKFAST, Meal.DINNER -> 25
                    Meal.LUNCH -> 35
                    else -> 15 / snacks.size + if (snacks.indexOf(meal) < 15 % snacks.size) 1 else 0
                }
            })
        }
    }
}
