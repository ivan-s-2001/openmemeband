package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate

/** The diary is an observation, not a measure of everything that was eaten. */
public enum class NutritionDayStatus { NO_ENTRIES, INCOMPLETE, COMPLETE }

/** Null observed values represent absence of entries. A recorded zero is a valid observation. */
public data class NutritionInsightDay(
    public val date: LocalDate,
    public val observed: Nutrients?,
    public val confirmed: Boolean,
    public val targets: NutritionTargets? = null,
) {
    public val status: NutritionDayStatus get() = when {
        observed == null -> NutritionDayStatus.NO_ENTRIES
        confirmed -> NutritionDayStatus.COMPLETE
        else -> NutritionDayStatus.INCOMPLETE
    }
}

/** Comparisons only use matched day/goal pairs. Today's goal never stands in for missing history. */
public data class NutritionGoalComparison(
    public val meanRecorded: Double,
    public val meanGoal: Double,
    public val days: Int,
)

public data class NutritionInsightSummary(
    public val days: List<NutritionInsightDay>,
    public val completeCount: Int,
    public val incompleteCount: Int,
    public val missingCount: Int,
    public val meanComplete: Nutrients?,
    public val energyComparison: NutritionGoalComparison?,
)

/** Rolling range ending on the date the owner selected. Every calendar day occurs exactly once. */
public fun nutritionInsightSummary(first: LocalDate, last: LocalDate, records: List<NutritionInsightDay>): NutritionInsightSummary {
    val count = last.toEpochDay() - first.toEpochDay() + 1
    require(count in 1..31)
    val byDate = records.associateBy { it.date }
    require(byDate.size == records.size)
    val days = (0L until count).map {
        val date = first.plusDays(it)
        byDate[date] ?: NutritionInsightDay(date, null, false)
    }
    val complete = days.filter { it.status == NutritionDayStatus.COMPLETE }
    val paired = complete.mapNotNull { day -> day.targets?.kcal?.let { goal -> requireNotNull(day.observed).kcal to goal } }
    return NutritionInsightSummary(
        days = days,
        completeCount = complete.size,
        incompleteCount = days.count { it.status == NutritionDayStatus.INCOMPLETE },
        missingCount = days.count { it.status == NutritionDayStatus.NO_ENTRIES },
        meanComplete = complete.takeIf { it.isNotEmpty() }?.let {
            it.fold(Nutrients.ZERO) { acc, day -> acc + requireNotNull(day.observed) } * (1.0 / it.size)
        },
        energyComparison = paired.takeIf { it.isNotEmpty() }?.let {
            NutritionGoalComparison(it.map { pair -> pair.first }.average(), it.map { pair -> pair.second }.average(), it.size)
        },
    )
}

public data class DatedWeight(public val date: LocalDate, public val kg: Double)

public data class NutritionWeightTrend(
    public val earlierKg: Double,
    public val recentKg: Double,
    public val earlierDays: Int,
    public val recentDays: Int,
) {
    /** A difference between half-month medians, not a prediction about future weight/fat. */
    public val changeKg: Double get() = recentKg - earlierKg
}

private fun List<Double>.median(): Double {
    val sorted = sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
}

/**
 * Compare two disjoint 15-day windows within 30 days. Multiple measurements on one day
 * count as one median; two distinct days in each half suffice, allowing weekly weigh-ins.
 * This is descriptive only: hydration, incomplete intake, and many factors can change weight.
 */
public fun nutritionWeightTrend(end: LocalDate, weights: List<DatedWeight>): NutritionWeightTrend? {
    val start = end.minusDays(29)
    val daily = weights.filter { !it.date.isBefore(start) && !it.date.isAfter(end) && it.kg.isFinite() && it.kg > 0 && it.kg <= 1000 }
        .groupBy { it.date }
        .mapValues { (_, readings) -> readings.map { it.kg }.median() }
    val earlier = daily.filterKeys { !it.isAfter(start.plusDays(14)) }.values.toList()
    val recent = daily.filterKeys { !it.isBefore(end.minusDays(14)) }.values.toList()
    if (earlier.size < 2 || recent.size < 2) return null
    if (daily.keys.max().toEpochDay() - daily.keys.min().toEpochDay() < 14 ||
        daily.keys.max().isBefore(end.minusDays(10))) return null
    return NutritionWeightTrend(earlier.median(), recent.median(), earlier.size, recent.size)
}
