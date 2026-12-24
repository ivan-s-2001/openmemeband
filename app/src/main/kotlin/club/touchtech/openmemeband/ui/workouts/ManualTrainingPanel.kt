package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymCategory
import club.touchtech.openmemeband.training.GymEquipment
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymSearchIndex
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.ui.alerts.SearchField
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun gymName(exercise: GymExercise): String = exercise.canonicalName ?: exercise.customName ?: stringResource(gymNames[exercise.id] ?: gymVariantNames[exercise.id] ?: gymExpansionNames.getValue(exercise.id))

/** Resolve localized labels only when catalog or locale changes, not for each keystroke. */
@Composable
internal fun rememberGymLabels(catalog: List<GymExercise>): List<Pair<GymExercise, String>> {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(catalog, configuration, resources) {
        catalog.map { exercise ->
            exercise to (exercise.canonicalName ?: exercise.customName ?: resources.getString(gymNames[exercise.id] ?: gymVariantNames[exercise.id] ?: gymExpansionNames.getValue(exercise.id)))
        }
    }
}

/** Index on Default once per catalogue/filter and cancel superseded searches. Null = pending. */
@Composable
internal fun rememberGymMatches(labels: List<Pair<GymExercise, String>>, query: String, recent: List<String>, limit: Int = Int.MAX_VALUE, aliases: Map<String, List<String>> = emptyMap()): List<Pair<GymExercise, String>>? {
    var index by remember(labels, aliases) { mutableStateOf<GymSearchIndex?>(null) }
    LaunchedEffect(labels, aliases) {
        index = withContext(Dispatchers.Default) { GymSearchIndex(labels, aliases) }
    }
    val ready = index
    var result by remember(ready, query, recent, limit) { mutableStateOf<List<Pair<GymExercise, String>>?>(null) }
    LaunchedEffect(ready, query, recent, limit) {
        if (ready != null) {
            if (query.isNotBlank()) delay(160)
            result = withContext(Dispatchers.Default) { ready.matches(query, recent, limit) }
        }
    }
    return result
}

@Composable
internal fun groupLabel(group: GymGroup): String = stringResource(when (group) {
    GymGroup.SINGLE -> R.string.gym_single
    GymGroup.SUPERSET, GymGroup.TRISET, GymGroup.CIRCUIT -> R.string.gym_superset
})

internal fun kg(grams: Int) = BigDecimal(grams).movePointLeft(3).stripTrailingZeros().toPlainString()
internal fun gymClock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    return if (safe >= 3600) "%d:%02d:%02d".format(safe / 3600, (safe / 60) % 60, safe % 60)
    else "%02d:%02d".format(safe / 60, safe % 60)
}

@Composable
internal fun valueLabel(value: GymValue): String = when {
    value.seconds != null -> gymClock(value.seconds.toLong())
    value.grams != null -> stringResource(R.string.gym_reps_kg, value.reps ?: 0, kg(value.grams))
    else -> stringResource(R.string.gym_reps_value, value.reps ?: 0)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetFields(exercise: GymExercise, initial: GymValue, measured: Int?, enabled: Boolean, saveLabel: String, onSave: (GymValue) -> Unit) {
    var reps by rememberSaveable { mutableStateOf(initial.reps?.toString().orEmpty()) }
    var mass by rememberSaveable { mutableStateOf(initial.grams?.let(::kg).orEmpty()) }
    var seconds by rememberSaveable { mutableStateOf<String?>(null) }
    val duration = seconds ?: measured?.toString() ?: initial.seconds?.toString().orEmpty()
    val grams = remember(mass) { runCatching { BigDecimal(mass.replace(',', '.')).movePointRight(3).intValueExact() }.getOrNull() }
    val value = when (exercise.measure) {
        GymMeasure.LOAD, GymMeasure.ASSISTANCE -> GymValue(reps.toIntOrNull(), grams)
        GymMeasure.REPS -> GymValue(reps.toIntOrNull())
        GymMeasure.DURATION -> GymValue(seconds = duration.toIntOrNull())
    }
    if (exercise.measure == GymMeasure.DURATION) {
        NumberField(stringResource(R.string.gym_seconds), duration, { seconds = it }, Modifier.fillMaxWidth(), enabled)
        if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillButton("−60", { seconds = ((duration.toIntOrNull() ?: 60) - 60).coerceAtLeast(1).toString() }, style = PillStyle.TONAL, enabled = enabled)
            PillButton("+60", { seconds = ((duration.toIntOrNull() ?: 0) + 60).coerceAtMost(86400).toString() }, style = PillStyle.TONAL, enabled = enabled)
            if (measured != null && seconds != null) PillButton(stringResource(R.string.gym_use_timer), { seconds = null }, style = PillStyle.TEXT, enabled = enabled)
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fields = if (exercise.measure == GymMeasure.REPS) listOf(false) else listOf(false, true)
            val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else fields.size
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
                fields.forEach { weightField ->
                    Column(Modifier.weight(1f).fillMaxRowHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (weightField) {
                            NumberField(stringResource(if (exercise.measure == GymMeasure.ASSISTANCE) R.string.gym_assistance else R.string.gym_mass),
                                mass, { mass = it }, Modifier.fillMaxWidth(), enabled, decimal = true)
                            if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                PillButton("−2,5", { mass = kg(((grams ?: 0) - 2500).coerceAtLeast(0)) }, style = PillStyle.TONAL)
                                PillButton("+2,5", { mass = kg(((grams ?: 0) + 2500).coerceAtMost(1_000_000)) }, style = PillStyle.TONAL)
                            }
                        } else {
                            NumberField(stringResource(R.string.gym_reps), reps, { reps = it }, Modifier.fillMaxWidth(), enabled)
                            if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                PillButton("−1", { reps = ((reps.toIntOrNull() ?: 1) - 1).coerceAtLeast(1).toString() }, style = PillStyle.TONAL)
                                PillButton("+1", { reps = ((reps.toIntOrNull() ?: 0) + 1).coerceAtMost(999).toString() }, style = PillStyle.TONAL)
                            }
                        }
                    }
                }
            }
        }
    }
    PillButton(saveLabel, { onSave(value) }, Modifier.fillMaxWidth(), large = true, enabled = enabled && value.validFor(exercise))
}

@Composable
internal fun NumberField(label: String, value: String, change: (String) -> Unit, modifier: Modifier, enabled: Boolean, decimal: Boolean = false, imeAction: ImeAction = ImeAction.Done, container: androidx.compose.ui.graphics.Color = Omb.colors.surfaceContainer, fieldModifier: Modifier = Modifier) {
    if (enabled) FilledField(label, value, { change(it.filter { c -> c.isDigit() || (decimal && c in ".,") }.take(8)) },
        modifier = modifier, keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, focusUnderlineOnly = true,
        container = container, imeAction = imeAction, fieldModifier = fieldModifier)
    else Column(modifier.fillMaxWidth().ombSurface(container, OmbShapes.small).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(label, style = Omb.text.meta.copy(fontWeight = Omb.text.chip.fontWeight), color = Omb.colors.textSecondary)
        Text(value.ifBlank { "—" }, Modifier.padding(top = 2.dp),
            style = Omb.text.body.copy(fontSize = 17.sp, fontWeight = Omb.text.rowTitle.fontWeight), color = Omb.colors.textSecondary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PickExercises(catalog: List<GymExercise>, recent: List<String>, onDismiss: () -> Unit, onCreate: ((GymExercise) -> Unit)? = null, maxSingles: Int = 50, aliases: Map<String, List<String>> = emptyMap(), onPick: (GymGroup, List<String>) -> Unit) {
    var selected by remember { mutableStateOf(emptyList<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var muscle by remember { mutableStateOf<GymMuscle?>(null) }
    var specific by remember { mutableStateOf<TrainingMuscle?>(null) }
    var measureFilter by remember { mutableStateOf<GymMeasure?>(null) }
    var ownership by remember { mutableStateOf(ExerciseOwnership.ALL) }
    var categoryFilter by remember { mutableStateOf<GymCategory?>(null) }
    var equipmentFilter by remember { mutableStateOf<GymEquipment?>(null) }
    var creating by remember { mutableStateOf(false) }
    if (creating && onCreate != null) {
        CreateExerciseSheet(false, onDismiss = { creating = false }) {
            onCreate(it)
            query = ""
            muscle = null
            specific = null
            measureFilter = null
            ownership = ExerciseOwnership.ALL
            categoryFilter = null
            equipmentFilter = null
            creating = false
        }
        return
    }
    val filtered = remember(catalog, muscle, specific, measureFilter, ownership, categoryFilter, equipmentFilter) {
        catalog.filter { filteredExercise(it, muscle, specific, measureFilter, ownership, categoryFilter, equipmentFilter) }
    }
    val matches = rememberGymMatches(rememberGymLabels(filtered), query, recent, aliases = aliases)
    val choices = matches.orEmpty()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ActionPage(stringResource(R.string.gym_add_exercises), onDismiss, actions = {
            if (onCreate != null) IconButton(onClick = { creating = true }) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.gym_new_exercise), tint = Omb.colors.text)
            }
        }, footer = {
            if (selected.isNotEmpty()) {
                Text(stringResource(R.string.gym_selected_count, selected.size), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                PillButton(stringResource(R.string.gym_add_selected), { onPick(GymGroup.SINGLE, selected) }, Modifier.fillMaxWidth(), large = true,
                    enabled = selected.size <= maxSingles)
                if (selected.size in 2..GymGroup.CIRCUIT.maximum) PillButton(stringResource(R.string.gym_combine),
                    { onPick(GymGroup.CIRCUIT, selected) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, container = Omb.colors.surfaceContainer)
            }
        }) {
            item { SearchField(query, { query = it }, placeholder = stringResource(R.string.gym_search)) }
            item {
                ExerciseGroupFilter(muscle, specific, measureFilter, ownership, categoryFilter, equipmentFilter) { g, m, tracking, own, c, e ->
                    muscle = g; specific = m; measureFilter = tracking; ownership = own; categoryFilter = c; equipmentFilter = e
                }
            }
            if (matches != null && choices.isEmpty()) item { Text(stringResource(R.string.gym_catalog_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
            choices.chunked(8).forEach { choicesGroup ->
                item(key = choicesGroup.first().first.id) {
                    RowGroup {
                        choicesGroup.forEach { (exercise, name) ->
                            row {
                                val id = exercise.id
                                TrainingExerciseRow(exercise, name, enabled = id in selected || selected.size < maxOf(maxSingles, GymGroup.CIRCUIT.maximum), selected = id in selected, onClick = {
                                    selected = if (id in selected) selected - id else selected + id
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Calendar rows share the plan/device list vocabulary: one compact, tappable summary. */
@Composable
internal fun ManualTrainingHistoryCard(session: GymSession) {
    val n = nav
    val c = Omb.colors
    RowGroup {
        row {
            club.touchtech.openmemeband.ui.components.NavRow(
                session.programName ?: stringResource(R.string.gym_history_item),
                stringResource(R.string.gym_history_compact, gymClock(session.durationSeconds), session.entries.size),
                icon = R.drawable.ic_fitness_center, iconContainer = c.mintContainer, iconContent = c.onMintContainer,
            ) { n.push(Route.TrainingSession(session.id)) }
        }
    }
}

@Composable
internal fun setKindLabel(kind: GymSetKind): String = stringResource(when (kind) {
    GymSetKind.WORKING -> R.string.gym_set_working
    GymSetKind.WARMUP -> R.string.gym_set_warmup
    GymSetKind.DROP -> R.string.gym_set_drop
    GymSetKind.FAILURE -> R.string.gym_set_failure
})

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetKindSelector(kind: GymSetKind, enabled: Boolean, choose: (GymSetKind) -> Unit) {
    if (enabled) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GymSetKind.entries.forEach { option ->
            PillButton(setKindLabel(option), { choose(option) }, style = if (option == kind) PillStyle.FILLED else PillStyle.TONAL)
        }
    } else Text(setKindLabel(kind), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
}

private val gymNames = mapOf(
    "treadmill" to R.string.gym_exercise_treadmill,
    "bike" to R.string.gym_exercise_bike,
    "elliptical" to R.string.gym_exercise_elliptical,
    "rowing" to R.string.gym_exercise_rowing,
    "squat" to R.string.gym_exercise_squat,
    "assisted_squat" to R.string.gym_exercise_assisted_squat,
    "leg_extension" to R.string.gym_exercise_leg_extension,
    "leg_curl" to R.string.gym_exercise_leg_curl,
    "leg_press" to R.string.gym_exercise_leg_press,
    "abduction" to R.string.gym_exercise_abduction,
    "adduction" to R.string.gym_exercise_adduction,
    "lat_pulldown" to R.string.gym_exercise_lat_pulldown,
    "close_pulldown" to R.string.gym_exercise_close_pulldown,
    "seated_row" to R.string.gym_exercise_seated_row,
    "pullover" to R.string.gym_exercise_pullover,
    "prone_row" to R.string.gym_exercise_prone_row,
    "chest_press" to R.string.gym_exercise_chest_press,
    "incline_press" to R.string.gym_exercise_incline_press,
    "cable_fly" to R.string.gym_exercise_cable_fly,
    "pec_deck" to R.string.gym_exercise_pec_deck,
    "push_up" to R.string.gym_exercise_push_up,
    "shoulder_press" to R.string.gym_exercise_shoulder_press,
    "lateral_raise" to R.string.gym_exercise_lateral_raise,
    "y_to_w" to R.string.gym_exercise_y_to_w,
    "biceps_curl" to R.string.gym_exercise_biceps_curl,
    "triceps_pushdown" to R.string.gym_exercise_triceps_pushdown,
    "crunch" to R.string.gym_exercise_crunch,
    "walking" to R.string.gym_exercise_walking,
    "running" to R.string.gym_exercise_running,
    "jump_rope" to R.string.gym_exercise_jump_rope,
    "stair_climber" to R.string.gym_exercise_stair_climber,
    "front_squat" to R.string.gym_exercise_front_squat,
    "goblet_squat" to R.string.gym_exercise_goblet_squat,
    "hack_squat" to R.string.gym_exercise_hack_squat,
    "bodyweight_squat" to R.string.gym_exercise_bodyweight_squat,
    "lunge" to R.string.gym_exercise_lunge,
    "bulgarian_split_squat" to R.string.gym_exercise_bulgarian_split_squat,
    "step_up" to R.string.gym_exercise_step_up,
    "romanian_deadlift" to R.string.gym_exercise_romanian_deadlift,
    "deadlift" to R.string.gym_exercise_deadlift,
    "sumo_deadlift" to R.string.gym_exercise_sumo_deadlift,
    "hip_thrust" to R.string.gym_exercise_hip_thrust,
    "glute_bridge" to R.string.gym_exercise_glute_bridge,
    "cable_kickback" to R.string.gym_exercise_cable_kickback,
    "standing_calf_raise" to R.string.gym_exercise_standing_calf_raise,
    "seated_calf_raise" to R.string.gym_exercise_seated_calf_raise,
    "pull_up" to R.string.gym_exercise_pull_up,
    "assisted_pull_up" to R.string.gym_exercise_assisted_pull_up,
    "chin_up" to R.string.gym_exercise_chin_up,
    "barbell_row" to R.string.gym_exercise_barbell_row,
    "dumbbell_row" to R.string.gym_exercise_dumbbell_row,
    "t_bar_row" to R.string.gym_exercise_t_bar_row,
    "straight_arm_pulldown" to R.string.gym_exercise_straight_arm_pulldown,
    "face_pull" to R.string.gym_exercise_face_pull,
    "hyperextension" to R.string.gym_exercise_hyperextension,
    "barbell_bench_press" to R.string.gym_exercise_barbell_bench_press,
    "dumbbell_bench_press" to R.string.gym_exercise_dumbbell_bench_press,
    "incline_dumbbell_press" to R.string.gym_exercise_incline_dumbbell_press,
    "decline_press" to R.string.gym_exercise_decline_press,
    "dumbbell_fly" to R.string.gym_exercise_dumbbell_fly,
    "dip" to R.string.gym_exercise_dip,
    "assisted_dip" to R.string.gym_exercise_assisted_dip,
    "incline_push_up" to R.string.gym_exercise_incline_push_up,
    "barbell_overhead_press" to R.string.gym_exercise_barbell_overhead_press,
    "dumbbell_overhead_press" to R.string.gym_exercise_dumbbell_overhead_press,
    "front_raise" to R.string.gym_exercise_front_raise,
    "reverse_fly" to R.string.gym_exercise_reverse_fly,
    "rear_delt_machine" to R.string.gym_exercise_rear_delt_machine,
    "shrug" to R.string.gym_exercise_shrug,
    "barbell_curl" to R.string.gym_exercise_barbell_curl,
    "hammer_curl" to R.string.gym_exercise_hammer_curl,
    "preacher_curl" to R.string.gym_exercise_preacher_curl,
    "cable_curl" to R.string.gym_exercise_cable_curl,
    "overhead_triceps_extension" to R.string.gym_exercise_overhead_triceps_extension,
    "skull_crusher" to R.string.gym_exercise_skull_crusher,
    "close_grip_bench_press" to R.string.gym_exercise_close_grip_bench_press,
    "triceps_kickback" to R.string.gym_exercise_triceps_kickback,
    "wrist_curl" to R.string.gym_exercise_wrist_curl,
    "reverse_wrist_curl" to R.string.gym_exercise_reverse_wrist_curl,
    "plank" to R.string.gym_exercise_plank,
    "side_plank" to R.string.gym_exercise_side_plank,
    "leg_raise" to R.string.gym_exercise_leg_raise,
    "hanging_knee_raise" to R.string.gym_exercise_hanging_knee_raise,
    "russian_twist" to R.string.gym_exercise_russian_twist,
    "cable_crunch" to R.string.gym_exercise_cable_crunch,
    "dead_bug" to R.string.gym_exercise_dead_bug,
    "bird_dog" to R.string.gym_exercise_bird_dog,
    "mountain_climber" to R.string.gym_exercise_mountain_climber,
)
