package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.ui.today.rollingWeekDates
import club.touchtech.openmemeband.ui.today.rollingWeekEnd
import java.time.LocalDate

/** Nutrition uses exactly the same rolling weeks as Today. */
internal fun nutritionWeekEnd(selected: LocalDate, today: LocalDate): LocalDate = rollingWeekEnd(selected, today)

internal fun nutritionWeekDates(selected: LocalDate, today: LocalDate): List<LocalDate> = rollingWeekDates(selected, today)
