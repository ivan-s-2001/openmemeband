package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.CustomGymExercise
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymCatalog
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.training.exerciseMuscles
import club.touchtech.openmemeband.ui.alerts.SearchField
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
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

@Composable
internal fun gymMuscleLabel(muscle: GymMuscle): String = stringResource(when (muscle) {
    GymMuscle.LEGS -> R.string.gym_muscle_legs
    GymMuscle.BACK -> R.string.gym_muscle_back
    GymMuscle.CHEST -> R.string.gym_muscle_chest
    GymMuscle.SHOULDERS -> R.string.gym_muscle_shoulders
    GymMuscle.ARMS -> R.string.gym_muscle_arms
    GymMuscle.CORE -> R.string.gym_muscle_core
    GymMuscle.CARDIO -> R.string.gym_muscle_cardio
})

@Composable
internal fun gymMeasureLabel(measure: GymMeasure): String = stringResource(when (measure) {
    GymMeasure.LOAD -> R.string.gym_measure_load
    GymMeasure.REPS -> R.string.gym_reps
    GymMeasure.ASSISTANCE -> R.string.gym_measure_assist
    GymMeasure.DURATION -> R.string.gym_measure_time
})

@Composable
internal fun muscleSubtitle(exercise: GymExercise): String =
    exerciseMuscles(exercise.id)?.primary?.sortedBy { it.ordinal }?.map { stringResource(muscleLabel(it)) }
        ?.joinToString(" · ") ?: gymMuscleLabel(exercise.muscle)

@Composable
internal fun ExerciseGroupFilter(group: GymMuscle?, specific: TrainingMuscle?, choose: (GymMuscle?, TrainingMuscle?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    RowGroup {
        row {
            NavRow(stringResource(R.string.gym_filter_muscles),
                specific?.let { stringResource(muscleLabel(it)) } ?: group?.let { gymMuscleLabel(it) }
                    ?: stringResource(R.string.gym_filter_all),
                icon = R.drawable.ic_tune) { open = true }
        }
    }
    if (open) OmbSheet(onDismiss = { open = false }) {
        Text(stringResource(R.string.gym_filter_muscles), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            row { ListRow(stringResource(R.string.gym_filter_all), onClick = { choose(null, null); open = false }) }
            GymMuscle.entries.forEach { option ->
                row {
                    ListRow(gymMuscleLabel(option), onClick = { choose(option, null); open = false }, trailing = {
                        if (group == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                    })
                }
            }
        }
        SectionTitle(stringResource(R.string.gym_muscles_detail))
        RowGroup {
            TrainingMuscle.entries.forEach { option ->
                row {
                    ListRow(stringResource(muscleLabel(option)), onClick = { choose(null, option); open = false }, trailing = {
                        if (specific == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                    })
                }
            }
        }
    }
}

/** Reuse same search, group filters and labels in the library and exercise picker. */
internal fun filteredExercise(exercise: GymExercise, group: GymMuscle?, specific: TrainingMuscle?): Boolean =
    (group == null || group == exercise.muscle) && (specific == null || exerciseMuscles(exercise.id)?.let {
        specific in it.primary || specific in it.secondary
    } == true)

@Composable
fun TrainingExercisesScreen(manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<GymMuscle?>(null) }
    var specific by rememberSaveable { mutableStateOf<TrainingMuscle?>(null) }
    var create by rememberSaveable { mutableStateOf(false) }
    val entries = (state?.exercises ?: GymCatalog.exercises).map { it to gymName(it.id) }.filter { (exercise, name) ->
        filteredExercise(exercise, group, specific) && name.contains(query.trim(), ignoreCase = true)
    }
    val recent = state?.recent().orEmpty()
    val recentEntries = entries.filter { it.first.id in recent }.sortedBy { recent.indexOf(it.first.id) }
    PushedScreen(stringResource(R.string.gym_catalog_title), onBack = { n.back() }) {
        item { SearchField(query, { query = it }, placeholder = stringResource(R.string.gym_search)) }
        item { ExerciseGroupFilter(group, specific) { g, m -> group = g; specific = m } }
        item {
            PillButton(stringResource(R.string.gym_new_exercise), { create = true }, Modifier.fillMaxWidth(),
                icon = R.drawable.ic_add, style = PillStyle.TONAL, enabled = state != null && !busy)
        }
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (entries.isEmpty()) item {
            Text(stringResource(R.string.gym_catalog_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        } else {
            if (query.isBlank() && group == null && specific == null && recentEntries.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.gym_recent))
                    RowGroup {
                        recentEntries.forEach { (exercise, name) ->
                            row { NavRow(name, muscleSubtitle(exercise)) { n.push(Route.TrainingExercise(exercise.id)) } }
                        }
                    }
                }
            }
            entries.groupBy { it.first.muscle }.toSortedMap().forEach { (muscle, matches) ->
                item(key = "group:${muscle.name}") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(gymMuscleLabel(muscle))
                        RowGroup {
                            matches.sortedBy { it.second }.forEach { (exercise, name) ->
                                row { NavRow(name, muscleSubtitle(exercise)) { n.push(Route.TrainingExercise(exercise.id)) } }
                            }
                        }
                    }
                }
            }
        }
    }
    if (create) CreateExerciseSheet(busy, onDismiss = { create = false }) {
        manual.act(GymAction.SaveExercise(it))
        create = false
    }
}

@Composable
internal fun CreateExerciseSheet(busy: Boolean, onDismiss: () -> Unit, save: (GymExercise) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var muscle by remember { mutableStateOf<GymMuscle?>(null) }
    var measure by remember { mutableStateOf<GymMeasure?>(null) }
    OmbSheet(onDismiss = onDismiss) {
        Text(stringResource(R.string.gym_new_exercise), style = Omb.text.sheetTitle, color = Omb.colors.text)
        FilledField(stringResource(R.string.gym_exercise_name), name, { name = it.take(100) }, focusUnderlineOnly = true)
        SectionTitle(stringResource(R.string.gym_filter_muscles))
        RowGroup {
            GymMuscle.entries.forEach { option ->
                row {
                    ListRow(gymMuscleLabel(option), onClick = { muscle = option }, trailing = {
                        if (muscle == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                    })
                }
            }
        }
        SectionTitle(stringResource(R.string.gym_measure_title))
        RowGroup {
            GymMeasure.entries.forEach { option ->
                row {
                    ListRow(gymMeasureLabel(option), onClick = { measure = option }, trailing = {
                        if (measure == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                    })
                }
            }
        }
        PillButton(stringResource(R.string.gym_save), {
            val g = muscle ?: return@PillButton
            val m = measure ?: return@PillButton
            save(CustomGymExercise.create(name, g, m))
        }, Modifier.fillMaxWidth(), large = true, enabled = !busy && name.isNotBlank() && name.none(Char::isISOControl) && muscle != null && measure != null)
    }
}

/** Catalog details first, actual recorded history second. Historical custom names remain resolvable. */
@Composable
fun TrainingExerciseScreen(exerciseId: String, manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    val exercise = runCatching { GymCatalog.get(exerciseId) }.getOrNull()
    val title = if (exercise != null) gymName(exerciseId) else stringResource(R.string.gym_catalog_title)
    val sessions = state?.history.orEmpty().filter { session -> session.entries.any { it.slot.exerciseId == exerciseId } }
        .sortedByDescending { it.startMillis }
    var remove by remember { mutableStateOf(false) }
    PushedScreen(title, onBack = { n.back() }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (exercise != null) item {
            val attribution = exerciseMuscles(exercise.id)
            RowGroup {
                row { ListRow(stringResource(R.string.gym_filter_muscles), gymMuscleLabel(exercise.muscle)) }
                if (attribution != null) {
                    row { ListRow(stringResource(R.string.gym_primary_muscles), attribution.primary.map { stringResource(muscleLabel(it)) }.joinToString(" · ")) }
                    if (attribution.secondary.isNotEmpty()) row {
                        ListRow(stringResource(R.string.gym_secondary_muscles), attribution.secondary.map { stringResource(muscleLabel(it)) }.joinToString(" · "))
                    }
                }
                row { ListRow(stringResource(R.string.gym_measure_title), gymMeasureLabel(exercise.measure)) }
            }
        }
        item { SectionTitle(stringResource(R.string.gym_history_title)) }
        if (state != null && sessions.isEmpty()) item {
            Text(stringResource(R.string.gym_exercise_history_empty), style = Omb.text.body, color = Omb.colors.textSecondary)
        }
        sessions.forEach { session ->
            item(key = session.id) {
                RowGroup {
                    row { ListRow(dayName(session.startMillis / 1000), session.programName) }
                    session.entries.filter { it.slot.exerciseId == exerciseId }.forEach { entry ->
                        row { ListRow(stringResource(R.string.gym_set_value, entry.slot.round, valueLabel(entry.value))) }
                    }
                }
            }
        }
        if (state?.customExercises?.any { it.id == exerciseId } == true) item {
            DeleteButton(stringResource(R.string.gym_remove_exercise), { remove = true }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
    if (remove) OmbSheet(onDismiss = { remove = false }) {
        Text(stringResource(R.string.gym_remove_exercise_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_remove_exercise), { manual.act(GymAction.RemoveExercise(exerciseId)); remove = false; n.back() },
            Modifier.fillMaxWidth(), enabled = !busy, confirmed = true)
        PillButton(stringResource(R.string.gym_cancel), { remove = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
}
