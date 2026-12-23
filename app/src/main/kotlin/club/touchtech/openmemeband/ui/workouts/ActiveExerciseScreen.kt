package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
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
import kotlinx.coroutines.flow.first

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
    var blockId by rememberSaveable(draft.id) { mutableStateOf(route.blockId) }
    var exerciseId by rememberSaveable(draft.id) { mutableStateOf(route.exerciseId) }
    fun browse(ref: ExerciseRef) { blockId = ref.blockId; exerciseId = ref.exerciseId }
    val ref = ExerciseRef(blockId, exerciseId).takeIf { it in refs } ?: refs.firstOrNull() ?: return
    val block = draft.blocks.first { it.id == ref.blockId }
    val exercise = runCatching { activeState.exercise(ref.exerciseId) }.getOrNull()?.takeIf { it.measure == block.exercise(ref.exerciseId).measure } ?: block.exercise(ref.exerciseId)
    val now = workoutNow(draft)
    val current = draft.slot?.takeIf { draft.selectedBlock?.let { !draft.completed(it) } == true }
    val currentBlock = draft.selectedBlock
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var confirmingStop by rememberSaveable { mutableStateOf(false) }
    fun finishGroup() {
        keyboard?.hide(); focusManager.clearFocus()
        manual.act(GymAction.FinishBlock(block.id)) {
            val next = manual.state.value?.draft?.slot
            if (next != null) browse(next.ref()) else back()
        }
    }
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
    var roundMenu by rememberSaveable { mutableStateOf(false) }
    var showingAllSets by rememberSaveable(ref.blockId, ref.exerciseId) { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WorkoutSetRow?>(null) }
    var addingToGroup by rememberSaveable { mutableStateOf(false) }
    var addingStandalone by rememberSaveable { mutableStateOf(false) }
    var editingName by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Only recover visibility on an actual exercise change, never while a timer ticks or inputs change.
    LaunchedEffect(ref.blockId, ref.exerciseId) {
        val layout = snapshotFlow { listState.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        val key = "${block.id}:${ref.exerciseId}"
        if (layout.visibleItemsInfo.none { it.key == key && it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset }) {
            val position = block.exerciseIds.indexOf(ref.exerciseId) + (if (block.exerciseIds.size > 1) 1 else 0) + (if (failed) 1 else 0)
            listState.scrollToItem(position.coerceAtLeast(0))
        }
    }
    val stopResource = if (block.exerciseIds.size > 1) R.string.gym_finish_group else R.string.gym_finish_exercise
    val actionTitle = stringResource(when (main) {
        ExerciseMainAction.RESUME -> R.string.gym_resume
        ExerciseMainAction.GO_CURRENT -> R.string.gym_go_current
        ExerciseMainAction.SKIP_REST -> R.string.gym_skip_rest
        ExerciseMainAction.SELECT -> R.string.gym_select_exercise
        ExerciseMainAction.START -> R.string.gym_start_set
        ExerciseMainAction.LOG -> R.string.gym_log
        ExerciseMainAction.CONTINUE -> if (block.exerciseIds.size > 1) R.string.gym_continue_round else R.string.gym_add_round
        ExerciseMainAction.FINISH_BLOCK -> stopResource
        ExerciseMainAction.BACK -> R.string.gym_to_workout
    })
    val stopLabel = stringResource(stopResource)
    val canStop = draft.selectedBlockId == block.id
    fun requestStop() {
        if (draft.isPerforming || (draft.roundBoundary == null && !draft.completed(block))) confirmingStop = true else finishGroup()
    }
    ActionPage(draft.programName ?: stringResource(R.string.gym_title), back, listState = listState, actions = {
        if (gymCanAdd(draft)) IconButton(onClick = { addingStandalone = true }, enabled = !busy) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.gym_add_exercises), tint = if (busy) Omb.colors.textSecondary else Omb.colors.text)
        }
        PillButton(stringResource(R.string.gym_workout_actions), { setMenu = true }, style = PillStyle.TEXT, enabled = !busy)
    }, footer = {}) {
        if (failed) item(key = "error") { TrainingReadError(manual::reload, busy) }
        if (block.exerciseIds.size > 1) item(key = "group-title-${block.id}") { SectionTitle(stringResource(R.string.gym_superset)) }
        expandedOrder(block, ref.exerciseId).forEach { (id, expanded) ->
            item(key = "${block.id}:$id") {
                if (!expanded) CompactWorkoutPartner(block, id, draft) { browse(ExerciseRef(block.id, id)) }
                else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val rows = draft.rows(ref)
                    val recorded = rows.filter { it.actual != null || it.state == SetRowState.SKIPPED }
                    val done = recorded.count { it.actual != null }
                    val planned = if (block.freeFlow) null else block.finalRound(ref.exerciseId)?.let { it - block.firstRound(ref.exerciseId) + 1 }
                    val currentSet = rows.firstOrNull { it.state == SetRowState.CURRENT }
                    val c = Omb.colors
                    DetailCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (GymExerciseArtwork.hasPreview(exercise.originId ?: exercise.id)) GymExercisePreview(exercise.originId ?: exercise.id, Modifier.size(48.dp), container = c.surface)
                            else IconTile(R.drawable.ic_fitness_center, size = 48.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(gymName(exercise), style = Omb.text.cardTitle, color = c.text)
                                Text(muscleSubtitle(exercise) + " · " + gymMeasureLabel(exercise.measure), style = Omb.text.rowSub, color = c.textSecondary)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(if (planned == null) stringResource(R.string.gym_set_count_compact, done) else stringResource(R.string.gym_plan_progress_compact, done, planned), style = Omb.text.rowTitle, color = c.text)
                                if (planned != null && planned > 0) club.touchtech.openmemeband.ui.today.Track(done.toFloat() / planned, c.surface, c.primary, 6.dp)
                            }
                            if (bpm != null && bpm > 0) Text(stringResource(R.string.workouts_value_bpm, bpm), style = Omb.text.rowSub, color = c.primary)
                        }
                        ActiveWorkoutClock(draft, now, resting, { restSettings = true })
                        if (currentSet != null) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.gym_round_only, currentSet.slot.round), style = Omb.text.cardTitle, color = c.text, modifier = Modifier.weight(1f))
                                PillButton(setKindLabel(kind), { choosingKind = true }, Modifier.widthIn(max = 152.dp), style = PillStyle.TONAL, container = c.surface,
                                    enabled = !busy && draft.pausedAt == null)
                            }
                            if (!block.freeFlow) currentSet.target?.let { Text(stringResource(R.string.gym_target_value, valueLabel(it)), style = Omb.text.rowSub, color = c.textSecondary) }
                            val enabled = !busy && draft.pausedAt == null
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else 2
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
                                    when (exercise.measure) {
                                        GymMeasure.DURATION -> NumberField(stringResource(R.string.gym_seconds), duration, { seconds = it }, Modifier.fillMaxWidth(), enabled, container = c.surface)
                                        else -> {
                                            if (exercise.measure != GymMeasure.REPS) NumberField(stringResource(if (exercise.measure == GymMeasure.ASSISTANCE) R.string.gym_assistance else R.string.gym_mass),
                                                mass, { mass = it }, Modifier.weight(1f).fillMaxRowHeight(), enabled, decimal = true, imeAction = androidx.compose.ui.text.input.ImeAction.Next, container = c.surface)
                                            NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.weight(1f).fillMaxRowHeight(), enabled, container = c.surface)
                                        }
                                    }
                                }
                            }
                            if (current != null && !draft.isPerforming && draft.pausedAt == null) {
                                val prev = activeState.previousActual(exercise.id)
                                val timerAvailable = exercise.measure == GymMeasure.DURATION && resting == 0
                                if (timerAvailable || (prev != null && prev != value)) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (timerAvailable) PillButton(stringResource(R.string.gym_start_timer),
                                        { manual.act(GymAction.StartSet(current, value, kind)) { seconds = null } }, style = PillStyle.TONAL, container = c.surface, enabled = !busy && valid)
                                    if (prev != null && prev != value) PillButton(stringResource(R.string.gym_use_previous), {
                                        reps = prev.reps?.toString().orEmpty(); mass = prev.grams?.let(::kg).orEmpty(); seconds = prev.seconds?.toString()
                                    }, style = PillStyle.TONAL, container = c.surface, enabled = !busy)
                                }
                            }
                        }
                        val canPerformMain = !busy && (main !in listOf(ExerciseMainAction.START, ExerciseMainAction.LOG) || valid)
                        PillButton(actionTitle, {
                            keyboard?.hide(); focusManager.clearFocus()
                            when (main) {
                                ExerciseMainAction.RESUME -> manual.act(GymAction.TogglePause)
                                ExerciseMainAction.GO_CURRENT -> current?.ref()?.let(::browse)
                                ExerciseMainAction.SKIP_REST -> manual.act(GymAction.SkipRest)
                                ExerciseMainAction.SELECT -> draft.nextPendingFor(block, ref.exerciseId)?.let { manual.act(GymAction.SelectSlot(it)) }
                                ExerciseMainAction.START -> current?.let { manual.act(GymAction.StartSet(it, value, kind)) { seconds = null } }
                                ExerciseMainAction.LOG -> current?.let {
                                    manual.act(GymAction.Record(it, value, kind, allowDuringRest = true)) {
                                        manual.state.value?.draft?.slot?.ref()?.let(::browse)
                                    }
                                }
                                ExerciseMainAction.CONTINUE -> manual.act(GymAction.ContinueRound(block.id, draft.roundBoundary ?: draft.roundLimit(block))) {
                                    manual.state.value?.draft?.slot?.ref()?.let(::browse)
                                }
                                ExerciseMainAction.FINISH_BLOCK -> requestStop()
                                ExerciseMainAction.BACK -> back()
                            }
                        }, Modifier.fillMaxWidth(), large = true,
                            style = if (canPerformMain) PillStyle.FILLED else PillStyle.TONAL,
                            container = if (canPerformMain) null else c.surface,
                            content = if (canPerformMain) null else c.text,
                            enabled = canPerformMain)
                        if (canStop && main != ExerciseMainAction.FINISH_BLOCK) {
                            PillButton(stopLabel, ::requestStop, Modifier.fillMaxWidth(),
                                style = if (main == ExerciseMainAction.CONTINUE) PillStyle.TONAL else PillStyle.TEXT,
                                container = if (main == ExerciseMainAction.CONTINUE) c.surface else null, enabled = !busy)
                        }
                        if (resting > 0 && draft.pausedAt == null) PillButton(stringResource(R.string.gym_skip_rest), {
                            manual.act(GymAction.SkipRest)
                        }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
                    }
                    val (prevRef, nextRef) = exercisePageNavigation(refs, ref)
                    val navigation = listOfNotNull(prevRef?.takeIf { it.blockId != ref.blockId }?.let { R.string.gym_prev_exercise_short to it }, nextRef?.takeIf { it.blockId != ref.blockId }?.let { R.string.gym_next_exercise_short to it })
                    if (navigation.isNotEmpty()) EqualHeightCards(navigation, maxColumns = 2, minWidth = 128.dp) { (label, destination), modifier ->
                        PillButton(stringResource(label), { browse(destination) }, modifier, style = PillStyle.TONAL, container = c.surfaceContainer,
                            content = c.text, enabled = !busy)
                    }
                    val fullHistory = workoutHistoryRows(rows, block.freeFlow, true)
                    val history = workoutHistoryRows(rows, block.freeFlow, showingAllSets)
                    if (history.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionTitle(stringResource(R.string.gym_sets_title), Modifier.weight(1f))
                            if (showingAllSets || fullHistory.size > history.size) PillButton(stringResource(if (showingAllSets) R.string.gym_show_fewer_sets else R.string.gym_show_plan_sets),
                                { showingAllSets = !showingAllSets }, style = PillStyle.TEXT)
                        }
                        RowGroup {
                            history.forEach { set ->
                                row {
                                    WorkoutSetSummary(set, !busy &&
                                        draft.pausedAt == null &&
                                        set.state != SetRowState.SKIPPED &&
                                        (set.actual != null || (!draft.isPerforming && block.plannedRounds != null))) { editing = set }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmingStop) OmbSheet(onDismiss = { confirmingStop = false }) {
        Text(stringResource(R.string.gym_finish_group_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        PillButton(stopLabel, { confirmingStop = false; finishGroup() }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { confirmingStop = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
    if (addingStandalone) QuickExerciseSheet(activeState, busy, onDismiss = { addingStandalone = false }) { added, _, target ->
        manual.act(GymAction.QuickAdd(added, initial = target)) {
            addingStandalone = false
            manual.state.value?.draft?.slot?.ref()?.let(::browse)
        }
    }
    if (addingToGroup) QuickExerciseSheet(activeState, busy, onDismiss = { addingToGroup = false }, excludedIds = block.exerciseIds.toSet()) { added, _, target ->
        manual.act(GymAction.QuickAdd(added, block.id, target)) {
            addingToGroup = false
            manual.state.value?.draft?.slot?.ref()?.let(::browse)
        }
    }
    if (editingName && exercise.customName != null) {
        var label by rememberSaveable(exercise.id) { mutableStateOf(exercise.customName) }
        OmbSheet(onDismiss = { editingName = false }) {
            club.touchtech.openmemeband.ui.lists.FilledField(stringResource(R.string.gym_exercise_free_name), label.orEmpty(), { label = it.take(100).filterNot(Char::isISOControl) }, focusUnderlineOnly = true)
            PillButton(stringResource(R.string.gym_save), {
                manual.act(GymAction.SaveExercise(exercise.copy(customName = label!!.trim()))) { editingName = false }
            }, Modifier.fillMaxWidth(), enabled = !busy && !label.isNullOrBlank())
        }
    }
    if (setMenu) {
        val canAdd = !busy && gymCanAdd(draft)
        var confirming by remember(block.id) { mutableStateOf(false) }
        OmbSheet(onDismiss = { setMenu = false }) {
            Text(stringResource(R.string.gym_workout_actions), style = Omb.text.sheetTitle, color = Omb.colors.text)
            RowGroup {
                row {
                    NavRow(stringResource(if (draft.pausedAt == null) R.string.gym_pause else R.string.gym_resume),
                        icon = if (draft.pausedAt == null) R.drawable.ic_pause else R.drawable.ic_play_arrow) {
                        setMenu = false; manual.act(GymAction.TogglePause)
                    }
                }
                row {
                    NavRow(stringResource(R.string.gym_rest_title), gymClock(if (resting > 0) resting.toLong() else draft.restSeconds.toLong()), icon = R.drawable.ic_schedule) {
                        setMenu = false; restSettings = true
                    }
                }
                if (canAdd) {
                    if (block.plannedRounds != null && block.exerciseIds.size < 50) row {
                        NavRow(stringResource(R.string.gym_add_to_group), icon = R.drawable.ic_add) { setMenu = false; addingToGroup = true }
                    }
                    if (!block.freeFlow && block.plannedRounds?.let { it < 30 } != false) row {
                        NavRow(stringResource(R.string.gym_add_round), icon = R.drawable.ic_add) { setMenu = false; roundMenu = true }
                    }
                }
                if (exercise.customName != null) row { NavRow(stringResource(R.string.gym_edit_exercise), icon = R.drawable.ic_edit) { setMenu = false; editingName = true } }
                if (current != null && current.ref() == ref && draft.pausedAt == null) {
                    if (draft.isPerforming) row {
                        ListRow(stringResource(R.string.gym_cancel_set), onClick = {
                            setMenu = false; manual.act(GymAction.CancelSet(current))
                        })
                    } else row {
                        ListRow(stringResource(R.string.gym_skip_set), onClick = {
                            setMenu = false; manual.act(GymAction.SkipSlot(current)) { manual.state.value?.draft?.slot?.ref()?.let(::browse) }
                        })
                    }
                }
            }
            if (canAdd && draft.entries.none { it.slot.blockId == block.id } && resting == 0) {
                DeleteButton(stringResource(R.string.gym_remove_workout_exercise), {
                    if (confirming) manual.act(GymAction.RemoveOccurrence(GymOccurrence(block.id, exercise.id))) { setMenu = false; back() }
                    else confirming = true
                }, Modifier.fillMaxWidth(), confirmed = confirming, enabled = !busy)
            }
        }
    }
    if (roundMenu) OmbSheet(onDismiss = { roundMenu = false }) {
        Text(stringResource(R.string.gym_add_round), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            GymSetKind.entries.forEach { type ->
                row {
                    ListRow(setKindLabel(type), enabled = !busy, onClick = {
                        manual.act(GymAction.AddRound(block.id, exercise.id, type)) { roundMenu = false }
                    })
                }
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
    val title = if (set.state == SetRowState.SKIPPED) stringResource(R.string.gym_set_skipped) else if (value != null) valueLabel(value) else stringResource(R.string.gym_set_next)
    ListRow(stringResource(R.string.gym_round_only, set.slot.round), setKindLabel(set.kind),
        onClick = if (enabled) edit else null,
        leading = {
            IconTile(if (set.actual != null) R.drawable.ic_check else R.drawable.ic_schedule,
                if (set.actual != null) c.mintContainer else c.surface,
                if (set.actual != null) c.onMintContainer else c.textSecondary, size = 36.dp)
        },
        trailing = {
            Text(title, style = Omb.text.figureS, color = if (set.actual != null) c.text else c.textSecondary, modifier = Modifier.weight(1f, fill = false))
            if (enabled) Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.gym_edit_exercise), Modifier.size(18.dp), tint = c.textSecondary)
        })
}

@Composable
private fun CompactWorkoutPartner(block: club.touchtech.openmemeband.training.GymBlock, id: String,
    draft: club.touchtech.openmemeband.training.GymDraft, onClick: () -> Unit) {
    val rows = draft.rows(ExerciseRef(block.id, id))
    RowGroup {
        row {
            val done = rows.count { it.actual != null }
            ListRow(gymName(block.exercise(id)), onClick = onClick,
                leading = { IconTile(R.drawable.ic_fitness_center, Omb.colors.surface, Omb.colors.textSecondary, size = 36.dp) },
                trailing = {
                    Text(done.toString(), style = Omb.text.figureS, color = Omb.colors.textSecondary)
                    Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary)
                })
        }
    }
}
