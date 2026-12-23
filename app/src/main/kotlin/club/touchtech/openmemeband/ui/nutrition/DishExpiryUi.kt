package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.DishExpiryState
import club.touchtech.openmemeband.protocol.nutrition.dishExpiryState
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
private fun expiryDateLabel(date: LocalDate): String =
    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))

@Composable
internal fun DishExpiryEditor(date: LocalDate?, enabled: Boolean, change: (LocalDate?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    RowGroup {
        row {
            NavRow(stringResource(R.string.dish_expiry_title),
                date?.let { expiryDateLabel(it) } ?: stringResource(R.string.dish_expiry_not_set),
                icon = R.drawable.ic_calendar_today, enabled = enabled, onClick = { picking = true })
        }
        if (date != null) row {
            PillButton(stringResource(R.string.dish_expiry_clear), { change(null) }, Modifier.fillMaxWidth(),
                style = PillStyle.TEXT, enabled = enabled)
        }
    }
    Text(stringResource(R.string.dish_expiry_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (picking && enabled) PickDateDialog(date ?: LocalDate.now(), { change(it) }, { picking = false })
}

@Composable
internal fun DishExpiryLine(date: LocalDate?, activeStock: Boolean) {
    if (date == null) return
    val state = dishExpiryState(date, LocalDate.now())
    val label = when {
        !activeStock || state == DishExpiryState.LATER -> stringResource(R.string.dish_expiry_date, expiryDateLabel(date))
        state == DishExpiryState.PASSED -> stringResource(R.string.dish_expiry_passed, expiryDateLabel(date))
        state == DishExpiryState.TODAY -> stringResource(R.string.dish_expiry_today)
        else -> stringResource(R.string.dish_expiry_tomorrow)
    }
    Text(label, style = Omb.text.rowSub,
        color = if (activeStock && state == DishExpiryState.PASSED) Omb.colors.error
        else if (activeStock && state in setOf(DishExpiryState.TODAY, DishExpiryState.TOMORROW)) Omb.colors.primary
        else Omb.colors.textSecondary)
}
