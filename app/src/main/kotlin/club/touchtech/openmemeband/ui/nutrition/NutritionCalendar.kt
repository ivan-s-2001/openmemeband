package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import club.touchtech.openmemeband.health.NutritionDayMark
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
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
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(painterResource(R.drawable.ic_chevron_left), previousLabel, tint = c.text)
            }
            val chooseLabel = stringResource(R.string.nutrition_choose_date)
            val dateLabel = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
            Column(Modifier.weight(1f).heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = chooseLabel) { choosing = true }
                .semantics { contentDescription = "$chooseLabel: $dateLabel" },
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(dateLabel,
                    style = Omb.text.cardTitle, color = c.text, textAlign = TextAlign.Center)
                if (date == today) Text(todayLabel, style = Omb.text.meta, color = c.textSecondary)
            }
            IconButton(onClick = onToday, enabled = date != today) {
                Icon(painterResource(R.drawable.ic_calendar_today), todayLabel,
                    tint = if (date != today) c.primary else c.textSecondary)
            }
            IconButton(onClick = onNext, enabled = days.last() < today) {
                Icon(painterResource(R.drawable.ic_chevron_right), nextLabel,
                    tint = if (days.last() < today) c.text else c.textSecondary.copy(alpha = .5f))
            }
        }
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
    if (choosing) PickDateDialog(date, onSelect, { choosing = false }, latest = today)
}
