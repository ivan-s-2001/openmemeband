package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymOccurrence
import club.touchtech.openmemeband.training.RegroupIssue
import club.touchtech.openmemeband.training.canRegroup
import club.touchtech.openmemeband.training.regroupIssue
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** Skulpt's selected-occurrence edit mode, using a local full-screen native editor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkoutGroupEditor(blocks: List<GymBlock>, locked: Set<String> = emptySet(), busy: Boolean = false,
    onDismiss: () -> Unit, onChange: (Set<GymOccurrence>, GymGroup?) -> Unit) {
    var selected by remember { mutableStateOf(setOf<GymOccurrence>()) }
    val choices = listOf(GymGroup.CIRCUIT).filter { !canRegroup(blocks, selected, null) && canRegroup(blocks, selected, it) }
    val ungroup = canRegroup(blocks, selected, null)
    val noAction = selected.isNotEmpty() && choices.isEmpty() && !ungroup
    val ungroupIssue = regroupIssue(blocks, selected, null)
    val issue = if (ungroupIssue == RegroupIssue.LIMIT) ungroupIssue else regroupIssue(blocks, selected, GymGroup.CIRCUIT)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ActionPage(stringResource(R.string.gym_manage_groups), onDismiss, footer = {
            if (selected.isNotEmpty()) {
                Text(stringResource(R.string.gym_selected_count, selected.size), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                if (ungroup) PillButton(stringResource(R.string.gym_ungroup), { onChange(selected, null) }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    choices.forEach { group ->
                        PillButton(stringResource(R.string.gym_combine), { onChange(selected, group) }, style = if (choices.size == 1) PillStyle.FILLED else PillStyle.TONAL, enabled = !busy)
                    }
                }
                if (noAction) Text(stringResource(when (issue) {
                    RegroupIssue.DUPLICATE -> R.string.gym_group_duplicate
                    RegroupIssue.ROUNDS -> R.string.gym_group_round_mismatch
                    RegroupIssue.LIMIT -> R.string.gym_group_limit
                    else -> R.string.gym_group_selection_invalid
                }), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
        }) {
            blocks.forEach { block ->
                item(key = block.id) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (block.group != GymGroup.SINGLE) SectionTitle(groupLabel(block.group))
                        RowGroup {
                            block.exerciseIds.forEach { id ->
                                row {
                                    val ref = GymOccurrence(block.id, id)
                                    val checked = ref in selected
                                    val label = if (block.id in locked) stringResource(R.string.gym_group_locked)
                                    else block.plannedRounds?.let { stringResource(R.string.gym_planned_rounds, it) }
                                    ListRow(gymName(block.exercise(id)), label, enabled = !busy && block.id !in locked,
                                        onClick = { selected = if (checked) selected - ref else selected + ref },
                                        trailing = { if (checked) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
