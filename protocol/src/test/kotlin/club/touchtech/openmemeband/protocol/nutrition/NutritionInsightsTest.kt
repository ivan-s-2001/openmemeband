package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class NutritionInsightsTest {
    private val first = LocalDate.of(2026, 12, 1)
    private fun day(offset: Long, kcal: Double, confirmed: Boolean, goal: Double? = null) =
        NutritionInsightDay(first.plusDays(offset), Nutrients(kcal, kcal / 20, kcal / 40, kcal / 10), confirmed,
            goal?.let { NutritionTargets(kcal = it) })

    @Test fun `partial and absent days are not zeros in daily average`() {
        val summary = nutritionInsightSummary(first, first.plusDays(6), listOf(day(0, 1800.0, true), day(1, 200.0, false), day(2, 2200.0, true)))
        assertEquals(2, summary.completeCount)
        assertEquals(1, summary.incompleteCount)
        assertEquals(4, summary.missingCount)
        assertEquals(2000.0, summary.meanComplete!!.kcal)
        assertEquals(100.0, summary.meanComplete!!.protein)
        assertEquals(50.0, summary.meanComplete!!.fat)
        assertEquals(200.0, summary.meanComplete!!.carbs)
        assertEquals(200.0, summary.days[1].observed!!.kcal)
        assertNull(summary.days[3].observed)
    }

    @Test fun `no confirmed days are not an intake estimate`() {
        val summary = nutritionInsightSummary(first, first.plusDays(6), listOf(day(0, 200.0, false, 1500.0)))
        assertNull(summary.meanComplete)
        assertNull(summary.energyComparison)
    }

    @Test fun `actual zero measurement differs from missing data or stale empty confirmation`() {
        val zero = day(0, 0.0, true)
        val invalid = NutritionInsightDay(first.plusDays(1), null, true, NutritionTargets(kcal = 2000.0))
        val summary = nutritionInsightSummary(first, first.plusDays(6), listOf(zero, invalid))
        assertEquals(NutritionDayStatus.COMPLETE, summary.days[0].status)
        assertEquals(NutritionDayStatus.NO_ENTRIES, summary.days[1].status)
        assertEquals(0.0, summary.meanComplete!!.kcal)
        assertEquals(1, summary.completeCount)
    }

    @Test fun `historical comparison uses only complete days with their own goal snapshots`() {
        val summary = nutritionInsightSummary(first, first.plusDays(6), listOf(
            day(0, 1800.0, true, 2000.0), day(1, 200.0, false, 4000.0), day(2, 1400.0, true),
            day(3, 2100.0, true, 2200.0)))
        assertEquals(3, summary.completeCount)
        assertEquals(2, summary.energyComparison!!.days)
        assertEquals(1950.0, summary.energyComparison!!.meanRecorded)
        assertEquals(2100.0, summary.energyComparison!!.meanGoal)
    }

    @Test fun `range ends on chosen day and includes each date once`() {
        val summary = nutritionInsightSummary(first, first.plusDays(29), listOf(day(29, 1800.0, true), day(30, 200.0, true)))
        assertEquals(30, summary.days.size)
        assertEquals(first.plusDays(29), summary.days.last().date)
        assertEquals(1, summary.completeCount)
        assertFailsWith<IllegalArgumentException> { nutritionInsightSummary(first, first.minusDays(1), emptyList()) }
        assertFailsWith<IllegalArgumentException> { nutritionInsightSummary(first, first.plusDays(31), emptyList()) }
        assertFailsWith<IllegalArgumentException> { nutritionInsightSummary(first, first.plusDays(5), listOf(day(0, 500.0, true), day(0, 700.0, true))) }
    }

    @Test fun `weight trend needs different dates not repeatedly weighing one day`() {
        val sameDay = (1..10).map { DatedWeight(first, 80.0 + it / 10.0) }
        val recent = (23L..25L).map { DatedWeight(first.plusDays(it), 79.0) }
        assertNull(nutritionWeightTrend(first.plusDays(29), sameDay + recent))
        assertNull(nutritionWeightTrend(first.plusDays(29), recent))
        assertNull(nutritionWeightTrend(first.plusDays(29), emptyList()))
    }

    @Test fun `sparse weights and outliers use median of daily medians`() {
        val weights = listOf(
            DatedWeight(first, 80.0), DatedWeight(first, 81.0), DatedWeight(first, 100.0),
            DatedWeight(first.plusDays(2), 80.0), DatedWeight(first.plusDays(5), 82.0),
            DatedWeight(first.plusDays(24), 79.0), DatedWeight(first.plusDays(26), 78.0), DatedWeight(first.plusDays(28), 99.0),
            DatedWeight(first.plusDays(29), Double.NaN), DatedWeight(first.plusDays(30), 50.0), DatedWeight(first.minusDays(1), 200.0),
        )
        val trend = nutritionWeightTrend(first.plusDays(29), weights)!!
        assertEquals(3, trend.earlierDays)
        assertEquals(3, trend.recentDays)
        assertEquals(81.0, trend.earlierKg)
        assertEquals(79.0, trend.recentKg)
        assertEquals(-2.0, trend.changeKg)
    }

    @Test fun `weekly weighing is sufficient without daily entries`() {
        val weights = listOf(0L, 7L, 14L, 21L, 28L).map { DatedWeight(first.plusDays(it), 80.0 - it / 7.0) }
        val trend = nutritionWeightTrend(first.plusDays(29), weights)!!
        assertEquals(3, trend.earlierDays)
        assertEquals(2, trend.recentDays)
        assertEquals(-2.5, trend.changeKg)
    }

    @Test fun `stale weight history must not pretend to show current trend`() {
        val weights = listOf(0L, 3L, 6L, 16L, 17L, 18L).map { DatedWeight(first.plusDays(it), 78.0) }
        assertNull(nutritionWeightTrend(first.plusDays(29), weights))
    }
}
