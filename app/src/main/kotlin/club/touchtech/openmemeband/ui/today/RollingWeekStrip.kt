package club.touchtech.openmemeband.ui.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

/** Rolling weeks end on today, today minus 7 days, etc. Both tabs use the same boundaries. */
internal fun rollingWeekEnd(selected: LocalDate, today: LocalDate): LocalDate =
    today.minusWeeks(ChronoUnit.DAYS.between(minOf(selected, today), today) / 7)

internal fun rollingWeekDates(selected: LocalDate, today: LocalDate): List<LocalDate> {
    val end = rollingWeekEnd(selected, today)
    return (6L downTo 0L).map(end::minusDays)
}

/** The one calendar header for health and nutrition. The displayed week follows selection;
 * navigation changes whole weeks, keeps the day position, and will not select a future date. */
@Composable
internal fun RollingWeekStrip(selected: LocalDate, onSelect: (LocalDate) -> Unit,
    earliest: LocalDate? = null,
    description: @Composable (LocalDate) -> String? = { null },
    dots: @Composable (LocalDate, Boolean) -> List<Color>) {
    val today = LocalDate.now()
    val days = rollingWeekDates(selected, today).filter { earliest == null || !it.isBefore(earliest) }
    val canNext = days.last() < today
    val canPrevious = earliest == null || days.first() > earliest
    val previous = { onSelect(earliest?.let { maxOf(selected.minusWeeks(1), it) } ?: selected.minusWeeks(1)) }
    val next = { onSelect(minOf(selected.plusWeeks(1), today)) }
    val goToday = { onSelect(today) }
    val locale = LocalConfiguration.current.locales[0]
    val previousLabel = stringResource(R.string.nutrition_previous_week)
    val nextLabel = stringResource(R.string.nutrition_next_week)
    val todayLabel = stringResource(R.string.nutrition_today)
    val chooseLabel = stringResource(R.string.calendar_choose_date)
    val selectedLabel = selected.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
    var picking by rememberSaveable { mutableStateOf(false) }
    CalendarWeekLayout(navigation = {
        WeekNavigationRow(
            range = weekRange(days.first(), days.last()),
            chooseLabel = chooseLabel, selectedLabel = selectedLabel, onChoose = { picking = true },
            previousLabel = previousLabel, onPrevious = previous, canPrevious = canPrevious,
            nextLabel = nextLabel, onNext = next, canNext = canNext,
            todayLabel = todayLabel, onToday = goToday.takeIf { selected != today },
        )
    }) {
        DayStripRow(days, selected, onSelect,
            modifier = Modifier.semantics {
                customActions = buildList {
                    if (canPrevious) add(CustomAccessibilityAction(previousLabel) { previous(); true })
                    if (canNext) add(CustomAccessibilityAction(nextLabel) { next(); true })
                    if (selected != today) add(CustomAccessibilityAction(todayLabel) { goToday(); true })
                }
            },
            description = description, dots = dots)
    }
    if (picking) PickDateDialog(selected, onSelect, { picking = false }, earliest = earliest, latest = today)
}

/** Week range and controls always precede the date buttons in every calendar tab. */
@Composable
internal fun CalendarWeekLayout(navigation: @Composable () -> Unit, dates: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        navigation()
        dates()
    }
}

/** Localized full month for an ordinary week, compact dates across month boundaries. */
@Composable
internal fun weekRange(first: LocalDate, last: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return if (first.month == last.month) {
        stringResource(R.string.today_day_range, first.dayOfMonth.toString(),
            last.format(DateTimeFormatter.ofPattern("d MMMM", locale)))
    } else dateRange(first, last)
}

/** Shared calendar navigation. The date range is centered between two equal rails.
 * When the today shortcut is absent there is no control or accessibility placeholder.
 * Narrow layouts wrap the localized range rather than displacing it. */
@Composable
internal fun WeekNavigationRow(range: String, chooseLabel: String, selectedLabel: String, onChoose: () -> Unit,
    previousLabel: String, onPrevious: () -> Unit, nextLabel: String, onNext: () -> Unit,
    todayLabel: String, onToday: (() -> Unit)? = null, canPrevious: Boolean = true, canNext: Boolean = true) {
    val c = Omb.colors
    val rail = if (onToday == null) 48.dp else 96.dp
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(rail), contentAlignment = Alignment.CenterStart) {
            IconButton(onClick = onPrevious, enabled = canPrevious) {
                Icon(painterResource(R.drawable.ic_chevron_left), previousLabel,
                    tint = if (canPrevious) c.text else c.textSecondary.copy(alpha = .5f))
            }
        }
        Column(Modifier.weight(1f).heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = chooseLabel, onClick = onChoose)
            .semantics { contentDescription = "$chooseLabel: $selectedLabel" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(range, style = Omb.text.cardTitle, color = c.text, textAlign = TextAlign.Center)
        }
        Row(Modifier.width(rail), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            if (onToday != null) IconButton(onClick = onToday) {
                Icon(painterResource(R.drawable.ic_calendar_today), todayLabel, tint = c.text)
            }
            IconButton(onClick = onNext, enabled = canNext) {
                Icon(painterResource(R.drawable.ic_chevron_right), nextLabel,
                    tint = if (canNext) c.text else c.textSecondary.copy(alpha = .5f))
            }
        }
    }
}
