package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymOccurrence
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.completed
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActiveExerciseScreen(route: Route.ManualWorkoutExercise, state: GymState?, busy: Boolean, failed: Boolean,
    bpm: Int?, manual: ManualTrainingViewModel, back: () -> Unit) {
    val draft = state?.draft
    if (draft == null) {
        ActionPage(stringResource(R.string.gym_title), back, footer = {}) {
            if (failed) item { TrainingReadError(manual::reload, busy) }
        }
        return
    }
    val activeState = requireNotNull(state)
    val refs = draft.exerciseRefs()
    var blockId by rememberSaveable(route.blockId, route.exerciseId) { mutableStateOf(route.blockId) }
    var exerciseId by rememberSaveable(route.blockId, route.exerciseId) { mutableStateOf(route.exerciseId) }
    fun browse(ref: ExerciseRef) { blockId = ref.blockId; exerciseId = ref.exerciseId }
    val ref = ExerciseRef(blockId, exerciseId).takeIf { it in refs } ?: refs.firstOrNull() ?: return
    val block = draft.blocks.first { it.id == ref.blockId }
    val exercise = block.exercise(ref.exerciseId)
    val index = refs.indexOf(ref)
    val now = workoutNow(draft)
    val current = draft.slot?.takeIf { draft.selectedBlock?.let { !draft.completed(it) } == true }
    val currentBlock = draft.selectedBlock
    val currentExercise = current?.let { currentBlock?.exercise(it.exerciseId) }
    val initial = current?.let { draft.activeValue ?: currentBlock?.targetFor(it.round, it.exerciseId) ?: activeState.previous(it.exerciseId) }
    var reps by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) { mutableStateOf(initial?.reps?.toString().orEmpty()) }
    var mass by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) { mutableStateOf(initial?.grams?.let(::kg).orEmpty()) }
    var seconds by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) { mutableStateOf<String?>(null) }
    var kind by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) {
        mutableStateOf(draft.activeKind ?: current?.let { currentBlock?.kindFor(it.round, it.exerciseId) } ?: GymSetKind.WORKING)
    }
    val grams = remember(mass) { runCatching { BigDecimal(mass.replace(',', '.')).movePointRight(3).intValueExact() }.getOrNull() }
    val duration = seconds ?: draft.cardioSeconds(now)?.toString() ?: initial?.seconds?.toString().orEmpty()
    val value = when (currentExercise?.measure) {
        GymMeasure.LOAD, GymMeasure.ASSISTANCE -> GymValue(reps.toIntOrNull(), grams)
        GymMeasure.REPS -> GymValue(reps.toIntOrNull())
        GymMeasure.DURATION -> GymValue(seconds = duration.toIntOrNull())
        null -> GymValue()
    }
    val valid = currentExercise?.let { value.validFor(it) } == true
    val main = exerciseMainAction(draft, ref, now)
    val resting = draft.remainingRest(now)
    var restSettings by rememberSaveable { mutableStateOf(false) }
    var choosingKind by rememberSaveable { mutableStateOf(false) }
    var setMenu by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WorkoutSetRow?>(null) }
    val actionTitle = stringResource(when (main) {
        ExerciseMainAction.RESUME -> R.string.gym_resume
        ExerciseMainAction.GO_CURRENT -> R.string.gym_go_current
        ExerciseMainAction.SKIP_REST -> R.string.gym_skip_rest
        ExerciseMainAction.SELECT -> R.string.gym_select_exercise
        ExerciseMainAction.START -> R.string.gym_start_set
        ExerciseMainAction.LOG -> R.string.gym_log
        ExerciseMainAction.BACK -> R.string.gym_to_workout
    })
    ActionPage(gymName(exercise), back, subtitle = muscleSubtitle(exercise) + " · " +
        stringResource(R.string.gym_exercise_position, index + 1, refs.size), actions = {
        IconButton(onClick = { manual.act(GymAction.TogglePause) }, enabled = !busy) {
            Icon(painterResource(if (draft.pausedAt == null) R.drawable.ic_pause else R.drawable.ic_play_arrow),
                stringResource(if (draft.pausedAt == null) R.string.gym_pause else R.string.gym_resume), tint = Omb.colors.text)
        }
    }, footer = {
        if (resting > 0) Text(stringResource(R.string.gym_rest_time, gymClock(resting.toLong())), style = Omb.text.rowTitle, color = Omb.colors.primary)
        else if (draft.isPerforming) Text(gymClock(draft.workSeconds(now)?.toLong() ?: 0L), style = Omb.text.rowTitle, color = Omb.colors.primary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { refs.getOrNull(index - 1)?.let(::browse) }, enabled = index > 0) {
                Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.gym_prev_exercise))
            }
            if (gymCanAdd(draft) && block.plannedRounds?.let { it < 30 } == true) IconButton(onClick = { setMenu = true }, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.gym_add_round))
            }
            IconButton(onClick = { restSettings = true }, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_schedule), stringResource(R.string.gym_rest_title))
            }
            IconButton(onClick = { refs.getOrNull(index + 1)?.let(::browse) }, enabled = index < refs.lastIndex) {
                Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.gym_next_exercise))
            }
        }
        PillButton(actionTitle, {
            when (main) {
                ExerciseMainAction.RESUME -> manual.act(GymAction.TogglePause)
                ExerciseMainAction.GO_CURRENT -> current?.ref()?.let(::browse)
                ExerciseMainAction.SKIP_REST -> manual.act(GymAction.SkipRest)
                ExerciseMainAction.SELECT -> manual.act(GymAction.SelectBlock(block.id))
                ExerciseMainAction.START -> current?.let { manual.act(GymAction.StartSet(it, value, kind)) { seconds = null } }
                ExerciseMainAction.LOG -> current?.let {
                    manual.act(GymAction.Record(it, value, kind)) {
                        manual.state.value?.draft?.slot?.ref()?.let(::browse)
                    }
                }
                ExerciseMainAction.BACK -> back()
            }
        }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && (main !in listOf(ExerciseMainAction.START, ExerciseMainAction.LOG) || valid))
    }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        item {
            DetailCard {
                Text(muscleSubtitle(exercise) + " · " + gymMeasureLabel(exercise.measure), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                val rows = draft.rows(ref)
                val done = rows.count { it.actual != null }
                val planned = block.plannedRounds
                val c = Omb.colors
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (planned != null) "$done/$planned" else done.toString(), style = Omb.text.figureL, color = c.text)
                        Text(stringResource(R.string.gym_sets_title), style = Omb.text.rowSub, color = c.textSecondary)
                    }
                    if (bpm != null && bpm > 0) Text(stringResource(R.string.workouts_value_bpm, bpm), style = Omb.text.rowTitle, color = c.primary)
                }
                if (planned != null && planned > 0) club.touchtech.openmemeband.ui.today.Track(done.toFloat() / planned, c.surface, c.primary, 8.dp)
                val actual = draft.entries.filter { it.slot.ref() == ref }
                if (actual.isNotEmpty()) WorkoutMetrics(actual)
            }
        }
        item { SectionTitle(stringResource(R.string.gym_sets_title)) }
        item {
            RowGroup {
                draft.rows(ref).forEach { set ->
                    row {
                        if (set.state == SetRowState.CURRENT) {
                            Column(Modifier.fillMaxWidth().background(Omb.colors.primaryContainer).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.gym_round_only, set.slot.round), Modifier.weight(1f), style = Omb.text.rowTitle, color = Omb.colors.onPrimaryContainer)
                                    PillButton(setKindLabel(kind), { choosingKind = true }, style = PillStyle.TONAL, enabled = !busy && draft.pausedAt == null)
                                }
                                set.target?.let { Text(stringResource(R.string.gym_target_value, valueLabel(it)), style = Omb.text.rowSub, color = Omb.colors.onPrimaryContainer) }
                                val enabled = !busy && draft.pausedAt == null
                                BoxWithConstraints(Modifier.fillMaxWidth()) {
                                    val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else 2
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
                                        when (exercise.measure) {
                                            GymMeasure.DURATION -> NumberField(stringResource(R.string.gym_seconds), duration, { seconds = it }, Modifier.fillMaxWidth(), enabled)
                                            else -> {
                                                if (exercise.measure != GymMeasure.REPS) NumberField(stringResource(if (exercise.measure == GymMeasure.ASSISTANCE) R.string.gym_assistance else R.string.gym_mass),
                                                    mass, { mass = it }, Modifier.weight(1f), enabled, decimal = true)
                                                NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.weight(1f), enabled)
                                            }
                                        }
                                    }
                                }
                                if (draft.isPerforming) PillButton(stringResource(R.string.gym_cancel_set),
                                    { manual.act(GymAction.CancelSet(set.slot)) }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = enabled)
                            }
                        } else WorkoutSetSummary(set, !busy && draft.pausedAt == null && (set.actual != null || (!draft.isPerforming && block.plannedRounds != null))) { editing = set }
                    }
                }
            }
        }
    }
    if (setMenu) {
        var confirming by remember(block.id) { mutableStateOf(false) }
        OmbSheet(onDismiss = { setMenu = false }) {
            Text(stringResource(R.string.gym_add_round), style = Omb.text.sheetTitle, color = Omb.colors.text)
            RowGroup {
                GymSetKind.entries.forEach { type ->
                    row {
                        ListRow(setKindLabel(type), onClick = {
                            manual.act(GymAction.AddRound(block.id, exercise.id, type)) { setMenu = false }
                        })
                    }
                }
            }
            if (draft.entries.none { it.slot.blockId == block.id } && draft.remainingRest(now) == 0) {
                DeleteButton(stringResource(R.string.gym_remove_workout_exercise), {
                    if (confirming) manual.act(GymAction.RemoveOccurrence(GymOccurrence(block.id, exercise.id))) { setMenu = false; back() }
                    else confirming = true
                }, Modifier.fillMaxWidth(), confirmed = confirming, enabled = !busy)
            }
        }
    }
    if (restSettings) RestEditor(draft, now, manual, busy) { restSettings = false }
    if (choosingKind) OmbSheet(onDismiss = { choosingKind = false }) {
        Text(stringResource(R.string.gym_set_type), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            GymSetKind.entries.forEach { option ->
                row {
                    ListRow(setKindLabel(option), enabled = !busy, onClick = { kind = option; choosingKind = false }, trailing = {
                        if (kind == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                    })
                }
            }
        }
    }
    editing?.let { set ->
        OmbSheet(onDismiss = { editing = null }) {
            Text(stringResource(R.string.gym_round_only, set.slot.round), style = Omb.text.sheetTitle, color = Omb.colors.text)
            var picked by remember(set.slot) { mutableStateOf(set.kind) }
            var confirmUndo by remember(set.slot) { mutableStateOf(false) }
            SetKindSelector(picked, !busy) { picked = it }
            SetFields(exercise, set.actual?.value ?: set.target ?: activeState.previous(exercise.id), null, !busy,
                stringResource(R.string.gym_save)) { updated ->
                manual.act(set.actual?.let { GymAction.Correct(it.id, updated, picked) } ?: GymAction.SetPendingTarget(set.slot, updated, picked)) { editing = null }
            }
            val actual = set.actual
            if (actual != null && actual.id == draft.entries.lastOrNull()?.id && !draft.isPerforming && draft.pausedAt == null) {
                if (confirmUndo) Text(stringResource(R.string.gym_undo_set_confirm), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                DeleteButton(stringResource(R.string.gym_undo_set), {
                    if (confirmUndo) manual.act(GymAction.UndoLast(actual.id)) { editing = null } else confirmUndo = true
                }, Modifier.fillMaxWidth(), confirmed = confirmUndo, enabled = !busy)
            }
        }
    }
}

@Composable
private fun WorkoutSetSummary(set: WorkoutSetRow, enabled: Boolean, edit: () -> Unit) {
    val c = Omb.colors
    val value = set.actual?.value ?: set.target
    val title = if (value != null) valueLabel(value) else stringResource(R.string.gym_set_next)
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = edit).padding(horizontal = 12.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.gym_round_only, set.slot.round), style = Omb.text.rowTitle, color = c.text)
            Text(setKindLabel(set.kind), style = Omb.text.rowSub, color = c.textSecondary)
        }
        Text(title, Modifier.weight(1f), style = Omb.text.rowTitle, color = if (set.actual != null) c.text else c.textSecondary)
        Icon(painterResource(if (set.actual != null) R.drawable.ic_check_circle else R.drawable.ic_chevron_right),
            null, tint = if (set.actual != null) c.primary else c.textSecondary)
    }
}
