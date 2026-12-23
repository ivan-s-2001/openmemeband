package club.touchtech.openmemeband.training

import club.touchtech.openmemeband.ui.workouts.TrainingDayMark
import club.touchtech.openmemeband.ui.workouts.trainingDay
import club.touchtech.openmemeband.ui.workouts.trainingMarks
import club.touchtech.openmemeband.ui.workouts.trainingWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TrainingCalendarTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val date = LocalDate.of(2026, 12, 23)
    private val start = Instant.parse("2026-12-22T22:30:00Z").toEpochMilli()
    private val program = GymProgram("p", "Strength", listOf(GymBlock("a", GymGroup.SINGLE, listOf("squat"),
        3, mapOf("squat" to GymValue(10, 10000)))))

    @Test fun weeksCanCrossMonthAndYearAndIncludeFuture() {
        assertEquals((28..31).map { LocalDate.of(2026, 12, it) } + (1..3).map { LocalDate.of(2027, 1, it) },
            trainingWeek(LocalDate.of(2027, 1, 1)))
        assertEquals(date, trainingDay(start, zone))
    }

    @Test fun completedAppointmentsNotStillMarkedAsPending() {
        val completed = GymAppointment("done", date, program)
        val session = GymSession("s", start, start + 1_000, 1, program.blocks, emptyList(), program.name, completed.id)
        val state = GymState(history = listOf(session), appointments = listOf(completed, GymAppointment("next", date.plusDays(2), program)))
        val marks = trainingMarks(state, zone = zone)
        assertEquals(TrainingDayMark(false, true), marks[date])
        assertEquals(TrainingDayMark(true, false), marks[date.plusDays(2)])
        assertFalse(marks.containsKey(date.plusDays(1)))
    }

    @Test fun planAndActualCanCoexistOnSameDateWithDeviceAndManualHistory() {
        val state = GymState(appointments = listOf(GymAppointment("future", date, program)),
            history = listOf(GymSession("s", start, start + 1_000, 1, program.blocks, emptyList())))
        assertEquals(mapOf(date to TrainingDayMark(true, true)), trainingMarks(state, setOf(date), zone))
        assertEquals(mapOf(date to TrainingDayMark(false, true)), trainingMarks(null, setOf(date), zone))
    }
}
