package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymCatalog
import club.touchtech.openmemeband.training.GymCategory
import club.touchtech.openmemeband.training.GymEquipment
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.training.completed
import club.touchtech.openmemeband.training.gymTotals
import club.touchtech.openmemeband.ui.alerts.SearchField
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.InfoChip
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.math.BigDecimal
import kotlinx.coroutines.delay

@Composable
internal fun gymName(exercise: GymExercise): String = exercise.customName ?: stringResource(gymNames.getValue(exercise.id))

@Composable
internal fun groupLabel(group: GymGroup): String = stringResource(when (group) {
    GymGroup.SINGLE -> R.string.gym_single
    GymGroup.SUPERSET -> R.string.gym_superset
    GymGroup.TRISET -> R.string.gym_triset
    GymGroup.CIRCUIT -> R.string.gym_circuit
})

private fun kg(grams: Int) = BigDecimal(grams).movePointLeft(3).stripTrailingZeros().toPlainString()
private fun clock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    return if (safe >= 3600) "%d:%02d:%02d".format(safe / 3600, (safe / 60) % 60, safe % 60)
    else "%02d:%02d".format(safe / 60, safe % 60)
}

@Composable
internal fun valueLabel(value: GymValue): String = when {
    value.seconds != null -> clock(value.seconds.toLong())
    value.grams != null -> stringResource(R.string.gym_reps_kg, value.reps ?: 0, kg(value.grams))
    else -> stringResource(R.string.gym_reps_value, value.reps ?: 0)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualTrainingPanel(state: GymState?, busy: Boolean, failed: Boolean, bpm: Int?, act: (GymAction) -> Unit, retry: () -> Unit,
    exerciseOnly: Boolean, openExercise: (String) -> Unit) {
    val n = nav
    val draft = state?.draft
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var undo by rememberSaveable { mutableStateOf<String?>(null) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now by produceState(System.currentTimeMillis(), draft?.id, lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
        if (draft != null && lifecycle.isAtLeast(Lifecycle.State.STARTED)) while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (failed) {
            Text(stringResource(R.string.gym_save_failed), style = Omb.text.rowSub, color = Omb.colors.error)
            PillButton(stringResource(R.string.gym_reload), retry, enabled = !busy, style = PillStyle.TONAL)
        }
        if (state == null) return@Column
        if (draft == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                club.touchtech.openmemeband.ui.components.IconTile(R.drawable.ic_nav_workouts)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.gym_title), style = Omb.text.cardTitle, color = Omb.colors.text)
                    Text(stringResource(R.string.gym_intro), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                }
            }
            PillButton(stringResource(R.string.gym_start), { act(GymAction.Start) }, Modifier.fillMaxWidth(), enabled = !busy)
            return@Column
        }
        DetailCard {
            draft.programName?.let { Text(it, style = Omb.text.cardTitle, color = Omb.colors.text) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(clock(draft.elapsedSeconds(now)), style = Omb.text.figureL, color = Omb.colors.text)
                    if (bpm != null && bpm > 0) InfoChip(stringResource(R.string.workouts_value_bpm, bpm))
                }
                PillButton(stringResource(if (draft.pausedAt != null) R.string.gym_resume else R.string.gym_pause),
                    { act(GymAction.TogglePause) }, style = PillStyle.TONAL, enabled = !busy)
            }
            if (!exerciseOnly && draft.entries.isNotEmpty()) {
                val totals = remember(draft.entries) { gymTotals(draft.entries) }
                EqualHeightCards(listOf(stringResource(R.string.gym_metric_working_sets) to totals.sets.toString(),
                    stringResource(R.string.gym_reps) to totals.reps.toString()), maxColumns = 2, minWidth = 128.dp) { (label, value), modifier ->
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(value, style = Omb.text.rowTitle, color = Omb.colors.text)
                        Text(label, style = Omb.text.meta, color = Omb.colors.textSecondary)
                    }
                }
            }
        }
        val rest = draft.remainingRest(now)
        if (rest > 0) TrainingRestCard(rest, !busy, act)
        val slot = draft.slot
        val currentBlock = draft.selectedBlock
        if (!exerciseOnly && slot != null && currentBlock != null && !draft.completed(currentBlock)) DetailCard {
            Text(stringResource(R.string.gym_set_current), style = Omb.text.rowSub, color = Omb.colors.primary)
            Text(gymName(currentBlock.exercise(slot.exerciseId)), style = Omb.text.cardTitle, color = Omb.colors.text)
            currentBlock.targetFor(slot.round, slot.exerciseId)?.let {
                Text(stringResource(R.string.gym_target_value, valueLabel(it)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            PillButton(stringResource(R.string.gym_open_set), { openExercise(currentBlock.id) }, Modifier.fillMaxWidth(), enabled = !busy)
        }
        if (exerciseOnly && slot != null && currentBlock != null && !draft.completed(currentBlock)) DetailCard {
            val exercise = currentBlock.exercise(slot.exerciseId)
            val block = checkNotNull(draft.selectedBlock)
            val previous = state.draft?.entries?.lastOrNull { it.slot.exerciseId == exercise.id }
                ?: state.history.firstNotNullOfOrNull { session -> session.entries.lastOrNull { it.slot.exerciseId == exercise.id } }
            Text(gymName(exercise), style = Omb.text.cardTitle, color = Omb.colors.text)
            Text(muscleSubtitle(exercise), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            RowGroup(container = Omb.colors.surface) {
                row { NavRow(stringResource(R.string.gym_exercise_info), icon = R.drawable.ic_nav_workouts) { n.push(Route.TrainingExercise(exercise.id)) } }
            }
            val target = block.targetFor(slot.round, exercise.id)
            Text(if (block.plannedRounds != null) stringResource(R.string.gym_round_progress, slot.round, block.plannedRounds)
            else stringResource(R.string.gym_round_only, slot.round), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            if (target != null) Text(stringResource(R.string.gym_target_value, valueLabel(target)), style = Omb.text.rowTitle, color = Omb.colors.primary)
            if (previous != null) {
                Text(stringResource(R.string.gym_previous_actual, valueLabel(previous.value)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            if (block.exerciseIds.size > 1) {
                RowGroup(container = Omb.colors.surface) {
                    block.exerciseIds.forEach { id ->
                        row {
                            val completed = draft.entries.any { it.slot.blockId == block.id && it.slot.round == slot.round && it.slot.exerciseId == id }
                            ListRow(gymName(block.exercise(id)), stringResource(when {
                                completed -> R.string.gym_set_completed
                                id == slot.exerciseId -> R.string.gym_set_current
                                else -> R.string.gym_set_next
                            }), trailing = {
                                if (completed) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                            })
                        }
                    }
                }
            }
            val measured = draft.cardioSeconds(now)
            if (exercise.measure == GymMeasure.DURATION) {
                if (measured == null) PillButton(stringResource(R.string.gym_cardio_start), { act(GymAction.StartCardio(slot)) },
                    Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy && rest == 0 && draft.pausedAt == null)
                else {
                    Text(stringResource(R.string.gym_cardio_elapsed, clock(measured.toLong())), style = Omb.text.rowTitle, color = Omb.colors.primary)
                    PillButton(stringResource(R.string.gym_cardio_cancel), { act(GymAction.CancelCardio) }, style = PillStyle.TEXT, enabled = !busy)
                }
            }
            key(slot) {
                var kind by rememberSaveable { mutableStateOf(block.kindFor(slot.round, exercise.id)) }
                if (exercise.measure != GymMeasure.DURATION) SetKindSelector(kind, !busy && draft.pausedAt == null && rest == 0) { kind = it }
                SetFields(exercise, target ?: state.previous(exercise.id), measured, enabled = !busy && draft.pausedAt == null && rest == 0,
                    saveLabel = stringResource(R.string.gym_log), onSave = { act(GymAction.Record(slot, it, kind)) })
            }
        }
        if (exerciseOnly && currentBlock != null && draft.completed(currentBlock)) DetailCard {
            Text(stringResource(R.string.gym_plan_complete), style = Omb.text.cardTitle, color = Omb.colors.text)
            if ((currentBlock.plannedRounds ?: 30) < 30 && gymCanAdd(draft)) PillButton(stringResource(R.string.gym_add_round), {
                act(GymAction.AddRound(currentBlock.id))
            }, Modifier.fillMaxWidth(), enabled = !busy, style = PillStyle.TONAL)
        }
        if (!exerciseOnly && draft.blocks.isNotEmpty() && draft.blocks.all { draft.completed(it) }) DetailCard {
            Text(stringResource(R.string.gym_plan_complete), style = Omb.text.cardTitle, color = Omb.colors.text)
        }
        if (!exerciseOnly && draft.blocks.isNotEmpty()) {
            Text(stringResource(R.string.gym_blocks_title), style = Omb.text.rowTitle, color = Omb.colors.text)
            RowGroup {
                draft.blocks.forEach { block ->
                    row {
                        val label = block.exerciseIds.map { gymName(block.exercise(it)) }.joinToString(" · ")
                        val count = draft.entries.count { it.slot.blockId == block.id }
                        val meta = if (block.plannedRounds != null) stringResource(R.string.gym_block_plan_progress, count, block.plannedRounds * block.exerciseIds.size)
                        else stringResource(R.string.gym_block_meta, groupLabel(block.group), count)
                        ListRow(label, meta, enabled = !busy && (draft.cardioStartedAt == null || block.id == draft.selectedBlockId),
                            onClick = { openExercise(block.id) }, trailing = {
                                if (draft.completed(block) || draft.selectedBlockId == block.id) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                                else Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary)
                            })
                    }
                }
            }
        }
        if (!exerciseOnly && gymCanAdd(draft)) PillButton(stringResource(R.string.gym_add), { adding = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL,
            icon = R.drawable.ic_add, enabled = !busy && draft.pausedAt == null && draft.cardioStartedAt == null)

        if (exerciseOnly && gymShowDefaultRest(draft, rest)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.gym_default_rest, draft.restSeconds), style = Omb.text.rowSub, color = Omb.colors.textSecondary, modifier = Modifier.weight(1f))
            PillButton("−15", { act(GymAction.SetRest(draft.restSeconds - 15)) }, style = PillStyle.TONAL, enabled = !busy)
            PillButton("+15", { act(GymAction.SetRest(draft.restSeconds + 15)) }, style = PillStyle.TONAL, enabled = !busy)
        }
        val shownEntries = if (exerciseOnly) draft.entries.filter { it.slot.blockId == currentBlock?.id } else emptyList()
        if (shownEntries.isNotEmpty()) {
            Text(stringResource(R.string.gym_logged), style = Omb.text.rowTitle, color = Omb.colors.text)
            RowGroup {
                shownEntries.asReversed().forEach { entry ->
                    row {
                        ListRow(gymName(entry.exercise()), stringResource(R.string.gym_set_value, entry.slot.round, valueLabel(entry.value)) + " · " + setKindLabel(entry.kind),
                            enabled = !busy, onClick = { editing = entry.id }, trailing = {
                                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.gym_edit), tint = Omb.colors.textSecondary)
                            })
                    }
                }
            }
        }
        if (exerciseOnly && currentBlock != null && !draft.completed(currentBlock) && currentBlock.plannedRounds != null && currentBlock.plannedRounds < 30 && gymCanAdd(draft)) {
            PillButton(stringResource(R.string.gym_add_round), { act(GymAction.AddRound(currentBlock.id)) }, Modifier.fillMaxWidth(), enabled = !busy, style = PillStyle.TONAL)
        }
        if (!exerciseOnly && gymCanFinish(draft)) PillButton(stringResource(R.string.gym_finish), { act(GymAction.Finish) }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && draft.entries.isNotEmpty() && draft.cardioStartedAt == null)
        if (!exerciseOnly) DeleteButton(stringResource(R.string.gym_discard), { discard = true }, Modifier.fillMaxWidth(), enabled = !busy)
    }
    if (adding && draft != null && state != null) PickExercises(state.exercises, state.recent(), onDismiss = { adding = false }, onCreate = { act(GymAction.SaveExercise(it)) }) { group, ids ->
        act(if (group == GymGroup.SINGLE) GymAction.AddSingles(ids) else GymAction.AddBlock(group, ids)); adding = false
    }
    val entry = draft?.entries?.firstOrNull { it.id == editing }
    if (entry != null) OmbSheet(onDismiss = { editing = null }) {
        Text(gymName(entry.exercise()), style = Omb.text.sheetTitle, color = Omb.colors.text)
        key(entry.id) {
            var kind by rememberSaveable { mutableStateOf(entry.kind) }
            if (entry.exercise().measure != GymMeasure.DURATION) SetKindSelector(kind, !busy) { kind = it }
            SetFields(entry.exercise(), entry.value, null, !busy, stringResource(R.string.gym_save)) {
                act(GymAction.Correct(entry.id, it, kind)); editing = null
            }
        }
        if (draft != null && draft.entries.lastOrNull()?.id == entry.id && draft.pausedAt == null && draft.cardioStartedAt == null) {
            DeleteButton(stringResource(R.string.gym_undo_set), { undo = entry.id; editing = null }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
    if (undo != null) OmbSheet(onDismiss = { undo = null }) {
        Text(stringResource(R.string.gym_undo_set_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_undo_set), { undo?.let { act(GymAction.UndoLast(it)) }; undo = null }, Modifier.fillMaxWidth(), enabled = !busy, confirmed = true)
        PillButton(stringResource(R.string.gym_cancel), { undo = null }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
    if (discard && draft != null) OmbSheet(onDismiss = { discard = false }) {
        Text(stringResource(R.string.gym_discard_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_discard), { act(GymAction.Discard); discard = false }, Modifier.fillMaxWidth(), enabled = !busy, confirmed = true)
        PillButton(stringResource(R.string.gym_cancel), { discard = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainingRestCard(rest: Int, enabled: Boolean, act: (GymAction) -> Unit) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.gym_rest_title), style = Omb.text.tileLabel, color = c.onMintContainer)
        Text(clock(rest.toLong()), style = Omb.text.figureL, color = c.onMintContainer)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillButton(stringResource(R.string.gym_minus_seconds), { act(GymAction.AdjustRest(-15)) }, style = PillStyle.TONAL, enabled = enabled)
            PillButton(stringResource(R.string.gym_plus_seconds), { act(GymAction.AdjustRest(15)) }, style = PillStyle.TONAL, enabled = enabled)
            PillButton(stringResource(R.string.gym_skip_rest), { act(GymAction.SkipRest) }, enabled = enabled)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetFields(exercise: GymExercise, initial: GymValue, measured: Int?, enabled: Boolean, saveLabel: String, onSave: (GymValue) -> Unit) {
    var reps by rememberSaveable { mutableStateOf(initial.reps?.toString().orEmpty()) }
    var mass by rememberSaveable { mutableStateOf(initial.grams?.let(::kg).orEmpty()) }
    var seconds by rememberSaveable { mutableStateOf<String?>(null) }
    val duration = seconds ?: measured?.toString() ?: initial.seconds?.toString().orEmpty()
    val grams = remember(mass) { runCatching { BigDecimal(mass.replace(',', '.')).movePointRight(3).intValueExact() }.getOrNull() }
    val value = when (exercise.measure) {
        GymMeasure.LOAD, GymMeasure.ASSISTANCE -> GymValue(reps.toIntOrNull(), grams)
        GymMeasure.REPS -> GymValue(reps.toIntOrNull())
        GymMeasure.DURATION -> GymValue(seconds = duration.toIntOrNull())
    }
    if (exercise.measure == GymMeasure.DURATION) {
        NumberField(stringResource(R.string.gym_seconds), duration, { seconds = it }, Modifier.fillMaxWidth(), enabled)
        if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillButton("−60", { seconds = ((duration.toIntOrNull() ?: 60) - 60).coerceAtLeast(1).toString() }, style = PillStyle.TONAL, enabled = enabled)
            PillButton("+60", { seconds = ((duration.toIntOrNull() ?: 0) + 60).coerceAtMost(86400).toString() }, style = PillStyle.TONAL, enabled = enabled)
            if (measured != null && seconds != null) PillButton(stringResource(R.string.gym_use_timer), { seconds = null }, style = PillStyle.TEXT, enabled = enabled)
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fields = if (exercise.measure == GymMeasure.REPS) listOf(false) else listOf(false, true)
            val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else fields.size
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
                fields.forEach { weightField ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (weightField) {
                            NumberField(stringResource(if (exercise.measure == GymMeasure.ASSISTANCE) R.string.gym_assistance else R.string.gym_mass),
                                mass, { mass = it }, Modifier.fillMaxWidth(), enabled, decimal = true)
                            if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                PillButton("−2,5", { mass = kg(((grams ?: 0) - 2500).coerceAtLeast(0)) }, style = PillStyle.TONAL)
                                PillButton("+2,5", { mass = kg(((grams ?: 0) + 2500).coerceAtMost(1_000_000)) }, style = PillStyle.TONAL)
                            }
                        } else {
                            NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.fillMaxWidth(), enabled)
                            if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                PillButton("−1", { reps = ((reps.toIntOrNull() ?: 1) - 1).coerceAtLeast(1).toString() }, style = PillStyle.TONAL)
                                PillButton("+1", { reps = ((reps.toIntOrNull() ?: 0) + 1).coerceAtMost(999).toString() }, style = PillStyle.TONAL)
                            }
                        }
                    }
                }
            }
        }
    }
    PillButton(saveLabel, { onSave(value) }, Modifier.fillMaxWidth(), large = true, enabled = enabled && value.validFor(exercise))
}

@Composable
internal fun NumberField(label: String, value: String, change: (String) -> Unit, modifier: Modifier, enabled: Boolean, decimal: Boolean = false) {
    if (enabled) FilledField(label, value, { change(it.filter { c -> c.isDigit() || (decimal && c in ".,") }.take(8)) },
        modifier = modifier, keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, focusUnderlineOnly = true,
        container = Omb.colors.surface)
    else Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        Text(value, style = Omb.text.rowTitle, color = Omb.colors.text)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PickExercises(catalog: List<GymExercise>, recent: List<String>, onDismiss: () -> Unit, onCreate: ((GymExercise) -> Unit)? = null, maxSingles: Int = 50, onPick: (GymGroup, List<String>) -> Unit) {
    var group by remember { mutableStateOf(GymGroup.SINGLE) }
    var selected by remember { mutableStateOf(emptyList<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var muscle by remember { mutableStateOf<GymMuscle?>(null) }
    var specific by remember { mutableStateOf<TrainingMuscle?>(null) }
    var measureFilter by remember { mutableStateOf<GymMeasure?>(null) }
    var ownership by remember { mutableStateOf(ExerciseOwnership.ALL) }
    var categoryFilter by remember { mutableStateOf<GymCategory?>(null) }
    var equipmentFilter by remember { mutableStateOf<GymEquipment?>(null) }
    var creating by remember { mutableStateOf(false) }
    if (creating && onCreate != null) {
        CreateExerciseSheet(false, onDismiss = { creating = false }) {
            onCreate(it)
            query = ""
            muscle = null
            specific = null
            measureFilter = null
            ownership = ExerciseOwnership.ALL
            categoryFilter = null
            equipmentFilter = null
            creating = false
        }
        return
    }
    OmbSheet(onDismiss = onDismiss) {
        Text(stringResource(R.string.gym_add), style = Omb.text.sheetTitle, color = Omb.colors.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GymGroup.entries.forEach { option ->
                PillButton(groupLabel(option), { group = option; selected = emptyList() },
                    style = if (group == option) PillStyle.FILLED else PillStyle.TONAL)
            }
        }
        SearchField(query, { query = it }, placeholder = stringResource(R.string.gym_search))
        ExerciseGroupFilter(muscle, specific, measureFilter, ownership, categoryFilter, equipmentFilter) { g, m, tracking, own, c, e ->
            muscle = g; specific = m; measureFilter = tracking; ownership = own; categoryFilter = c; equipmentFilter = e
        }
        if (onCreate != null) PillButton(stringResource(R.string.gym_new_exercise), { creating = true }, Modifier.fillMaxWidth(),
            icon = R.drawable.ic_add, style = PillStyle.TONAL)
        val maxSelected = if (group == GymGroup.SINGLE) maxSingles else group.maximum
        val choices = (recent.mapNotNull { id -> catalog.firstOrNull { it.id == id } } + catalog).distinctBy { it.id }
            .filter { filteredExercise(it, muscle, specific, measureFilter, ownership, categoryFilter, equipmentFilter) }.map { it to gymName(it) }
            .filter { (_, name) -> name.contains(query.trim(), ignoreCase = true) }
        if (choices.isEmpty()) Text(stringResource(R.string.gym_catalog_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (selected.isNotEmpty()) {
            selected.forEachIndexed { index, id ->
                Text("${index + 1}. ${gymName(catalog.first { it.id == id })}", style = Omb.text.rowSub, color = Omb.colors.primary)
            }
            PillButton(stringResource(if (group == GymGroup.SINGLE) R.string.gym_add_selected else R.string.gym_add_group), { onPick(group, selected) }, Modifier.fillMaxWidth(), large = true,
                enabled = selected.size in group.minimum..maxSelected)
        }
        RowGroup {
            choices.forEach { (exercise, name) ->
                row {
                    val id = exercise.id
                    ListRow(name, muscleSubtitle(exercise), enabled = id in selected || selected.size < maxSelected, onClick = {
                        selected = if (id in selected) selected - id else (selected + id).take(maxSelected)
                    }, trailing = { if (id in selected) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary) })
                }
            }
        }
    }
}

@Composable
internal fun ManualTrainingHistoryCard(session: GymSession) {
    val n = nav
    RowGroup {
        row {
            NavRow(session.programName ?: stringResource(R.string.gym_history_item), stringResource(R.string.gym_history_summary,
                dayName(session.startMillis / 1000), clock(session.durationSeconds), session.entries.size),
                icon = R.drawable.ic_history) { n.push(Route.TrainingSession(session.id)) }
        }
    }
}

@Composable
internal fun setKindLabel(kind: GymSetKind): String = stringResource(when (kind) {
    GymSetKind.WORKING -> R.string.gym_set_working
    GymSetKind.WARMUP -> R.string.gym_set_warmup
    GymSetKind.DROP -> R.string.gym_set_drop
    GymSetKind.FAILURE -> R.string.gym_set_failure
})

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetKindSelector(kind: GymSetKind, enabled: Boolean, choose: (GymSetKind) -> Unit) {
    if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GymSetKind.entries.forEach { option ->
            PillButton(setKindLabel(option), { choose(option) }, style = if (option == kind) PillStyle.FILLED else PillStyle.TONAL)
        }
    } else Text(setKindLabel(kind), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
}

private val gymNames = mapOf(
    "treadmill" to R.string.gym_exercise_treadmill,
    "bike" to R.string.gym_exercise_bike,
    "elliptical" to R.string.gym_exercise_elliptical,
    "rowing" to R.string.gym_exercise_rowing,
    "squat" to R.string.gym_exercise_squat,
    "assisted_squat" to R.string.gym_exercise_assisted_squat,
    "leg_extension" to R.string.gym_exercise_leg_extension,
    "leg_curl" to R.string.gym_exercise_leg_curl,
    "leg_press" to R.string.gym_exercise_leg_press,
    "abduction" to R.string.gym_exercise_abduction,
    "adduction" to R.string.gym_exercise_adduction,
    "lat_pulldown" to R.string.gym_exercise_lat_pulldown,
    "close_pulldown" to R.string.gym_exercise_close_pulldown,
    "seated_row" to R.string.gym_exercise_seated_row,
    "pullover" to R.string.gym_exercise_pullover,
    "prone_row" to R.string.gym_exercise_prone_row,
    "chest_press" to R.string.gym_exercise_chest_press,
    "incline_press" to R.string.gym_exercise_incline_press,
    "cable_fly" to R.string.gym_exercise_cable_fly,
    "pec_deck" to R.string.gym_exercise_pec_deck,
    "push_up" to R.string.gym_exercise_push_up,
    "shoulder_press" to R.string.gym_exercise_shoulder_press,
    "lateral_raise" to R.string.gym_exercise_lateral_raise,
    "y_to_w" to R.string.gym_exercise_y_to_w,
    "biceps_curl" to R.string.gym_exercise_biceps_curl,
    "triceps_pushdown" to R.string.gym_exercise_triceps_pushdown,
    "crunch" to R.string.gym_exercise_crunch,
    "walking" to R.string.gym_exercise_walking,
    "running" to R.string.gym_exercise_running,
    "jump_rope" to R.string.gym_exercise_jump_rope,
    "stair_climber" to R.string.gym_exercise_stair_climber,
    "front_squat" to R.string.gym_exercise_front_squat,
    "goblet_squat" to R.string.gym_exercise_goblet_squat,
    "hack_squat" to R.string.gym_exercise_hack_squat,
    "bodyweight_squat" to R.string.gym_exercise_bodyweight_squat,
    "lunge" to R.string.gym_exercise_lunge,
    "bulgarian_split_squat" to R.string.gym_exercise_bulgarian_split_squat,
    "step_up" to R.string.gym_exercise_step_up,
    "romanian_deadlift" to R.string.gym_exercise_romanian_deadlift,
    "deadlift" to R.string.gym_exercise_deadlift,
    "sumo_deadlift" to R.string.gym_exercise_sumo_deadlift,
    "hip_thrust" to R.string.gym_exercise_hip_thrust,
    "glute_bridge" to R.string.gym_exercise_glute_bridge,
    "cable_kickback" to R.string.gym_exercise_cable_kickback,
    "standing_calf_raise" to R.string.gym_exercise_standing_calf_raise,
    "seated_calf_raise" to R.string.gym_exercise_seated_calf_raise,
    "pull_up" to R.string.gym_exercise_pull_up,
    "assisted_pull_up" to R.string.gym_exercise_assisted_pull_up,
    "chin_up" to R.string.gym_exercise_chin_up,
    "barbell_row" to R.string.gym_exercise_barbell_row,
    "dumbbell_row" to R.string.gym_exercise_dumbbell_row,
    "t_bar_row" to R.string.gym_exercise_t_bar_row,
    "straight_arm_pulldown" to R.string.gym_exercise_straight_arm_pulldown,
    "face_pull" to R.string.gym_exercise_face_pull,
    "hyperextension" to R.string.gym_exercise_hyperextension,
    "barbell_bench_press" to R.string.gym_exercise_barbell_bench_press,
    "dumbbell_bench_press" to R.string.gym_exercise_dumbbell_bench_press,
    "incline_dumbbell_press" to R.string.gym_exercise_incline_dumbbell_press,
    "decline_press" to R.string.gym_exercise_decline_press,
    "dumbbell_fly" to R.string.gym_exercise_dumbbell_fly,
    "dip" to R.string.gym_exercise_dip,
    "assisted_dip" to R.string.gym_exercise_assisted_dip,
    "incline_push_up" to R.string.gym_exercise_incline_push_up,
    "barbell_overhead_press" to R.string.gym_exercise_barbell_overhead_press,
    "dumbbell_overhead_press" to R.string.gym_exercise_dumbbell_overhead_press,
    "front_raise" to R.string.gym_exercise_front_raise,
    "reverse_fly" to R.string.gym_exercise_reverse_fly,
    "rear_delt_machine" to R.string.gym_exercise_rear_delt_machine,
    "shrug" to R.string.gym_exercise_shrug,
    "barbell_curl" to R.string.gym_exercise_barbell_curl,
    "hammer_curl" to R.string.gym_exercise_hammer_curl,
    "preacher_curl" to R.string.gym_exercise_preacher_curl,
    "cable_curl" to R.string.gym_exercise_cable_curl,
    "overhead_triceps_extension" to R.string.gym_exercise_overhead_triceps_extension,
    "skull_crusher" to R.string.gym_exercise_skull_crusher,
    "close_grip_bench_press" to R.string.gym_exercise_close_grip_bench_press,
    "triceps_kickback" to R.string.gym_exercise_triceps_kickback,
    "wrist_curl" to R.string.gym_exercise_wrist_curl,
    "reverse_wrist_curl" to R.string.gym_exercise_reverse_wrist_curl,
    "plank" to R.string.gym_exercise_plank,
    "side_plank" to R.string.gym_exercise_side_plank,
    "leg_raise" to R.string.gym_exercise_leg_raise,
    "hanging_knee_raise" to R.string.gym_exercise_hanging_knee_raise,
    "russian_twist" to R.string.gym_exercise_russian_twist,
    "cable_crunch" to R.string.gym_exercise_cable_crunch,
    "dead_bug" to R.string.gym_exercise_dead_bug,
    "bird_dog" to R.string.gym_exercise_bird_dog,
    "mountain_climber" to R.string.gym_exercise_mountain_climber,
)
