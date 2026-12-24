package club.touchtech.openmemeband.recap

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapModelTest {
    private val today = LocalDate.of(2026, 12, 24)
    private val zone = ZoneId.of("Europe/Moscow")

    @Test fun periodsFollowCalendarAndNeverIncludeFutureDays() {
        val week = recapWindow(RecapPeriod.WEEK, today, today)
        assertEquals(LocalDate.of(2026, 12, 21), week.start)
        assertEquals(4, week.days.size)
        assertFalse(week.hasNext)
        assertEquals(7, week.previous().days.size)
        assertEquals(week, week.previous().next())
        val year = recapWindow(RecapPeriod.YEAR, today, today)
        assertEquals(LocalDate.of(2026, 1, 1), year.start)
        assertEquals(today, year.days.last())
        val leap = recapWindow(RecapPeriod.MONTH, LocalDate.of(2024, 2, 20), today)
        assertEquals(29, leap.days.size)
        assertEquals(366, recapWindow(RecapPeriod.YEAR, LocalDate.of(2024, 2, 1), today).days.size)
        assertEquals(today, recapWindow(RecapPeriod.DAY, today.plusMonths(2), today).start)
    }

    @Test fun bestStreakSurvivesGapsAndDoesNotCountDuplicates() {
        assertEquals(3, longestRecapStreak(listOf(today, today.minusDays(1), today.minusDays(2), today.minusDays(2), today.minusDays(5))))
        assertEquals(0, longestRecapStreak(emptyList()))
    }

    @Test fun overlappingPhoneAndBandSessionsCountOnce() {
        val start = today.atStartOfDay(zone).toEpochSecond() * 1000
        val facts = listOf(
            RecapWorkoutFact(start + 3000, start + 603000, 590, false),
            RecapWorkoutFact(start + 1000, start + 607000, 606, true),
            RecapWorkoutFact(start + 900000, start + 1500000, 600, false),
        )
        val training = recapTraining(facts, zone)
        assertEquals(2, training.count)
        assertEquals(1206L, training.seconds)
        assertEquals(setOf(today), training.dates)
    }

    @Test fun absentDataDoesNotCreateCardsOrSyntheticZeroDays() {
        val window = recapWindow(RecapPeriod.WEEK, today, today)
        val empty = RecapSnapshot(window, emptyList(), RecapTraining(0, 0, emptySet()), 0, 0.0, 0, emptyList(), emptyList())
        assertFalse(empty.hasData)
        assertTrue(recapSections(empty, true).isEmpty())
        assertNull(empty.confirmedAverageKcal)
        val recorded = empty.copy(nutrition = listOf(RecapFoodDay(today, 3, false, 1200.0)))
        assertEquals(1, recorded.recordedDays)
        assertNull(recorded.confirmedAverageKcal)
        assertEquals(listOf(RecapSection.NUTRITION), recapSections(recorded, true))
    }

    @Test fun onlyConfirmedDaysEnterEnergyAverageAndBodyCanBeHidden() {
        val window = recapWindow(RecapPeriod.WEEK, today, today)
        val snapshot = RecapSnapshot(window,
            listOf(RecapFoodDay(today.minusDays(2), 3, true, 2000.0), RecapFoodDay(today, 1, false, 100.0)),
            RecapTraining(1, 1200, setOf(today)), 5, 400.0, 1500,
            listOf(RecapWeightDay(today.minusDays(1), 100.0), RecapWeightDay(today, 99.8)),
            listOf(RecapActivityDay(today, 8000, 430)))
        assertEquals(2000.0, snapshot.confirmedAverageKcal!!, 0.001)
        assertEquals(3, snapshot.recordedDays)
        assertEquals(-0.2, snapshot.weightChange!!, 0.001)
        assertEquals(5, recapSections(snapshot, true).size)
        assertEquals(4, recapSections(snapshot, false).size)
        assertFalse(RecapSection.BODY in recapSections(snapshot, false))
        assertEquals(1080, RecapFormat.STORY.width)
        assertEquals(1920, RecapFormat.STORY.height)
        assertEquals(1350, RecapFormat.POST.height)
    }
}
