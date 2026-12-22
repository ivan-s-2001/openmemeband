package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymCatalog
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.ui.components.InfoChip
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.math.BigDecimal
import kotlinx.coroutines.delay

@Composable
internal fun gymName(id: String) = stringResource(gymNames.getValue(id))

@Composable
private fun groupLabel(group: GymGroup): String = stringResource(when (group) {
    GymGroup.SINGLE -> R.string.gym_single
    GymGroup.SUPERSET -> R.string.gym_superset
    GymGroup.TRISET -> R.string.gym_triset
    GymGroup.CIRCUIT -> R.string.gym_circuit
})

private fun kg(grams: Int) = BigDecimal(grams).movePointLeft(3).stripTrailingZeros().toPlainString()
private fun clock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    return if (safe >= 3600) "%d:%02d:%02d".format(safe / 3600, (safe / 60) % 60, safe % 60)
    else "%02d:%02d".format(safe / 60, safe % 60)
}

@Composable
internal fun valueLabel(value: GymValue): String = when {
    value.seconds != null -> clock(value.seconds.toLong())
    value.grams != null -> stringResource(R.string.gym_reps_kg, value.reps ?: 0, kg(value.grams))
    else -> stringResource(R.string.gym_reps_value, value.reps ?: 0)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualTrainingPanel(state: GymState?, busy: Boolean, failed: Boolean, bpm: Int?, act: (GymAction) -> Unit, retry: () -> Unit) {
    val draft = state?.draft
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now by produceState(System.currentTimeMillis(), draft?.id, lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
        if (draft != null && lifecycle.isAtLeast(Lifecycle.State.STARTED)) while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (failed) {
            Text(stringResource(R.string.gym_save_failed), style = Omb.text.rowSub, color = Omb.colors.error)
            PillButton(stringResource(R.string.gym_reload), retry, enabled = !busy, style = PillStyle.TONAL)
        }
        if (state == null) return@Column
        if (draft == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                club.touchtech.openmemeband.ui.components.IconTile(R.drawable.ic_nav_workouts)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.gym_title), style = Omb.text.cardTitle, color = Omb.colors.text)
                    Text(stringResource(R.string.gym_intro), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                }
            }
            PillButton(stringResource(R.string.gym_start), { act(GymAction.Start) }, Modifier.fillMaxWidth(), enabled = !busy)
            return@Column
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(clock(draft.elapsedSeconds(now)), style = Omb.text.screenTitle, color = Omb.colors.text)
                if (bpm != null && bpm > 0) InfoChip(stringResource(R.string.workouts_value_bpm, bpm))
            }
            PillButton(stringResource(if (draft.pausedAt != null) R.string.gym_resume else R.string.gym_pause),
                { act(GymAction.TogglePause) }, style = PillStyle.TONAL, enabled = !busy)
        }
        val rest = draft.remainingRest(now)
        if (rest > 0) {
            TrainingRestCard(rest, !busy, act)
        }
        val slot = draft.slot
        if (slot != null) {
            val exercise = GymCatalog.get(slot.exerciseId)
            val block = checkNotNull(draft.selectedBlock)
            val previous = state.draft?.entries?.lastOrNull { it.slot.exerciseId == exercise.id }
                ?: state.history.firstNotNullOfOrNull { session -> session.entries.lastOrNull { it.slot.exerciseId == exercise.id } }
            Text(stringResource(R.string.gym_round, slot.round, gymName(exercise.id)), style = Omb.text.cardTitle, color = Omb.colors.text)
            if (previous != null) {
                Text(stringResource(R.string.gym_previous_actual, valueLabel(previous.value)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            if (block.exerciseIds.size > 1) {
                RowGroup(container = Omb.colors.surface) {
                    block.exerciseIds.forEach { id ->
                        row {
                            val completed = draft.entries.any { it.slot.blockId == block.id && it.slot.round == slot.round && it.slot.exerciseId == id }
                            ListRow(gymName(id), stringResource(when {
                                completed -> R.string.gym_set_completed
                                id == slot.exerciseId -> R.string.gym_set_current
                                else -> R.string.gym_set_next
                            }), trailing = {
                                if (completed) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                            })
                        }
                    }
                }
            }
            val measured = draft.cardioSeconds(now)
            if (exercise.measure == GymMeasure.DURATION) {
                if (measured == null) PillButton(stringResource(R.string.gym_cardio_start), { act(GymAction.StartCardio(slot)) },
                    Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy && rest == 0 && draft.pausedAt == null)
                else {
                    Text(stringResource(R.string.gym_cardio_elapsed, clock(measured.toLong())), style = Omb.text.rowTitle, color = Omb.colors.primary)
                    PillButton(stringResource(R.string.gym_cardio_cancel), { act(GymAction.CancelCardio) }, style = PillStyle.TEXT, enabled = !busy)
                }
            }
            key(slot) {
                SetFields(exercise, state.previous(exercise.id), measured, enabled = !busy && draft.pausedAt == null && rest == 0,
                    saveLabel = stringResource(R.string.gym_log), onSave = { act(GymAction.Record(slot, it)) })
            }
        }
        if (draft.blocks.isNotEmpty()) {
            Text(stringResource(R.string.gym_blocks_title), style = Omb.text.rowTitle, color = Omb.colors.text)
            RowGroup(container = Omb.colors.surface) {
                draft.blocks.forEach { block ->
                    row {
                        val label = block.exerciseIds.map { gymName(it) }.joinToString(" · ")
                        val count = draft.entries.count { it.slot.blockId == block.id }
                        val meta = stringResource(R.string.gym_block_meta, groupLabel(block.group), count)
                        ListRow(label, meta, enabled = !busy && draft.cardioStartedAt == null,
                            onClick = { act(GymAction.SelectBlock(block.id)) }, trailing = {
                                if (draft.selectedBlockId == block.id) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary)
                                else Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary)
                            })
                    }
                }
            }
        }
        if (gymCanAdd(draft)) PillButton(stringResource(R.string.gym_add), { adding = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL,
            icon = R.drawable.ic_add, enabled = !busy && draft.pausedAt == null && draft.cardioStartedAt == null)

        if (gymShowDefaultRest(draft, rest)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.gym_default_rest, draft.restSeconds), style = Omb.text.rowSub, color = Omb.colors.textSecondary, modifier = Modifier.weight(1f))
            PillButton("−15", { act(GymAction.SetRest(draft.restSeconds - 15)) }, style = PillStyle.TONAL, enabled = !busy)
            PillButton("+15", { act(GymAction.SetRest(draft.restSeconds + 15)) }, style = PillStyle.TONAL, enabled = !busy)
        }
        if (draft.entries.isNotEmpty()) {
            Text(stringResource(R.string.gym_logged), style = Omb.text.rowTitle, color = Omb.colors.text)
            RowGroup(container = Omb.colors.surface) {
                draft.entries.asReversed().forEach { entry ->
                    row {
                        ListRow(gymName(entry.slot.exerciseId), stringResource(R.string.gym_set_value, entry.slot.round, valueLabel(entry.value)),
                            enabled = !busy, onClick = { editing = entry.id }, trailing = {
                                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.gym_edit), tint = Omb.colors.textSecondary)
                            })
                    }
                }
            }
        }
        if (gymCanFinish(draft)) PillButton(stringResource(R.string.gym_finish), { act(GymAction.Finish) }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && draft.entries.isNotEmpty() && draft.cardioStartedAt == null)
        PillButton(stringResource(R.string.gym_discard), { discard = true }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    }
    if (adding && draft != null && state != null) PickExercises(state.recent(), onDismiss = { adding = false }) { group, ids ->
        act(GymAction.AddBlock(group, ids)); adding = false
    }
    val entry = draft?.entries?.firstOrNull { it.id == editing }
    if (entry != null) OmbSheet(onDismiss = { editing = null }) {
        Text(gymName(entry.slot.exerciseId), style = Omb.text.sheetTitle, color = Omb.colors.text)
        key(entry.id) {
            SetFields(GymCatalog.get(entry.slot.exerciseId), entry.value, null, !busy, stringResource(R.string.gym_save)) {
                act(GymAction.Correct(entry.id, it)); editing = null
            }
        }
    }
    if (discard && draft != null) OmbSheet(onDismiss = { discard = false }) {
        Text(stringResource(R.string.gym_discard_confirm), style = Omb.text.sheetTitle, color = Omb.colors.text)
        PillButton(stringResource(R.string.gym_discard), { act(GymAction.Discard); discard = false }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
        PillButton(stringResource(R.string.gym_cancel), { discard = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainingRestCard(rest: Int, enabled: Boolean, act: (GymAction) -> Unit) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.gym_rest_title), style = Omb.text.tileLabel, color = c.onMintContainer)
        Text(clock(rest.toLong()), style = Omb.text.figureL, color = c.onMintContainer)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillButton(stringResource(R.string.gym_minus_seconds), { act(GymAction.AdjustRest(-15)) }, style = PillStyle.TONAL, enabled = enabled)
            PillButton(stringResource(R.string.gym_plus_seconds), { act(GymAction.AdjustRest(15)) }, style = PillStyle.TONAL, enabled = enabled)
            PillButton(stringResource(R.string.gym_skip_rest), { act(GymAction.SkipRest) }, enabled = enabled)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetFields(exercise: GymExercise, initial: GymValue, measured: Int?, enabled: Boolean, saveLabel: String, onSave: (GymValue) -> Unit) {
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
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun NumberField(label: String, value: String, change: (String) -> Unit, modifier: Modifier, enabled: Boolean, decimal: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        OutlinedTextField(
            value = value, onValueChange = { change(it.filter { c -> c.isDigit() || (decimal && c in ".,") }.take(8)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
            shape = OmbShapes.small, textStyle = Omb.text.rowTitle.copy(color = Omb.colors.text),
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickExercises(recent: List<String>, onDismiss: () -> Unit, onPick: (GymGroup, List<String>) -> Unit) {
    var group by remember { mutableStateOf(GymGroup.SINGLE) }
    var selected by remember { mutableStateOf(emptyList<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    OmbSheet(onDismiss = onDismiss) {
        Text(stringResource(R.string.gym_add), style = Omb.text.sheetTitle, color = Omb.colors.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GymGroup.entries.forEach { option ->
                PillButton(groupLabel(option), { group = option; selected = emptyList() },
                    style = if (group == option) PillStyle.FILLED else PillStyle.TONAL)
            }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.gym_search)) }, shape = OmbShapes.small)
        val choices = (recent + GymCatalog.exercises.map { it.id }).distinct().map { id -> id to gymName(id) }
            .filter { (_, name) -> name.contains(query.trim(), ignoreCase = true) }
        if (recent.isNotEmpty() && query.isBlank()) Text(stringResource(R.string.gym_recent_first), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (selected.isNotEmpty()) {
            selected.forEachIndexed { index, id ->
                Text("${index + 1}. ${gymName(id)}", style = Omb.text.rowSub, color = Omb.colors.primary)
            }
            PillButton(stringResource(R.string.gym_add_group), { onPick(group, selected) }, Modifier.fillMaxWidth(), large = true,
                enabled = selected.size in group.minimum..group.maximum)
        }
        RowGroup {
            choices.forEach { (id, name) ->
                row {
                    ListRow(name, enabled = id in selected || selected.size < group.maximum, onClick = {
                        if (group == GymGroup.SINGLE) onPick(group, listOf(id))
                        else selected = if (id in selected) selected - id else (selected + id).take(group.maximum)
                    }, trailing = { if (id in selected) Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary) })
                }
            }
        }
    }
}

@Composable
internal fun ManualTrainingHistoryCard(session: GymSession) {
    var open by rememberSaveable(session.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RowGroup {
            row {
                ListRow(stringResource(R.string.gym_history_item), stringResource(R.string.gym_history_summary,
                    dayName(session.startMillis / 1000), clock(session.durationSeconds), session.entries.size),
                    onClick = { open = !open }, trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) })
            }
            if (open) session.blocks.forEach { block ->
                val entries = session.entries.filter { it.slot.blockId == block.id }
                if (entries.isNotEmpty()) {
                    row { ListRow(groupLabel(block.group), null) }
                    entries.forEach { entry ->
                        row {
                            ListRow(gymName(entry.slot.exerciseId),
                                stringResource(R.string.gym_set_value, entry.slot.round, valueLabel(entry.value)))
                        }
                    }
                }
            }
        }
        if (open) MuscleSummaryCard(session.entries)
    }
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
)
