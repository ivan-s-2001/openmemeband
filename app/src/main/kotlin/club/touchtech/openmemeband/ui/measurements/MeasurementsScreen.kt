package club.touchtech.openmemeband.ui.measurements

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.HouseholdMeasurementImport
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import java.time.Instant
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
)

@Composable
private fun rememberMeasurementRows(store: HealthStore, limit: Int = 200): MeasurementRows {
    val changes by store.changes.collectAsStateWithLifecycle()
    return produceState(MeasurementRows(), store, changes, limit) {
        try {
            value = withContext(Dispatchers.IO) {
                MeasurementRows(store.bodyMeasurements(limit), store.bloodPressureMeasurements(limit))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value = value.copy(failed = true)
        }
    }.value
}

/** Native Today section. No connection or separate account is required. */
@Composable
fun LifestyleDashboard() {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val rows = rememberMeasurementRows(store, limit = 1)
    val navigator = nav
    val body = rows.body.firstOrNull()?.value
    val pressure = rows.pressure.firstOrNull()?.value
    val noData = stringResource(R.string.lifestyle_empty)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.lifestyle_title))
        RowGroup {
            row {
                NavRow(stringResource(R.string.lifestyle_body),
                    body?.let { stringResource(R.string.lifestyle_weight_value, it.weightKg) } ?: noData,
                    R.drawable.ic_fitness_center, onClick = { navigator.push(Route.BodyMeasurements) })
            }
            row {
                NavRow(stringResource(R.string.lifestyle_pressure),
                    pressure?.let { stringResource(R.string.lifestyle_pressure_value, it.systolicMmHg, it.diastolicMmHg) } ?: noData,
                    R.drawable.ic_monitor_heart, onClick = { navigator.push(Route.BloodPressure) })
            }
            row {
                NavRow(stringResource(R.string.lifestyle_nutrition),
                    stringResource(R.string.lifestyle_nutrition_sub),
                    R.drawable.ic_favorite, onClick = { navigator.push(Route.Nutrition) })
            }
        }
    }
}

@Composable
fun MeasurementsScreen(body: Boolean, features: FeaturesViewModel = viewModel()) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val rows = rememberMeasurementRows(store)
    val navigator = nav
    val settings by features.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val error = stringResource(R.string.lifestyle_error)
    var adding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Long?>(null) }
    val latest = rows.body.firstOrNull()?.value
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
    PushedScreen(stringResource(if (body) R.string.lifestyle_body else R.string.lifestyle_pressure),
        onBack = { navigator.back() }) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (body && latest != null) {
                    Text(stringResource(R.string.lifestyle_weight_value, latest.weightKg), style = Omb.text.figureL, color = Omb.colors.text)
                    latest.bodyFatPercent?.let { Text(stringResource(if (latest.fatEstimate != null) R.string.lifestyle_fat_estimated else R.string.lifestyle_fat_value, it), style = Omb.text.body, color = Omb.colors.textSecondary) }
                    latest.fatMassKg?.let { Text(stringResource(if (latest.fatEstimate != null) R.string.lifestyle_fat_mass_estimated else R.string.lifestyle_fat_mass, it), style = Omb.text.body, color = Omb.colors.text) }
                    latest.impedanceOhms?.let { Text(stringResource(R.string.lifestyle_impedance, it), style = Omb.text.meta, color = Omb.colors.textSecondary) }
                    Text(measurementDate(latest.timestamp) + " · " + sourceName(latest.source), style = Omb.text.meta, color = Omb.colors.textSecondary)
                } else if (!body && rows.pressure.isNotEmpty()) {
                    val p = rows.pressure.first().value
                    Text(stringResource(R.string.lifestyle_pressure_value, p.systolicMmHg, p.diastolicMmHg), style = Omb.text.figureL, color = Omb.colors.text)
                    p.pulseBpm?.let { Text(stringResource(R.string.lifestyle_pulse_value, it), style = Omb.text.body, color = Omb.colors.textSecondary) }
                    Text(measurementDate(p.timestamp) + " · " + sourceName(p.source), style = Omb.text.meta, color = Omb.colors.textSecondary)
                } else {
                    Text(stringResource(R.string.lifestyle_empty), style = Omb.text.cardTitle, color = Omb.colors.text)
                }
                if (rows.failed) Text(error, style = Omb.text.meta, color = Omb.colors.textSecondary)
                PillButton(stringResource(R.string.lifestyle_add), onClick = { adding = true }, icon = R.drawable.ic_add, large = true)
                Text(stringResource(if (body) R.string.lifestyle_body_explain else R.string.lifestyle_pressure_explain),
                    style = Omb.text.meta, color = Omb.colors.textSecondary)
            }
        }
        if (body) item {
            HouseholdMeasurementImport(body,
                profile = settings.profile,
                onBody = { value -> write { store.recordBodyMeasurement(value) } },
                onBloodPressure = { value -> write { store.recordBloodPressure(value) } })
        }
        if (body) {
            if (rows.body.size >= 2) item { WeightTrend(rows.body.map { it.value }.take(30).asReversed()) }
            item {
                RowGroup {
                    val profile = settings.profile
                    row {
                        NavRow(stringResource(R.string.lifestyle_profile_open),
                            latest?.let { stringResource(R.string.lifestyle_weight_value, it.weightKg) }
                                ?: profile?.let { stringResource(R.string.lifestyle_profile_weight, it.weightKg.toDouble()) }
                                ?: stringResource(R.string.lifestyle_profile_missing),
                            onClick = { navigator.push(Route.SettingsSub(SettingsPage.PROFILE)) })
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.lifestyle_history)) }
        if (body) {
            items(rows.body, key = { "body_${it.id}" }) { record ->
                val v = record.value
                RowGroup {
                    row {
                        ListRow(stringResource(R.string.lifestyle_weight_value, v.weightKg),
                            listOfNotNull(measurementDate(v.timestamp), sourceName(v.source),
                                v.fatMassKg?.let { stringResource(if (v.fatEstimate != null) R.string.lifestyle_fat_mass_estimated else R.string.lifestyle_fat_mass, it) }).joinToString(" · "),
                            trailing = { PillButton(stringResource(R.string.lifestyle_delete), onClick = { deleting = record.id }, style = PillStyle.TEXT) })
                    }
                }
            }
        } else {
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
    OutlinedTextField(value = value, onValueChange = { input ->
        onChange(input.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(10))
    }, label = { Text(label) }, singleLine = true, shape = OmbShapes.small,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
}

/** The x-axis is actual measurement time, not one fake point for each day. */
@Composable
private fun WeightTrend(points: List<BodyMeasurement>) {
    val color = Omb.colors.primary
    val start = points.first().timestamp
    val end = points.last().timestamp
    val weightMin = points.minOf { it.weightKg } - 0.5
    val weightMax = points.maxOf { it.weightKg } + 0.5
    Column(Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.lifestyle_weight_trend), style = Omb.text.cardTitle, color = Omb.colors.text)
        Canvas(Modifier.fillMaxWidth().height(100.dp)) {
            val inset = 5.dp.toPx()
            val positions = points.mapIndexed { index, value ->
                val x = if (end == start) index.toDouble() / (points.size - 1) else (value.timestamp - start).toDouble() / (end - start)
                val y = (weightMax - value.weightKg) / (weightMax - weightMin)
                Offset(inset + x.toFloat() * (size.width - 2 * inset),
                    inset + y.toFloat() * (size.height - 2 * inset))
            }
            positions.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, strokeWidth = 2.dp.toPx()) }
            positions.forEach { drawCircle(color, radius = 3.dp.toPx(), center = it) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(measurementDay(start), style = Omb.text.meta, color = Omb.colors.textSecondary)
            Text(measurementDay(end), style = Omb.text.meta, color = Omb.colors.textSecondary)
        }
    }
}

private fun measurementDate(timestamp: Long): String = Instant.ofEpochSecond(timestamp)
    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
private fun measurementDay(timestamp: Long): String = Instant.ofEpochSecond(timestamp)
    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))

@Composable
private fun sourceName(source: MeasurementSource): String = stringResource(when (source) {
    MeasurementSource.MANUAL -> R.string.lifestyle_manual
    MeasurementSource.BLE -> R.string.lifestyle_ble
    MeasurementSource.HEALTH_CONNECT -> R.string.lifestyle_health_connect
})
