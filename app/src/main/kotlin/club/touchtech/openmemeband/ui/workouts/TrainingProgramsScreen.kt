package club.touchtech.openmemeband.ui.workouts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.json
import club.touchtech.openmemeband.health.readBlock
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymAppointment
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymProgram
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import org.json.JSONObject

@Composable
internal fun TrainingReadError(retry: () -> Unit, busy: Boolean) {
    DetailCard {
        Text(stringResource(R.string.gym_save_failed), style = Omb.text.rowSub, color = Omb.colors.error)
        PillButton(stringResource(R.string.gym_reload), retry, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
    }
}

@Composable
internal fun programSummary(program: GymProgram): String =
    stringResource(R.string.gym_program_summary, program.blocks.sumOf { it.exerciseIds.size }, program.setCount)

@Composable
internal fun ProgramCard(program: GymProgram, state: GymState, busy: Boolean, edit: () -> Unit,
    start: () -> Unit, schedule: () -> Unit) {
    var details by remember { mutableStateOf(false) }
    val n = nav
    val history = state.history.filter { session ->
        session.programId == program.id || (session.programId == null && state.appointments.any { it.id == session.appointmentId && it.program.id == program.id })
    }.sortedByDescending { it.startMillis }
    RowGroup {
        row { NavRow(program.name, programSummary(program), icon = R.drawable.ic_fitness_center, onClick = { details = true }) }
    }
    if (details) Dialog(onDismissRequest = { details = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ActionPage(program.name, { details = false }, subtitle = programSummary(program), actions = {
            IconButton(onClick = { details = false; edit() }, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.gym_edit_program), tint = Omb.colors.text)
            }
            IconButton(onClick = { details = false; schedule() }, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_calendar_today), stringResource(R.string.gym_schedule_program), tint = Omb.colors.text)
            }
        }, footer = {
            if (state.draft == null) PillButton(stringResource(R.string.gym_start_program), { details = false; start() }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
        }) {
            program.blocks.forEachIndexed { index, block ->
                item(key = block.id) {
                    TrainingGroupVisual(block, program.blocks.take(index).sumOf { it.exerciseIds.size } + 1,
                        rowsFor = { id -> plannedVisualRows(block, id) })
                }
            }
            item { PlannedMuscleCard(program.blocks) }
            item { SectionTitle(stringResource(R.string.gym_program_history)) }
            if (history.isEmpty()) item { Text(stringResource(R.string.gym_exercise_history_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
            history.forEach { session ->
                item(key = "history-${session.id}") {
                    RowGroup {
                        row {
                            NavRow(dayName(session.startMillis / 1000), gymClock(session.durationSeconds)) {
                                details = false; n.push(Route.TrainingSession(session.id))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrainingProgramsScreen(manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    var scheduling by remember { mutableStateOf<GymProgram?>(null) }
    val programs = state?.programs.orEmpty()
    PushedScreen(stringResource(R.string.gym_programs), onBack = { n.back() }, actions = {
        // Existing list pattern: create belongs in the toolbar once there are programs.
        // On the empty page it is the one primary action instead.
        if (programs.isNotEmpty()) IconButton(onClick = { n.push(Route.TrainingProgram(null)) }, enabled = !busy) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.gym_new_program), tint = Omb.colors.text)
        }
    }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        val s = state
        if (s != null) {
            if (programs.isEmpty()) item {
                DetailCard {
                    Text(stringResource(R.string.gym_programs_no_items), style = Omb.text.cardTitle, color = Omb.colors.text)
                    Text(stringResource(R.string.gym_programs_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    PillButton(stringResource(R.string.gym_new_program), { n.push(Route.TrainingProgram(null)) }, Modifier.fillMaxWidth(),
                        icon = R.drawable.ic_add, large = true, enabled = !busy)
                }
            }
            programs.sortedBy { it.name.lowercase() }.forEach { program ->
                item(key = program.id) {
                    ProgramCard(program, s, busy, { n.push(Route.TrainingProgram(program.id)) },
                        { manual.act(GymAction.StartProgram(program.id)) { n.push(Route.ManualWorkout) } }, { scheduling = program })
                }
            }
        } else if (!failed) item {
            DetailCard { Text(stringResource(R.string.gym_screen_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
        }
    }
    scheduling?.let { program ->
        ScheduleProgramSheet(program, LocalDate.now(), busy, { scheduling = null }, state?.appointments.orEmpty().filter { it.program.id == program.id }.map { it.date }.toSet()) { date, weeks ->
            manual.act(GymAction.Schedule(program.id, date, weeks)) { scheduling = null; n.push(Route.TrainingSchedule(date)) }
        }
    }
}

@Composable
fun TrainingProgramScreen(programId: String?, planDate: LocalDate? = null, manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    var savedProgramId by rememberSaveable { mutableStateOf<String?>(null) }
    val savedProgram = state?.programs?.firstOrNull { it.id == savedProgramId }
    if (savedProgramId != null && planDate != null) {
        PushedScreen(stringResource(R.string.gym_schedule), onBack = { n.back() }) {
            if (failed) item { TrainingReadError(manual::reload, busy) }
        }
        if (savedProgram != null) ScheduleProgramSheet(savedProgram, maxOf(planDate, LocalDate.now()), busy, { n.back() }, state?.appointments.orEmpty().filter { it.program.id == savedProgram.id }.map { it.date }.toSet()) { date, weeks ->
            manual.act(GymAction.Schedule(savedProgram.id, date, weeks)) {
                n.back()
                if (date != planDate) n.push(Route.TrainingSchedule(date))
            }
        }
        return
    }
    val original = state?.programs?.firstOrNull { it.id == programId }
    val ready = state != null && (programId == null || original != null)
    if (!ready) {
        PushedScreen(stringResource(R.string.gym_programs), onBack = { n.back() }) {
            if (failed) item { TrainingReadError(manual::reload, busy) }
        }
        return
    }
    val gym = checkNotNull(state)
    val current = original?.let { program ->
        program.copy(blocks = program.blocks.map { block ->
            block.copy(exerciseDefinitions = block.exerciseIds.associateWith { id ->
                val saved = block.exercise(id)
                runCatching { gym.exercise(id) }.getOrNull()?.takeIf { it.measure == saved.measure } ?: saved
            })
        })
    }
    key(programId) {
        ProgramEditor(current, gym, busy, failed, manual::reload, onBack = { n.back() },
            save = { program -> manual.act(GymAction.SaveProgram(program)) { if (planDate == null) n.back() else savedProgramId = program.id } },
            createExercise = { manual.act(GymAction.SaveExercise(it)) },
            remove = { id -> manual.act(GymAction.RemoveProgram(id)) { n.back() } })
    }
}

@Composable
private fun ProgramEditor(original: GymProgram?, state: GymState, busy: Boolean, failed: Boolean,
    retry: () -> Unit, onBack: () -> Unit, save: (GymProgram) -> Unit, createExercise: (club.touchtech.openmemeband.training.GymExercise) -> Unit, remove: (String) -> Unit) {
    val id = rememberSaveable { original?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var blocks by rememberSaveable(stateSaver = listSaver<List<GymBlock>, String>(
        save = { list -> list.map { it.json().toString() } }, restore = { list -> list.map { readBlock(JSONObject(it)) } },
    )) { mutableStateOf(original?.blocks.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<GymBlock?>(null) }
    var blockMenu by remember { mutableStateOf<GymBlock?>(null) }
    var removing by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val changed = name != original?.name.orEmpty() || blocks != original?.blocks.orEmpty()
    val back = { if (changed) discard = true else onBack() }
    BackHandler(enabled = changed && !discard && !picking && !grouping && editing == null && blockMenu == null && !removing) { discard = true }
    ActionPage(stringResource(if (original == null) R.string.gym_new_program else R.string.gym_edit_program), back, footer = {
        PillButton(stringResource(R.string.gym_save), { save(GymProgram(id, name.trim(), blocks)) }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && name.isNotBlank() && blocks.isNotEmpty())
        if (blocks.size < 50) PillButton(stringResource(R.string.gym_add_exercises), { picking = true }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, style = PillStyle.TONAL, container = Omb.colors.surfaceContainer, enabled = !busy)
    }) {
        if (failed) item { TrainingReadError(retry, busy) }
        item { FilledField(stringResource(R.string.gym_program_name), name, { name = it.take(100) }, focusUnderlineOnly = true) }
        item {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionTitle(stringResource(R.string.gym_blocks_title))
                if (blocks.sumOf { it.exerciseIds.size } > 1) RowGroup {
                    row { NavRow(stringResource(R.string.gym_manage_groups), icon = R.drawable.ic_tune, enabled = !busy) { grouping = true } }
                }
            }
        }
        blocks.forEachIndexed { index, block ->
            item(key = block.id) {
                TrainingGroupVisual(block, blocks.take(index).sumOf { it.exerciseIds.size } + 1,
                    rowsFor = { id -> plannedVisualRows(block, id) },
                    open = { editing = block }, groupOptions = { blockMenu = block })
            }
        }
        if (original != null) item {
            DeleteButton(stringResource(R.string.gym_remove_program), { removing = true }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
    if (picking) QuickExerciseSheet(state, busy, onDismiss = { picking = false }) { exercise, fresh, initial ->
        val value = requireNotNull(initial)
        if (fresh) createExercise(exercise)
        blocks = blocks + GymBlock(UUID.randomUUID().toString(), GymGroup.SINGLE, listOf(exercise.id), 1,
            mapOf(exercise.id to value), 90, exerciseDefinitions = mapOf(exercise.id to exercise))
        picking = false
    }
    blockMenu?.let { block ->
        val index = blocks.indexOfFirst { it.id == block.id }
        var confirming by remember(block.id) { mutableStateOf(false) }
        OmbSheet(onDismiss = { blockMenu = null }) {
            Text(stringResource(R.string.gym_group_options), style = Omb.text.sheetTitle, color = Omb.colors.text)
            RowGroup {
                row { NavRow(stringResource(R.string.gym_edit_group), icon = R.drawable.ic_edit) { blockMenu = null; editing = block } }
                if (index > 0) row {
                    ListRow(stringResource(R.string.gym_move_up), onClick = {
                        blocks = blocks.toMutableList().apply { add(index - 1, removeAt(index)) }; blockMenu = null
                    })
                }
                if (index in 0 until blocks.lastIndex) row {
                    ListRow(stringResource(R.string.gym_move_down), onClick = {
                        blocks = blocks.toMutableList().apply { add(index + 1, removeAt(index)) }; blockMenu = null
                    })
                }
                if (block.group != GymGroup.SINGLE) row {
                    ListRow(stringResource(R.string.gym_ungroup), onClick = {
                        val refs = block.exerciseIds.map { club.touchtech.openmemeband.training.GymOccurrence(block.id, it) }.toSet()
                        blocks = club.touchtech.openmemeband.training.regroupBlocks(blocks, refs, null) { UUID.randomUUID().toString() }
                        blockMenu = null
                    })
                }
            }
            DeleteButton(stringResource(R.string.gym_remove_group), {
                if (confirming) { blocks = blocks.filterNot { it.id == block.id }; blockMenu = null } else confirming = true
            }, Modifier.fillMaxWidth(), confirmed = confirming)
        }
    }
    if (grouping) WorkoutGroupEditor(blocks, onDismiss = { grouping = false }) { selected, group ->
        blocks = club.touchtech.openmemeband.training.regroupBlocks(blocks, selected, group) { UUID.randomUUID().toString() }
        grouping = false
    }
    editing?.let { block ->
        PlannedBlockEditor(block, onDismiss = { editing = null }, save = { updated ->
            blocks = if (blocks.any { it.id == updated.id }) blocks.map { if (it.id == updated.id) updated else it } else blocks + updated
            editing = null
        })
    }
    if (discard) OmbSheet(onDismiss = { discard = false }) {
        Text(stringResource(R.string.gym_discard_program_changes), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_discard), onBack, Modifier.fillMaxWidth(), confirmed = true)
        PillButton(stringResource(R.string.gym_cancel), { discard = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
    if (removing && original != null) OmbSheet(onDismiss = { removing = false }) {
        Text(stringResource(R.string.gym_remove_program_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_remove_program), { remove(original.id) }, Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { removing = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
}

/** Plain planned rounds and targets; the same set editor as a live session adjusts the targets. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlannedBlockEditor(block: GymBlock, onDismiss: () -> Unit, save: (GymBlock) -> Unit) {
    var rounds by rememberSaveable(block.id) { mutableStateOf(block.plannedRounds.toString()) }
    var rest by rememberSaveable(block.id) { mutableStateOf((block.plannedRestSeconds ?: 90).toString()) }
    var targets by remember(block.id) { mutableStateOf(block.targets) }
    var kinds by remember(block.id) { mutableStateOf(block.exerciseIds.associateWith { block.kindFor(1, it) }) }
    var roundTargets by remember(block.id) { mutableStateOf(block.roundTargets) }
    var roundKinds by remember(block.id) { mutableStateOf(block.roundKinds) }
    var individual by rememberSaveable(block.id) { mutableStateOf(block.roundTargets.isNotEmpty() || block.roundKinds.distinct().size > 1) }
    var selectedRound by rememberSaveable(block.id) { mutableStateOf(1) }
    var targetId by remember { mutableStateOf<String?>(null) }
    val count = rounds.toIntOrNull()?.takeIf { it in 1..30 } ?: checkNotNull(block.plannedRounds)
    val index = selectedRound.coerceIn(1, count) - 1
    fun values() = (0 until count).map { roundTargets.getOrNull(it) ?: roundTargets.lastOrNull() ?: targets }
    fun types() = (0 until count).map { roundKinds.getOrNull(it) ?: roundKinds.lastOrNull() ?: kinds }
    val shownTargets = if (individual) values()[index] else targets
    val shownKinds = if (individual) types()[index] else kinds
    OmbSheet(onDismiss = onDismiss) {
        Text(groupLabel(block.group), style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (targetId == null) {
            NumberField(stringResource(R.string.gym_rounds), rounds, { rounds = it }, Modifier.fillMaxWidth(), true)
            NumberField(stringResource(R.string.gym_rest_seconds), rest, { rest = it }, Modifier.fillMaxWidth(), true)
            SectionTitle(stringResource(R.string.gym_targets))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (individual) {
                    PillButton(stringResource(R.string.gym_uniform_targets), {
                        targets = shownTargets
                        kinds = shownKinds
                        individual = false
                    }, style = PillStyle.TONAL)
                    if (index > 0) PillButton("‹", { selectedRound = index }, style = PillStyle.TONAL)
                    Text(stringResource(R.string.gym_round_progress, index + 1, count), style = Omb.text.rowTitle, color = Omb.colors.text)
                    if (index + 1 < count) PillButton("›", { selectedRound = index + 2 }, style = PillStyle.TONAL)
                } else PillButton(stringResource(R.string.gym_individual_targets), {
                    roundTargets = List(count) { targets }
                    roundKinds = List(count) { kinds }
                    selectedRound = 1
                    individual = true
                }, style = PillStyle.TONAL)
            }
            RowGroup {
                block.exerciseIds.forEach { exercise ->
                    row {
                        NavRow(gymName(block.exercise(exercise)), valueLabel(shownTargets.getValue(exercise)) + " · " + setKindLabel(shownKinds.getValue(exercise)),
                            icon = R.drawable.ic_edit) { targetId = exercise }
                    }
                }
            }
            val validRounds = rounds.toIntOrNull()?.takeIf { it in 1..30 }
            val validRest = rest.toIntOrNull()?.takeIf { it in 0..1200 }
            PillButton(stringResource(R.string.gym_save), {
                if (validRounds != null && validRest != null) {
                    val plannedValues = if (individual) values() else emptyList()
                    val plannedKinds = if (individual) types() else List(validRounds) { kinds }
                    save(block.copy(plannedRounds = validRounds, targets = plannedValues.firstOrNull() ?: targets, plannedRestSeconds = validRest,
                        roundTargets = plannedValues, roundKinds = plannedKinds, roundEnds = block.roundEnds.mapValues { (_, end) -> end.coerceAtMost(validRounds) }.filterValues { it >= 1 },
                        roundStarts = block.roundStarts.mapValues { (id, start) -> start.coerceAtMost((block.roundEnds[id] ?: validRounds).coerceAtMost(validRounds)) }))
                }
            }, Modifier.fillMaxWidth(), large = true, enabled = validRounds != null && validRest != null)
        } else {
            val current = checkNotNull(targetId)
            Text(gymName(block.exercise(current)), style = Omb.text.cardTitle, color = Omb.colors.text)
            key(current, index) {
                var kind by rememberSaveable { mutableStateOf(shownKinds.getValue(current)) }
                if (block.exercise(current).measure != club.touchtech.openmemeband.training.GymMeasure.DURATION) SetKindSelector(kind, true) { kind = it }
                SetFields(block.exercise(current), shownTargets.getValue(current), null, true, stringResource(R.string.gym_save)) {
                    if (individual) {
                        roundTargets = values().mapIndexed { i, target -> if (i == index) target + (current to it) else target }
                        roundKinds = types().mapIndexed { i, type -> if (i == index) type + (current to kind) else type }
                    } else {
                        targets = targets + (current to it)
                        kinds = kinds + (current to kind)
                    }
                    targetId = null
                }
            }
            PillButton(stringResource(R.string.gym_cancel), { targetId = null }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }
}

@Composable
private fun scheduleDate(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(androidx.compose.ui.platform.LocalConfiguration.current.locales[0]))

@Composable
internal fun ScheduleProgramSheet(program: GymProgram, initial: LocalDate, busy: Boolean, onDismiss: () -> Unit,
    existingDates: Set<LocalDate> = emptySet(), schedule: (LocalDate, Int) -> Unit) {
    var date by rememberSaveable { mutableStateOf(initial.toString()) }
    var weekly by rememberSaveable { mutableStateOf(false) }
    var weeks by rememberSaveable { mutableStateOf("2") }
    var chooseDate by remember { mutableStateOf(false) }
    val day = LocalDate.parse(date)
    val repeat = if (weekly) weeks.toIntOrNull()?.takeIf { it in 2..12 } else 1
    val newDates = repeat?.let { count -> (0 until count).map { day.plusWeeks(it.toLong()) }.count { it !in existingDates } }
    OmbSheet(onDismiss = onDismiss) {
        Text(program.name, style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            row { NavRow(stringResource(R.string.gym_schedule_date), scheduleDate(day), icon = R.drawable.ic_calendar_today, enabled = !busy) { chooseDate = true } }
            row { club.touchtech.openmemeband.ui.components.SwitchListRow(stringResource(R.string.gym_repeat_weekly), checked = weekly, enabled = !busy, onChange = { weekly = it }) }
        }
        if (weekly) {
            NumberField(stringResource(R.string.gym_schedule_weeks), weeks, { weeks = it }, Modifier.fillMaxWidth(), !busy)
            if (repeat != null) Text(stringResource(R.string.gym_schedule_last, scheduleDate(day.plusWeeks((repeat - 1).toLong()))),
                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        if (newDates == 0) Text(stringResource(R.string.gym_schedule_duplicate), style = Omb.text.rowSub, color = Omb.colors.error)
        else if (newDates != null && repeat != null && newDates < repeat) Text(stringResource(R.string.gym_schedule_new_days, newDates),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        PillButton(stringResource(R.string.gym_schedule_program), { repeat?.let { schedule(day, it) } }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && newDates != null && newDates > 0)
    }
    if (chooseDate) PickDateDialog(day, { date = it.toString() }, { chooseDate = false }, earliest = LocalDate.now())
}

@Composable
internal fun AppointmentCard(appointment: GymAppointment, state: GymState, busy: Boolean,
    start: () -> Unit, remove: (() -> Unit)? = null, move: (() -> Unit)? = null) {
    var details by rememberSaveable { mutableStateOf(false) }
    val active = state.draft?.appointmentId == appointment.id
    RowGroup {
        row {
            NavRow(appointment.program.name,
                if (active) stringResource(R.string.gym_active_title) else stringResource(R.string.gym_unified_upcoming) + " · " + programSummary(appointment.program),
                icon = R.drawable.ic_calendar_today, iconContainer = Omb.colors.sunContainer, iconContent = Omb.colors.onSunContainer) { details = true }
        }
    }
    if (details) Dialog(onDismissRequest = { details = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ActionPage(appointment.program.name, { details = false }, subtitle = scheduleDate(appointment.date), actions = {
            if (!active && !state.appointmentComplete(appointment.id)) {
                if (move != null) IconButton(onClick = { details = false; move() }, enabled = !busy) {
                    Icon(painterResource(R.drawable.ic_calendar_today), stringResource(R.string.gym_move_appointment), tint = Omb.colors.text)
                }
                if (remove != null) IconButton(onClick = { details = false; remove() }, enabled = !busy) {
                    Icon(painterResource(R.drawable.ic_delete_outline), stringResource(R.string.gym_remove_appointment), tint = Omb.colors.error)
                }
            }
        }, footer = {
            if (active || (state.draft == null && !appointment.date.isAfter(LocalDate.now()))) {
                PillButton(stringResource(if (active) R.string.gym_resume_workout else R.string.gym_start_program), { details = false; start() },
                    Modifier.fillMaxWidth(), large = true, enabled = !busy)
            }
        }) {
            appointment.program.blocks.forEachIndexed { index, block ->
                item(key = block.id) {
                    TrainingGroupVisual(block, appointment.program.blocks.take(index).sumOf { it.exerciseIds.size } + 1,
                        rowsFor = { id -> plannedVisualRows(block, id) })
                }
            }
            item { PlannedMuscleCard(appointment.program.blocks) }
        }
    }
}

@Composable
fun TrainingScheduleScreen(initialDate: LocalDate = LocalDate.now(), manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val gym by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf(initialDate.toString()) }
    val date = LocalDate.parse(selected)
    val today = LocalDate.now()
    val marks = remember(gym) { trainingMarks(gym) }
    val plan = rememberTrainingPlanActions(date) { selected = it.toString() }
    PushedScreen(stringResource(R.string.gym_schedule), onBack = { n.back() }) {
        item { TrainingCalendar(date, marks) { selected = it.toString() } }
        if (failed) item { TrainingReadError(manual::reload, busy) }
        gym?.let { state ->
            val events = state.appointments.filter { it.date == date && !state.appointmentComplete(it.id) }
            val sessions = state.history.filter { trainingDay(it.startMillis) == date }
            item { SectionTitle(scheduleDate(date)) }
            if (events.isEmpty() && sessions.isEmpty()) item {
                DetailCard { Text(stringResource(R.string.gym_calendar_empty_day), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
            }
            events.forEach { appointment ->
                item(key = appointment.id) {
                    AppointmentCard(appointment, state, busy, start = {
                        if (state.draft?.appointmentId == appointment.id) n.push(Route.ManualWorkout)
                        else manual.act(GymAction.StartAppointment(appointment.id)) { n.push(Route.ManualWorkout) }
                    }, remove = { plan.remove(appointment) }, move = { plan.move(appointment) })
                }
            }
            sessions.forEach { session -> item(key = "session:${session.id}") { ManualTrainingHistoryCard(session) } }
            if (date >= today) item {
                PillButton(stringResource(R.string.gym_schedule_add), { plan.choose() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, enabled = !busy)
            }
        }
    }
    TrainingPlanDialogs(plan, gym, busy, manual)
}

@Composable
fun TrainingHistoryScreen(manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    var period by rememberSaveable { mutableStateOf(30) }
    var muscleFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val zone = java.time.ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val first = if (period == 0) Long.MIN_VALUE else today.minusDays((period - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    val history = state?.history.orEmpty().filter { it.startMillis >= first }.sortedByDescending { it.startMillis }
    val selectedMuscle = club.touchtech.openmemeband.training.TrainingMuscle.entries.firstOrNull { it.name == muscleFilter }
        ?.takeIf { muscle -> club.touchtech.openmemeband.training.muscleSummary(history.flatMap { it.entries }).groups.any { it.muscle == muscle } }
    val visibleHistory = if (selectedMuscle == null) history else history.filter { session ->
        club.touchtech.openmemeband.training.muscleSummary(session.entries).groups.any { it.muscle == selectedMuscle }
    }
    PushedScreen(stringResource(R.string.gym_history_title), onBack = { n.back() }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        item {
            Segmented(listOf(7 to stringResource(R.string.gym_history_week), 30 to stringResource(R.string.gym_history_month),
                0 to stringResource(R.string.gym_ownership_all)), period, { period = it }, Modifier.fillMaxWidth(), equalWidth = true)
        }
        if (state != null && history.isEmpty()) item {
            Text(stringResource(if (period == 0) R.string.gym_own_history_empty else R.string.gym_history_period_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        if (history.isNotEmpty()) item {
            MuscleSummaryCard(history.flatMap { it.entries }, periodLabel = stringResource(when (period) {
                7 -> R.string.gym_history_week
                30 -> R.string.gym_history_month
                else -> R.string.gym_ownership_all
            }), selected = selectedMuscle, select = { muscleFilter = it?.name }, sessions = history)
        }
        visibleHistory.groupBy { java.time.Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() }.forEach { (date, sessions) ->
            item(key = "history:$date") { SectionTitle(scheduleDate(date)) }
            sessions.forEach { session -> item(key = session.id) { ManualTrainingHistoryCard(session) } }
        }
    }
}
