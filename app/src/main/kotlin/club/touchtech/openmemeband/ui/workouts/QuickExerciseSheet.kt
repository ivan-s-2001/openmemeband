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
    // All fields belong to the stable dialog, not a lazy-list item's rememberSaveable key.
    var name by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    var manualMeasure by rememberSaveable { mutableStateOf(GymMeasure.LOAD) }
    var reps by rememberSaveable { mutableStateOf("") }
    var mass by rememberSaveable { mutableStateOf("") }
    var seconds by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    val known = selected?.let { id -> state.exercises.firstOrNull { it.id == id } }
    // A selected exercise is the source of truth for units, including recent and user-defined rows.
    val measure = known?.measure ?: manualMeasure
    val previous = known?.let { state.previousActual(it.id) }
    val recent = state.recent()
    val candidates = state.exercises.filterNot { it.id in excludedIds }.map { ex -> ex to gymName(ex) }.mapNotNull { (ex, label) ->
        gymSearchScore(name, ex.id, label)?.let { score -> Triple(ex, label, score) }
    }.sortedWith(compareByDescending<Triple<GymExercise, String, Int>> { it.third }
        .thenBy { recent.indexOf(it.first.id).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }.thenBy { it.second })
        .take(if (name.isBlank()) 6 else 5)
    fun setInputs(value: GymValue?) {
        reps = value?.reps?.toString().orEmpty()
        mass = value?.grams?.let(::kg).orEmpty()
        seconds = value?.seconds?.toString().orEmpty()
    }
    val weight = remember(mass) { runCatching { BigDecimal(mass.replace(',', '.')).movePointRight(3).intValueExact() }.getOrNull() }
    val pending = when (measure) {
        GymMeasure.LOAD, GymMeasure.ASSISTANCE -> GymValue(reps.toIntOrNull(), weight)
        GymMeasure.REPS -> GymValue(reps.toIntOrNull())
        GymMeasure.DURATION -> GymValue(seconds = seconds.toIntOrNull())
    }
    val allowed = name.isNotBlank() && pending.validFor(known ?: CustomGymExercise.create("draft", GymMuscle.UNKNOWN, measure, "draft"))
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            if (!focusedOnce) { delay(120); focusedOnce = true; focus.requestFocus(); keyboard?.show() }
        }
        ActionPage(stringResource(R.string.gym_add_exercises), onDismiss, footer = {
            PillButton(stringResource(R.string.gym_add_selected), {
                val item = known ?: CustomGymExercise.create(name.trim(), GymMuscle.UNKNOWN, measure)
                keyboard?.hide()
                onAdd(item, known == null, pending)
            }, Modifier.fillMaxWidth(), large = true, enabled = !busy && allowed)
        }) {
            item(key = "manual-name") {
                FilledField(stringResource(R.string.gym_exercise_free_name), name, {
                    name = it.take(100).filterNot(Char::isISOControl)
                    if (selectedName != null && name != selectedName) { selected = null; selectedName = null }
                }, focusUnderlineOnly = true, fieldModifier = Modifier.focusRequester(focus), imeAction = ImeAction.Next)
            }
            item(key = "manual-measurement") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.gym_measure_title))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GymMeasure.entries.forEach { option ->
                            PillButton(gymMeasureLabel(option), {
                                if (option != measure) {
                                    manualMeasure = option
                                    selected = null; selectedName = null
                                    setInputs(null)
                                }
                            }, style = if (option == measure) PillStyle.FILLED else PillStyle.TONAL)
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else 2
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
                            if (measure == GymMeasure.DURATION) NumberField(stringResource(R.string.gym_seconds), seconds, { seconds = it }, Modifier.fillMaxWidth(), !busy)
                            else {
                                if (measure != GymMeasure.REPS) NumberField(stringResource(if (measure == GymMeasure.ASSISTANCE) R.string.gym_assistance else R.string.gym_mass),
                                    mass, { mass = it }, Modifier.weight(1f), !busy, decimal = true, imeAction = ImeAction.Next)
                                NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.weight(1f), !busy)
                            }
                        }
                    }
                    if (previous != null) {
                        Text(stringResource(R.string.gym_previous_value, valueLabel(previous)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                        PillButton(stringResource(R.string.gym_use_previous), { setInputs(previous) }, style = PillStyle.TONAL)
                    }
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
                                selected = exercise.id; selectedName = label; name = label; manualMeasure = exercise.measure
                                setInputs(state.previousActual(exercise.id))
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
