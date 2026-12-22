package club.touchtech.openmemeband.training

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class TrainingCountsTest {
    private val date = LocalDate.of(2026, 12, 22)
    private val start = Instant.parse("2026-12-22T10:00:00Z").toEpochMilli()
    private fun interval(minutes: Int, duration: Int, band: Boolean) =
        TrainingInterval(start + minutes * 60_000L, start + (minutes + duration) * 60_000L, band)

    @Test fun oneManualSessionAndItsTwoBandSegmentsCountOnce() {
        val sessions = listOf(interval(0, 60, false), interval(1, 25, true), interval(27, 30, true), interval(240, 40, true))
        assertEquals(mapOf(date to 2), uniqueWorkoutDays(sessions, ZoneOffset.UTC))
    }

    @Test fun independentRecordsAndTheNextDayAreCounted() {
        val sessions = listOf(interval(0, 20, false), interval(19, 20, true), interval(24 * 60, 30, false))
        assertEquals(mapOf(date to 2, date.plusDays(1) to 1), uniqueWorkoutDays(sessions, ZoneOffset.UTC))
    }
}
