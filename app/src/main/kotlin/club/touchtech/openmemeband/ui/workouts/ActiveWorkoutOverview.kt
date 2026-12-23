package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.completed
import club.touchtech.openmemeband.training.gymTotals
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.InfoChip
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.text.NumberFormat
import kotlinx.coroutines.delay

@Composable
internal fun workoutNow(draft: GymDraft?): Long {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now by produceState(System.currentTimeMillis(), draft?.id, lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
        if (draft != null && lifecycle.isAtLeast(Lifecycle.State.STARTED)) while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    return now
}

private fun number(value: Double) = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

@Composable
internal fun WorkoutMetrics(entries: List<GymEntry>, extra: List<Pair<String, String>> = emptyList()) {
    val totals = remember(entries) { gymTotals(entries) }
    val metrics = extra + listOf(stringResource(R.string.gym_metric_working_sets) to totals.sets.toString()) +
        listOfNotNull((stringResource(R.string.gym_reps) to totals.reps.toString()).takeIf { totals.reps > 0 },
            (stringResource(R.string.gym_metric_volume) to stringResource(R.string.gym_metric_kg, number(totals.externalKg))).takeIf { totals.externalKg > 0 },
            (stringResource(R.string.gym_measure_time) to gymClock(totals.durationSeconds)).takeIf { totals.durationSeconds > 0 })
    EqualHeightCards(metrics, maxColumns = 2, minWidth = 128.dp) { (label, value), modifier ->
        Column(modifier.clip(OmbShapes.tile).background(Omb.colors.surface).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = Omb.text.figureM, color = Omb.colors.text)
            Text(label, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
    }
}

@Composable
internal fun ActiveWorkoutOverview(state: GymState?, busy: Boolean, failed: Boolean, bpm: Int?, manual: ManualTrainingViewModel,
    back: () -> Unit, open: (String, String) -> Unit) {
    val draft = state?.draft
    val now = workoutNow(draft)
    var adding by rememberSaveable { mutableStateOf(false) }
    var grouping by rememberSaveable { mutableStateOf(false) }
    var finish by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var restSettings by rememberSaveable { mutableStateOf(false) }
    val current = draft?.slot?.takeIf { draft.selectedBlock?.let { !draft.completed(it) } == true }
    val title = draft?.programName ?: stringResource(R.string.gym_title)
    ActionPage(title, back, actions = {
        if (draft != null) IconButton(onClick = { manual.act(GymAction.TogglePause) }, enabled = !busy) {
            Icon(painterResource(if (draft.pausedAt == null) R.drawable.ic_pause else R.drawable.ic_play_arrow),
                stringResource(if (draft.pausedAt == null) R.string.gym_pause else R.string.gym_resume), tint = Omb.colors.text)
        }
    }, footer = {
        if (draft == null) PillButton(stringResource(R.string.gym_start), { manual.act(GymAction.Start) }, Modifier.fillMaxWidth(), large = true, enabled = !busy && state != null)
        else {
            if (gymCanFinish(draft)) PillButton(stringResource(R.string.gym_finish), {
                if (draft.blocks.any { it.plannedRounds != null && !draft.completed(it) }) finish = true
                else manual.act(GymAction.Finish)
            }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
            if (current != null) PillButton(stringResource(R.string.gym_open_set), { open(current.blockId, current.exerciseId) },
                Modifier.fillMaxWidth(), large = !gymCanFinish(draft), style = if (gymCanFinish(draft)) PillStyle.TONAL else PillStyle.FILLED, enabled = !busy)
            if (gymCanAdd(draft)) PillButton(stringResource(R.string.gym_add_exercises), { adding = true }, Modifier.fillMaxWidth(), large = draft.blocks.isEmpty(),
                icon = R.drawable.ic_add, style = if (draft.blocks.isEmpty()) PillStyle.FILLED else PillStyle.TONAL, enabled = !busy)
        }
    }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (draft != null) {
            item {
                DetailCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(if (draft.pausedAt == null) R.string.gym_active_title else R.string.gym_pause), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                            Text(gymClock(draft.elapsedSeconds(now)), style = Omb.text.figureXL, color = Omb.colors.text)
                        }
                        if (bpm != null && bpm > 0) InfoChip(stringResource(R.string.workouts_value_bpm, bpm))
                    }
                    val planned = draft.blocks.sumOf { (it.plannedRounds ?: 0) * it.exerciseIds.size }
                    val complete = draft.blocks.filter { it.plannedRounds != null }.sumOf { group ->
                        draft.entries.count { it.slot.blockId == group.id }.coerceAtMost(checkNotNull(group.plannedRounds) * group.exerciseIds.size)
                    }
                    val extra = if (planned > 0) listOf(stringResource(R.string.gym_plan_progress_label) to "$complete/$planned")
                    else listOf(stringResource(R.string.gym_blocks_title) to draft.exerciseRefs().size.toString())
                    WorkoutMetrics(draft.entries, extra)
                }
            }
            if (draft.remainingRest(now) > 0) item { RestSummary(draft.remainingRest(now), { restSettings = true }) }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.gym_blocks_title), Modifier.weight(1f))
                    if (gymCanAdd(draft) && draft.remainingRest(now) == 0 && draft.exerciseRefs().size > 1)
                        PillButton(stringResource(R.string.gym_manage_groups), { grouping = true }, style = PillStyle.TEXT, enabled = !busy)
                }
            }
            if (draft.blocks.isEmpty()) item {
                DetailCard { Text(stringResource(R.string.gym_empty_workout), style = Omb.text.body, color = Omb.colors.textSecondary) }
            }
            draft.blocks.forEach { block ->
                item(key = block.id) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (block.group != GymGroup.SINGLE) SectionTitle(groupLabel(block.group), Modifier.padding(start = 4.dp))
                        RowGroup {
                            block.exerciseIds.forEach { id ->
                                row { WorkoutExerciseOverviewRow(draft, ExerciseRef(block.id, id), { open(block.id, id) }) }
                            }
                        }
                    }
                }
            }
            item { DeleteButton(stringResource(R.string.gym_discard), { discard = true }, Modifier.fillMaxWidth(), enabled = !busy) }
        }
    }
    if (adding && draft != null && state != null) PickExercises(state.exercises, state.recent(), onDismiss = { adding = false },
        onCreate = { manual.act(GymAction.SaveExercise(it)) }) { group, ids ->
        manual.act(if (group == GymGroup.SINGLE) GymAction.AddSingles(ids, 1) else GymAction.AddBlock(group, ids, 1)) { adding = false }
    }
    if (grouping && draft != null) WorkoutGroupEditor(draft.blocks, draft.entries.map { it.slot.blockId }.toSet(), busy, onDismiss = { grouping = false }) { selected, group ->
        manual.act(GymAction.Regroup(selected, group)) { grouping = false }
    }
    if (finish) OmbSheet(onDismiss = { finish = false }) {
        Text(stringResource(R.string.gym_finish_partial_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        PillButton(stringResource(R.string.gym_finish), { manual.act(GymAction.Finish) { finish = false } }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { finish = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
    if (discard) OmbSheet(onDismiss = { discard = false }) {
        Text(stringResource(R.string.gym_discard_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_discard), { manual.act(GymAction.Discard) { discard = false } }, Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { discard = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
    if (restSettings && draft != null) RestEditor(draft, now, manual, busy) { restSettings = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutExerciseOverviewRow(draft: GymDraft, ref: ExerciseRef, open: () -> Unit) {
    val block = draft.blocks.first { it.id == ref.blockId }
    val exercise = block.exercise(ref.exerciseId)
    val rows = draft.rows(ref)
    val active = rows.any { it.state == SetRowState.CURRENT }
    val done = rows.all { it.actual != null } && rows.isNotEmpty()
    val c = Omb.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(gymName(exercise), style = Omb.text.rowTitle, color = if (active) c.primary else c.text)
                Text(muscleSubtitle(exercise) + " · " + gymMeasureLabel(exercise.measure), style = Omb.text.rowSub, color = c.textSecondary)
            }
            Icon(painterResource(if (done) R.drawable.ic_check_circle else R.drawable.ic_chevron_right), null, tint = if (done || active) c.primary else c.textSecondary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row ->
                val value = row.actual?.value ?: row.target
                val label = "${row.slot.round} · " + (value?.let { valueLabel(it) } ?: stringResource(R.string.gym_set_next))
                InfoChip(label, container = if (row.state == SetRowState.CURRENT) c.primaryContainer else c.surface,
                    content = when (row.state) { SetRowState.CURRENT -> c.onPrimaryContainer; SetRowState.DONE -> c.text; SetRowState.NEXT -> c.textSecondary })
            }
        }
    }
}

@Composable
internal fun RestSummary(seconds: Int, edit: () -> Unit) {
    RowGroup {
        row { NavRow(stringResource(R.string.gym_rest_title), gymClock(seconds.toLong()), icon = R.drawable.ic_schedule, onClick = edit) }
    }
}

@Composable
internal fun RestEditor(draft: GymDraft, now: Long, manual: ManualTrainingViewModel, busy: Boolean, close: () -> Unit) {
    val remaining = draft.remainingRest(now)
    var input by rememberSaveable(draft.selectedBlockId) { mutableStateOf(draft.restSeconds.toString()) }
    OmbSheet(onDismiss = close) {
        Text(stringResource(R.string.gym_rest_title), style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (remaining > 0) {
            Text(gymClock(remaining.toLong()), style = Omb.text.figureL, color = Omb.colors.primary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(R.string.gym_minus_seconds), { manual.act(GymAction.AdjustRest(-15)) }, Modifier.weight(1f), style = PillStyle.TONAL, enabled = !busy)
                PillButton(stringResource(R.string.gym_plus_seconds), { manual.act(GymAction.AdjustRest(15)) }, Modifier.weight(1f), style = PillStyle.TONAL, enabled = !busy)
            }
            PillButton(stringResource(R.string.gym_skip_rest), { manual.act(GymAction.SkipRest, close) }, Modifier.fillMaxWidth(), enabled = !busy)
        } else {
            NumberField(stringResource(R.string.gym_rest_seconds), input, { input = it }, Modifier.fillMaxWidth(), !busy)
            PillButton(stringResource(R.string.gym_save), {
                input.toIntOrNull()?.let { manual.act(GymAction.SetRest(it), close) }
            }, Modifier.fillMaxWidth(), enabled = !busy && input.toIntOrNull()?.let { it in 0..1200 } == true)
        }
    }
}
