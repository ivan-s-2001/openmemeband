package club.touchtech.openmemeband.ui.measurements

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.BloodPressureMeasurement
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.MeasurementSource
import club.touchtech.openmemeband.health.RecordedBloodPressure
import club.touchtech.openmemeband.health.RecordedBodyMeasurement
import club.touchtech.openmemeband.health.bloodPressureMeasurements
import club.touchtech.openmemeband.health.bodyMeasurements
import club.touchtech.openmemeband.health.deleteBloodPressure
import club.touchtech.openmemeband.health.deleteBodyMeasurement
import club.touchtech.openmemeband.health.recordBloodPressure
import club.touchtech.openmemeband.health.recordBodyMeasurement
import club.touchtech.openmemeband.ui.LocalSnackbar
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.settings.ageYears
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class MeasurementRows(
    val body: List<RecordedBodyMeasurement> = emptyList(),
    val pressure: List<RecordedBloodPressure> = emptyList(),
    val failed: Boolean = false,
    val loaded: Boolean = false,
)

@Composable
private fun rememberMeasurementRows(store: HealthStore, body: Boolean): MeasurementRows {
    val changes by (if (body) store.bodyChanges else store.changes).collectAsStateWithLifecycle()
    return produceState(MeasurementRows(), store, changes, body) {
        try {
            value = withContext(Dispatchers.IO) {
                if (body) MeasurementRows(body = readBodyHistory(store), loaded = true)
                else MeasurementRows(pressure = store.bloodPressureMeasurements(), loaded = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value = value.copy(failed = true, loaded = true)
        }
    }.value
}

/** Load all history in bounded batches; adjacent pages can share the same timestamp. */
private fun readBodyHistory(store: HealthStore): List<RecordedBodyMeasurement> = buildList {
    val size = 500
    var timestamp = Long.MAX_VALUE
    var beforeId: Long? = null
    while (true) {
        val page = store.bodyMeasurements(size, timestamp, beforeId)
        addAll(page)
        if (page.size < size) break
        val last = page.last()
        timestamp = last.value.timestamp
        beforeId = last.id
    }
}

@Composable
fun MeasurementsScreen(body: Boolean, features: FeaturesViewModel = viewModel(), asTab: Boolean = false) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val rows = rememberMeasurementRows(store, body)
    val navigator = nav
    val settings by features.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val error = stringResource(R.string.lifestyle_error)
    var adding by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Long?>(null) }
    var range by rememberSaveable { mutableStateOf(BodyRange.QUARTER) }
    var metric by rememberSaveable { mutableStateOf(BodyMetric.WEIGHT) }
    fun write(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                adding = false
                deleting = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                snackbar.showSnackbar(error)
            } finally {
                busy = false
            }
        }
    }
    val content: LazyListScope.() -> Unit = {
        if (asTab) item {
            TabHeader(stringResource(R.string.nutrition_app_weight)) {
                if (!BuildConfig.NUTRITION_ONLY) IconButton(onClick = { navigator.push(Route.Settings) }) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings_title), tint = Omb.colors.text)
                }
            }
        }
        if (body) {
            val goals = settings.lifestyleGoals
            bodyMetricContent(
                records = rows.body, loaded = rows.loaded, failed = rows.failed,
                range = range, onRange = { range = it }, metric = metric, onMetric = { metric = it },
                goals = goals, age = ageYears(settings.profile?.birthday, LocalDate.now()), height = settings.profile?.heightCm,
                onAdd = { adding = true }, onScale = { navigator.push(Route.ScaleDevice) },
                onGoal = { editingGoal = true }, onDelete = { deleting = it },
            )
        } else {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (rows.pressure.isNotEmpty()) {
                        val p = rows.pressure.first().value
                        Text(stringResource(R.string.lifestyle_pressure_value, p.systolicMmHg, p.diastolicMmHg), style = Omb.text.figureL, color = Omb.colors.text)
                        p.pulseBpm?.let { Text(stringResource(R.string.lifestyle_pulse_value, it), style = Omb.text.body, color = Omb.colors.textSecondary) }
                        Text(measurementDate(p.timestamp) + " · " + sourceName(p.source), style = Omb.text.meta, color = Omb.colors.textSecondary)
                    } else {
                        Text(stringResource(R.string.lifestyle_empty), style = Omb.text.cardTitle, color = Omb.colors.text)
                    }
                    if (rows.failed) Text(error, style = Omb.text.meta, color = Omb.colors.textSecondary)
                    PillButton(stringResource(R.string.lifestyle_add), onClick = { adding = true }, icon = R.drawable.ic_add, large = true)
                    Text(stringResource(R.string.lifestyle_pressure_explain), style = Omb.text.meta, color = Omb.colors.textSecondary)
                }
            }
            item { SectionTitle(stringResource(R.string.lifestyle_history)) }
            items(rows.pressure, key = { "pressure_${it.id}" }) { record ->
                val v = record.value
                val sub = listOfNotNull(measurementDate(v.timestamp), sourceName(v.source),
                    v.pulseBpm?.let { stringResource(R.string.lifestyle_pulse_value, it) },
                    v.userSlot?.let { stringResource(R.string.lifestyle_slot, it) }).joinToString(" · ")
                RowGroup {
                    row {
                        ListRow(stringResource(R.string.lifestyle_pressure_value, v.systolicMmHg, v.diastolicMmHg), sub,
                            trailing = { PillButton(stringResource(R.string.lifestyle_delete), onClick = { deleting = record.id }, style = PillStyle.TEXT) })
                    }
                }
            }
        }
    }

    if (asTab) TabScreen(content = content)
    else PushedScreen(stringResource(if (body) R.string.lifestyle_body else R.string.lifestyle_pressure), onBack = { navigator.back() }, content = content)

    if (body && editingGoal) WeightGoalEditor(settings.lifestyleGoals, rows.body.firstOrNull()?.value?.weightKg,
        ageYears(settings.profile?.birthday, LocalDate.now()), settings.profile?.heightCm, busy, onSave = { direction, target, pace, motivation ->
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        features.saveWeightGoal(direction, target, pace, motivation)
                        editingGoal = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        snackbar.showSnackbar(error)
                    } finally {
                        busy = false
                    }
                }
            }
        }, onDismiss = { if (!busy) editingGoal = false })
    if (adding) MeasurementEditor(body, busy, onDismiss = { if (!busy) adding = false },
        onBody = { value -> write { store.recordBodyMeasurement(value) } },
        onPressure = { value -> write { store.recordBloodPressure(value) } })
    deleting?.let { id ->
        OmbDialog(onDismiss = { if (!busy) deleting = null },
            title = { Text(stringResource(R.string.lifestyle_delete_title)) },
            confirmButton = {
                PillButton(stringResource(R.string.lifestyle_delete), onClick = {
                    write { if (body) store.deleteBodyMeasurement(id) else store.deleteBloodPressure(id) }
                }, enabled = !busy)
            },
            dismissButton = { PillButton(stringResource(R.string.lifestyle_cancel), onClick = { deleting = null }, enabled = !busy, style = PillStyle.TEXT) }) {
            Text(stringResource(R.string.lifestyle_delete_message))
        }
    }
}

@Composable
private fun MeasurementEditor(body: Boolean, busy: Boolean, onDismiss: () -> Unit,
    onBody: (BodyMeasurement) -> Unit, onPressure: (BloodPressureMeasurement) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var pulse by remember { mutableStateOf("") }
    val weight = first.replace(',', '.').toDoubleOrNull()
    val fat = second.replace(',', '.').toDoubleOrNull()
    val systolic = first.toIntOrNull()
    val diastolic = second.toIntOrNull()
    val heart = pulse.toIntOrNull()
    val now = Instant.now().epochSecond
    val weightRecord = if (body && weight != null && (second.isBlank() || fat != null))
        runCatching { BodyMeasurement(now, weight, fat) }.getOrNull() else null
    val pressureRecord = if (!body && systolic != null && diastolic != null && (pulse.isBlank() || heart != null))
        runCatching { BloodPressureMeasurement(now, systolic, diastolic, heart) }.getOrNull() else null
    OmbSheet(onDismiss) {
        Text(stringResource(R.string.lifestyle_add), style = Omb.text.sheetTitle, color = Omb.colors.text)
        MeasurementField(stringResource(if (body) R.string.lifestyle_weight else R.string.lifestyle_systolic), first, body) { first = it }
        MeasurementField(stringResource(if (body) R.string.lifestyle_fat else R.string.lifestyle_diastolic), second, body) { second = it }
        if (!body) MeasurementField(stringResource(R.string.lifestyle_pulse), pulse, false) { pulse = it }
        PillButton(stringResource(R.string.lifestyle_save), onClick = {
            weightRecord?.let { onBody(it.copy(timestamp = Instant.now().epochSecond)) }
            pressureRecord?.let { onPressure(it.copy(timestamp = Instant.now().epochSecond)) }
        }, large = true, enabled = !busy && (weightRecord != null || pressureRecord != null), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun MeasurementField(label: String, value: String, decimal: Boolean, onChange: (String) -> Unit) {
    if (decimal) {
        FilledField(label, value, onChange,
            keyboardType = KeyboardType.Decimal, focusUnderlineOnly = true,
            inputTransformation = InputTransformation {
                for (i in length - 1 downTo 0) {
                    if (asCharSequence()[i].let { !it.isDigit() && it != '.' && it != ',' }) delete(i, i + 1)
                }
                if (length > 10) delete(10, length)
            })
        return
    }
    OutlinedTextField(value = value, onValueChange = { input ->
        onChange(input.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(10))
    }, label = { Text(label) }, singleLine = true, shape = OmbShapes.small,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
}

internal fun measurementDate(timestamp: Long): String = Instant.ofEpochSecond(timestamp)
    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
internal fun measurementDay(timestamp: Long): String = Instant.ofEpochSecond(timestamp)
    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))

@Composable
internal fun sourceName(source: MeasurementSource): String = stringResource(when (source) {
    MeasurementSource.MANUAL -> R.string.lifestyle_manual
    MeasurementSource.BLE -> R.string.lifestyle_ble
    MeasurementSource.HEALTH_CONNECT -> R.string.lifestyle_health_connect
})
