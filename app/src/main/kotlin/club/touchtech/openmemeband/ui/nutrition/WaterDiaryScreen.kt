package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.MAX_WATER_ML
import club.touchtech.openmemeband.health.WaterDay
import club.touchtech.openmemeband.health.WaterEntry
import club.touchtech.openmemeband.health.waterTotalAfterChange
import club.touchtech.openmemeband.health.waterTotalAfterEntryEdit
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.DeleteIconButton
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.TileCard
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.Track
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun WaterDiaryPage(day: LocalDate, vm: NutritionViewModel, back: () -> Unit) {
    val state = remember(day) { vm.waterDay(day) }
    val data by state.collectAsStateWithLifecycle(initialValue = null)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val dateLabel = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
    var sheet by rememberSaveable(day.toString()) { mutableStateOf("") }
    var selectedId by rememberSaveable(day.toString()) { mutableStateOf<Long?>(null) }
    var selectedMl by rememberSaveable(day.toString()) { mutableStateOf<Int?>(null) }
    var expectedGoal by rememberSaveable(day.toString()) { mutableStateOf<Int?>(null) }
    val editable = !day.isAfter(LocalDate.now())
    fun close() { sheet = ""; selectedId = null; selectedMl = null; vm.clearError() }
    NutritionPage(stringResource(R.string.nutrition_water), back, subtitle = dateLabel) {
        val diary = data
        if (diary == null) {
            Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        } else {
            WaterSummary(diary, if (editable) { {
                vm.clearError(); expectedGoal = diary.goal; sheet = "goal"
            } } else null)
            if (editable) {
                SectionTitle(stringResource(R.string.nutrition_water_add_title))
                TileCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EqualHeightCards(listOf(150, 250, 500), maxColumns = 3, minWidth = 84.dp, gap = 6.dp) { ml, modifier ->
                        PillButton(stringResource(R.string.nutrition_water_quick, ml), { vm.addWater(day, ml) },
                            modifier, style = PillStyle.TONAL, container = Omb.colors.mintContainer,
                            content = Omb.colors.onMintContainer, enabled = !busy && waterTotalAfterChange(diary.total, ml) != null)
                    }
                    if (diary.total < MAX_WATER_ML) PillButton(stringResource(R.string.nutrition_water_other),
                        { vm.clearError(); sheet = "add" }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
                }
            }
            SectionTitle(stringResource(R.string.water_diary_log))
            if (diary.entries.isEmpty()) TileCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.water_diary_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            } else RowGroup {
                for (entry in diary.entries) row {
                    ListRow(stringResource(R.string.nutrition_water_ml, entry.ml), waterEntrySubtitle(day, entry),
                        onClick = if (editable) { {
                            vm.clearError(); selectedId = entry.id; selectedMl = entry.ml; sheet = "edit"
                        } } else null,
                        enabled = !busy, leading = {
                            IconTile(R.drawable.ic_water_drop, Omb.colors.mintContainer, Omb.colors.onMintContainer)
                        }, trailing = if (editable) ({
                            Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.water_edit_entry), tint = Omb.colors.textSecondary)
                            DeleteIconButton(stringResource(R.string.nutrition_delete), {
                                vm.clearError(); selectedId = entry.id; selectedMl = entry.ml; sheet = "delete"
                            }, enabled = !busy)
                        }) else null)
                }
            }
            if (sheet.isEmpty()) ErrorLine(failed)
            when (sheet) {
                "add" -> WaterAmountSheet(diary, null, busy, failed, { if (!busy) close() }) { ml ->
                    vm.addWater(day, ml, ::close)
                }
                "edit", "delete" -> {
                    val entry = diary.entries.find { it.id == selectedId && it.ml == selectedMl }
                    if (entry == null) OmbDialog({ if (!busy) close() }, confirmButton = {
                        PillButton(stringResource(R.string.cancel), ::close, style = PillStyle.TEXT)
                    }) { Text(stringResource(R.string.nutrition_water_changed)) }
                    else if (sheet == "edit") WaterAmountSheet(diary, entry, busy, failed, { if (!busy) close() }) { ml ->
                        vm.editWater(day, entry, ml, ::close)
                    } else OmbDialog({ if (!busy) close() }, title = {
                        Text(stringResource(R.string.nutrition_delete))
                    }, confirmButton = {
                        DeleteButton(stringResource(R.string.nutrition_delete), { vm.removeWater(day, entry, ::close) }, enabled = !busy, confirmed = true)
                    }, dismissButton = {
                        PillButton(stringResource(R.string.cancel), ::close, style = PillStyle.TEXT, enabled = !busy)
                    }) {
                        Text(stringResource(R.string.water_delete_confirm, entry.ml))
                        ErrorLine(failed)
                    }
                }
                "goal" -> WaterGoalSheet(day == LocalDate.now(), expectedGoal, diary.goal, busy, failed, { if (!busy) close() }) { goal ->
                    vm.saveWaterGoal(day, expectedGoal, goal, ::close)
                }
            }
        }
    }
}

@Composable
private fun WaterSummary(diary: WaterDay, onGoal: (() -> Unit)?) {
    val goal = diary.goal
    val c = Omb.colors
    TileCard(color = c.mintContainer, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.nutrition_water_ml, diary.total), style = Omb.text.figureL, color = c.onMintContainer)
        if (goal != null) {
            Text(stringResource(R.string.nutrition_compact_water, diary.total, goal), style = Omb.text.rowSub, color = c.onMintContainer)
            Track(nutritionProgress(diary.total.toDouble(), goal.toDouble()) ?: 0f, c.onMintContainer.copy(alpha = .15f), c.onMintContainer, 7.dp)
            Text(when {
                diary.total < goal -> stringResource(R.string.nutrition_water_left, goal - diary.total)
                diary.total == goal -> stringResource(R.string.nutrition_water_goal_met)
                else -> stringResource(R.string.nutrition_water_goal_exceeded, diary.total - goal)
            }, style = Omb.text.rowSub, color = c.onMintContainer)
        } else Text(stringResource(R.string.nutrition_water_no_goal), style = Omb.text.rowSub, color = c.onMintContainer)
        if (onGoal != null) PillButton(stringResource(if (goal == null) R.string.nutrition_water_set_goal else R.string.water_edit_goal),
            onGoal, style = PillStyle.TONAL, icon = R.drawable.ic_edit, container = c.surface, content = c.text)
    }
}

@Composable
private fun waterEntrySubtitle(day: LocalDate, entry: WaterEntry): String {
    val millis = entry.recordedAt ?: return stringResource(R.string.water_diary_previous)
    val recorded = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val locale = LocalConfiguration.current.locales[0]
    val label = if (recorded.toLocalDate() == day) recorded.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    else recorded.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale))
    return if (recorded.toLocalDate() == day) label else stringResource(R.string.water_diary_recorded, label)
}

@Composable
private fun WaterAmountSheet(diary: WaterDay, entry: WaterEntry?, busy: Boolean, failed: Boolean, dismiss: () -> Unit, save: (Int) -> Unit) {
    var amount by rememberSaveable(entry?.id) { mutableStateOf(entry?.ml?.toString() ?: "") }
    val ml = amount.toIntOrNull()?.takeIf { it in 1..MAX_WATER_ML }
    val result = ml?.let { if (entry == null) waterTotalAfterChange(diary.total, it) else waterTotalAfterEntryEdit(diary.total, entry.ml, it) }
    OmbSheet(dismiss) {
        Text(stringResource(if (entry == null) R.string.nutrition_water_add_title else R.string.water_edit_entry), style = Omb.text.sheetTitle, color = Omb.colors.text)
        NutritionField(stringResource(R.string.nutrition_water_amount), amount, keyboard = KeyboardType.Number, onChange = { amount = it.filter(Char::isDigit).take(5) })
        if (result != null) Text(stringResource(R.string.water_diary_total_after, result), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        ErrorLine(failed)
        PillButton(stringResource(if (entry == null) R.string.nutrition_add else R.string.nutrition_save),
            { ml?.let(save) }, Modifier.fillMaxWidth(), large = true, enabled = !busy && result != null)
    }
}

@Composable
private fun WaterGoalSheet(today: Boolean, expected: Int?, current: Int?, busy: Boolean, failed: Boolean, dismiss: () -> Unit, save: (Int?) -> Unit) {
    var amount by rememberSaveable { mutableStateOf(expected?.toString() ?: "") }
    val ml = amount.toIntOrNull()?.takeIf { it in 1..MAX_WATER_ML }
    OmbSheet(dismiss) {
        Text(stringResource(if (today) R.string.water_daily_goal else R.string.water_dated_goal), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(if (today) R.string.water_daily_goal_hint else R.string.water_dated_goal_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        NutritionField(stringResource(R.string.nutrition_water_amount), amount, keyboard = KeyboardType.Number, onChange = { amount = it.filter(Char::isDigit).take(5) })
        if (current != expected) Text(stringResource(R.string.water_goal_changed), style = Omb.text.rowSub, color = Omb.colors.error)
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { ml?.let(save) }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && current == expected && ml != null && ml != current)
        if (current != null) PillButton(stringResource(R.string.water_remove_goal), { save(null) }, Modifier.fillMaxWidth(),
            style = PillStyle.TEXT, enabled = !busy && current == expected)
    }
}
