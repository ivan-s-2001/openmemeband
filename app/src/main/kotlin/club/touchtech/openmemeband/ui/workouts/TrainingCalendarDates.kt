package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymState
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

internal fun trainingDay(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

internal fun trainingWeek(date: LocalDate): List<LocalDate> {
    val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return (0L..6L).map(monday::plusDays)
}

internal data class TrainingDayMark(val planned: Boolean, val completed: Boolean)

internal fun trainingMarks(gym: GymState?, deviceDays: Set<LocalDate> = emptySet(), zone: ZoneId = ZoneId.systemDefault()): Map<LocalDate, TrainingDayMark> {
    val done = gym?.history.orEmpty().map { trainingDay(it.startMillis, zone) }.toSet() + deviceDays
    val finished = gym?.history.orEmpty().mapNotNull { it.appointmentId }.toSet()
    val planned = gym?.appointments.orEmpty().filterNot { it.id in finished }.map { it.date }.toSet()
    return (done + planned).associateWith { TrainingDayMark(it in planned, it in done) }
}

/** Same adaptive columns as Today, with room for the longer training titles. */
internal fun trainingTileColumns(contentWidth: Float, fontScale: Float): Int =
    club.touchtech.openmemeband.ui.components.adaptiveCardColumns(contentWidth, 172f, fontScale, 12f, 2)
