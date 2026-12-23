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
import androidx.compose.foundation.layout.size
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
    val index = refs.indexOf(ref)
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
    var editing by remember { mutableStateOf<WorkoutSetRow?>(null) }
    var addingToGroup by rememberSaveable { mutableStateOf(false) }
    var addingStandalone by rememberSaveable { mutableStateOf(false) }
    var editingName by rememberSaveable { mutableStateOf(false) }
    var allSets by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Only recover visibility on an actual exercise change, never while a timer ticks or inputs change.
    LaunchedEffect(ref.blockId, ref.exerciseId) {
        val visible = snapshotFlow { listState.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
        val key = "${block.id}:${ref.exerciseId}"
        if (visible.none { it.key == key }) {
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
        IconButton(onClick = { addingStandalone = true }, enabled = !busy && gymCanAdd(draft)) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.gym_add_exercises), tint = Omb.colors.text)
        }
        IconButton(onClick = { manual.act(GymAction.TogglePause) }, enabled = !busy) {
            Icon(painterResource(if (draft.pausedAt == null) R.drawable.ic_pause else R.drawable.ic_play_arrow),
                stringResource(if (draft.pausedAt == null) R.string.gym_pause else R.string.gym_resume), tint = Omb.colors.text)
        }
    }, footer = {
        // Always reserve one identical controls row; rest/work/idle changes only its text.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { refs.getOrNull(index - 1)?.let(::browse) }, enabled = !busy && index > 0) {
                Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.gym_prev_exercise))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(gymClock(if (resting > 0) resting.toLong() else draft.workSeconds(now)?.toLong() ?: draft.elapsedSeconds(now)),
                    style = Omb.text.rowTitle, color = if (resting > 0) Omb.colors.primary else Omb.colors.text)
                Text(stringResource(if (resting > 0) R.string.gym_rest_title else if (draft.isPerforming) R.string.gym_active_title else R.string.gym_title),
                    style = Omb.text.meta, color = Omb.colors.textSecondary)
            }
            IconButton(onClick = { restSettings = true }, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_schedule), stringResource(R.string.gym_rest_title))
            }
            IconButton(onClick = { setMenu = true }, enabled = !busy && gymCanAdd(draft) && block.plannedRounds?.let { it < 30 } != false) {
                Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.gym_group_options))
            }
            IconButton(onClick = { refs.getOrNull(index + 1)?.let(::browse) }, enabled = !busy && index < refs.lastIndex) {
                Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.gym_next_exercise))
            }
        }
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
            enabled = !busy && (main !in listOf(ExerciseMainAction.START, ExerciseMainAction.LOG) || valid))
        PillButton(if (canStop && main != ExerciseMainAction.FINISH_BLOCK) stopLabel else stringResource(R.string.gym_to_workout),
            { if (canStop && main != ExerciseMainAction.FINISH_BLOCK) requestStop() else back() }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
    }) {
        if (failed) item(key = "error") { TrainingReadError(manual::reload, busy) }
        if (block.exerciseIds.size > 1) item(key = "group-title-${block.id}") { SectionTitle(stringResource(R.string.gym_superset)) }
        expandedOrder(block, ref.exerciseId).forEach { (id, expanded) ->
            item(key = "${block.id}:$id") {
                if (!expanded) CompactWorkoutPartner(block, id, draft) { browse(ExerciseRef(block.id, id)) }
                else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (GymExerciseArtwork.hasPreview(exercise.originId ?: exercise.id)) GymExercisePreview(exercise.originId ?: exercise.id, Modifier.size(48.dp))
                            Column(Modifier.weight(1f)) {
                                Text(gymName(exercise), style = Omb.text.cardTitle, color = Omb.colors.text)
                                Text(muscleSubtitle(exercise) + " · " + gymMeasureLabel(exercise.measure), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                            }
                            if (exercise.customName != null) IconButton(onClick = { editingName = true }, enabled = !busy) {
                                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.gym_edit_exercise), tint = Omb.colors.textSecondary)
                            }
                        }
                        val rows = draft.rows(ref)
                        val done = rows.count { it.actual != null }
                        val planned = if (block.freeFlow) null else block.finalRound(ref.exerciseId)?.let { it - block.firstRound(ref.exerciseId) + 1 }
                        val c = Omb.colors
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (planned != null) "$done/$planned" else done.toString(), style = Omb.text.figureL, color = c.text)
                                Text(stringResource(R.string.gym_sets_title), style = Omb.text.rowSub, color = c.textSecondary)
                            }
                            if (bpm != null && bpm > 0) Text(stringResource(R.string.workouts_value_bpm, bpm), style = Omb.text.rowTitle, color = c.primary)
                        }
                        if (planned != null && planned > 0) club.touchtech.openmemeband.ui.today.Track(done.toFloat() / planned, c.surface, c.primary, 8.dp)
                    }
                    SectionTitle(stringResource(R.string.gym_sets_title))
                    val allRows = draft.rows(ref)
                    val currentRows = allRows.filter { it.state == SetRowState.CURRENT }
                    val others = allRows.filterNot { it.state == SetRowState.CURRENT }
                    val compactRows = currentRows + others.filter { it.state == SetRowState.DONE || it.state == SetRowState.SKIPPED }.takeLast(2) +
                        others.filter { it.state == SetRowState.NEXT }.take(1)
                    RowGroup {
                        compactRows.forEach { set ->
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
                                                            mass, { mass = it }, Modifier.weight(1f), enabled, decimal = true, imeAction = androidx.compose.ui.text.input.ImeAction.Next)
                                                        NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.weight(1f), enabled)
                                                    }
                                                }
                                            }
                                        }
                                        if (current != null && !draft.isPerforming && draft.pausedAt == null) {
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (exercise.measure == GymMeasure.DURATION) PillButton(stringResource(R.string.gym_start_set),
                                                    { manual.act(GymAction.StartSet(current, value, kind)) { seconds = null } }, style = PillStyle.TONAL, enabled = !busy && valid && resting == 0)
                                                PillButton(stringResource(R.string.gym_skip_set), {
                                                    manual.act(GymAction.SkipSlot(current)) {
                                                        manual.state.value?.draft?.slot?.ref()?.let(::browse)
                                                    }
                                                }, style = PillStyle.TEXT, enabled = !busy)
                                                val prev = activeState.previous(exercise.id)
                                                if (prev != value) PillButton(stringResource(R.string.gym_use_previous), {
                                                    reps = prev.reps?.toString().orEmpty(); mass = prev.grams?.let(::kg).orEmpty(); seconds = prev.seconds?.toString()
                                                }, style = PillStyle.TONAL, enabled = !busy)
                                            }
                                        }
                                        if (draft.isPerforming) PillButton(stringResource(R.string.gym_cancel_set),
                                            { manual.act(GymAction.CancelSet(set.slot)) }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = enabled)
                                    }
                                } else WorkoutSetSummary(set, !busy && draft.pausedAt == null && set.state != SetRowState.SKIPPED && (set.actual != null || (!draft.isPerforming && block.plannedRounds != null))) { editing = set }
                            }
                        }
                    }
                    if (allRows.size > compactRows.size) PillButton(stringResource(R.string.gym_all_sets), { allSets = true },
                        Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                }
            }
        }
    }
    if (allSets) OmbSheet(onDismiss = { allSets = false }) {
        Text(gymName(exercise), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            draft.rows(ref).forEach { set ->
                row {
                    WorkoutSetSummary(set, !busy && set.state != SetRowState.SKIPPED && set.state != SetRowState.CURRENT) {
                        allSets = false; editing = set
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
        var confirming by remember(block.id) { mutableStateOf(false) }
        OmbSheet(onDismiss = { setMenu = false }) {
            Text(stringResource(R.string.gym_add_round), style = Omb.text.sheetTitle, color = Omb.colors.text)
            RowGroup {
                GymSetKind.entries.takeUnless { block.freeFlow }.orEmpty().forEach { type ->
                    row {
                        ListRow(setKindLabel(type), onClick = {
                            manual.act(GymAction.AddRound(block.id, exercise.id, type)) { setMenu = false }
                        })
                    }
                }
            }
            if (block.plannedRounds != null && block.exerciseIds.size < 50) PillButton(stringResource(R.string.gym_add_to_group), {
                setMenu = false; addingToGroup = true
            }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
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
    val title = if (set.state == SetRowState.SKIPPED) stringResource(R.string.gym_set_skipped) else if (value != null) valueLabel(value) else stringResource(R.string.gym_set_next)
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

@Composable
private fun CompactWorkoutPartner(block: club.touchtech.openmemeband.training.GymBlock, id: String,
    draft: club.touchtech.openmemeband.training.GymDraft, onClick: () -> Unit) {
    val rows = draft.rows(ExerciseRef(block.id, id))
    RowGroup {
        row {
            ListRow(gymName(block.exercise(id)), "${rows.count { it.actual != null }}/${rows.size}", onClick = onClick,
                trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) })
        }
    }
}
