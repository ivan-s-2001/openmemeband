package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.NutritionDayMark
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.today.DayStripRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class NutritionCalendarMarks(val end: LocalDate, val marks: Map<LocalDate, NutritionDayMark>)

/** Same date strip as Today, with two diary-specific food/water marks. */
@Composable
internal fun NutritionCalendar(
    date: LocalDate,
    stored: NutritionCalendarMarks?,
    onSelect: (LocalDate) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    val today = LocalDate.now()
    val days = nutritionWeekDates(date, today)
    val marks = stored?.takeIf { it.end == days.last() }?.marks
    val c = Omb.colors
    val locale = LocalConfiguration.current.locales[0]
    val previousLabel = stringResource(R.string.nutrition_previous_week)
    val nextLabel = stringResource(R.string.nutrition_next_week)
    val todayLabel = stringResource(R.string.nutrition_today)
    DayStripRow(
        days, date, onSelect,
        modifier = Modifier.semantics {
            customActions = buildList {
                add(CustomAccessibilityAction(previousLabel) { onPrevious(); true })
                if (days.last() < today) add(CustomAccessibilityAction(nextLabel) { onNext(); true })
                if (date != today) add(CustomAccessibilityAction(todayLabel) { onToday(); true })
            }
        },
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
