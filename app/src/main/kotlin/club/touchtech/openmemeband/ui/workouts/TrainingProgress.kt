package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymCatalog
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymMetric
import club.touchtech.openmemeband.training.GymProgram
import club.touchtech.openmemeband.training.GymSearchIndex
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.exerciseMetric
import club.touchtech.openmemeband.training.gymTotals
import club.touchtech.openmemeband.training.metricsFor
import club.touchtech.openmemeband.training.repeatBlocks
import club.touchtech.openmemeband.training.sameMovement
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.Bar
import club.touchtech.openmemeband.ui.today.Bars
import club.touchtech.openmemeband.ui.today.DetailCard
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun metricLabel(metric: GymMetric) = stringResource(when (metric) {
    GymMetric.MAX_LOAD -> R.string.gym_metric_max_load
    GymMetric.VOLUME -> R.string.gym_metric_volume
    GymMetric.MEAN_LOAD -> R.string.gym_metric_average
    GymMetric.ESTIMATED_ONE_RM -> R.string.gym_metric_one_rm
    GymMetric.REPS -> R.string.gym_reps
    GymMetric.MIN_ASSISTANCE -> R.string.gym_metric_assistance
    GymMetric.DURATION -> R.string.gym_measure_time
    GymMetric.DISTANCE -> R.string.gym_measure_distance
    GymMetric.AVERAGE_PACE -> R.string.gym_metric_pace
})

private fun number(value: Double): String = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

@Composable
private fun metricValue(metric: GymMetric, value: Double): String = when (metric) {
    GymMetric.REPS -> stringResource(R.string.gym_reps_value, value.toLong())
    GymMetric.DURATION -> stringResource(R.string.gym_metric_minutes, number(value / 60.0))
    GymMetric.DISTANCE -> stringResource(R.string.gym_distance_value, value.toLong())
    GymMetric.AVERAGE_PACE -> stringResource(R.string.gym_pace_value, (if (value < 0) "−" else "") + gymClock(kotlin.math.abs(value).toLong()))
    else -> stringResource(R.string.gym_metric_kg, number(value))
}

private fun shortDate(timestamp: Long): String = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM.yy"))

/** Actual sessions are ordinal bars, not a fictional daily timeline: tooltip carries the exact date. */
@Composable
internal fun TrainingExerciseProgress(exercise: GymExercise, history: List<GymSession>) {
    val c = Omb.colors
    val metrics = remember(exercise, history) {
        (metricsFor(exercise) + history.flatMap { it.entries }.filter { it.sameMovement(exercise) }.flatMap { metricsFor(it.exercise()) }).distinct()
    }
    val all = remember(exercise, history) { metrics.associateWith { exerciseMetric(exercise, history, it) } }
    val hasAny = all.values.any { it.isNotEmpty() }
    if (!hasAny) {
        DetailCard { Text(stringResource(R.string.gym_exercise_history_empty), style = Omb.text.rowSub, color = c.textSecondary) }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        metrics.forEach { metric ->
            val series = all.getValue(metric)
            if (series.isNotEmpty()) DetailCard {
                Text(metricLabel(metric), style = Omb.text.cardTitle, color = c.text)
                val latest = series.last()
                val best = if (metric == GymMetric.MIN_ASSISTANCE || metric == GymMetric.AVERAGE_PACE) series.minBy { it.value } else series.maxBy { it.value }
                Text(metricValue(metric, latest.value), style = Omb.text.figureL, color = c.text)
                EqualHeightCards(listOf(stringResource(R.string.gym_metric_best) to metricValue(metric, best.value),
                    stringResource(R.string.gym_metric_samples) to series.size.toString()), maxColumns = 2, minWidth = 128.dp) { (label, value), modifier ->
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(value, style = Omb.text.rowTitle, color = c.text)
                        Text(label, style = Omb.text.meta, color = c.textSecondary)
                    }
                }
                val points = series.takeLast(12)
                val top = points.maxOf { it.value }.coerceAtLeast(1.0)
                val description = stringResource(R.string.gym_metric_sessions, points.size)
                Text(description, style = Omb.text.meta, color = c.textSecondary)
                Bars(points.map { Bar((it.value / top).toFloat().coerceIn(0f, 1f), c.primary) }, 100.dp, description,
                    gap = 4.dp, radius = 4.dp, tip = { i -> "${shortDate(points[i].timestamp)} · ${metricValue(metric, points[i].value)}" })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(shortDate(points.first().timestamp), style = Omb.text.meta, color = c.textSecondary)
                    if (points.size > 1) Text(shortDate(points.last().timestamp), style = Omb.text.meta, color = c.textSecondary)
                }
                if (series.size > 1) {
                    val previous = series[series.lastIndex - 1].value
                    val delta = latest.value - previous
                    val prefix = if (delta > 0) "+" else ""
                    Text(stringResource(R.string.gym_metric_delta, prefix + metricValue(metric, delta)), style = Omb.text.rowSub, color = c.textSecondary)
                }
                if (metric == GymMetric.ESTIMATED_ONE_RM) Text(stringResource(R.string.gym_metric_one_rm_note), style = Omb.text.meta, color = c.textSecondary)
            }
        }
    }
}

@Composable
internal fun TrainingSessionSummary(session: GymSession) {
    val totals = remember(session.entries) { gymTotals(session.entries) }
    val c = Omb.colors
    DetailCard {
        Text(session.programName ?: stringResource(R.string.gym_history_item), style = Omb.text.cardTitle, color = c.text)
        Text(dayName(session.startMillis / 1000), style = Omb.text.rowSub, color = c.textSecondary)
        Text(gymClock(session.durationSeconds), style = Omb.text.figureXL, color = c.text)
        WorkoutMetrics(session.entries, listOf(stringResource(R.string.gym_blocks_title) to totals.exercises.toString()))
    }
}

@Composable
fun TrainingSessionScreen(sessionId: String, manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val startWorkout = rememberWorkoutStart(manual)
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    val session = state?.history?.firstOrNull { it.id == sessionId }
    var saveProgram by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by rememberSaveable(sessionId) { mutableStateOf(false) }
    var normalizing by remember { mutableStateOf<club.touchtech.openmemeband.training.GymExercise?>(null) }
    val unresolved = state?.customExercises.orEmpty().filter { ex ->
        ex.muscle == club.touchtech.openmemeband.training.GymMuscle.UNKNOWN &&
            !ex.reviewed &&
            !ex.archived &&
            session?.entries?.any { entry -> entry.slot.exerciseId == ex.id } == true
    }
    val catalogLabels = rememberGymLabels(GymCatalog.exercises)
    var proposed by remember(unresolved, catalogLabels, state?.exerciseAliases) { mutableStateOf<Map<String, Pair<GymExercise, String>>>(emptyMap()) }
    var reviewingBatch by rememberSaveable(sessionId) { mutableStateOf(false) }
    LaunchedEffect(unresolved, catalogLabels, state?.exerciseAliases) {
        if (unresolved.isNotEmpty()) proposed = withContext(Dispatchers.Default) {
            val indices = catalogLabels.groupBy { it.first.measure }.mapValues { GymSearchIndex(it.value, state?.exerciseAliases.orEmpty()) }
            unresolved.mapNotNull { exercise ->
                indices[exercise.measure]?.reviewSuggestion(exercise.customName.orEmpty())?.let { exercise.id to it }
            }.toMap()
        }
    }
    val batch = unresolved.mapNotNull { exercise -> proposed[exercise.id]?.let { exercise to it } }
    val programBlocks = remember(session) { session?.let { repeatBlocks(it) { UUID.randomUUID().toString() } }.orEmpty() }
    PushedScreen(stringResource(R.string.gym_history_item), onBack = { n.back() }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (session != null) {
            item { TrainingSessionSummary(session) }
            item { TrainingLocationRow(session.id, busy) }
            if (unresolved.isNotEmpty()) item {
                DetailCard {
                    Text(stringResource(R.string.gym_review_title), style = Omb.text.cardTitle, color = Omb.colors.text)
                    if (batch.isNotEmpty()) PillButton(stringResource(R.string.gym_review_batch, batch.size), { reviewingBatch = true },
                        Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
                    RowGroup {
                        unresolved.forEach { exercise ->
                            row {
                                val suggestion = proposed[exercise.id]?.second
                                NavRow(gymName(exercise),
                                    if (suggestion == null) stringResource(R.string.gym_review_unresolved) else stringResource(R.string.gym_review_suggestion, suggestion),
                                    icon = R.drawable.ic_edit) { normalizing = exercise }
                            }
                        }
                    }
                }
            }
            item { PillButton(stringResource(R.string.gym_edit_history), { editing = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, icon = R.drawable.ic_edit, enabled = !busy) }
            item { SectionTitle(stringResource(R.string.gym_blocks_title)) }
            session.blocks.forEachIndexed { index, block ->
                if (session.entries.any { it.slot.blockId == block.id }) item(key = block.id) {
                    TrainingGroupVisual(block, session.blocks.take(index).sumOf { it.exerciseIds.size } + 1,
                        rowsFor = { id -> actualVisualRows(block, id, session.entries) }, hideEmpty = true,
                        open = { id -> n.push(Route.TrainingExercise(id)) })
                }
            }
            item { MuscleSummaryCard(session.entries) }
            if (state?.draft == null) item {
                PillButton(stringResource(R.string.gym_repeat_session), {
                    startWorkout(GymAction.RepeatSession(session.id)) { n.push(Route.ManualWorkout) }
                }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
            }
            if (programBlocks.size in 1..50) item {
                PillButton(stringResource(R.string.gym_save_as_program), { saveProgram = true }, Modifier.fillMaxWidth(),
                    style = PillStyle.TONAL, enabled = !busy)
            }
            item { DeleteButton(stringResource(R.string.gym_remove_session), { deleting = true }, Modifier.fillMaxWidth(), enabled = !busy) }
        } else if (state != null && !busy && !failed) item {
            DetailCard { Text(stringResource(R.string.gym_session_missing), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
        }
    }
    if (deleting && session != null) OmbSheet(onDismiss = { if (!busy) deleting = false }) {
        Text(stringResource(R.string.gym_remove_session_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(session.programName ?: stringResource(R.string.gym_history_item), style = Omb.text.rowTitle, color = Omb.colors.text)
        val startTime = Instant.ofEpochMilli(session.startMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
        Text(dayName(session.startMillis / 1000) + ", " + startTime + " · " + gymClock(session.durationSeconds), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        Text(stringResource(R.string.gym_remove_session_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
        if (state?.reopensAppointmentOnRemove(session.id) == true) Text(stringResource(R.string.gym_remove_session_appointment_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (failed) Text(stringResource(R.string.gym_save_failed), style = Omb.text.rowSub, color = Omb.colors.error)
        DeleteButton(stringResource(R.string.gym_remove_session), {
            manual.act(GymAction.RemoveSession(session.id)) { deleting = false; n.back() }
        }, Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { deleting = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    }
    if (editing && session != null && state != null) TrainingHistoryEdit(session, requireNotNull(state), busy, onDismiss = { editing = false }) { edited ->
        manual.act(GymAction.SaveSession(edited)) { editing = false }
    }
    if (reviewingBatch && batch.isNotEmpty()) OmbSheet(onDismiss = { if (!busy) reviewingBatch = false }) {
        Text(stringResource(R.string.gym_review_batch, batch.size), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            batch.forEach { (original, match) ->
                row { club.touchtech.openmemeband.ui.components.ListRow(gymName(original), match.second) }
            }
        }
        PillButton(stringResource(R.string.gym_review_confirm_batch), {
            val changes = batch.map { (original, match) -> matchedExercise(original, match.first, match.second) }
            manual.act(GymAction.NormalizeExercises(changes)) { reviewingBatch = false }
        }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
    }
    normalizing?.let { exercise ->
        if (state != null) NormalizeExerciseSheet(exercise, requireNotNull(state), busy, close = { normalizing = null }) { updated ->
            manual.act(GymAction.NormalizeExercise(updated)) { normalizing = null }
        }
    }
    if (saveProgram && session != null) SaveRepeatedProgram(session, state, programBlocks, busy, onDismiss = { saveProgram = false }) {
        manual.act(GymAction.SaveProgram(it)) { saveProgram = false; n.push(Route.TrainingProgram(it.id)) }
    }
}

@Composable
private fun SaveRepeatedProgram(session: GymSession, state: GymState?, blocks: List<club.touchtech.openmemeband.training.GymBlock>, busy: Boolean,
    onDismiss: () -> Unit, save: (GymProgram) -> Unit) {
    var name by rememberSaveable { mutableStateOf(session.programName.orEmpty()) }
    val id = rememberSaveable { UUID.randomUUID().toString() }
    val duplicate = state?.programs?.any { it.name.equals(name.trim(), ignoreCase = true) } == true
    OmbSheet(onDismiss = onDismiss) {
        Text(stringResource(R.string.gym_save_as_program), style = Omb.text.sheetTitle, color = Omb.colors.text)
        FilledField(stringResource(R.string.gym_program_name), name, { name = it.take(100) }, focusUnderlineOnly = true)
        if (duplicate) Text(stringResource(R.string.gym_program_name_exists), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        PillButton(stringResource(R.string.gym_save), {
            save(GymProgram(id, name.trim(), blocks))
        }, Modifier.fillMaxWidth(), large = true, enabled = !busy && name.isNotBlank() && !duplicate)
    }
}
