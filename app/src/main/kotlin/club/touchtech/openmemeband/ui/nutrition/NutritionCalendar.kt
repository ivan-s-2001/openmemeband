package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.NutritionDayMark
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.today.weekdayLetter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class NutritionCalendarMarks(val end: LocalDate, val marks: Map<LocalDate, NutritionDayMark>)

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
    val dateLabel = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    val selectedLabel = if (date == today) "${stringResource(R.string.nutrition_today)} · $dateLabel" else dateLabel
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.nutrition_previous_week), tint = c.text)
            }
            Text(selectedLabel, Modifier.weight(1f).clip(CircleShape).clickable(onClick = onToday).padding(vertical = 10.dp),
                style = Omb.text.cardTitle, color = c.text, textAlign = TextAlign.Center)
            val canNext = days.last() < today
            IconButton(onClick = onNext, enabled = canNext) {
                Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.nutrition_next_week),
                    tint = if (canNext) c.text else c.textSecondary.copy(alpha = .4f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            days.forEach { day ->
                val isSelected = day == date
                val mark = marks?.get(day)
                val details = if (marks == null) "" else listOfNotNull(
                    stringResource(R.string.nutrition_calendar_food_logged).takeIf { mark?.food == true },
                    stringResource(R.string.nutrition_calendar_water_logged).takeIf { mark?.water == true },
                ).ifEmpty { listOf(stringResource(R.string.nutrition_calendar_empty)) }.joinToString(", ")
                val label = listOf(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)), details).filter(String::isNotEmpty).joinToString(", ")
                val foreground = if (isSelected) c.onPrimary else c.text
                val muted = if (isSelected) c.onPrimary.copy(alpha = .24f) else c.textSecondary.copy(alpha = .18f)
                Column(
                    Modifier.weight(1f).clip(CircleShape)
                        .background(if (isSelected) c.primary else Color.Transparent)
                        .clickable(role = Role.Tab) { onSelect(day) }
                        .semantics { selected = isSelected; contentDescription = label }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(weekdayLetter(day), style = Omb.text.meta, color = if (isSelected) foreground else c.textSecondary)
                    Text(day.dayOfMonth.toString(), style = Omb.text.chip.copy(fontSize = 17.sp), color = foreground)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        CalendarDot(if (mark?.food == true) { if (isSelected) c.onPrimary else c.primary } else muted)
                        CalendarDot(if (mark?.water == true) { if (isSelected) c.mintContainer else c.onMintContainer } else muted)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
            CalendarLegend(c.primary, stringResource(R.string.nutrition_calendar_food))
            CalendarLegend(c.onMintContainer, stringResource(R.string.nutrition_water))
        }
    }
}

@Composable
private fun CalendarDot(color: Color) {
    Box(Modifier.size(6.dp).clip(CircleShape).background(color))
}

@Composable
private fun CalendarLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        CalendarDot(color)
        Text(label, style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
}
