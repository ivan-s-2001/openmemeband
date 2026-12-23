package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate

/** Descriptive diary evidence, never measured expenditure or a calorie prescription. */
public data class EnergyObservation(
    public val confirmedDays: Int,
    public val recordedMeanKcal: Double?,
    public val weightTrend: NutritionWeightTrend?,
    public val fullWindow: Boolean,
)

/** Use only the previous 30 calendar days, excluding today even if marked complete.
 * A mean is shown after a week of confirmed records, not extrapolated to missing days.
 * A full diary and recorded trend still do not identify individual energy expenditure.
 */
public fun energyObservation(today: LocalDate, days: List<NutritionInsightDay>, trend: NutritionWeightTrend?): EnergyObservation {
    val end = today.minusDays(1)
    val start = today.minusDays(30)
    val counts = days.filter { it.date in start..end }.groupBy { it.date }
    val complete = counts.values.mapNotNull { rows ->
        val day = rows.singleOrNull() ?: return@mapNotNull null
        day.observed?.kcal?.takeIf { day.status == NutritionDayStatus.COMPLETE && it.isFinite() && it >= 0.0 }
    }
    val mean = complete.takeIf { it.size >= 7 }?.average()
    return EnergyObservation(complete.size, mean, trend, complete.size == 30 && trend != null)
}
