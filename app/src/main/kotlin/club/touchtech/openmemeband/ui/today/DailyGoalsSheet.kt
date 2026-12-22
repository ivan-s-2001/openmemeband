package club.touchtech.openmemeband.ui.today

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.DailyGoalsDraft
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.settings.parseActivityTarget
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** Both entry points open this editor. Tapping the metric changes its target; selecting
 * the ring is independent. A draft can be dismissed without changing the saved profile. */
@Composable
fun DailyGoalsSheet(vm: TodayViewModel, onDismiss: () -> Unit, onRecommendations: (() -> Unit)? = null) {
    val c = Omb.colors
    val settings by vm.settings.collectAsStateWithLifecycle()
    var draft by remember {
        mutableStateOf(DailyGoalsDraft(settings.dailyGoals.map { it.kind }.ifEmpty { DailyGoal.DEFAULTS.map { it.kind } }))
    }
    var editing by remember { mutableStateOf<GoalKind?>(null) }
    var input by remember { mutableStateOf("") }
    var editingMoving by remember { mutableStateOf(false) }
    var movingEdit by remember { mutableStateOf<Int?>(null) }
    val moving = movingEdit ?: settings.profile?.goalMovingMinutes
    fun target(kind: GoalKind) = draft.edits[kind] ?: vm.target(kind)

    OmbSheet(onDismiss) {
        Text(stringResource(R.string.goals_editor_title), style = Omb.text.sheetTitle, color = c.text)
        if (editing != null || editingMoving) {
            val kind = editing
            val previous = kind?.let(::target) ?: moving ?: 1
            val range = kind?.let { it.min..it.max } ?: (1..1440)
            val parsed = parseActivityTarget(input, previous, range)
            Text(stringResource(kind?.label ?: R.string.prof_moving), style = Omb.text.cardTitle, color = c.text)
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.filter(Char::isDigit).take(6) },
                label = { Text(stringResource(kind?.unitLabel ?: R.string.profile_minutes_per_day)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = OmbShapes.small,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.profile_range, range.first, range.last), style = Omb.text.rowSub, color = c.textSecondary)
            PillButton(stringResource(R.string.goals_editor_done), {
                parsed?.let { value ->
                    if (kind != null) {
                        if (value != previous) draft = draft.edit(kind, value)
                    } else if (value != previous) movingEdit = value
                    editing = null
                    editingMoving = false
                }
            }, Modifier.fillMaxWidth(), enabled = parsed != null, large = true)
            PillButton(stringResource(R.string.cancel), { editing = null; editingMoving = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        } else {
            Text(stringResource(R.string.goals_editor_hint), style = Omb.text.body, color = c.textSecondary)
            Text(stringResource(R.string.goals_editor_visible, draft.selected.size, DailyGoal.MAX), style = Omb.text.cardTitle, color = c.text)
            RowGroup {
                draft.selected.forEachIndexed { index, kind ->
                    row {
                        EditableGoalRow(kind, target(kind), true, index > 0, draft.selected.size > 1,
                            { input = target(kind).toString(); editing = kind },
                            { draft = draft.moveEarlier(kind) }, { draft = draft.toggle(kind) })
                    }
                }
            }
            Text(stringResource(R.string.goals_editor_other), style = Omb.text.cardTitle, color = c.text)
            RowGroup {
                GoalKind.entries.filter { it !in draft.selected }.forEach { kind ->
                    row {
                        EditableGoalRow(kind, target(kind), false, false, draft.selected.size < DailyGoal.MAX,
                            { input = target(kind).toString(); editing = kind }, {}, { draft = draft.toggle(kind) })
                    }
                }
                if (moving != null) row {
                    ListRow(stringResource(R.string.prof_moving),
                        stringResource(R.string.profile_target_with_unit, moving, stringResource(R.string.profile_minutes_per_day)),
                        onClick = { input = moving.toString(); editingMoving = true },
                        trailing = { Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(20.dp), tint = c.textSecondary) })
                }
            }
            Text(stringResource(R.string.profile_custom_goals_hint), style = Omb.text.rowSub, color = c.textSecondary)
            if (draft.selected.size == DailyGoal.MAX) Text(stringResource(R.string.goals_editor_limit), style = Omb.text.rowSub, color = c.textSecondary)
            if (onRecommendations != null && draft.edits.isEmpty() && movingEdit == null && draft.selected == settings.dailyGoals.map { it.kind }) PillButton(stringResource(R.string.goals_editor_recommendations), onRecommendations, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
            PillButton(stringResource(R.string.today_goals_save), {
                vm.saveDailyGoals(draft, movingEdit)
                onDismiss()
            }, Modifier.fillMaxWidth(), large = true)
        }
    }
}

@Composable
private fun EditableGoalRow(
    kind: GoalKind, target: Int, visible: Boolean, canMove: Boolean, canToggle: Boolean,
    onEdit: () -> Unit, onMove: () -> Unit, onToggle: () -> Unit,
) {
    val c = Omb.colors
    val (disc, onDisc) = kind.discColors()
    ListRow(
        stringResource(kind.label),
        stringResource(R.string.profile_target_with_unit, target, stringResource(kind.unitLabel)),
        onClick = onEdit,
        leading = { IconTile(kind.icon, disc, onDisc) },
        trailing = {
            if (visible) IconButton(onMove, enabled = canMove, modifier = Modifier.size(44.dp)) {
                Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.goals_editor_move_up, stringResource(kind.label)),
                    Modifier.size(24.dp).rotate(-90f))
            }
            IconButton(onToggle, enabled = canToggle, modifier = Modifier.size(44.dp)) {
                Icon(painterResource(if (visible) R.drawable.ic_visibility_off else R.drawable.ic_add),
                    stringResource(if (visible) R.string.today_goals_remove else R.string.goals_editor_add, stringResource(kind.label)), Modifier.size(24.dp))
            }
        },
    )
}
