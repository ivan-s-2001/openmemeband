package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.NutritionDayMark
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.today.RollingWeekStrip
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class NutritionCalendarMarks(val end: LocalDate, val marks: Map<LocalDate, NutritionDayMark>)

/** Common calendar header, with diary-specific food and water dots. */
@Composable
internal fun NutritionCalendar(date: LocalDate, stored: NutritionCalendarMarks?, onSelect: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val marks = stored?.takeIf { it.end == nutritionWeekEnd(date, today) }?.marks
    val c = Omb.colors
    val locale = LocalConfiguration.current.locales[0]
    RollingWeekStrip(
        date, onSelect,
        description = { day ->
            val mark = marks?.get(day)
            val details = if (marks == null) "" else listOfNotNull(
                stringResource(R.string.nutrition_calendar_food_logged).takeIf { mark?.food == true },
                stringResource(R.string.nutrition_calendar_water_logged).takeIf { mark?.water == true },
            ).ifEmpty { listOf(stringResource(R.string.nutrition_calendar_empty)) }.joinToString(", ")
            listOf(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)), details)
                .filter(String::isNotEmpty).joinToString(", ")
        },
        dots = { day, on ->
            val mark = marks?.get(day)
            val muted = if (on) c.onPrimary.copy(alpha = .30f) else c.primary.copy(alpha = if (c.isDark) .25f else .20f)
            listOf(
                if (mark?.food == true) { if (on) c.sunContainer else c.primary } else muted,
                if (mark?.water == true) { if (on) c.mintContainer else c.onMintContainer } else muted,
            )
        },
    )
}
