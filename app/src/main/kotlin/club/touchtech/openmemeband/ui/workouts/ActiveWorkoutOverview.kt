package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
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
        Column(modifier.clip(OmbShapes.inner).background(Omb.colors.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
    var catalog by rememberSaveable { mutableStateOf(false) }
    var grouping by rememberSaveable { mutableStateOf(false) }
    var finish by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var actions by rememberSaveable { mutableStateOf(false) }
    var restSettings by rememberSaveable { mutableStateOf(false) }
    val current = draft?.slot?.takeIf { draft.selectedBlock?.let { !draft.completed(it) } == true }
    val title = draft?.programName ?: stringResource(R.string.gym_title)
    var prompted by rememberSaveable(draft?.id) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(draft?.id, draft?.blocks?.isEmpty()) {
        if (draft != null && draft.blocks.isEmpty() && !prompted) { prompted = true; adding = true }
    }
    val currentRef = current?.ref() ?: draft?.let { active ->
        active.selectedBlock?.takeIf { active.roundBoundary != null }?.let { block ->
            active.entries.lastOrNull { it.slot.blockId == block.id }?.slot?.ref() ?: ExerciseRef(block.id, block.exerciseIds.first())
        }
    }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    ActionPage(title, back, actions = {
        if (draft != null) PillButton(stringResource(R.string.gym_workout_actions), { actions = true }, style = PillStyle.TEXT, enabled = !busy)
    }, footer = {
        if (draft != null && !imeVisible) ActiveWorkoutControls(draft, now, busy, onPause = { manual.act(GymAction.TogglePause) }, onRest = { restSettings = true })
    }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (draft == null) item {
            DetailCard { PillButton(stringResource(R.string.gym_start), { manual.act(GymAction.Start) }, Modifier.fillMaxWidth(), large = true, enabled = !busy && state != null) }
        } else {
            item {
                DetailCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(if (draft.pausedAt == null) R.string.gym_active_title else R.string.gym_pause), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                            Text(gymClock(draft.elapsedSeconds(now)), style = Omb.text.figureL, color = Omb.colors.text)
                        }
                        if (bpm != null && bpm > 0) InfoChip(stringResource(R.string.workouts_value_bpm, bpm))
                    }
                    val plannedBlocks = draft.blocks.filter { !it.freeFlow && it.plannedRounds != null }
                    val planned = plannedBlocks.sumOf { b -> b.exerciseIds.sumOf { id -> b.finalRound(id)?.let { it - b.firstRound(id) + 1 } ?: 0 } }
                    val complete = plannedBlocks.sumOf { group ->
                        draft.entries.count { it.slot.blockId == group.id }.coerceAtMost(group.exerciseIds.sumOf { id -> checkNotNull(group.finalRound(id)) - group.firstRound(id) + 1 })
                    }
                    if (planned > 0) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            club.touchtech.openmemeband.ui.today.Track(complete.toFloat() / planned, Omb.colors.surface, Omb.colors.primary, 8.dp, Modifier.weight(1f))
                            Text(stringResource(R.string.gym_plan_progress_compact, complete, planned), style = Omb.text.rowTitle, color = Omb.colors.text)
                        }
                    }
                    if (draft.entries.isNotEmpty()) WorkoutMetrics(draft.entries, listOf(stringResource(R.string.gym_blocks_title) to draft.exerciseRefs().size.toString()))
                    if (currentRef != null) PillButton(stringResource(R.string.gym_open_set), { open(currentRef.blockId, currentRef.exerciseId) },
                        Modifier.fillMaxWidth(), large = true, enabled = !busy)
                    if (gymCanAdd(draft)) PillButton(stringResource(R.string.gym_add_exercises), { adding = true }, Modifier.fillMaxWidth(), large = currentRef == null && !gymCanFinish(draft),
                        icon = R.drawable.ic_add, style = if (currentRef == null && !gymCanFinish(draft)) PillStyle.FILLED else PillStyle.TONAL,
                        container = if (currentRef == null && !gymCanFinish(draft)) null else Omb.colors.surface, enabled = !busy)
                    if (gymCanFinish(draft)) PillButton(stringResource(R.string.gym_finish), {
                        if (draft.blocks.any { it.plannedRounds != null && !it.freeFlow && !draft.completed(it) }) finish = true
                        else manual.act(GymAction.Finish)
                    }, Modifier.fillMaxWidth(), large = currentRef == null, style = if (currentRef == null) PillStyle.FILLED else PillStyle.TONAL,
                        container = if (currentRef == null) null else Omb.colors.surface, enabled = !busy)
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.gym_blocks_title), Modifier.weight(1f))
                    if (gymCanAdd(draft) && draft.remainingRest(now) == 0 && draft.exerciseRefs().size > 1)
                        PillButton(stringResource(R.string.gym_manage_groups), { grouping = true }, style = PillStyle.TEXT, enabled = !busy)
                }
            }
            if (draft.blocks.isEmpty()) item {
                DetailCard {
                    Text(stringResource(R.string.gym_empty_workout), style = Omb.text.body, color = Omb.colors.textSecondary)
                    PillButton(stringResource(R.string.gym_catalog), { catalog = true }, style = PillStyle.TONAL)
                }
            }
            draft.blocks.forEachIndexed { index, block ->
                item(key = block.id) {
                    TrainingGroupVisual(block, draft.blocks.take(index).sumOf { it.exerciseIds.size } + 1,
                        rowsFor = { id -> draft.rows(ExerciseRef(block.id, id)) }, showProgress = true,
                        open = { id -> open(block.id, id) }, memberStatus = { id -> draft.memberStatus(block, id) })
                }
            }
        }
    }
    if (actions && draft != null) OmbSheet(onDismiss = { actions = false }) {
        Text(stringResource(R.string.gym_workout_actions), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_discard), { actions = false; discard = true }, Modifier.fillMaxWidth(), enabled = !busy)
    }
    if (adding && draft != null && state != null) QuickExerciseSheet(state, busy, onDismiss = { adding = false }) { exercise, _, value ->
        manual.act(GymAction.QuickAdd(exercise, initial = value)) {
            adding = false
            manual.state.value?.draft?.slot?.let { open(it.blockId, it.exerciseId) }
        }
    }
    if (catalog && draft != null && state != null) PickExercises(state.exercises, state.recent(), onDismiss = { catalog = false },
        onCreate = { manual.act(GymAction.SaveExercise(it)) }) { group, ids ->
        manual.act(if (group == GymGroup.SINGLE) GymAction.AddSingles(ids, 1) else GymAction.AddBlock(GymGroup.CIRCUIT, ids, 1, freeFlow = draft.programName == null && draft.appointmentId == null)) {
            catalog = false; manual.state.value?.draft?.slot?.let { open(it.blockId, it.exerciseId) }
        }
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

/** Persistent concise controls, omitted while the keyboard occupies the lower screen. */
@Composable
internal fun ActiveWorkoutControls(draft: GymDraft, now: Long, busy: Boolean, onPause: () -> Unit, onRest: () -> Unit) {
    val c = Omb.colors
    val paused = draft.pausedAt != null
    val resting = draft.remainingRest(now)
    val work = draft.workSeconds(now)
    val seconds = if (resting > 0) resting.toLong() else work?.toLong() ?: draft.elapsedSeconds(now)
    val timerLabel = stringResource(when {
        paused -> R.string.gym_pause
        resting > 0 -> R.string.gym_rest_title
        work != null -> R.string.gym_set_duration
        else -> R.string.gym_workout_elapsed
    })
    val timer: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(timerLabel, style = Omb.text.meta, color = c.textSecondary)
            Text(gymClock(seconds), style = Omb.text.figureM, color = if (resting > 0) c.primary else c.text)
        }
    }
    val pause: @Composable (Modifier) -> Unit = { modifier ->
        PillButton(stringResource(if (paused) R.string.gym_resume else R.string.gym_pause), onPause, modifier,
            style = PillStyle.TONAL, container = c.surface, icon = if (paused) R.drawable.ic_play_arrow else R.drawable.ic_pause, enabled = !busy)
    }
    val rest: @Composable (Modifier) -> Unit = { modifier ->
        PillButton(stringResource(R.string.gym_rest_title), onRest, modifier, style = PillStyle.TONAL,
            container = if (resting > 0) c.primaryContainer else c.surface, content = if (resting > 0) c.onPrimaryContainer else c.text,
            icon = R.drawable.ic_schedule, enabled = !busy)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(OmbShapes.inner).background(c.surfaceContainer).padding(horizontal = 10.dp, vertical = 7.dp)) {
        if (maxWidth < (if (paused) 340.dp else 294.dp) * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                timer(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pause(Modifier.weight(1f)); rest(Modifier.weight(1f))
                }
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            timer(Modifier.weight(1f)); pause(Modifier.weight(1f)); rest(Modifier.weight(1f))
        }
    }
}
