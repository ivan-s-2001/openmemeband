package club.touchtech.openmemeband.ui.nutrition

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Rolling seven-day pages anchored to today, like the Today tab: no future dates. */
internal fun nutritionWeekEnd(selected: LocalDate, today: LocalDate): LocalDate {
    val daysAgo = ChronoUnit.DAYS.between(minOf(selected, today), today)
    return today.minusWeeks(daysAgo / 7)
}

internal fun nutritionWeekDates(selected: LocalDate, today: LocalDate): List<LocalDate> {
    val end = nutritionWeekEnd(selected, today)
    return (6L downTo 0L).map(end::minusDays)
}
