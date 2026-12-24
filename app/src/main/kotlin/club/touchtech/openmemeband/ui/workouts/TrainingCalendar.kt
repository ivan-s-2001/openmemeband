package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.TileCard
import club.touchtech.openmemeband.ui.components.TileChevron
import club.touchtech.openmemeband.ui.components.TileTitle
import club.touchtech.openmemeband.ui.components.corners
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DayStripRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Existing Today/Nutrition calendar cells, with plan/fact marks and unrestricted future dates. */
@Composable
internal fun TrainingCalendar(date: LocalDate, marks: Map<LocalDate, TrainingDayMark>, select: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val c = Omb.colors
    val locale = LocalConfiguration.current.locales[0]
    var chooseDate by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { select(date.minusWeeks(1)) }) {
                Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.gym_week_previous), tint = c.text)
            }
            val dateLabel = stringResource(R.string.gym_schedule_date)
            Row(Modifier.weight(1f).heightIn(min = 44.dp).clickable(role = Role.Button, onClickLabel = dateLabel) { chooseDate = true },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(date.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)), style = Omb.text.cardTitle, color = c.text, textAlign = TextAlign.Center)
            }
            if (date != today) IconButton(onClick = { select(today) }) {
                Icon(painterResource(R.drawable.ic_calendar_today), stringResource(R.string.gym_week_today), tint = c.text)
            }
            IconButton(onClick = { select(date.plusWeeks(1)) }) {
                Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.gym_week_next), tint = c.text)
            }
        }
        DayStripRow(trainingWeek(date), date, select,
            description = { day ->
                val mark = marks[day]
                listOfNotNull(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)),
                    stringResource(R.string.gym_calendar_planned).takeIf { mark?.planned == true },
                    stringResource(R.string.gym_plan_complete).takeIf { mark?.completed == true }).joinToString(", ")
            },
            dots = { day, on ->
                val mark = marks[day]
                val muted = if (on) c.onPrimary.copy(alpha = .30f) else c.primary.copy(alpha = .15f)
                listOf(
                    if (mark?.planned == true) { if (on) c.sunContainer else c.onSunContainer } else muted,
                    if (mark?.completed == true) { if (on) c.mintContainer else c.onMintContainer } else muted,
                )
            })
    }
    if (chooseDate) PickDateDialog(date, select, { chooseDate = false })
}

/** One shared dialog controller for the day calendar and the schedule deep link. */
internal class TrainingPlanActions(
    val date: LocalDate,
    val select: (LocalDate) -> Unit,
) {
    var choosing by mutableStateOf(false)
    var program by mutableStateOf<club.touchtech.openmemeband.training.GymProgram?>(null)
    var moving by mutableStateOf<club.touchtech.openmemeband.training.GymAppointment?>(null)
    var deleting by mutableStateOf<club.touchtech.openmemeband.training.GymAppointment?>(null)
    var duplicate by mutableStateOf(false)

    fun choose() { choosing = true }
    fun move(appointment: club.touchtech.openmemeband.training.GymAppointment) { moving = appointment }
    fun remove(appointment: club.touchtech.openmemeband.training.GymAppointment) { deleting = appointment }
}

@Composable
internal fun rememberTrainingPlanActions(date: LocalDate, select: (LocalDate) -> Unit): TrainingPlanActions {
    val latestSelect by rememberUpdatedState(select)
    return remember(date) { TrainingPlanActions(date) { latestSelect(it) } }
}

@Composable
internal fun TrainingPlanDialogs(plan: TrainingPlanActions, gym: GymState?, busy: Boolean, manual: ManualTrainingViewModel) {
    val n = nav
    val today = LocalDate.now()
    if (plan.choosing && gym != null) OmbSheet(onDismiss = { plan.choosing = false }) {
        Text(stringResource(R.string.gym_schedule_add), style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (gym.programs.isEmpty()) {
            PillButton(stringResource(R.string.gym_new_program), {
                plan.choosing = false
                n.push(Route.TrainingProgram(null, maxOf(plan.date, today)))
            }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add)
        } else RowGroup {
            gym.programs.sortedBy { it.name.lowercase() }.forEach { program ->
                row { ListRow(program.name, programSummary(program), onClick = { plan.program = program; plan.choosing = false }) }
            }
        }
    }
    plan.program?.let { program ->
        ScheduleProgramSheet(program, maxOf(plan.date, today), busy, { plan.program = null }, gym?.appointments.orEmpty().filter { it.program.id == program.id }.map { it.date }.toSet()) { date, weeks ->
            manual.act(GymAction.Schedule(program.id, date, weeks)) {
                plan.program = null
                plan.select(date)
            }
        }
    }
    plan.moving?.let { appointment ->
        PickDateDialog(maxOf(appointment.date, today), { date ->
            if (gym?.appointments?.any { it.id != appointment.id && it.program.id == appointment.program.id && it.date == date } == true) plan.duplicate = true
            else manual.act(GymAction.MoveAppointment(appointment.id, date)) { plan.select(date) }
        }, { plan.moving = null }, earliest = today)
    }
    if (plan.duplicate) OmbSheet(onDismiss = { plan.duplicate = false }) {
        Text(stringResource(R.string.gym_schedule_duplicate), style = Omb.text.sheetTitle, color = Omb.colors.text)
        PillButton(stringResource(R.string.gym_cancel), { plan.duplicate = false }, Modifier.fillMaxWidth())
    }
    plan.deleting?.let { appointment ->
        OmbSheet(onDismiss = { plan.deleting = null }) {
            Text(stringResource(R.string.gym_remove_appointment_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
            DeleteButton(stringResource(R.string.gym_remove_appointment), { manual.act(GymAction.RemoveAppointment(appointment.id)) { plan.deleting = null } },
                Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
            PillButton(stringResource(R.string.gym_cancel), { plan.deleting = null }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }
}

/** Same title/arrow layout, mirrored corners, 12dp gap and responsive geometry as Today. */
@Composable
internal fun TrainingStartTiles(allowFree: Boolean, busy: Boolean, programCount: Int, free: () -> Unit, programs: () -> Unit) {
    val c = Omb.colors
    val choices = buildList {
        if (allowFree) add(true)
        add(false)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val paired = choices.size == 2 && trainingTileColumns(maxWidth.value, LocalDensity.current.fontScale) == 2
        EqualHeightCards(choices, maxColumns = if (paired) 2 else 1, minWidth = 172.dp, gap = 12.dp) { isFree, modifier ->
            val container = if (isFree) c.mintContainer else c.primaryContainer
            val fg = if (isFree) c.onMintContainer else c.onPrimaryContainer
            val end = paired && !isFree
            val shape = if (!paired) OmbShapes.tile else if (isFree) corners(32.dp, 32.dp, 64.dp, 32.dp) else corners(32.dp, 32.dp, 32.dp, 64.dp)
            val open = if (isFree) free else programs
            val enabled = !busy || !isFree
            val title = stringResource(if (isFree) R.string.gym_start_free else R.string.gym_programs)
            TileCard(container, shape, modifier.alpha(if (enabled) 1f else .55f), end = end, fillHeight = true, verticalArrangement = Arrangement.spacedBy(8.dp), onClick = open, enabled = enabled) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (end) TileChevron(fg)
                    TileTitle(if (isFree) R.drawable.ic_play_arrow else R.drawable.ic_fitness_center, title, fg)
                    if (!end) TileChevron(fg)
                }
                Text(stringResource(if (isFree) R.string.gym_tile_start else if (programCount == 0) R.string.gym_tile_create else R.string.gym_tile_choose),
                    style = Omb.text.figureM, color = fg, textAlign = if (end) TextAlign.End else TextAlign.Start)
            }
        }
    }
}
