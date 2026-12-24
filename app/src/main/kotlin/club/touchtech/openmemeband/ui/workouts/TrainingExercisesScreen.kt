package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import club.touchtech.openmemeband.training.GymCategory
import club.touchtech.openmemeband.training.GymEquipment
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymSource
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.training.attribution
import club.touchtech.openmemeband.training.cleanGymAliases
import club.touchtech.openmemeband.training.gymCatalogueAlternativeNames
import club.touchtech.openmemeband.training.gymSearchText
import club.touchtech.openmemeband.training.matchesExercise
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
import club.touchtech.openmemeband.ui.components.Segmented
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
    GymMuscle.UNKNOWN -> R.string.gym_muscle_unknown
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
    attribution(exercise)?.primary?.sortedBy { it.ordinal }?.map { stringResource(muscleLabel(it)) }
        ?.joinToString(" · ") ?: gymMuscleLabel(exercise.muscle)

internal enum class ExerciseOwnership { ALL, CUSTOM, BUILTIN }

@Composable
private fun ownershipLabel(value: ExerciseOwnership): String = stringResource(when (value) {
    ExerciseOwnership.ALL -> R.string.gym_ownership_all
    ExerciseOwnership.CUSTOM -> R.string.gym_ownership_custom
    ExerciseOwnership.BUILTIN -> R.string.gym_ownership_builtin
})

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExerciseGroupFilter(group: GymMuscle?, specific: TrainingMuscle?, measure: GymMeasure?, ownership: ExerciseOwnership, category: GymCategory?, equipment: GymEquipment?,
    choose: (GymMuscle?, TrainingMuscle?, GymMeasure?, ExerciseOwnership, GymCategory?, GymEquipment?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val summary = listOfNotNull(specific?.let { stringResource(muscleLabel(it)) } ?: group?.let { gymMuscleLabel(it) },
        measure?.let { gymMeasureLabel(it) }, ownership.takeIf { it != ExerciseOwnership.ALL }?.let { ownershipLabel(it) },
        category?.let { categoryLabel(it) }, equipment?.let { equipmentLabel(it) })
    RowGroup {
        row {
            NavRow(stringResource(R.string.gym_catalog_filters), summary.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                ?: stringResource(R.string.gym_ownership_all), icon = R.drawable.ic_tune) { open = true }
        }
    }
    if (open) {
        var g by remember(group) { mutableStateOf(group) }
        var m by remember(specific) { mutableStateOf(specific) }
        var tracking by remember(measure) { mutableStateOf(measure) }
        var scope by remember(ownership) { mutableStateOf(ownership) }
        var c by remember(category) { mutableStateOf(category) }
        var e by remember(equipment) { mutableStateOf(equipment) }
        OmbSheet(onDismiss = { open = false }) {
            Text(stringResource(R.string.gym_catalog_filters), style = Omb.text.sheetTitle, color = Omb.colors.text)
            SectionTitle(stringResource(R.string.gym_ownership))
            RowGroup {
                ExerciseOwnership.entries.forEach { option ->
                    row {
                        ListRow(ownershipLabel(option), onClick = { scope = option }, trailing = {
                            if (scope == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                        })
                    }
                }
            }
            SectionTitle(stringResource(R.string.gym_measure_title))
            RowGroup {
                row {
                    ListRow(stringResource(R.string.gym_ownership_all), onClick = { tracking = null }, trailing = {
                        if (tracking == null) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                    })
                }
                GymMeasure.entries.forEach { option ->
                    row {
                        ListRow(gymMeasureLabel(option), onClick = { tracking = option }, trailing = {
                            if (tracking == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                        })
                    }
                }
            }
            SectionTitle(stringResource(R.string.gym_category))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PillButton(stringResource(R.string.gym_ownership_all), { c = null }, style = if (c == null) PillStyle.FILLED else PillStyle.TONAL)
                GymCategory.entries.forEach { option ->
                    PillButton(categoryLabel(option), { c = option }, style = if (c == option) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
            SectionTitle(stringResource(R.string.gym_equipment))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PillButton(stringResource(R.string.gym_ownership_all), { e = null }, style = if (e == null) PillStyle.FILLED else PillStyle.TONAL)
                GymEquipment.entries.forEach { option ->
                    PillButton(equipmentLabel(option), { e = option }, style = if (e == option) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
            SectionTitle(stringResource(R.string.gym_filter_muscles))
            RowGroup {
                row {
                    ListRow(stringResource(R.string.gym_filter_all), onClick = { g = null; m = null }, trailing = {
                        if (g == null && m == null) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                    })
                }
                GymMuscle.entries.forEach { option ->
                    row {
                        ListRow(gymMuscleLabel(option), onClick = { g = option; m = null }, trailing = {
                            if (g == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                        })
                    }
                }
            }
            SectionTitle(stringResource(R.string.gym_muscles_detail))
            RowGroup {
                TrainingMuscle.entries.forEach { option ->
                    row {
                        ListRow(stringResource(muscleLabel(option)), onClick = { g = null; m = option }, trailing = {
                            if (m == option) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                        })
                    }
                }
            }
            PillButton(stringResource(R.string.gym_filter_apply), { choose(g, m, tracking, scope, c, e); open = false }, Modifier.fillMaxWidth(), large = true)
            if (g != null || m != null || tracking != null || scope != ExerciseOwnership.ALL || c != null || e != null) PillButton(stringResource(R.string.gym_filter_clear), {
                g = null; m = null; tracking = null; scope = ExerciseOwnership.ALL; c = null; e = null
            }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }
}

/** Reuse the same query constraints inside the library and the exercise picker. */
internal fun filteredExercise(exercise: GymExercise, group: GymMuscle?, specific: TrainingMuscle?, measure: GymMeasure?,
    ownership: ExerciseOwnership, category: GymCategory?, equipment: GymEquipment?): Boolean =
    (category == null || category == exercise.category) &&
        (equipment == null || equipment in exercise.equipment) &&
        (group == null || group == exercise.muscle) &&
        (measure == null || measure == exercise.measure) &&
        (ownership == ExerciseOwnership.ALL || (ownership == ExerciseOwnership.CUSTOM) == (exercise.source == GymSource.USER)) &&
        (specific == null || attribution(exercise)?.let { specific in it.primary || specific in it.secondary } == true)

@Composable
fun TrainingExercisesScreen(manual: ManualTrainingViewModel = viewModel()) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<GymMuscle?>(null) }
    var specific by rememberSaveable { mutableStateOf<TrainingMuscle?>(null) }
    var measure by rememberSaveable { mutableStateOf<GymMeasure?>(null) }
    var ownership by rememberSaveable { mutableStateOf(ExerciseOwnership.ALL) }
    var category by rememberSaveable { mutableStateOf<GymCategory?>(null) }
    var equipment by rememberSaveable { mutableStateOf<GymEquipment?>(null) }
    var create by rememberSaveable { mutableStateOf(false) }
    val catalog = remember(state?.customExercises) { state?.exercises ?: GymCatalog.exercises }
    val filtered = remember(catalog, group, specific, measure, ownership, category, equipment) {
        catalog.filter { filteredExercise(it, group, specific, measure, ownership, category, equipment) }
    }
    val recent = remember(state) { state?.recent().orEmpty() }
    val matches = rememberGymMatches(rememberGymLabels(filtered), query, recent, aliases = state?.exerciseAliases.orEmpty())
    val entries = matches.orEmpty()
    val recentEntries = remember(entries, recent) { entries.filter { it.first.id in recent }.sortedBy { recent.indexOf(it.first.id) } }
    PushedScreen(stringResource(R.string.gym_catalog_title), onBack = { n.back() }) {
        item { SearchField(query, { query = it }, placeholder = stringResource(R.string.gym_search)) }
        item { ExerciseGroupFilter(group, specific, measure, ownership, category, equipment) { g, m, track, own, c, e -> group = g; specific = m; measure = track; ownership = own; category = c; equipment = e } }
        item {
            PillButton(stringResource(R.string.gym_new_exercise), { create = true }, Modifier.fillMaxWidth(),
                icon = R.drawable.ic_add, style = PillStyle.TONAL, container = Omb.colors.surfaceContainer, enabled = state != null && !busy)
        }
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (matches != null && entries.isEmpty()) item {
            Text(stringResource(R.string.gym_catalog_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        } else {
            if (query.isBlank() && group == null && specific == null && measure == null && ownership == ExerciseOwnership.ALL && category == null && equipment == null && recentEntries.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.gym_recent))
                    RowGroup {
                        recentEntries.forEach { (exercise, name) ->
                            row { TrainingExerciseRow(exercise, name, onClick = { n.push(Route.TrainingExercise(exercise.id)) }) }
                        }
                    }
                }
            }
            if (query.isNotBlank()) {
                entries.chunked(8).forEach { matches ->
                    item(key = "results:${matches.first().first.id}") {
                        RowGroup {
                            matches.forEach { (exercise, name) ->
                                row { TrainingExerciseRow(exercise, name, onClick = { n.push(Route.TrainingExercise(exercise.id)) }) }
                            }
                        }
                    }
                }
            } else entries.groupBy { it.first.muscle }.toSortedMap().forEach { (muscle, matches) ->
                item(key = "group:${muscle.name}") { SectionTitle(gymMuscleLabel(muscle)) }
                matches.sortedBy { it.second }.chunked(8).forEach { chunk ->
                    item(key = "group:${muscle.name}:${chunk.first().first.id}") {
                        RowGroup {
                            chunk.forEach { (exercise, name) ->
                                row { TrainingExerciseRow(exercise, name, onClick = { n.push(Route.TrainingExercise(exercise.id)) }) }
                            }
                        }
                    }
                }
            }
        }
    }
    if (create) CreateExerciseSheet(busy, onDismiss = { create = false }) {
        manual.act(GymAction.SaveExercise(it)) { create = false }
    }
}

@Composable
internal fun categoryLabel(category: GymCategory): String = stringResource(when (category) {
    GymCategory.STRENGTH -> R.string.gym_category_strength
    GymCategory.CARDIO -> R.string.gym_muscle_cardio
    GymCategory.MOBILITY -> R.string.gym_category_mobility
    GymCategory.YOGA -> R.string.gym_category_yoga
    GymCategory.PILATES -> R.string.gym_category_pilates
    GymCategory.OTHER -> R.string.gym_category_other
})

@Composable
internal fun equipmentLabel(item: GymEquipment): String = stringResource(when (item) {
    GymEquipment.BODYWEIGHT -> R.string.gym_equipment_bodyweight
    GymEquipment.MACHINE -> R.string.gym_equipment_machine
    GymEquipment.BARBELL -> R.string.gym_equipment_barbell
    GymEquipment.DUMBBELL -> R.string.gym_equipment_dumbbell
    GymEquipment.CABLE -> R.string.gym_equipment_cable
    GymEquipment.KETTLEBELL -> R.string.gym_equipment_kettlebell
    GymEquipment.BAND -> R.string.gym_equipment_band
    GymEquipment.BENCH -> R.string.gym_equipment_bench
    GymEquipment.OTHER -> R.string.gym_category_other
})

/** Name, muscles, category and equipment can be edited without changing identity.
 * Measurement semantics are fixed for the same ID; a system movement becomes a new variant. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateExerciseSheet(busy: Boolean, onDismiss: () -> Unit, initial: GymExercise? = null, save: (GymExercise) -> Unit) {
    val initialLabel = initial?.let { gymName(it) }.orEmpty()
    val editing = initial?.customName != null
    var name by rememberSaveable { mutableStateOf(initialLabel) }
    var muscle by remember { mutableStateOf(initial?.muscle) }
    var measure by remember { mutableStateOf(initial?.measure) }
    var category by remember { mutableStateOf(initial?.category ?: GymCategory.STRENGTH) }
    var equipment by remember { mutableStateOf(initial?.equipment.orEmpty()) }
    var primary by remember { mutableStateOf(initial?.primaryMuscles.orEmpty()) }
    var secondary by remember { mutableStateOf(initial?.secondaryMuscles.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(initial?.notes.orEmpty()) }
    var more by rememberSaveable { mutableStateOf(initial != null) }
    var selectingSecondary by rememberSaveable { mutableStateOf(false) }
    OmbSheet(onDismiss = onDismiss) {
        Text(stringResource(if (editing) R.string.gym_edit_exercise else if (initial != null) R.string.gym_copy_exercise else R.string.gym_new_exercise),
            style = Omb.text.sheetTitle, color = Omb.colors.text)
        FilledField(stringResource(R.string.gym_exercise_name), name, { name = it.take(100) }, focusUnderlineOnly = true)
        SectionTitle(stringResource(R.string.gym_filter_muscles))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GymMuscle.entries.forEach { option ->
                PillButton(gymMuscleLabel(option), {
                    muscle = option
                    if (option == GymMuscle.CARDIO) category = GymCategory.CARDIO
                    else if (category == GymCategory.CARDIO) category = GymCategory.STRENGTH
                }, style = if (muscle == option) PillStyle.FILLED else PillStyle.TONAL)
            }
        }
        SectionTitle(stringResource(R.string.gym_measure_title))
        if (editing && measure != null) {
            RowGroup { row { ListRow(gymMeasureLabel(checkNotNull(measure)), stringResource(R.string.gym_tracking_fixed)) } }
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GymMeasure.entries.forEach { option ->
                PillButton(gymMeasureLabel(option), { measure = option }, style = if (measure == option) PillStyle.FILLED else PillStyle.TONAL)
            }
        }
        RowGroup {
            row { NavRow(stringResource(R.string.gym_exercise_metadata), icon = R.drawable.ic_tune) { more = !more } }
        }
        if (more) {
            SectionTitle(stringResource(R.string.gym_category))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GymCategory.entries.forEach { option ->
                    PillButton(categoryLabel(option), { category = option }, style = if (category == option) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
            SectionTitle(stringResource(R.string.gym_equipment))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GymEquipment.entries.forEach { option ->
                    PillButton(equipmentLabel(option), { equipment = if (option in equipment) equipment - option else equipment + option },
                        style = if (option in equipment) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
            Segmented(listOf(false to stringResource(R.string.gym_primary_muscles), true to stringResource(R.string.gym_secondary_muscles)),
                selectingSecondary, { selectingSecondary = it }, Modifier.fillMaxWidth(), equalWidth = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TrainingMuscle.entries.forEach { group ->
                    val chosen = group in if (selectingSecondary) secondary else primary
                    PillButton(stringResource(muscleLabel(group)), {
                        if (selectingSecondary) {
                            secondary = if (chosen) secondary - group else secondary + group
                            primary = primary - group
                        } else {
                            primary = if (chosen) primary - group else primary + group
                            secondary = secondary - group
                        }
                    }, style = if (chosen) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
            FilledField(stringResource(R.string.gym_exercise_notes), notes, { notes = it.take(2000) }, focusUnderlineOnly = true, multiline = true)
        }
        PillButton(stringResource(R.string.gym_save), {
            val g = muscle ?: return@PillButton
            val m = measure ?: return@PillButton
            val identity = if (editing) checkNotNull(initial) else CustomGymExercise.create(name, g, m).copy(originId = initial?.id)
            save(identity.copy(customName = name.trim(), muscle = g, category = category, equipment = equipment,
                primaryMuscles = primary, secondaryMuscles = secondary, notes = notes.trim().ifBlank { null }, archived = false))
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
    val exercise = runCatching { state?.exercise(exerciseId) ?: GymCatalog.get(exerciseId) }.getOrNull()
    val title = if (exercise != null) gymName(exercise) else stringResource(R.string.gym_catalog_title)
    val sessions = state?.history.orEmpty().filter { session -> session.entries.any { entry -> exercise != null && entry.matchesExercise(exercise) } }
        .sortedByDescending { it.startMillis }
    var remove by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var editingAliases by rememberSaveable(exerciseId) { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(0) }
    PushedScreen(title, onBack = { n.back() }) {
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (exercise != null) {
            item { GymExerciseMedia(exercise.originId ?: exercise.id) }
            item {
                RowGroup {
                    row {
                        ListRow(gymMuscleLabel(exercise.muscle), gymMeasureLabel(exercise.measure), leading = {
                            club.touchtech.openmemeband.ui.components.IconTile(R.drawable.ic_fitness_center)
                        })
                    }
                    if (exercise.canonicalName != null && exercise.customName != null) row {
                        ListRow(stringResource(R.string.gym_original_name, exercise.customName))
                    }
                    row {
                        val key = exercise.originId?.takeIf { exercise.reviewed } ?: exercise.id
                        val personal = state?.exerciseAliases?.get(key).orEmpty()
                        NavRow(stringResource(R.string.gym_alias_title),
                            if (personal.isEmpty()) stringResource(R.string.gym_alias_add_hint) else personal.take(2).joinToString(" · ") +
                                if (personal.size > 2) " · +${personal.size - 2}" else "",
                            icon = R.drawable.ic_edit, enabled = !busy) { editingAliases = true }
                    }
                }
            }
            item {
                Segmented(listOf(0 to stringResource(R.string.gym_history_title_short), 1 to stringResource(R.string.gym_progress_tab),
                    2 to stringResource(R.string.gym_muscles_tab)), tab, { tab = it }, Modifier.fillMaxWidth(), equalWidth = true)
            }
            when (tab) {
                1 -> item { TrainingExerciseProgress(exercise, sessions) }
                2 -> item {
                    val muscles = attribution(exercise)
                    ExerciseMuscleMap(exercise)
                    RowGroup {
                        row { ListRow(stringResource(R.string.gym_filter_muscles), gymMuscleLabel(exercise.muscle)) }
                        if (muscles != null) {
                            row { ListRow(stringResource(R.string.gym_primary_muscles), muscles.primary.map { stringResource(muscleLabel(it)) }.joinToString(" · ")) }
                            if (muscles.secondary.isNotEmpty()) row {
                                ListRow(stringResource(R.string.gym_secondary_muscles), muscles.secondary.map { stringResource(muscleLabel(it)) }.joinToString(" · "))
                            }
                        }
                        row { ListRow(stringResource(R.string.gym_measure_title), gymMeasureLabel(exercise.measure)) }
                        row { ListRow(stringResource(R.string.gym_category), categoryLabel(exercise.category)) }
                        if (exercise.equipment.isNotEmpty()) row {
                            ListRow(stringResource(R.string.gym_equipment), exercise.equipment.map { equipmentLabel(it) }.joinToString(" · "))
                        }
                        exercise.notes?.let { note -> row { ListRow(stringResource(R.string.gym_exercise_notes), note) } }
                    }
                }
                else -> {
                    if (state != null && sessions.isEmpty()) item {
                        Text(stringResource(R.string.gym_exercise_history_empty), style = Omb.text.body, color = Omb.colors.textSecondary)
                    }
                    sessions.forEach { session ->
                        item(key = session.id) {
                            RowGroup {
                                row { NavRow(dayName(session.startMillis / 1000), session.programName) { n.push(Route.TrainingSession(session.id)) } }
                                session.entries.filter { it.matchesExercise(exercise) }.forEach { entry ->
                                    row { ListRow(stringResource(R.string.gym_set_value, entry.slot.round, valueLabel(entry.value)) + " · " + setKindLabel(entry.kind)) }
                                }
                            }
                        }
                    }
                }
            }
            if (tab == 2) item {
                PillButton(stringResource(if (exercise.customName == null) R.string.gym_copy_exercise else R.string.gym_edit_exercise),
                    { edit = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, icon = R.drawable.ic_edit, enabled = !busy)
                if (exercise.customName != null) {
                    if (exercise.archived || state?.customExercises?.none { it.id == exerciseId } == true) {
                        PillButton(stringResource(R.string.gym_restore_exercise), { manual.act(GymAction.SaveExercise(exercise.copy(archived = false))) },
                            Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
                    } else DeleteButton(stringResource(R.string.gym_remove_exercise), { remove = true }, Modifier.fillMaxWidth(), enabled = !busy)
                }
            }
        }
    }
    if (editingAliases && exercise != null && state != null) {
        val key = exercise.originId?.takeIf { exercise.reviewed } ?: exercise.id
        ExerciseAliasesSheet(exercise, state?.exerciseAliases?.get(key).orEmpty(), busy, { editingAliases = false }) { names ->
            manual.act(GymAction.SaveExerciseAliases(exercise.id, names)) { editingAliases = false }
        }
    }
    if (edit && exercise != null) CreateExerciseSheet(busy, onDismiss = { edit = false }, initial = exercise) { updated ->
        manual.act(GymAction.SaveExercise(updated)) { edit = false; if (updated.id != exerciseId) n.push(Route.TrainingExercise(updated.id)) }
    }
    if (remove) OmbSheet(onDismiss = { remove = false }) {
        Text(stringResource(R.string.gym_remove_exercise_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.gym_remove_exercise), { manual.act(GymAction.RemoveExercise(exerciseId)) { remove = false; n.back() } },
            Modifier.fillMaxWidth(), enabled = !busy, confirmed = true)
        PillButton(stringResource(R.string.gym_cancel), { remove = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
}

@Composable
private fun ExerciseAliasesSheet(exercise: GymExercise, initial: List<String>, busy: Boolean, close: () -> Unit, save: (List<String>) -> Unit) {
    var input by rememberSaveable(exercise.id) { mutableStateOf(initial.joinToString("\n")) }
    val raw = input.lines().map(String::trim).filter(String::isNotBlank)
    val names = cleanGymAliases(raw)
    val title = gymName(exercise)
    val defaults = gymCatalogueAlternativeNames(exercise.originId ?: exercise.id).filter { gymSearchText(it) != gymSearchText(title) }.take(8)
    OmbSheet(onDismiss = { if (!busy) close() }) {
        Text(title, style = Omb.text.sheetTitle, color = Omb.colors.text)
        FilledField(stringResource(R.string.gym_alias_title), input, { input = it.take(10099) }, focusUnderlineOnly = true, multiline = true)
        Text(stringResource(R.string.gym_alias_line_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (defaults.isNotEmpty()) {
            Text(stringResource(R.string.gym_alias_defaults), style = Omb.text.cardTitle, color = Omb.colors.text)
            Text(defaults.joinToString(" · "), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        PillButton(stringResource(R.string.gym_save), { save(names) }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && raw.size <= 100 && raw.all { it.length <= 100 && gymSearchText(it).isNotBlank() })
    }
}
