package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnergyObservationTest {
    private val today = LocalDate.of(2026, 12, 23)
    private fun day(back: Long, kcal: Double = 2000.0, complete: Boolean = true) =
        NutritionInsightDay(today.minusDays(back), Nutrients(kcal, 100.0, 60.0, 250.0), complete)

    @Test
    fun onlyFinishedPastDaysCount() {
        val records = (1L..7L).map { day(it) } + listOf(day(0, 5000.0), day(8, 5000.0, false), day(31))
        val result = energyObservation(today, records, null)
        assertEquals(7, result.confirmedDays)
        assertEquals(2000.0, result.recordedMeanKcal!!, 0.001)
        assertFalse(result.fullWindow)
    }

    @Test
    fun missingOrDuplicateDaysDoNotCreateReadiness() {
        val result = energyObservation(today, listOf(day(1), day(1), day(2)), null)
        assertEquals(1, result.confirmedDays)
        assertNull(result.recordedMeanKcal)
        assertFalse(result.fullWindow)
    }

    @Test
    fun completeDiaryAndTrendStillRemainDescriptive() {
        val trend = NutritionWeightTrend(100.0, 99.0, 4, 4)
        val rows = (1L..30L).map { day(it) }
        val result = energyObservation(today, rows, trend)
        assertTrue(result.fullWindow)
        assertEquals(-1.0, result.weightTrend!!.changeKg, 0.001)
        assertFalse(energyObservation(today, rows, null).fullWindow)
    }
}
