package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.CustomGymExercise
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.gymSearchScore
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.math.BigDecimal
import kotlinx.coroutines.delay

/** Name is always editable. The catalog is only an optional shortcut, never a gate. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickExerciseSheet(state: GymState, busy: Boolean, onDismiss: () -> Unit,
    excludedIds: Set<String> = emptySet(), onAdd: (GymExercise, Boolean, GymValue) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var measure by rememberSaveable { mutableStateOf(GymMeasure.LOAD) }
    var initial by remember { mutableStateOf(GymValue.default(CustomGymExercise.create("draft", GymMuscle.UNKNOWN, measure, "draft"))) }
    var editingToken by remember { mutableStateOf(0) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val known = selected?.let { id -> state.exercises.firstOrNull { it.id == id } }
    val recent = state.recent()
    val candidates = state.exercises.filterNot { it.id in excludedIds }.map { ex -> ex to gymName(ex) }.mapNotNull { (ex, label) ->
        gymSearchScore(name, ex.id, label)?.let { score -> Triple(ex, label, score) }
    }.sortedWith(compareByDescending<Triple<GymExercise, String, Int>> { it.third }
        .thenBy { recent.indexOf(it.first.id).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }.thenBy { it.second })
        .take(if (name.isBlank()) 6 else 5)
    var pending by remember { mutableStateOf(initial) }
    val allowed = name.isNotBlank() && pending.validFor(CustomGymExercise.create("draft", GymMuscle.UNKNOWN, measure, "draft"))
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ActionPage(stringResource(R.string.gym_add_exercises), onDismiss, footer = {
            PillButton(stringResource(R.string.gym_add_selected), {
                val item = known ?: CustomGymExercise.create(name.trim(), GymMuscle.UNKNOWN, measure)
                keyboard?.hide()
                onAdd(item, known == null, pending)
            }, Modifier.fillMaxWidth(), large = true, enabled = !busy && allowed)
        }) {
            item {
                FilledField(stringResource(R.string.gym_exercise_free_name), name, {
                    name = it.take(100).filterNot(Char::isISOControl)
                    if (known != null) selected = null
                }, focusUnderlineOnly = true, fieldModifier = Modifier.focusRequester(focus), imeAction = ImeAction.Next)
                LaunchedEffect(Unit) { delay(120); focus.requestFocus(); keyboard?.show() }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.gym_measure_title))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GymMeasure.entries.forEach { option ->
                            PillButton(gymMeasureLabel(option), {
                                if (option != measure) {
                                    measure = option
                                    selected = null
                                    initial = GymValue.default(CustomGymExercise.create("draft", GymMuscle.UNKNOWN, option, "draft"))
                                    pending = initial
                                    editingToken += 1
                                }
                            }, style = if (option == measure) PillStyle.FILLED else PillStyle.TONAL)
                        }
                    }
                    androidx.compose.runtime.key(editingToken) {
                        FastValueFields(measure, initial, !busy) { pending = it }
                    }
                    if (known != null) Text(stringResource(R.string.gym_previous_value, valueLabel(state.previous(known.id))),
                        style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                }
            }
            if (known == null && candidates.isNotEmpty()) item {
                SectionTitle(stringResource(if (name.isBlank()) R.string.gym_recent_exercises else R.string.gym_optional_matches))
            }
            if (known == null && candidates.isNotEmpty()) item {
                RowGroup {
                    candidates.forEach { (exercise, label, _) ->
                        row {
                            ListRow(label, muscleSubtitle(exercise), onClick = {
                                selected = exercise.id; name = label; measure = exercise.measure
                                initial = state.previous(exercise.id); pending = initial; editingToken++
                                keyboard?.hide()
                            }, leading = {
                                if (GymExerciseArtwork.hasPreview(exercise.id)) GymExercisePreview(exercise.id, Modifier.size(48.dp))
                            })
                        }
                    }
                }
            }
        }
    }
}

/** Compact typed entry shared by free, planned and historical sets. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FastValueFields(measure: GymMeasure, initial: GymValue, enabled: Boolean, onValue: (GymValue) -> Unit) {
    var reps by rememberSaveable { mutableStateOf(initial.reps?.toString().orEmpty()) }
    var mass by rememberSaveable { mutableStateOf(initial.grams?.let(::kg).orEmpty()) }
    var seconds by rememberSaveable { mutableStateOf(initial.seconds?.toString().orEmpty()) }
    val weight = remember(mass) { runCatching { BigDecimal(mass.replace(',', '.')).movePointRight(3).intValueExact() }.getOrNull() }
    val value = when (measure) {
        GymMeasure.LOAD, GymMeasure.ASSISTANCE -> GymValue(reps.toIntOrNull(), weight)
        GymMeasure.REPS -> GymValue(reps.toIntOrNull())
        GymMeasure.DURATION -> GymValue(seconds = seconds.toIntOrNull())
    }
    LaunchedEffect(value) { onValue(value) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else 2
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
            if (measure == GymMeasure.DURATION) NumberField(stringResource(R.string.gym_seconds), seconds, { seconds = it }, Modifier.fillMaxWidth(), enabled)
            else {
                if (measure != GymMeasure.REPS) NumberField(stringResource(if (measure == GymMeasure.ASSISTANCE) R.string.gym_assistance else R.string.gym_mass),
                    mass, { mass = it }, Modifier.weight(1f), enabled, decimal = true, imeAction = ImeAction.Next)
                NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.weight(1f), enabled)
            }
        }
    }
}
