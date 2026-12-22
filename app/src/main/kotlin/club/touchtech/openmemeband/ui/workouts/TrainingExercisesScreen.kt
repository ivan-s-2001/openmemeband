package club.touchtech.openmemeband.ui.workouts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymCatalog
import club.touchtech.openmemeband.ui.alerts.SearchField
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** Local catalog, not a fictional cloud exercise database. */
@Composable
fun TrainingExercisesScreen(manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val entries = GymCatalog.exercises.map { it to gymName(it.id) }.filter { (_, name) ->
        name.contains(query.trim(), ignoreCase = true)
    }
    val recent = state?.recent().orEmpty()
    val ordered = entries.sortedWith(compareBy<Pair<club.touchtech.openmemeband.training.GymExercise, String>> {
        recent.indexOf(it.first.id).let { rank -> if (rank < 0) Int.MAX_VALUE else rank }
    }.thenBy { it.second })
    PushedScreen(stringResource(R.string.gym_catalog_title), onBack = { n.back() }) {
        item { SearchField(query, { query = it }, placeholder = stringResource(R.string.gym_search)) }
        if (ordered.isEmpty()) item {
            Text(stringResource(R.string.gym_catalog_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        } else item {
            RowGroup {
                ordered.forEach { (exercise, name) ->
                    row {
                        NavRow(name) { n.push(Route.TrainingExercise(exercise.id)) }
                    }
                }
            }
        }
    }
}

/** Actual recorded history for one movement. Each date and set remains intact. */
@Composable
fun TrainingExerciseScreen(exerciseId: String, manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val valid = GymCatalog.exercises.any { it.id == exerciseId }
    val title = if (valid) gymName(exerciseId) else stringResource(R.string.gym_catalog_title)
    val sessions = state?.history.orEmpty().filter { session -> session.entries.any { it.slot.exerciseId == exerciseId } }
        .sortedByDescending { it.startMillis }
    PushedScreen(title, onBack = { n.back() }) {
        item { SectionTitle(stringResource(R.string.gym_history_title)) }
        if (state != null && sessions.isEmpty()) item {
            Text(stringResource(R.string.gym_exercise_history_empty), style = Omb.text.body, color = Omb.colors.textSecondary)
        }
        sessions.forEach { session ->
            item(key = session.id) {
                RowGroup {
                    row { ListRow(dayName(session.startMillis / 1000)) }
                    session.entries.filter { it.slot.exerciseId == exerciseId }.forEach { entry ->
                        row { ListRow(stringResource(R.string.gym_set_value, entry.slot.round, valueLabel(entry.value))) }
                    }
                }
            }
        }
    }
}
