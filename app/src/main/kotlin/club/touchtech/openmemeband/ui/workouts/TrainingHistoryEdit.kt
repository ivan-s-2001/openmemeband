package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.gymSearchScore
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.util.UUID

/** An independent working copy; closing it never edits a saved workout or program. */
@Composable
internal fun TrainingHistoryEdit(original: GymSession, state: GymState, busy: Boolean, onDismiss: () -> Unit, save: (GymSession) -> Unit) {
    var edited by remember(original.id) { mutableStateOf(original) }
    var selected by remember { mutableStateOf<GymEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    fun close() { if (edited == original) onDismiss() else confirmDiscard = true }
    fun replace(entry: GymEntry) { edited = edited.copy(entries = edited.entries.map { if (it.id == entry.id) entry else it }); selected = null }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ActionPage(stringResource(R.string.gym_edit_history), { close() }, footer = {
            PillButton(stringResource(R.string.gym_save), { save(edited) }, Modifier.fillMaxWidth(), large = true, enabled = !busy && edited != original && edited.entries.isNotEmpty())
            PillButton(stringResource(R.string.gym_add_exercises), { adding = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        }) {
            edited.blocks.filter { block -> edited.entries.any { it.slot.blockId == block.id } }.forEach { block ->
                item(key = block.id) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (block.exerciseIds.size > 1) SectionTitle(stringResource(R.string.gym_superset))
                        RowGroup {
                            block.exerciseIds.filter { id -> edited.entries.any { it.slot.blockId == block.id && it.slot.exerciseId == id } }.forEach { id ->
                                row { ListRow(gymName(block.exercise(id))) }
                                edited.entries.filter { it.slot.blockId == block.id && it.slot.exerciseId == id }.sortedBy { it.slot.round }.forEach { entry ->
                                    row {
                                        ListRow(stringResource(R.string.gym_round_only, entry.slot.round), valueLabel(entry.value), onClick = { selected = entry },
                                            trailing = { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.gym_edit_history), tint = Omb.colors.textSecondary) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        selected?.let { entry ->
            var value by remember(entry.id) { mutableStateOf(entry.value) }
            var kind by remember(entry.id) { mutableStateOf(entry.kind) }
            var remove by remember(entry.id) { mutableStateOf(false) }
            OmbSheet(onDismiss = { selected = null }) {
                Text(gymName(entry.exercise()), style = Omb.text.sheetTitle, color = Omb.colors.text)
                FastValueFields(entry.exercise().measure, entry.value, !busy) { value = it }
                SetKindSelector(kind, !busy) { kind = it }
                PillButton(stringResource(R.string.gym_save), { replace(entry.copy(value = value, kind = kind)) },
                    Modifier.fillMaxWidth(), large = true, enabled = !busy && value.validFor(entry.exercise()))
                if (edited.entries.size > 1) {
                    if (remove) Text(stringResource(R.string.gym_remove_history_set_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    DeleteButton(stringResource(R.string.gym_remove_history_set), {
                        if (remove) {
                            edited = edited.copy(entries = edited.entries.filterNot { it.id == entry.id })
                            selected = null
                        } else remove = true
                    }, Modifier.fillMaxWidth(), confirmed = remove, enabled = !busy)
                } else Text(stringResource(R.string.gym_remove_last_history_set_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
        }
        if (adding) QuickExerciseSheet(state, busy, onDismiss = { adding = false }) { exercise, _, value ->
            val block = GymBlock(UUID.randomUUID().toString(), GymGroup.SINGLE, listOf(exercise.id), 1, mapOf(exercise.id to value),
                exerciseDefinitions = mapOf(exercise.id to exercise))
            val entry = GymEntry(UUID.randomUUID().toString(), GymSlot(block.id, 1, exercise.id), value, original.endMillis, GymSetKind.WORKING, exercise)
            edited = edited.copy(blocks = edited.blocks + block, entries = edited.entries + entry)
            adding = false
        }
        if (confirmDiscard) OmbSheet(onDismiss = { confirmDiscard = false }) {
            Text(stringResource(R.string.gym_discard_program_changes), style = Omb.text.sheetTitle, color = Omb.colors.text)
            DeleteButton(stringResource(R.string.gym_discard), onDismiss, Modifier.fillMaxWidth(), confirmed = true)
            PillButton(stringResource(R.string.gym_cancel), { confirmDiscard = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }
}

/** User-approved normalization changes the catalog definition only; recorded IDs, units and values remain unchanged. */
@Composable
internal fun NormalizeExerciseSheet(exercise: GymExercise, state: GymState, busy: Boolean, close: () -> Unit, save: (GymExercise) -> Unit) {
    val matches = state.exercises.asSequence().filter { it.id != exercise.id && it.measure == exercise.measure && it.muscle != GymMuscle.UNKNOWN }.toList()
        .map { it to gymName(it) }.mapNotNull { (item, label) -> gymSearchScore(exercise.customName.orEmpty(), item.id, label)?.let { Triple(item, label, it) } }
        .sortedByDescending { it.third }.take(8)
    OmbSheet(onDismiss = close) {
        Text(gymName(exercise), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.gym_review_explanation), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (matches.isNotEmpty()) RowGroup {
            matches.forEach { (candidate, label, _) ->
                row {
                    TrainingExerciseRow(candidate, label, enabled = !busy, onClick = {
                        save(exercise.copy(muscle = candidate.muscle, category = candidate.category, equipment = candidate.equipment,
                            primaryMuscles = candidate.primaryMuscles, secondaryMuscles = candidate.secondaryMuscles,
                            reviewed = true, originId = candidate.originId ?: candidate.id, canonicalName = label.take(100)))
                    })
                }
            }
        }
        if (matches.isEmpty()) Text(stringResource(R.string.gym_catalog_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        PillButton(stringResource(R.string.gym_keep_original), { save(exercise.copy(reviewed = true)) }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
    }
}
