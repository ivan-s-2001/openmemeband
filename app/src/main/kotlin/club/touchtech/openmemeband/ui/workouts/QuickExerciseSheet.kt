package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import club.touchtech.openmemeband.training.GymExactNameIndex
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.math.BigDecimal
import kotlinx.coroutines.delay

/** Name is always editable. The catalog is only an optional shortcut, never a gate. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickExerciseSheet(state: GymState, busy: Boolean, onDismiss: () -> Unit,
    excludedIds: Set<String> = emptySet(), allowEmptyTarget: Boolean = false, onAdd: (GymExercise, Boolean, GymValue?) -> Unit) {
    // All fields belong to the stable dialog, not a lazy-list item's rememberSaveable key.
    var name by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    var manualMeasure by rememberSaveable { mutableStateOf(GymMeasure.LOAD) }
    var measureExplicit by rememberSaveable { mutableStateOf(false) }
    var reps by rememberSaveable { mutableStateOf("") }
    var mass by rememberSaveable { mutableStateOf("") }
    var seconds by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val targetFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var focusTarget by remember { mutableStateOf(false) }
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    val catalog = remember(state.customExercises, excludedIds) { state.exercises.filterNot { it.id in excludedIds } }
    val known = remember(selected, catalog) { selected?.let { id -> catalog.firstOrNull { it.id == id } } }
    // A selected exercise is the source of truth for units, including recent and user-defined rows.
    val measure = known?.measure ?: manualMeasure
    val previous = remember(state, known) { known?.let { state.previousActual(it.id) } }
    val recent = remember(state) { state.recent() }
    val labels = rememberGymLabels(catalog)
    val exactIndex = remember(labels, state.exerciseAliases) { GymExactNameIndex(labels, state.exerciseAliases) }
    val matches = rememberGymMatches(labels, name, recent, if (name.isBlank()) 6 else 5, aliases = state.exerciseAliases)
    val candidates = matches.orEmpty()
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
    val validationExercise = remember(known, measure) { known ?: CustomGymExercise.create("draft", GymMuscle.UNKNOWN, measure, "draft") }
    val valid = pending.validFor(validationExercise)
    val emptyTarget = reps.isBlank() && mass.isBlank() && seconds.isBlank()
    val exact = if (known == null) exactIndex.unique(name)
        ?.takeIf { (candidate, _) -> candidate.measure == measure || (emptyTarget && !measureExplicit) } else null
    val allowed = name.isNotBlank() && (valid || (allowEmptyTarget && emptyTarget))
    val heading = when (excludedIds.size) {
        0 -> R.string.gym_add_one_exercise
        1 -> R.string.gym_create_superset_action
        else -> R.string.gym_add_superset_member_action
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            if (!focusedOnce) { delay(120); focusedOnce = true; focus.requestFocus(); keyboard?.show() }
        }
        LaunchedEffect(focusTarget, selected, busy) {
            if (focusTarget && selected != null && !busy) {
                listState.scrollToItem(1)
                withFrameNanos { }
                runCatching { targetFocus.requestFocus() }
                keyboard?.show()
                focusTarget = false
            }
        }
        ActionPage(stringResource(heading), onDismiss, listState = listState, footer = {
            PillButton(stringResource(heading), {
                val item = known ?: exact?.first ?: CustomGymExercise.create(name.trim(), GymMuscle.UNKNOWN, measure)
                keyboard?.hide()
                onAdd(item, known == null && exact == null, pending.takeIf { it.validFor(item) })
            }, Modifier.fillMaxWidth(), large = true, enabled = !busy && allowed)
        }) {
            item(key = "manual-name") {
                FilledField(stringResource(R.string.gym_exercise_free_name), name, {
                    name = it.take(100).filterNot(Char::isISOControl)
                    if (selectedName != null && name != selectedName) { selected = null; selectedName = null; focusTarget = false }
                }, focusUnderlineOnly = true, fieldModifier = Modifier.focusRequester(focus), imeAction = ImeAction.Next, autoCorrectEnabled = false)
            }
            if (known == null && name.isNotBlank() && matches == null) item(key = "manual-search-pending") {
                Text(stringResource(R.string.gym_search_pending), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            if (exact != null) item {
                Text(stringResource(R.string.gym_exact_name_on_add, exact.second), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            if (known == null && candidates.isNotEmpty()) item {
                SectionTitle(stringResource(if (name.isBlank() && candidates.all { it.first.id in recent }) R.string.gym_recent_exercises else if (name.isBlank()) R.string.gym_catalog else R.string.gym_optional_matches))
            }
            if (known == null && candidates.isNotEmpty()) item {
                RowGroup {
                    candidates.forEach { (exercise, label) ->
                        row {
                            TrainingExerciseRow(exercise, label, onClick = {
                                if (!busy) {
                                    selected = exercise.id; selectedName = label; name = label; manualMeasure = exercise.measure
                                    setInputs(state.previousActual(exercise.id))
                                    focusTarget = true
                                }
                            })
                        }
                    }
                }
            }
            item(key = "manual-measurement") {
                DetailCard {
                    Text(stringResource(R.string.gym_measure_title), style = Omb.text.cardTitle, color = Omb.colors.text)
                    if (known != null) Text(gymMeasureLabel(measure), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    else EqualHeightCards(GymMeasure.entries, maxColumns = 2, minWidth = 112.dp, gap = 6.dp) { option, modifier ->
                        PillButton(gymMeasureLabel(option), {
                            measureExplicit = true
                            if (option != measure) {
                                manualMeasure = option
                                selected = null; selectedName = null
                                setInputs(null)
                            }
                        }, modifier, style = if (option == measure) PillStyle.FILLED else PillStyle.TONAL, enabled = !busy)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else 2
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
                            if (measure == GymMeasure.DURATION) NumberField(stringResource(R.string.gym_seconds), seconds, { seconds = it }, Modifier.fillMaxWidth(), !busy, container = Omb.colors.surface, fieldModifier = Modifier.focusRequester(targetFocus))
                            else {
                                if (measure != GymMeasure.REPS) NumberField(stringResource(if (measure == GymMeasure.ASSISTANCE) R.string.gym_assistance else R.string.gym_mass),
                                    mass, { mass = it }, Modifier.weight(1f).fillMaxRowHeight(), !busy, decimal = true, imeAction = ImeAction.Next, container = Omb.colors.surface, fieldModifier = Modifier.focusRequester(targetFocus))
                                NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.weight(1f).fillMaxRowHeight(), !busy, container = Omb.colors.surface, fieldModifier = if (measure == GymMeasure.REPS) Modifier.focusRequester(targetFocus) else Modifier)
                            }
                        }
                    }
                    if (allowEmptyTarget && emptyTarget) Text(stringResource(R.string.gym_add_without_values_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    else if (allowEmptyTarget && !valid) Text(stringResource(R.string.gym_complete_or_clear_values), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    if (previous != null && pending != previous) {
                        Text(stringResource(R.string.gym_previous_value, valueLabel(previous)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                        PillButton(stringResource(R.string.gym_use_previous), { setInputs(previous) }, style = PillStyle.TONAL)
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
                    mass, { mass = it }, Modifier.weight(1f).fillMaxRowHeight(), enabled, decimal = true, imeAction = ImeAction.Next)
                NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.weight(1f).fillMaxRowHeight(), enabled)
            }
        }
    }
}
