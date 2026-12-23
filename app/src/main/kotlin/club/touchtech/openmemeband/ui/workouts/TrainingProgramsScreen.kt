package club.touchtech.openmemeband.ui.workouts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.json
import club.touchtech.openmemeband.health.readBlock
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymAppointment
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymCatalog
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymProgram
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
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
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.TemporalAdjusters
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
private fun programSummary(program: GymProgram): String =
    stringResource(R.string.gym_program_summary, program.blocks.sumOf { it.exerciseIds.size }, program.setCount)

@Composable
internal fun ProgramCard(program: GymProgram, state: GymState, busy: Boolean, edit: () -> Unit,
    start: () -> Unit, schedule: () -> Unit) {
    DetailCard {
        Text(program.name, style = Omb.text.cardTitle, color = Omb.colors.text)
        Text(programSummary(program), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        val names = program.blocks.flatMap { block ->
            block.exerciseIds.map { id ->
                runCatching { state.exercise(id) }.getOrNull()?.takeIf { it.measure == block.exercise(id).measure } ?: block.exercise(id)
            }
        }.take(4).map { gymName(it) }
        Text(names.joinToString(" · "), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (state.draft == null) PillButton(stringResource(R.string.gym_start_program), start, Modifier.fillMaxWidth(), enabled = !busy)
        RowGroup(container = Omb.colors.surface) {
            row { NavRow(stringResource(R.string.gym_edit_program), icon = R.drawable.ic_edit, onClick = edit) }
            row { NavRow(stringResource(R.string.gym_schedule_program), icon = R.drawable.ic_calendar_today, onClick = schedule) }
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
    PushedScreen(stringResource(R.string.gym_programs), onBack = { n.back() }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        item {
            PillButton(stringResource(R.string.gym_new_program), { n.push(Route.TrainingProgram(null)) }, Modifier.fillMaxWidth(),
                icon = R.drawable.ic_add, large = true, enabled = !busy && state != null)
        }
        val s = state
        if (s != null) {
            if (s.programs.isEmpty()) item {
                DetailCard { Text(stringResource(R.string.gym_programs_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
            }
            s.programs.sortedBy { it.name.lowercase() }.forEach { program ->
                item(key = program.id) {
                    ProgramCard(program, s, busy, { n.push(Route.TrainingProgram(program.id)) },
                        { manual.act(GymAction.StartProgram(program.id)) { n.push(Route.ManualWorkout) } }, { scheduling = program })
                }
            }
        }
    }
    scheduling?.let { program ->
        ScheduleProgramSheet(program, LocalDate.now(), busy, { scheduling = null }) { date, weeks ->
            manual.act(GymAction.Schedule(program.id, date, weeks)) { scheduling = null; n.push(Route.TrainingSchedule) }
        }
    }
}

@Composable
fun TrainingProgramScreen(programId: String?, manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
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
            save = { program -> manual.act(GymAction.SaveProgram(program)) { n.back() } },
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
    var editing by remember { mutableStateOf<GymBlock?>(null) }
    var removing by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val changed = name != original?.name.orEmpty() || blocks != original?.blocks.orEmpty()
    val back = { if (changed) discard = true else onBack() }
    BackHandler(enabled = changed && !discard && !picking && editing == null && !removing) { discard = true }
    PushedScreen(stringResource(if (original == null) R.string.gym_new_program else R.string.gym_edit_program), back) {
        if (failed) item { TrainingReadError(retry, busy) }
        item { FilledField(stringResource(R.string.gym_program_name), name, { name = it.take(100) }, focusUnderlineOnly = true) }
        item { SectionTitle(stringResource(R.string.gym_blocks_title)) }
        blocks.forEachIndexed { index, block ->
            item(key = block.id) {
                DetailCard {
                    Text(stringResource(R.string.gym_program_group, index + 1, groupLabel(block.group)), style = Omb.text.cardTitle, color = Omb.colors.text)
                    Text(stringResource(R.string.gym_planned_rounds, checkNotNull(block.plannedRounds)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    block.exerciseIds.forEach { exerciseId ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(gymName(block.exercise(exerciseId)), modifier = Modifier.weight(1f), style = Omb.text.rowTitle, color = Omb.colors.text)
                            val values = (1..checkNotNull(block.plannedRounds)).mapNotNull { block.targetFor(it, exerciseId) }.distinct()
                            Text(if (values.size > 1) stringResource(R.string.gym_individual_targets) else valueLabel(values.first()),
                                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                        }
                    }
                    RowGroup(container = Omb.colors.surface) {
                        row { NavRow(stringResource(R.string.gym_edit_group), icon = R.drawable.ic_edit) { editing = block } }
                        if (index > 0) row {
                            ListRow(stringResource(R.string.gym_move_up), onClick = {
                                blocks = blocks.toMutableList().apply { add(index - 1, removeAt(index)) }
                            })
                        }
                        if (index < blocks.lastIndex) row {
                            ListRow(stringResource(R.string.gym_move_down), onClick = {
                                blocks = blocks.toMutableList().apply { add(index + 1, removeAt(index)) }
                            })
                        }
                    }
                    DeleteButton(stringResource(R.string.gym_remove_group), { blocks = blocks.filterNot { it.id == block.id } }, Modifier.fillMaxWidth())
                }
            }
        }
        if (blocks.size < 50) item {
            PillButton(stringResource(R.string.gym_add), { picking = true }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, style = PillStyle.TONAL, enabled = !busy)
        }
        item {
            PillButton(stringResource(R.string.gym_save), {
                save(GymProgram(id, name.trim(), blocks))
            }, Modifier.fillMaxWidth(), large = true, enabled = !busy && name.isNotBlank() && blocks.isNotEmpty())
        }
        if (original != null) item {
            DeleteButton(stringResource(R.string.gym_remove_program), { removing = true }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
    if (picking) PickExercises(state.exercises, state.recent(), onDismiss = { picking = false }, onCreate = createExercise, maxSingles = 50 - blocks.size) { group, ids ->
        picking = false
        fun newBlock(g: GymGroup, exercises: List<String>) = GymBlock(UUID.randomUUID().toString(), g, exercises,
            if (exercises.all { state.exercise(it).measure == club.touchtech.openmemeband.training.GymMeasure.DURATION }) 1 else 3,
            exercises.associateWith { state.previous(it) }, 90, exerciseDefinitions = exercises.associateWith { state.exercise(it) })
        if (group == GymGroup.SINGLE && ids.size > 1) blocks = blocks + ids.map { newBlock(GymGroup.SINGLE, listOf(it)) }
        else editing = newBlock(group, ids)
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
                        roundTargets = plannedValues, roundKinds = plannedKinds))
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
private fun ScheduleProgramSheet(program: GymProgram, initial: LocalDate, busy: Boolean, onDismiss: () -> Unit,
    schedule: (LocalDate, Int) -> Unit) {
    var date by rememberSaveable { mutableStateOf(initial.toString()) }
    var weeks by rememberSaveable { mutableStateOf("1") }
    var chooseDate by remember { mutableStateOf(false) }
    val day = LocalDate.parse(date)
    val repeat = weeks.toIntOrNull()?.takeIf { it in 1..12 }
    OmbSheet(onDismiss = onDismiss) {
        Text(program.name, style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            row { NavRow(stringResource(R.string.gym_schedule_date), scheduleDate(day), icon = R.drawable.ic_calendar_today) { chooseDate = true } }
        }
        NumberField(stringResource(R.string.gym_schedule_weeks), weeks, { weeks = it }, Modifier.fillMaxWidth(), !busy)
        if (repeat != null && repeat > 1) Text(stringResource(R.string.gym_schedule_last, scheduleDate(day.plusWeeks((repeat - 1).toLong()))),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        PillButton(stringResource(R.string.gym_schedule_program), { repeat?.let { schedule(day, it) } }, Modifier.fillMaxWidth(), large = true, enabled = !busy && repeat != null)
    }
    if (chooseDate) PickDateDialog(day, { date = it.toString() }, { chooseDate = false }, earliest = LocalDate.now())
}

@Composable
internal fun AppointmentCard(appointment: GymAppointment, state: GymState, busy: Boolean,
    start: () -> Unit, remove: (() -> Unit)? = null, move: (() -> Unit)? = null) {
    val session = state.history.firstOrNull { it.appointmentId == appointment.id }
    val complete = session != null
    DetailCard {
        Text(appointment.program.name, style = Omb.text.cardTitle, color = Omb.colors.text)
        Text(programSummary(appointment.program), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (session != null) {
            val planned = session.blocks.filter { it.plannedRounds != null }
            val plannedTotal = planned.sumOf { checkNotNull(it.plannedRounds) * it.exerciseIds.size }
            val done = planned.sumOf { block -> session.entries.count { it.slot.blockId == block.id }.coerceAtMost(checkNotNull(block.plannedRounds) * block.exerciseIds.size) }
            Text(if (done >= plannedTotal) stringResource(R.string.gym_plan_complete) else stringResource(R.string.gym_plan_partial, done, plannedTotal),
                style = Omb.text.rowTitle, color = Omb.colors.primary)
        } else if (state.draft?.appointmentId == appointment.id) PillButton(stringResource(R.string.gym_resume_workout), start, Modifier.fillMaxWidth(), enabled = !busy)
        else if (state.draft == null && !appointment.date.isAfter(LocalDate.now())) PillButton(stringResource(R.string.gym_start_program), start, Modifier.fillMaxWidth(), enabled = !busy)
        if (!complete && state.draft?.appointmentId != appointment.id && move != null) {
            RowGroup(container = Omb.colors.surface) {
                row { NavRow(stringResource(R.string.gym_move_appointment), icon = R.drawable.ic_calendar_today, enabled = !busy, onClick = move) }
            }
        }
        if (!complete && state.draft?.appointmentId != appointment.id && remove != null) {
            DeleteButton(stringResource(R.string.gym_remove_appointment), remove, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrainingScheduleScreen(manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    var week by rememberSaveable { mutableStateOf(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()) }
    var choosing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<GymProgram?>(null) }
    var deleting by remember { mutableStateOf<GymAppointment?>(null) }
    var moving by remember { mutableStateOf<GymAppointment?>(null) }
    var duplicate by remember { mutableStateOf(false) }
    val start = LocalDate.parse(week)
    val end = start.plusDays(6)
    val gym = state
    PushedScreen(stringResource(R.string.gym_schedule), onBack = { n.back() }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        item {
            DetailCard {
                Text("${start.dayOfMonth}.${start.monthValue} – ${end.dayOfMonth}.${end.monthValue}.${end.year}", style = Omb.text.cardTitle, color = Omb.colors.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(R.string.gym_week_previous), { week = start.minusWeeks(1).toString() }, style = PillStyle.TONAL)
                    PillButton(stringResource(R.string.gym_week_next), { week = start.plusWeeks(1).toString() }, style = PillStyle.TONAL)
                }
                if (start != today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) PillButton(stringResource(R.string.gym_week_today),
                    { week = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString() }, style = PillStyle.TEXT)
            }
        }
        if (gym != null) {
            (0L..6L).map(start::plusDays).forEach { day ->
                val events = gym.appointments.filter { it.date == day }
                item(key = "day:$day") { SectionTitle(scheduleDate(day)) }
                if (events.isEmpty()) item(key = "empty:$day") {
                    Text(stringResource(R.string.gym_no_schedule), modifier = Modifier.padding(horizontal = 4.dp),
                        style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                }
                events.forEach { appointment ->
                    item(key = appointment.id) {
                        AppointmentCard(appointment, gym, busy,
                            start = { manual.act(GymAction.StartAppointment(appointment.id)) { n.push(Route.ManualWorkout) } },
                            remove = { deleting = appointment }, move = { moving = appointment })
                    }
                }
            }
            item {
                if (gym.programs.isEmpty()) PillButton(stringResource(R.string.gym_new_program), { n.push(Route.TrainingProgram(null)) },
                    Modifier.fillMaxWidth(), icon = R.drawable.ic_add, enabled = !busy)
                else PillButton(stringResource(R.string.gym_schedule_add), { choosing = true }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, enabled = !busy)
            }
        }
    }
    if (choosing && gym != null) OmbSheet(onDismiss = { choosing = false }) {
        Text(stringResource(R.string.gym_programs), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            gym.programs.forEach { program ->
                row {
                    ListRow(program.name, programSummary(program), onClick = { selected = program; choosing = false })
                }
            }
        }
    }
    selected?.let { program ->
        ScheduleProgramSheet(program, maxOf(start, today), busy, { selected = null }) { date, weeks ->
            manual.act(GymAction.Schedule(program.id, date, weeks)) {
                week = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
                selected = null
            }
        }
    }
    moving?.let { event ->
        PickDateDialog(maxOf(event.date, today), { date ->
            if (gym?.appointments?.any { it.id != event.id && it.program.id == event.program.id && it.date == date } == true) duplicate = true
            else manual.act(GymAction.MoveAppointment(event.id, date)) {
                week = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
            }
        }, { moving = null }, earliest = today)
    }
    if (duplicate) OmbSheet(onDismiss = { duplicate = false }) {
        Text(stringResource(R.string.gym_schedule_duplicate), style = Omb.text.sheetTitle, color = Omb.colors.text)
        PillButton(stringResource(R.string.gym_cancel), { duplicate = false }, Modifier.fillMaxWidth())
    }
    deleting?.let { event ->
        OmbSheet(onDismiss = { deleting = null }) {
            Text(stringResource(R.string.gym_remove_appointment_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
            DeleteButton(stringResource(R.string.gym_remove_appointment), { manual.act(GymAction.RemoveAppointment(event.id)) { deleting = null } },
                Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
            PillButton(stringResource(R.string.gym_cancel), { deleting = null }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }
}

@Composable
fun TrainingHistoryScreen(manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    var period by rememberSaveable { mutableStateOf(30) }
    val zone = java.time.ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val first = if (period == 0) Long.MIN_VALUE else today.minusDays((period - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    val history = state?.history.orEmpty().filter { it.startMillis >= first }.sortedByDescending { it.startMillis }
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
            }))
        }
        history.groupBy { java.time.Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() }.forEach { (date, sessions) ->
            item(key = "history:$date") { SectionTitle(scheduleDate(date)) }
            sessions.forEach { session -> item(key = session.id) { ManualTrainingHistoryCard(session) } }
        }
    }
}
