package club.touchtech.openmemeband.ui.bandsettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.features.AodSettings
import club.touchtech.openmemeband.protocol.features.DayTime
import club.touchtech.openmemeband.ui.alerts.TimeField
import club.touchtech.openmemeband.ui.alerts.TimePickerDialog
import club.touchtech.openmemeband.ui.alerts.clockText
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.TileCard
import club.touchtech.openmemeband.ui.theme.Omb

/**
 * Always-on display: Off / Smart / Scheduled, and the window when scheduled. Each change is
 * written at once through [onSave] (the band's value with only that change patched in).
 */
@Composable
internal fun AodCard(aod: AodSettings, onSave: (AodSettings) -> Unit) {
    val c = Omb.colors
    var picking by remember { mutableStateOf<Boolean?>(null) }
    TileCard(color = c.primaryContainer, modifier = Modifier.fillMaxWidth(), padding = 18.dp,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text(stringResource(R.string.bandsettings_aod_title), style = Omb.text.cardTitle.copy(fontSize = 18.sp), color = c.onPrimaryContainer)
            Text(stringResource(R.string.bandsettings_aod_sub), style = Omb.text.rowSub, color = c.onPrimaryContainer)
        }
        val options = listOf(
            AodSettings.OFF to R.string.bandsettings_aod_off,
            AodSettings.SMART to R.string.bandsettings_aod_smart,
            AodSettings.SCHEDULED to R.string.bandsettings_aod_scheduled,
        )
        Segmented(
            options.map { (mode, label) -> mode to stringResource(label) },
            selected = aod.mode, onSelect = { if (aod.mode != it) onSave(aod.copy(mode = it)) },
            modifier = Modifier.fillMaxWidth(), equalWidth = true, trackColor = c.surface,
        )
        when (aod.mode) {
            AodSettings.SCHEDULED -> EqualHeightCards(listOf(true, false), minWidth = 144.dp) { start, modifier ->
                TimeField(stringResource(if (start) R.string.set_from else R.string.set_until),
                    clockText(if (start) aod.start.hour * 60 + aod.start.minute else aod.end.hour * 60 + aod.end.minute), modifier) { picking = start }
            }
            AodSettings.SMART -> Text(stringResource(R.string.bandsettings_aod_smart_note), style = Omb.text.rowSub, color = c.onPrimaryContainer)
            AodSettings.OFF -> Unit
            else -> Text(stringResource(R.string.bandsettings_aod_unknown, aod.mode), style = Omb.text.rowSub, color = c.onPrimaryContainer)
        }
    }

    val start = picking ?: return
    val t = if (start) aod.start else aod.end
    TimePickerDialog(
        minute = t.hour * 60 + t.minute,
        onPick = { m ->
            picking = null
            val picked = DayTime(m / 60, m % 60)
            if (picked != t) onSave(if (start) aod.withStart(picked) else aod.withEnd(picked))
        },
        onDismiss = { picking = null },
    )
}
