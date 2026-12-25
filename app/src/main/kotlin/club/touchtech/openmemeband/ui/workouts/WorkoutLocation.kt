package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.correctTrainingLocation
import club.touchtech.openmemeband.health.trainingLocation
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import kotlinx.coroutines.launch

/** Every new manual session asks once, regardless of how it was launched. Resumes never ask. */
@Composable
internal fun rememberWorkoutStart(manual: ManualTrainingViewModel): (GymAction, () -> Unit) -> Unit {
    var pending by remember { mutableStateOf<Pair<GymAction, () -> Unit>?>(null) }
    val current = pending
    if (current != null) OmbSheet({ pending = null }) {
        Text(stringResource(R.string.membership_where_workout), style = Omb.text.sheetTitle)
        PillButton(stringResource(R.string.membership_in_gym), {
            pending = null
            manual.start(current.first, true, current.second)
        }, Modifier.fillMaxWidth(), large = true)
        PillButton(stringResource(R.string.membership_outside_gym), {
            pending = null
            manual.start(current.first, false, current.second)
        }, Modifier.fillMaxWidth(), large = true, style = PillStyle.TONAL)
    }
    return { action, done -> pending = action to done }
}

/** Correct a mistaken place without rewriting the exercise history. */
@Composable
internal fun TrainingLocationRow(sessionId: String, busy: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember(context) { club.touchtech.openmemeband.health.HealthStore.get(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var open by remember(sessionId) { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val location by androidx.compose.runtime.produceState<Boolean?>(null, store, sessionId) {
        store.changes.collect {
            value = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.trainingLocation(sessionId) } } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { null }
        }
    }
    club.touchtech.openmemeband.ui.components.RowGroup {
        row {
            club.touchtech.openmemeband.ui.components.NavRow(stringResource(R.string.membership_workout_place),
                stringResource(when (location) { true -> R.string.membership_in_gym; false -> R.string.membership_outside_gym; null -> R.string.membership_place_unknown }),
                icon = R.drawable.ic_edit, enabled = !busy && !writing) { error = false; open = true }
        }
    }
    fun correct(inGym: Boolean) {
        if (writing) return
        writing = true
        error = false
        scope.launch {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.correctTrainingLocation(sessionId, inGym) }
                open = false
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { error = true } finally { writing = false }
        }
    }
    if (open) OmbSheet({ if (!writing) open = false }) {
        Text(stringResource(R.string.membership_where_workout), style = Omb.text.sheetTitle)
        PillButton(stringResource(R.string.membership_in_gym), { correct(true) }, Modifier.fillMaxWidth(), enabled = !writing)
        PillButton(stringResource(R.string.membership_outside_gym), { correct(false) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !writing)
        if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub)
    }
}
