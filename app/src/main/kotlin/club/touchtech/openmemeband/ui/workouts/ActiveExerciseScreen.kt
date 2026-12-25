package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymOccurrence
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.completed
import club.touchtech.openmemeband.training.gymTotals
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.math.BigDecimal
import kotlinx.coroutines.flow.first

private data class PendingWorkoutRemoval(val occurrence: GymOccurrence, val entryIds: Set<String>)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun UnifiedActiveWorkout(initialRef: ExerciseRef?, state: GymState?, busy: Boolean, failed: Boolean,
    bpm: Int?, manual: ManualTrainingViewModel, back: () -> Unit) {
    val draft = state?.draft
    if (draft == null || draft.blocks.isEmpty()) {
        EmptyUnifiedWorkout(state, busy, failed, manual, back)
        return
    }
    val activeState = requireNotNull(state)
    val refs = draft.exerciseRefs()
    val activeRef = draft.activeExerciseRef()
    val firstRef = activeRef ?: initialRef?.takeIf { it in refs } ?: refs.first()
    var blockId by rememberSaveable(draft.id) { mutableStateOf(firstRef.blockId) }
    var exerciseId by rememberSaveable(draft.id) { mutableStateOf(firstRef.exerciseId) }
    var expanded by rememberSaveable(draft.id) { mutableStateOf((initialRef != null && initialRef in refs) || activeRef != null) }
    fun browse(ref: ExerciseRef) { blockId = ref.blockId; exerciseId = ref.exerciseId; expanded = true }
    var lastActive by remember(draft.id) { mutableStateOf(activeRef) }
    LaunchedEffect(activeRef) {
        if (lastActive != activeRef) {
            if (activeRef != null) browse(activeRef) else expanded = false
            lastActive = activeRef
        }
    }
    val browsedRef = ExerciseRef(blockId, exerciseId).takeIf { it in refs } ?: activeRef ?: refs.first()
    val ref = activeRef?.takeIf { it.blockId == browsedRef.blockId && (draft.selectedBlock?.exerciseIds?.size ?: 0) > 1 } ?: browsedRef
    val block = draft.blocks.first { it.id == ref.blockId }
    val exercise = runCatching { activeState.exercise(ref.exerciseId) }.getOrNull()?.takeIf { it.measure == block.exercise(ref.exerciseId).measure } ?: block.exercise(ref.exerciseId)
    val now = workoutNow(draft)
    val current = draft.slot?.takeIf { draft.selectedBlock?.let { !draft.completed(it) } == true }
    val currentBlock = draft.selectedBlock
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var confirmingStop by rememberSaveable(draft.id, ref.blockId, draft.selectedBlockId) { mutableStateOf(false) }
    fun finishGroup() {
        keyboard?.hide(); focusManager.clearFocus()
        manual.act(GymAction.FinishBlock(block.id)) {
            val next = manual.state.value?.draft?.activeExerciseRef()
            if (next != null) browse(next) else expanded = false
        }
    }
    val currentExercise = current?.let { currentBlock?.exercise(it.exerciseId) }
    val initial = current?.let { draft.activeValue ?: currentBlock?.targetFor(it.round, it.exerciseId) ?: if (currentBlock?.freeFlow == true) activeState.previousActual(it.exerciseId) else activeState.previous(it.exerciseId) }
    var reps by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) { mutableStateOf(initial?.reps?.toString().orEmpty()) }
    var mass by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) { mutableStateOf(initial?.grams?.let(::kg).orEmpty()) }
    var seconds by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) { mutableStateOf<String?>(null) }
    var meters by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) { mutableStateOf(initial?.distanceMeters?.toString().orEmpty()) }
    var kind by rememberSaveable(current?.blockId, current?.exerciseId, current?.round) {
        mutableStateOf(draft.activeKind ?: current?.let { currentBlock?.kindFor(it.round, it.exerciseId) } ?: GymSetKind.WORKING)
    }
    val grams = remember(mass) { runCatching { BigDecimal(mass.replace(',', '.')).movePointRight(3).intValueExact() }.getOrNull() }
    val duration = seconds ?: draft.cardioSeconds(now)?.toString() ?: initial?.seconds?.toString().orEmpty()
    val value = currentExercise?.measure?.let {
        GymValue.forMeasure(it, reps.toIntOrNull(), grams, duration.toIntOrNull(), meters.toIntOrNull())
    } ?: GymValue()
    val valid = currentExercise?.let { value.validFor(it) } == true
    val main = exerciseMainAction(draft, ref, now)
    var choosingKind by rememberSaveable { mutableStateOf(false) }
    var setMenu by rememberSaveable { mutableStateOf(false) }
    var removingOccurrence by remember(draft.id) { mutableStateOf<PendingWorkoutRemoval?>(null) }
    var workoutMenu by rememberSaveable { mutableStateOf(false) }
    var reordering by rememberSaveable { mutableStateOf(false) }
    var reorderingBlocks by rememberSaveable(draft.id) { mutableStateOf(false) }
    var roundMenu by rememberSaveable { mutableStateOf(false) }
    var showingAllSets by rememberSaveable(ref.blockId, ref.exerciseId) { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WorkoutSetRow?>(null) }
    var reviewingMember by remember(draft.id) { mutableStateOf<ExerciseRef?>(null) }
    var addingGroupId by rememberSaveable { mutableStateOf<String?>(null) }
    var addingStandalone by rememberSaveable { mutableStateOf(false) }
    var finishingWorkout by rememberSaveable { mutableStateOf(false) }
    var discardingWorkout by rememberSaveable { mutableStateOf(false) }
    var regrouping by rememberSaveable { mutableStateOf(false) }
    var summaryOpen by rememberSaveable(draft.id) { mutableStateOf(false) }
    var editingName by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focusCard = remember { BringIntoViewRequester() }
    val focusForm = remember { BringIntoViewRequester() }
    val focusBoundary = remember { BringIntoViewRequester() }
    val atRoundBoundary = main == ExerciseMainAction.CONTINUE || main == ExerciseMainAction.FINISH_BLOCK
    val roundDecision = currentBlock?.takeIf { it.exerciseIds.size > 1 && draft.blockStatus(it) == WorkoutBlockStatus.ROUND_BOUNDARY }
    val focusedRound = current?.takeIf { it.ref() == ref }?.round
    val feedItems = draft.workoutFeedItems()
    // Only bring a newly expanded participant into view, never on a timer tick or edit.
    LaunchedEffect(ref.blockId, ref.exerciseId, focusedRound, atRoundBoundary, expanded, draft.blocks.map { it.id }) {
        if (!expanded) return@LaunchedEffect
        val layout = snapshotFlow { listState.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        if (layout.visibleItemsInfo.none { it.key == block.id }) {
            val position = feedItems.indexOfFirst { it is WorkoutFeedItem.Block && it.block.id == block.id }
            if (position >= 0) listState.scrollToItem(position + 1 + (if (failed) 1 else 0))
        }
        withFrameNanos { }
        when {
            atRoundBoundary -> focusBoundary.bringIntoView()
            roundDecision?.id == block.id -> Unit
            focusedRound != null -> focusForm.bringIntoView()
            else -> focusCard.bringIntoView()
        }
    }
    val stopResource = if (block.exerciseIds.size == 1) R.string.gym_finish_exercise else R.string.gym_finish_group
    val actionTitle = stringResource(when (main) {
        ExerciseMainAction.RESUME -> R.string.gym_resume
        ExerciseMainAction.GO_CURRENT -> R.string.gym_go_current
        ExerciseMainAction.SELECT -> R.string.gym_select_exercise
        ExerciseMainAction.START -> R.string.gym_start_set
        ExerciseMainAction.LOG -> R.string.gym_log
        ExerciseMainAction.CONTINUE -> if (block.exerciseIds.size > 1) R.string.gym_continue_round else R.string.gym_add_round
        ExerciseMainAction.FINISH_BLOCK -> stopResource
        ExerciseMainAction.BACK -> R.string.gym_to_workout
    })
    val stopLabel = stringResource(stopResource)
    val canStop = draft.selectedBlockId == block.id && draft.pausedAt == null
    fun requestStop() {
        if (canStop) confirmingStop = true
    }
    val c = Omb.colors
    val grouped = block.exerciseIds.size > 1
    val fieldSurface = if (grouped) c.surfaceContainer else c.surface
    val rows = draft.rows(ref)
    val recorded = rows.filter { it.actual != null || (!block.freeFlow && it.state == SetRowState.SKIPPED) }
    val done = recorded.count { it.actual != null }
    val planned = if (block.freeFlow) null else block.finalRound(ref.exerciseId)?.let { it - block.firstRound(ref.exerciseId) + 1 }
    val currentSet = rows.firstOrNull { it.state == SetRowState.CURRENT }
    val groupRound = draft.displayRound(block)
    val isBoundary = main == ExerciseMainAction.CONTINUE || main == ExerciseMainAction.FINISH_BLOCK
    val canAdd = gymCanAdd(draft)
    val groupTarget = draft.selectedBlock?.takeIf { draft.canAddMemberTo(it.id) }
    val canRegroup = canAdd && refs.size > 1
    val canReorderBlocks = gymCanReorderBlocks(draft)
    val canExtendPlan = canAdd && !isBoundary && !block.freeFlow && block.plannedRounds?.let { it < 30 } != false
    val blockMenuAvailable = canAdd || exercise.customName != null || (current?.ref() == ref && draft.pausedAt == null)
    val addPlannedSetLabel = if (grouped) R.string.gym_add_member_set else R.string.gym_add_round
    val primaryAction: @Composable (Modifier) -> Unit = { modifier ->
        val canPerformMain = !busy && (main !in listOf(ExerciseMainAction.START, ExerciseMainAction.LOG) || valid)
        PillButton(actionTitle, {
            keyboard?.hide(); focusManager.clearFocus()
            when (main) {
                ExerciseMainAction.RESUME -> manual.act(GymAction.ResumeLegacyPause)
                ExerciseMainAction.GO_CURRENT -> activeRef?.let(::browse)
                ExerciseMainAction.SELECT -> (if (grouped) draft.nextPending(block) else draft.nextPendingFor(block, ref.exerciseId))?.let { manual.act(GymAction.SelectSlot(it)) }
                ExerciseMainAction.START -> current?.let { manual.act(GymAction.StartSet(it, value, kind)) { seconds = null } }
                ExerciseMainAction.LOG -> current?.let {
                    manual.act(GymAction.Record(it, value, kind)) {
                        manual.state.value?.draft?.slot?.ref()?.let(::browse)
                    }
                }
                ExerciseMainAction.CONTINUE -> manual.act(GymAction.ContinueRound(block.id, draft.roundBoundary ?: draft.roundLimit(block))) {
                    manual.state.value?.draft?.slot?.ref()?.let(::browse)
                }
                ExerciseMainAction.FINISH_BLOCK -> requestStop()
                ExerciseMainAction.BACK -> if (activeRef != null) browse(activeRef) else expanded = false
            }
        }, modifier, large = true,
            style = if (canPerformMain) PillStyle.FILLED else PillStyle.TONAL,
            container = if (canPerformMain) null else fieldSurface,
            content = if (canPerformMain) null else c.text,
            enabled = canPerformMain)
    }
    val artId = exercise.originId ?: exercise.id
    var showTechnique by remember(artId) { mutableStateOf(false) }
    if (showTechnique) OmbSheet(onDismiss = { showTechnique = false }) {
        Text(gymName(exercise), style = Omb.text.sheetTitle, color = c.text)
        GymExerciseMedia(artId)
    }
    val exerciseEditor: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(OmbShapes.inner).clickable(role = Role.Button) { showTechnique = true },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (GymExerciseArtwork.hasPreview(artId)) GymExercisePreview(artId, Modifier.size(48.dp), container = fieldSurface)
                else IconTile(R.drawable.ic_fitness_center, size = 48.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(gymName(exercise), style = Omb.text.cardTitle, color = c.text)
                    Text(muscleSubtitle(exercise) + " · " + gymMeasureLabel(exercise.measure), style = Omb.text.rowSub, color = c.textSecondary)
                }
                Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.gym_media_technique), tint = c.textSecondary)
            }
            if (!grouped && blockMenuAvailable) IconButton(onClick = { setMenu = true }, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.gym_block_actions), tint = c.textSecondary)
            }
        }
        if (!grouped && groupTarget?.id == block.id) {
            PillButton(stringResource(R.string.gym_create_superset_action), { addingGroupId = block.id },
                Modifier.fillMaxWidth(), style = PillStyle.TONAL, container = fieldSurface, content = c.primary,
                icon = R.drawable.ic_add, enabled = !busy)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (planned == null) stringResource(R.string.gym_set_count_compact, done) else stringResource(R.string.gym_plan_progress_compact, done, planned), style = Omb.text.rowTitle, color = c.text)
                if (planned != null && planned > 0) club.touchtech.openmemeband.ui.today.Track(done.toFloat() / planned, c.surface, c.primary, 6.dp)
            }
            if (bpm != null && bpm > 0) Text(stringResource(R.string.workouts_value_bpm, bpm), style = Omb.text.rowSub, color = c.primary)
        }
        if (grouped && currentSet == null) {
            val status = draft.memberStatus(block, ref.exerciseId)
            Text(stringResource(memberStatusLabel(status)), style = Omb.text.rowSub, color = c.textSecondary)
        }
        if (recorded.isNotEmpty()) {
            Text(stringResource(R.string.gym_recorded_sets_title), style = Omb.text.rowSub, color = c.textSecondary)
            Column(Modifier.fillMaxWidth().ombSurface(fieldSurface, OmbShapes.inner).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                recorded.forEach { set -> CompactSetRow(set, block.memberSetNumber(set.slot), !busy && gymCanAdd(draft) && set.actual != null) { editing = set } }
            }
        }
        if (currentSet != null) Column(Modifier.fillMaxWidth().bringIntoViewRequester(focusForm), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.gym_round_only, block.memberSetNumber(currentSet.slot)), style = Omb.text.cardTitle, color = c.text, modifier = Modifier.weight(1f))
                PillButton(setKindLabel(kind), { choosingKind = true }, Modifier.widthIn(max = 152.dp), style = PillStyle.TONAL, container = fieldSurface,
                    enabled = !busy && draft.pausedAt == null)
            }
            if (!block.freeFlow) currentSet.target?.let { Text(stringResource(R.string.gym_target_value, valueLabel(it)), style = Omb.text.rowSub, color = c.textSecondary) }
            val enabled = !busy && draft.pausedAt == null
            GymValueFields(exercise.measure, reps, { reps = it }, mass, { mass = it }, duration, { seconds = it },
                meters, { meters = it }, enabled, container = fieldSurface)
            if (current != null && !draft.isPerforming && draft.pausedAt == null) {
                val prev = activeState.previousActual(exercise.id)
                val timerAvailable = exercise.measure.hasTime
                if (timerAvailable || (prev != null && prev != value)) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (timerAvailable) PillButton(stringResource(R.string.gym_start_timer),
                        { manual.act(GymAction.StartSet(current, value.copy(seconds = null).takeIf { it.validPartialFor(exercise) }, kind)) { seconds = null } }, style = PillStyle.TONAL, container = fieldSurface, enabled = !busy)
                    if (prev != null && prev != value) PillButton(stringResource(R.string.gym_use_previous), {
                        reps = prev.reps?.toString().orEmpty(); mass = prev.grams?.let(::kg).orEmpty(); seconds = prev.seconds?.toString(); meters = prev.distanceMeters?.toString().orEmpty()
                    }, style = PillStyle.TONAL, container = fieldSurface, enabled = !busy)
                }
            }
            if (main != ExerciseMainAction.RESUME) primaryAction(Modifier.fillMaxWidth())
        } else if (main != ExerciseMainAction.RESUME && main != ExerciseMainAction.BACK && main != ExerciseMainAction.GO_CURRENT && !isBoundary) primaryAction(Modifier.fillMaxWidth())
        val future = rows.filter { it.state == SetRowState.NEXT && !block.freeFlow }
        if (future.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.gym_planned_sets_title), style = Omb.text.rowSub, color = c.textSecondary, modifier = Modifier.weight(1f))
                if (future.size > 1) PillButton(stringResource(if (showingAllSets) R.string.gym_show_fewer_sets else R.string.gym_show_plan_sets), { showingAllSets = !showingAllSets }, style = PillStyle.TEXT)
            }
            Column(Modifier.fillMaxWidth().ombSurface(fieldSurface, OmbShapes.inner).padding(horizontal = 8.dp)) {
                (if (showingAllSets) future else future.take(1)).forEach { set -> CompactSetRow(set, block.memberSetNumber(set.slot), !busy && draft.pausedAt == null && !draft.isPerforming && block.plannedRounds != null) { editing = set } }
            }
        }
    }
    // Finish is always the last row of the whole entity, after its planned sets or all partners.
    // Continuing a round/set has its own full-width row above it.
    val blockActions: @Composable () -> Unit = {
        if (isBoundary || canStop) Column(Modifier.fillMaxWidth().bringIntoViewRequester(focusBoundary), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isBoundary && main != ExerciseMainAction.FINISH_BLOCK) primaryAction(Modifier.fillMaxWidth())
            if (canStop) PillButton(stopLabel, ::requestStop, Modifier.fillMaxWidth(), large = true,
                style = PillStyle.TONAL, container = c.surface, enabled = !busy)
        }
    }
    ActionPage(draft.programName ?: stringResource(R.string.gym_start_free), back, listState = listState, actions = {
        if (activeRef != null && (!expanded || ref != activeRef)) {
            val returnLabel = if (roundDecision != null) R.string.gym_return_round_summary else R.string.gym_go_current_short
            PillButton(stringResource(returnLabel), { browse(activeRef) }, style = PillStyle.TEXT, enabled = !busy)
        } else PillButton(stringResource(R.string.gym_workout_actions), { workoutMenu = true }, style = PillStyle.TEXT, enabled = !busy)
    }, footer = {}) {
        if (failed) item(key = "error") { TrainingReadError(manual::reload, busy) }
        item(key = "summary") { CompactWorkoutSummary(draft, now, bpm.takeIf { !expanded }, summaryOpen, { summaryOpen = !summaryOpen }) }
        feedItems.forEach { feedItem ->
            if (feedItem == WorkoutFeedItem.AddNext) item(key = "add-next") {
                NextExerciseFeedButton(busy) { addingStandalone = true }
            }
            if (feedItem !is WorkoutFeedItem.Block) return@forEach
            val listed = feedItem.block
            item(key = listed.id) {
                if (!expanded || listed.id != ref.blockId) {
                    CollapsedWorkoutBlock(draft, listed, onOpen = { id -> browse(activeRef?.takeIf { it.blockId == listed.id } ?: ExerciseRef(listed.id, id)) })
                } else {
                    if (grouped) DetailCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(stringResource(R.string.gym_superset), style = Omb.text.cardTitle, color = c.text)
                                Text(stringResource(R.string.gym_group_round_compact, groupRound), style = Omb.text.rowSub, color = c.textSecondary)
                            }
                            if (groupTarget?.id == block.id) IconButton(onClick = { addingGroupId = block.id }, enabled = !busy) {
                                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.gym_add_superset_member_action), tint = c.primary)
                            }
                            if (blockMenuAvailable) IconButton(onClick = { setMenu = true }, enabled = !busy) {
                                Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.gym_block_actions), tint = c.textSecondary)
                            }
                        }
                        expandedOrder(block, draft.expandedGroupMember(block, ref.exerciseId, null)).forEachIndexed { index, (id, expanded) ->
                            if (expanded) {
                                Column(Modifier.fillMaxWidth().bringIntoViewRequester(focusCard).ombSurface(c.surface, OmbShapes.inner).padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    exerciseEditor()
                                }
                            } else CompactWorkoutPartner(block, id, draft.blocks.takeWhile { it.id != block.id }.sumOf { it.exerciseIds.size } + index + 1, draft) {
                                if (draft.selectedBlockId == block.id) reviewingMember = ExerciseRef(block.id, id)
                                else browse(ExerciseRef(block.id, id))
                            }
                        }
                        blockActions()
                    } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailCard(Modifier.bringIntoViewRequester(focusCard)) {
                            exerciseEditor()
                            blockActions()
                        }
                    }
                }
            }
        }
        if (draft.selectedBlockId == null && gymCanFinish(draft)) item(key = "finish") {
            PillButton(stringResource(R.string.gym_finish_workout_explicit), { finishingWorkout = true }, Modifier.fillMaxWidth(),
                large = true, style = if (expanded) PillStyle.TONAL else PillStyle.FILLED, enabled = !busy)
        }
    }
    if (confirmingStop && canStop) OmbSheet(onDismiss = { if (!busy) confirmingStop = false }) {
        Text(stringResource(if (grouped) R.string.gym_finish_group_confirm else R.string.gym_finish_exercise_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (!draft.completed(block)) Text(stringResource(R.string.gym_finish_pending_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
        PillButton(stopLabel, { confirmingStop = false; finishGroup() }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { confirmingStop = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    }
    if (addingStandalone) QuickExerciseSheet(activeState, busy, onDismiss = { addingStandalone = false }, allowEmptyTarget = draft.programName == null && draft.appointmentId == null) { added, _, target ->
        manual.act(GymAction.QuickAdd(added, initial = target)) {
            addingStandalone = false
            manual.state.value?.draft?.slot?.ref()?.let(::browse)
        }
    }
    addingGroupId?.let { targetId ->
        draft.blocks.firstOrNull { it.id == targetId }?.let { target ->
            QuickExerciseSheet(activeState, busy, onDismiss = { addingGroupId = null }, excludedIds = target.exerciseIds.toSet(), allowEmptyTarget = target.freeFlow) { added, _, targetValue ->
                manual.act(GymAction.QuickAdd(added, target.id, targetValue)) {
                    addingGroupId = null
                    manual.state.value?.draft?.activeExerciseRef()?.let(::browse)
                }
            }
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
    if (workoutMenu) OmbSheet(onDismiss = { workoutMenu = false }) {
        Text(stringResource(R.string.gym_workout_actions), style = Omb.text.sheetTitle, color = c.text)
        if (gymCanFinish(draft) || canRegroup || canReorderBlocks) RowGroup {
            if (gymCanFinish(draft)) row { NavRow(stringResource(R.string.gym_finish_workout_explicit), icon = R.drawable.ic_check) { workoutMenu = false; finishingWorkout = true } }
            if (canReorderBlocks) row { NavRow(stringResource(R.string.gym_order_blocks), icon = R.drawable.ic_tune) { workoutMenu = false; reorderingBlocks = true } }
            if (canRegroup) row { NavRow(stringResource(R.string.gym_manage_groups), icon = R.drawable.ic_tune) { workoutMenu = false; regrouping = true } }
        }
        DeleteButton(stringResource(R.string.gym_discard), { workoutMenu = false; discardingWorkout = true }, Modifier.fillMaxWidth(), enabled = !busy)
    }
    if (setMenu) {
        val canAdd = !busy && gymCanAdd(draft)
        OmbSheet(onDismiss = { setMenu = false }) {
            Text(if (grouped) stringResource(R.string.gym_superset) else gymName(exercise), style = Omb.text.sheetTitle, color = Omb.colors.text)
            RowGroup {
                if (grouped && canAdd) row {
                    NavRow(stringResource(R.string.gym_order_exercises), icon = R.drawable.ic_tune) { setMenu = false; reordering = true }
                }
                if (expanded && canAdd) {
                    if (canExtendPlan) row {
                        NavRow(stringResource(addPlannedSetLabel), icon = R.drawable.ic_add) { setMenu = false; roundMenu = true }
                    }
                }
                if (expanded && exercise.customName != null) row { NavRow(stringResource(R.string.gym_edit_exercise), icon = R.drawable.ic_edit) { setMenu = false; editingName = true } }
                if (expanded && current != null && current.ref() == ref && draft.pausedAt == null) {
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
            if (expanded && canAdd) {
                DeleteButton(stringResource(R.string.gym_remove_workout_exercise), {
                    val occurrence = GymOccurrence(block.id, exercise.id)
                    val entryIds = draft.entries.filter { it.slot.blockId == occurrence.blockId && it.slot.exerciseId == occurrence.exerciseId }
                        .mapTo(mutableSetOf()) { it.id }
                    setMenu = false
                    removingOccurrence = PendingWorkoutRemoval(occurrence, entryIds)
                }, Modifier.fillMaxWidth(), enabled = !busy)
            }
        }
    }
    removingOccurrence?.let { pending ->
        val target = draft.blocks.firstOrNull { it.id == pending.occurrence.blockId && pending.occurrence.exerciseId in it.exerciseIds }
        if (target != null) {
            val currentEntryIds = draft.entries.filter {
                it.slot.blockId == pending.occurrence.blockId && it.slot.exerciseId == pending.occurrence.exerciseId
            }.mapTo(mutableSetOf()) { it.id }
            OmbSheet(onDismiss = { if (!busy) removingOccurrence = null }) {
                Text(stringResource(R.string.gym_remove_workout_exercise_confirm, gymName(target.exercise(pending.occurrence.exerciseId))),
                    style = Omb.text.sheetTitle, color = c.text)
                if (pending.entryIds.isNotEmpty()) Text(stringResource(R.string.gym_remove_workout_exercise_sets, pending.entryIds.size),
                    style = Omb.text.body, color = c.textSecondary)
                Text(stringResource(R.string.gym_remove_workout_exercise_hint), style = Omb.text.body, color = c.textSecondary)
                DeleteButton(stringResource(R.string.gym_remove_workout_exercise), {
                    manual.act(GymAction.RemoveOccurrence(pending.occurrence, pending.entryIds)) {
                        removingOccurrence = null
                        manual.state.value?.draft?.activeExerciseRef()?.let(::browse) ?: run { expanded = false }
                    }
                }, Modifier.fillMaxWidth(), confirmed = true, enabled = !busy && gymCanAdd(draft) && currentEntryIds == pending.entryIds)
                PillButton(stringResource(R.string.gym_cancel), { removingOccurrence = null }, Modifier.fillMaxWidth(),
                    style = PillStyle.TEXT, enabled = !busy)
            }
        }
    }
    if (reorderingBlocks) WorkoutOrderSheet(draft, busy, { reorderingBlocks = false }) { expected, ids ->
        manual.act(GymAction.ReorderBlocks(expected, ids)) { reorderingBlocks = false }
    }
    if (reordering && grouped) SupersetOrderSheet(block, busy, { reordering = false }) { ids ->
        manual.act(GymAction.ReorderExercises(block.id, ids)) {
            reordering = false
            manual.state.value?.draft?.activeExerciseRef()?.let(::browse)
        }
    }
    if (regrouping) WorkoutGroupEditor(draft.blocks, draft.entries.map { it.slot.blockId }.toSet(), busy, onDismiss = { regrouping = false }) { selected, group ->
        manual.act(GymAction.Regroup(selected, group)) { regrouping = false; manual.state.value?.draft?.activeExerciseRef()?.let(::browse) }
    }
    if (finishingWorkout) OmbSheet(onDismiss = { if (!busy) finishingWorkout = false }) {
        Text(stringResource(if (draft.blocks.any { !draft.completed(it) }) R.string.gym_finish_partial_confirm else R.string.gym_finish_workout_confirm), style = Omb.text.sheetTitle, color = c.text)
        Text(stringResource(R.string.gym_finish_workout_hint), style = Omb.text.body, color = c.textSecondary)
        PillButton(stringResource(R.string.gym_finish_workout_explicit), { manual.act(GymAction.Finish) { finishingWorkout = false } }, Modifier.fillMaxWidth(), large = true, enabled = !busy && gymCanFinish(draft))
        PillButton(stringResource(R.string.gym_cancel), { finishingWorkout = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    }
    if (discardingWorkout) OmbSheet(onDismiss = { if (!busy) discardingWorkout = false }) {
        Text(stringResource(R.string.gym_discard_confirm), style = Omb.text.sheetTitle, color = c.text)
        DeleteButton(stringResource(R.string.gym_discard), { manual.act(GymAction.Discard) { discardingWorkout = false } }, Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { discardingWorkout = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    }
    if (roundMenu) OmbSheet(onDismiss = { roundMenu = false }) {
        Text(stringResource(addPlannedSetLabel), style = Omb.text.sheetTitle, color = Omb.colors.text)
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
    reviewingMember?.let { review ->
        val owner = draft.blocks.firstOrNull { it.id == review.blockId && review.exerciseId in it.exerciseIds }
        if (owner != null) OmbSheet(onDismiss = { reviewingMember = null }) {
            Text(gymName(owner.exercise(review.exerciseId)), style = Omb.text.sheetTitle, color = Omb.colors.text)
            val facts = draft.rows(review).filter { it.actual != null }
            if (facts.isEmpty()) Text(stringResource(R.string.gym_history_no_sets), style = Omb.text.body, color = c.textSecondary)
            facts.forEach { set ->
                CompactSetRow(set, owner.memberSetNumber(set.slot), !busy && gymCanAdd(draft)) {
                    reviewingMember = null
                    editing = set
                }
            }
            if (gymCanAdd(draft)) DeleteButton(stringResource(R.string.gym_remove_workout_exercise), {
                reviewingMember = null
                removingOccurrence = PendingWorkoutRemoval(GymOccurrence(review.blockId, review.exerciseId), facts.mapNotNull { it.actual?.id }.toSet())
            }, Modifier.fillMaxWidth(), enabled = !busy)
            PillButton(stringResource(R.string.gym_go_current_short), { reviewingMember = null; activeRef?.let(::browse) },
                Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        }
    }
    editing?.let { set ->
        OmbSheet(onDismiss = { editing = null }) {
            Text(stringResource(R.string.gym_round_only, (draft.blocks.firstOrNull { it.id == set.slot.blockId } ?: block).memberSetNumber(set.slot)), style = Omb.text.sheetTitle, color = Omb.colors.text)
            var picked by remember(set.slot) { mutableStateOf(set.kind) }
            var confirmUndo by remember(set.slot) { mutableStateOf(false) }
            var confirmRound by remember(set.slot) { mutableStateOf<Set<String>?>(null) }
            SetKindSelector(picked, !busy) { picked = it }
            val editedExercise = set.actual?.exercise() ?: draft.blocks.firstOrNull { it.id == set.slot.blockId }?.exercise(set.slot.exerciseId) ?: exercise
            SetFields(editedExercise, set.actual?.value ?: set.target ?: activeState.previous(editedExercise.id), null, !busy,
                stringResource(R.string.gym_save)) { updated ->
                manual.act(set.actual?.let { GymAction.Correct(it.id, updated, picked) } ?: GymAction.SetPendingTarget(set.slot, updated, picked)) { editing = null; manual.state.value?.draft?.activeExerciseRef()?.let(::browse) }
            }
            val actual = set.actual
            if (actual != null && draft.entries.any { it.id == actual.id } && gymCanAdd(draft)) {
                DeleteButton(stringResource(R.string.gym_remove_set), { confirmUndo = true },
                    Modifier.fillMaxWidth(), enabled = !busy)
                if (confirmUndo) OmbDialog(
                    onDismiss = { if (!busy) confirmUndo = false },
                    confirmButton = {
                        DeleteButton(stringResource(R.string.gym_remove_set), {
                            manual.act(GymAction.RemoveSet(actual.id)) {
                                confirmUndo = false
                                editing = null
                                manual.state.value?.draft?.activeExerciseRef()?.let(::browse)
                            }
                        }, confirmed = true, enabled = !busy && gymCanAdd(draft))
                    },
                    dismissButton = { PillButton(stringResource(R.string.gym_cancel), { confirmUndo = false }, style = PillStyle.TEXT, enabled = !busy) },
                ) { Text(stringResource(R.string.gym_remove_set_confirm), style = Omb.text.body, color = c.text) }
                val owner = draft.blocks.firstOrNull { it.id == set.slot.blockId }
                if (owner != null && owner.exerciseIds.size > 1) {
                    val roundIds = draft.entries.filter { it.slot.blockId == owner.id && it.slot.round == set.slot.round }.map { it.id }.toSet()
                    DeleteButton(stringResource(R.string.gym_remove_round), { confirmRound = roundIds },
                        Modifier.fillMaxWidth(), enabled = !busy)
                    confirmRound?.let { expected ->
                        OmbDialog(
                            onDismiss = { if (!busy) confirmRound = null },
                            confirmButton = {
                                DeleteButton(stringResource(R.string.gym_remove_round), {
                                    manual.act(GymAction.RemoveRound(owner.id, set.slot.round, expected)) {
                                        confirmRound = null
                                        editing = null
                                        manual.state.value?.draft?.activeExerciseRef()?.let(::browse)
                                    }
                                }, confirmed = true, enabled = !busy && gymCanAdd(draft) && expected == roundIds)
                            },
                            dismissButton = { PillButton(stringResource(R.string.gym_cancel), { confirmRound = null }, style = PillStyle.TEXT, enabled = !busy) },
                        ) { Text(stringResource(R.string.gym_remove_round_confirm, set.slot.round, expected.size), style = Omb.text.body, color = c.text) }
                    }
                }
            }
        }
    }
}

/** Facts are readable and editable, but smaller and quieter than the current entry form. */
@Composable
private fun CompactSetRow(set: WorkoutSetRow, number: Int, enabled: Boolean, edit: () -> Unit) {
    val c = Omb.colors
    val actual = set.actual != null
    val value = set.actual?.value ?: set.target
    val title = if (set.state == SetRowState.SKIPPED) stringResource(R.string.gym_set_skipped) else if (value != null) valueLabel(value) else stringResource(R.string.gym_set_next)
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(OmbShapes.inner)
        .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = edit) else Modifier).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(if (actual) R.drawable.ic_check else R.drawable.ic_schedule), null,
            modifier = Modifier.size(20.dp), tint = c.textSecondary)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.gym_round_only, number), style = Omb.text.rowSub, color = c.textSecondary)
            if (set.kind != GymSetKind.WORKING) Text(setKindLabel(set.kind), style = Omb.text.meta, color = c.textSecondary)
        }
        Text(title, style = Omb.text.rowTitle, color = if (actual) c.text else c.textSecondary, modifier = Modifier.weight(1f, fill = false))
        if (enabled) Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.gym_edit_exercise), Modifier.size(18.dp), tint = c.textSecondary)
    }
}

@Composable
private fun CompactWorkoutPartner(block: club.touchtech.openmemeband.training.GymBlock, id: String, number: Int,
    draft: club.touchtech.openmemeband.training.GymDraft, onClick: () -> Unit) {
    val c = Omb.colors
    val status = draft.memberStatus(block, id)
    val done = draft.rows(ExerciseRef(block.id, id)).count { it.actual != null }
    val recorded = status == WorkoutMemberStatus.ROUND_RECORDED || (status == WorkoutMemberStatus.CLOSED && done > 0)
    val active = status == WorkoutMemberStatus.CURRENT
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(OmbShapes.inner).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val numberContainer = if (active) c.primaryContainer else if (recorded) c.mintContainer else c.surface
        val numberColor = if (active) c.onPrimaryContainer else if (recorded) c.onMintContainer else c.textSecondary
        Box(Modifier.size(32.dp).clip(OmbShapes.inner).background(numberContainer), contentAlignment = Alignment.Center) {
            Text(number.toString(), style = Omb.text.rowTitle, color = numberColor)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(gymName(block.exercise(id)), style = Omb.text.rowTitle, color = if (active) c.primary else if (recorded || status == WorkoutMemberStatus.ROUND_SKIPPED) c.textSecondary else c.text)
            val memberLabel = stringResource(memberStatusLabel(status))
            Text(if (done > 0) memberLabel + " · " + stringResource(R.string.gym_set_count_compact, done) else memberLabel, style = Omb.text.meta, color = c.textSecondary)
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
    }
}

internal fun memberStatusLabel(status: WorkoutMemberStatus): Int = when (status) {
    WorkoutMemberStatus.CURRENT -> R.string.gym_member_current
    WorkoutMemberStatus.ROUND_RECORDED -> R.string.gym_member_recorded
    WorkoutMemberStatus.ROUND_SKIPPED -> R.string.gym_member_skipped
    WorkoutMemberStatus.CLOSED -> R.string.gym_member_closed
    WorkoutMemberStatus.WAITING -> R.string.gym_member_waiting
    WorkoutMemberStatus.OUT_OF_ROUND -> R.string.gym_member_outside_round
}

/** The top is an unobtrusive summary, never a second active-workout dashboard. */
@Composable
private fun CompactWorkoutSummary(draft: GymDraft, now: Long, bpm: Int?, expanded: Boolean, toggle: () -> Unit) {
    val c = Omb.colors
    val totals = remember(draft.entries) { gymTotals(draft.entries) }
    DetailCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(gymClock(draft.elapsedSeconds(now)), style = Omb.text.figureM, color = c.text)
                Text(stringResource(R.string.gym_unified_summary, draft.exerciseRefs().size, draft.entries.size), style = Omb.text.rowSub, color = c.textSecondary)
                if (bpm != null && bpm > 0) Text(stringResource(R.string.workouts_value_bpm, bpm), style = Omb.text.rowSub, color = c.primary)
            }
            PillButton(stringResource(if (expanded) R.string.gym_show_fewer_sets else R.string.gym_unified_totals), toggle, style = PillStyle.TEXT)
        }
        if (expanded) {
            val formatter = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
            val metrics = listOfNotNull(
                (stringResource(R.string.gym_reps) to totals.reps.toString()).takeIf { totals.reps > 0 },
                (stringResource(R.string.gym_metric_volume) to stringResource(R.string.gym_metric_kg, formatter.format(totals.externalKg))).takeIf { totals.externalKg > 0 },
                (stringResource(R.string.gym_muscle_cardio) to gymClock(totals.cardioSeconds)).takeIf { totals.cardioSeconds > 0 },
                (stringResource(R.string.gym_metric_timed_exercises) to gymClock(totals.otherTimedSeconds)).takeIf { totals.otherTimedSeconds > 0 },
                (stringResource(R.string.gym_measure_distance) to stringResource(R.string.gym_distance_value, totals.distanceMeters)).takeIf { totals.distanceMeters > 0 },
            )
            metrics.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = Omb.text.rowSub, color = c.textSecondary, modifier = Modifier.weight(1f))
                    Text(value, style = Omb.text.rowTitle, color = c.text)
                }
            }
            if (metrics.isEmpty()) Text(stringResource(R.string.gym_unified_no_totals), style = Omb.text.rowSub, color = c.textSecondary)
        }
    }
}

@Composable
private fun CollapsedWorkoutBlock(draft: GymDraft, block: GymBlock, onOpen: (String) -> Unit) {
    val c = Omb.colors
    val status = draft.blockStatus(block)
    DetailCard {
        if (block.exerciseIds.size > 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.gym_superset), style = Omb.text.cardTitle, color = if (status == WorkoutBlockStatus.CLOSED) c.textSecondary else c.text, modifier = Modifier.weight(1f))
            Text(stringResource(when (status) {
                WorkoutBlockStatus.ACTIVE -> R.string.gym_member_current
                WorkoutBlockStatus.ROUND_BOUNDARY -> R.string.gym_unified_round_done
                WorkoutBlockStatus.CLOSED -> R.string.gym_member_closed
                WorkoutBlockStatus.UPCOMING -> R.string.gym_unified_upcoming
                WorkoutBlockStatus.PARTIAL -> R.string.gym_unified_partial
            }), style = Omb.text.rowSub, color = if (status == WorkoutBlockStatus.ACTIVE) c.primary else c.textSecondary)
        }
        block.exerciseIds.forEachIndexed { index, id -> CompactWorkoutPartner(block, id, draft.blocks.takeWhile { it.id != block.id }.sumOf { it.exerciseIds.size } + index + 1, draft) { onOpen(id) } }
    }
}

/** A full-width independent list stage, not a control inside an exercise card. */
@Composable
private fun NextExerciseFeedButton(busy: Boolean, onAdd: () -> Unit) {
    PillButton(stringResource(R.string.gym_add_exercise_short), onAdd, Modifier.fillMaxWidth(),
        large = true, icon = R.drawable.ic_add, style = PillStyle.TONAL, container = Omb.colors.surfaceContainer,
        enabled = !busy)
}

/** Empty is just the initial state of the same route, never a second navigation destination. */
@Composable
private fun EmptyUnifiedWorkout(state: GymState?, busy: Boolean, failed: Boolean, manual: ManualTrainingViewModel, back: () -> Unit) {
    val startWorkout = rememberWorkoutStart(manual)
    val draft = state?.draft
    val now = workoutNow(draft)
    var adding by rememberSaveable(draft?.id) { mutableStateOf(false) }
    var prompted by rememberSaveable(draft?.id) { mutableStateOf(false) }
    var catalog by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(draft?.id, draft?.pausedAt) {
        if (draft != null && !prompted && gymCanAdd(draft)) { prompted = true; adding = true }
    }
    ActionPage(draft?.programName ?: stringResource(R.string.gym_start_free), back, actions = {
        if (draft != null) PillButton(stringResource(R.string.gym_discard), { discard = true }, style = PillStyle.TEXT, enabled = !busy)
    }, footer = {}) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (draft == null && state != null && !busy) item {
            DetailCard { PillButton(stringResource(R.string.gym_start), { startWorkout(GymAction.Start) {} }, Modifier.fillMaxWidth(), large = true) }
        } else if (draft != null) {
            item {
                DetailCard {
                    Text(gymClock(draft.elapsedSeconds(now)), style = Omb.text.figureM, color = Omb.colors.text)
                    Text(stringResource(R.string.gym_empty_workout), style = Omb.text.body, color = Omb.colors.textSecondary)
                }
            }
            if (gymCanAdd(draft)) {
                item(key = "add-next") { NextExerciseFeedButton(busy) { adding = true } }
                item(key = "catalog") {
                    PillButton(stringResource(R.string.gym_catalog), { catalog = true }, Modifier.fillMaxWidth(),
                        style = PillStyle.TEXT, enabled = !busy)
                }
            }
        }
    }
    if (adding && draft != null && state != null) QuickExerciseSheet(state, busy, onDismiss = { adding = false }, allowEmptyTarget = draft.programName == null && draft.appointmentId == null) { exercise, _, value ->
        manual.act(GymAction.QuickAdd(exercise, initial = value)) { adding = false }
    }
    if (catalog && draft != null && state != null) PickExercises(state.exercises, state.recent(), aliases = state.exerciseAliases, onDismiss = { catalog = false }, onCreate = { manual.act(GymAction.SaveExercise(it)) }) { group, ids ->
        manual.act(if (group == GymGroup.SINGLE) GymAction.AddSingles(ids, 1, freeFlow = draft.programName == null && draft.appointmentId == null) else GymAction.AddBlock(GymGroup.CIRCUIT, ids, 1, freeFlow = draft.programName == null && draft.appointmentId == null)) { catalog = false }
    }
    if (discard) OmbSheet(onDismiss = { if (!busy) discard = false }) {
        Text(stringResource(R.string.gym_discard_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_discard), { manual.act(GymAction.Discard) { discard = false } }, Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { discard = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    }
}

/** Reorder only inside this explicit editor; cancelling leaves the live feed untouched. */
@Composable
private fun SupersetOrderSheet(block: GymBlock, busy: Boolean, close: () -> Unit, save: (List<String>) -> Unit) {
    var order by rememberSaveable(block.id) { mutableStateOf(ArrayList(block.exerciseIds)) }
    OmbSheet(onDismiss = { if (!busy) close() }) {
        Text(stringResource(R.string.gym_order_exercises), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            order.forEachIndexed { index, id ->
                row {
                    ListRow("${index + 1}. ${gymName(block.exercise(id))}", trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                order = ArrayList(order).apply { add(index - 1, removeAt(index)) }
                            }, enabled = !busy && index > 0) {
                                Icon(painterResource(R.drawable.ic_expand_less), stringResource(R.string.gym_move_up))
                            }
                            IconButton(onClick = {
                                order = ArrayList(order).apply { add(index + 1, removeAt(index)) }
                            }, enabled = !busy && index < order.lastIndex) {
                                Icon(painterResource(R.drawable.ic_expand_more), stringResource(R.string.gym_move_down))
                            }
                        }
                    })
                }
            }
        }
        PillButton(stringResource(R.string.gym_save), { save(order.toList()) }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && order != block.exerciseIds)
    }
}

/** A separate explicit editor moves whole workout entities, never their internal members or facts. */
@Composable
private fun WorkoutOrderSheet(draft: GymDraft, busy: Boolean, close: () -> Unit, save: (List<String>, List<String>) -> Unit) {
    val original = draft.blocks.map { it.id }
    var order by rememberSaveable(draft.id, original) { mutableStateOf(ArrayList(original)) }
    val canEdit = !busy && gymCanReorderBlocks(draft)
    val blocksById = draft.blocks.associateBy { it.id }
    OmbSheet(onDismiss = { if (!busy) close() }) {
        Text(stringResource(R.string.gym_order_blocks), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            order.forEachIndexed { index, id ->
                val block = blocksById[id] ?: return@forEachIndexed
                row {
                    // RowGroup's builder itself is not composable; resolve localized titles only inside the row.
                    val grouped = block.exerciseIds.size > 1
                    val title = if (grouped) stringResource(R.string.gym_superset) else gymName(block.exercise(block.exerciseIds.first()))
                    val subtitle = if (grouped) {
                        val names = mutableListOf<String>()
                        for (exerciseId in block.exerciseIds.take(3)) names += gymName(block.exercise(exerciseId))
                        val remaining = block.exerciseIds.size - names.size
                        if (remaining > 0) names += "+$remaining"
                        names.joinToString(" · ")
                    } else null
                    ListRow("${index + 1}. $title", subtitle = subtitle, trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (index > 0) IconButton(onClick = { order = ArrayList(order).apply { add(index - 1, removeAt(index)) } }, enabled = canEdit) {
                                Icon(painterResource(R.drawable.ic_expand_less), stringResource(R.string.gym_move_up))
                            }
                            if (index < order.lastIndex) IconButton(onClick = { order = ArrayList(order).apply { add(index + 1, removeAt(index)) } }, enabled = canEdit) {
                                Icon(painterResource(R.drawable.ic_expand_more), stringResource(R.string.gym_move_down))
                            }
                        }
                    })
                }
            }
        }
        PillButton(stringResource(R.string.gym_save), { save(original, order.toList()) }, Modifier.fillMaxWidth(), large = true,
            enabled = canEdit && order != original)
        PillButton(stringResource(R.string.gym_cancel), close, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    }
}
