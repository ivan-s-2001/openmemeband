package club.touchtech.openmemeband.ui.nutrition

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionCalendarDatesTest {
    private val today = LocalDate.of(2027, 1, 3)

    @Test
    fun currentWeekContainsSevenDaysAndNoFuture() {
        val dates = nutritionWeekDates(today.minusDays(2), today)
        assertEquals(today.minusDays(6), dates.first())
        assertEquals(today, dates.last())
        assertEquals(7, dates.size)
    }

    @Test
    fun previousPageHasNoGapOrOverlapAcrossYearBoundary() {
        val current = nutritionWeekDates(today, today)
        val previous = nutritionWeekDates(today.minusDays(7), today)
        assertEquals(current.first().minusDays(1), previous.last())
        assertTrue(previous.none(current::contains))
        assertEquals(LocalDate.of(2026, 12, 21), previous.first())
    }

    @Test
    fun selectionWithinPageDoesNotChangeThePageAndFutureClampsToToday() {
        assertEquals(nutritionWeekEnd(today.minusDays(7), today), nutritionWeekEnd(today.minusDays(13), today))
        assertEquals(today, nutritionWeekEnd(today.plusDays(3), today))
    }
}
