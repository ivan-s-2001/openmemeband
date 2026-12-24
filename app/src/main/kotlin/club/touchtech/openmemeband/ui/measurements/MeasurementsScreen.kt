package club.touchtech.openmemeband.ui.measurements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.WeightGoalFacts
import club.touchtech.openmemeband.features.WeightGoalProgress
import club.touchtech.openmemeband.features.weightGoalProgress
import club.touchtech.openmemeband.features.weightTargetAllowed
import club.touchtech.openmemeband.health.BloodPressureMeasurement
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.MeasurementSource
import club.touchtech.openmemeband.health.RecordedBloodPressure
import club.touchtech.openmemeband.health.RecordedBodyMeasurement
import club.touchtech.openmemeband.health.bloodPressureMeasurements
import club.touchtech.openmemeband.health.bodyChartBounds
import club.touchtech.openmemeband.health.bodyMeasurements
import club.touchtech.openmemeband.health.correctFutureBodyDate
import club.touchtech.openmemeband.health.deleteBloodPressure
import club.touchtech.openmemeband.health.deleteBodyMeasurement
import club.touchtech.openmemeband.health.recordBloodPressure
import club.touchtech.openmemeband.health.recordBodyMeasurement
import club.touchtech.openmemeband.ui.LocalSnackbar
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.DeleteIconButton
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
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.components.numericInput
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.devices.ScaleRegistration
import club.touchtech.openmemeband.ui.devices.ScaleWeighingViewModel
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.scaleHasPermissions
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.settings.ageYears
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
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
    val moreBody: Boolean = false,
    val moreFuture: Boolean = false,
)

@Composable
private fun rememberMeasurementRows(store: HealthStore, body: Boolean, limit: Int): MeasurementRows {
    val changes by (if (body) store.bodyChanges else store.changes).collectAsStateWithLifecycle()
    return produceState(MeasurementRows(), store, changes, body, limit) {
        try {
            value = withContext(Dispatchers.IO) {
                if (body) readBodyHistory(store, limit)
                else MeasurementRows(pressure = store.bloodPressureMeasurements(), loaded = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value = value.copy(failed = true, loaded = true)
        }
    }.value
}

/** Only the explicit history browser retains loaded pages. */
private fun readBodyHistory(store: HealthStore, limit: Int): MeasurementRows {
    val now = Instant.now().epochSecond
    val current = ArrayList<RecordedBodyMeasurement>()
    val future = ArrayList<RecordedBodyMeasurement>()
    store.forEachBodyPage(now = now) { record ->
        current.add(record)
        current.size <= limit
    }
    store.forEachBodyPage(now = now, from = now + 1, includeFuture = true) { record ->
        future.add(record)
        future.size <= limit
    }
    return MeasurementRows(body = future.take(limit) + current.take(limit), loaded = true,
        moreBody = current.size > limit, moreFuture = future.size > limit)
}

/** Fixed cursor pages; stop immediately when visitor has enough records. */
private fun HealthStore.forEachBodyPage(now: Long, from: Long = 1, withFat: Boolean = false, includeFuture: Boolean = false,
    visit: (RecordedBodyMeasurement) -> Boolean) {
    var timestamp = if (includeFuture) Long.MAX_VALUE else now + 1
    var beforeId: Long? = null
    while (true) {
        val page = bodyMeasurements(500, timestamp, beforeId, includeFuture, from, withFat)
        if (page.any { !visit(it) }) return
        if (page.size < 500) return
        val last = page.last()
        timestamp = last.value.timestamp
        beforeId = last.id
    }
}

private data class BodyOverview(val latest: BodyMeasurement?, val composition: BodyMeasurement?, val goal: WeightGoalProgress)

@Composable
private fun rememberBodyOverview(store: HealthStore, enabled: Boolean, goals: HealthLifestyleGoals,
    age: Int?, height: Int?): Result<BodyOverview>? {
    val changes by store.bodyChanges.collectAsStateWithLifecycle()
    return key(store, enabled, changes, goals, age, height) {
        produceState<Result<BodyOverview>?>(null) {
            if (!enabled) return@produceState
            value = try { Result.success(withContext(Dispatchers.IO) {
                val now = Instant.now().epochSecond
                val zone = ZoneId.systemDefault()
                val facts = WeightGoalFacts(goals.weightGoalStartedAt, now, zone)
                val latest = store.bodyMeasurements(1, now + 1).firstOrNull()?.value
                val composition = store.bodyMeasurements(1, now + 1, withFatOnly = true).firstOrNull()?.value
                // Only observations from this goal onward plus the actual latest one are needed.
                store.forEachBodyPage(now) { row ->
                    if (row.value.weightKg in 20.0..300.0) {
                        facts.accept(row.value)
                        false
                    } else true
                }
                val start = goals.weightGoalStartedAt?.takeIf { it <= now }
                if (start != null) {
                    val goalFacts = WeightGoalFacts(start, now, zone)
                    store.forEachBodyPage(now, start) { goalFacts.accept(it.value); true }
                    // If no goal-period data exist, fall back to the latest observation outside the period.
                    if (goalFacts.latest != null) {
                        val adult = age != null && age in 20..120 && height != null &&
                            weightTargetAllowed(goals.bodyDirection, goals.targetWeightKg, age, height, null, goals)
                        return@withContext BodyOverview(latest, composition, weightGoalProgress(goals, goalFacts, now, zone, adult))
                    }
                }
                val adult = age != null && age in 20..120 && height != null &&
                    weightTargetAllowed(goals.bodyDirection, goals.targetWeightKg, age, height, null, goals)
                BodyOverview(latest, composition, weightGoalProgress(goals, facts, now, zone, adult))
            }) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
        }.value
    }
}

@Composable
private fun rememberBodyChart(store: HealthStore, enabled: Boolean, range: BodyRange, metric: BodyMetric): BodyChartSnapshot? {
    val changes by store.bodyChanges.collectAsStateWithLifecycle()
    return key(store, enabled, changes, range, metric) {
        produceState<BodyChartSnapshot?>(null) {
            if (!enabled) return@produceState
            value = null
            value = try { withContext(Dispatchers.IO) {
                val now = Instant.now().epochSecond
                val latest = store.bodyMeasurements(1, now + 1).firstOrNull()?.value ?: return@withContext BodyChartSnapshot(emptyList(), 0)
                val zone = ZoneId.systemDefault()
                val from = range.days?.let {
                    Instant.ofEpochSecond(latest.timestamp).atZone(zone).toLocalDate()
                        .minusDays(it - 1).atStartOfDay(zone).toEpochSecond()
                } ?: 1L
                val fat = metric != BodyMetric.WEIGHT
                // Derived metrics can be absent even from a row with fat. Find actual metric
                // endpoints with a bounded first pass, without loading the history into memory.
                val bounds = if (metric.requiresLegacy) {
                    var first: Long? = null
                    var last: Long? = null
                    store.forEachBodyPage(now, from, withFat = true) { row ->
                        if (metric.value(row.value) != null) {
                            first = row.value.timestamp
                            if (last == null) last = row.value.timestamp
                        }
                        true
                    }
                    first?.let { it to requireNotNull(last) }
                } else store.bodyChartBounds(from, now, fat)
                if (bounds == null) return@withContext BodyChartSnapshot(emptyList(), 0)
                val collector = BodyChartCollector(metric, bounds.first, bounds.second)
                store.forEachBodyPage(now, from, fat) { collector.accept(it.value); true }
                collector.finish()
            } } catch (e: CancellationException) { throw e } catch (_: Exception) { BodyChartSnapshot(emptyList(), 0, failed = true) }
        }.value
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeasurementsScreen(body: Boolean, features: FeaturesViewModel = viewModel(), asTab: Boolean = false) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    var historyLimit by rememberSaveable { mutableStateOf(200) }
    val rows = rememberMeasurementRows(store, body, historyLimit)
    val navigator = nav
    val scale: ScaleWeighingViewModel = viewModel()
    val registration = remember(context) { ScaleRegistration(context) }
    val settings by features.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val error = stringResource(R.string.lifestyle_error)
    var adding by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var correcting by rememberSaveable { mutableStateOf<Long?>(null) }
    var range by rememberSaveable { mutableStateOf(BodyRange.QUARTER) }
    var metric by rememberSaveable { mutableStateOf(BodyMetric.WEIGHT) }
    val age = ageYears(settings.profile?.birthday, LocalDate.now())
    val overviewResult = rememberBodyOverview(store, body, settings.lifestyleGoals, age, settings.profile?.heightCm)
    val overview = overviewResult?.getOrNull()
    val chart = rememberBodyChart(store, body, range, metric)
    androidx.compose.runtime.SideEffect { navigator.setManualMeasurementEditing(adding || correcting != null) }
    fun write(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                adding = false
                navigator.setManualMeasurementEditing(false)
                deleting = null
                correcting = null
                details = null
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
                records = rows.body, loaded = rows.loaded && overviewResult != null, failed = rows.failed || overviewResult?.isFailure == true,
                latest = overview?.latest, composition = overview?.composition, goalProgress = overview?.goal, chart = chart,
                moreHistory = rows.moreBody || rows.moreFuture, onMoreHistory = { historyLimit += 200 },
                range = range, onRange = { range = it }, metric = metric, onMetric = { metric = it },
                goals = goals, age = ageYears(settings.profile?.birthday, LocalDate.now()), height = settings.profile?.heightCm, sex = settings.profile?.sex,
                onAdd = { choosing = true },
                onGoal = { navigator.push(Route.SettingsSub(club.touchtech.openmemeband.ui.nav.SettingsPage.PROFILE_BODY)) }, onDetails = { details = it },
            )
        } else {
            item {
                Column(
                    Modifier.fillMaxWidth().ombSurface(Omb.colors.surfaceContainer, OmbShapes.group).padding(16.dp),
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
                    PillButton(stringResource(R.string.lifestyle_add), onClick = { navigator.setManualMeasurementEditing(true); adding = true }, icon = R.drawable.ic_add, large = true)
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
                            trailing = { DeleteIconButton(stringResource(R.string.lifestyle_delete), { deleting = record.id }) })
                    }
                }
            }
        }
    }

    if (asTab) TabScreen(content = content)
    else PushedScreen(stringResource(if (body) R.string.lifestyle_body else R.string.lifestyle_pressure), onBack = { navigator.back() }, content = content)

    if (body && choosing) OmbSheet({ choosing = false }) {
        Text(stringResource(R.string.body_metric_add), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            row {
                NavRow(stringResource(R.string.body_metric_scale_open), stringResource(R.string.body_metric_scale_hint), icon = R.drawable.ic_scale, onClick = {
                    choosing = false
                    val device = registration.current()
                    if (device != null && scaleHasPermissions(context)) {
                        scale.startManual(device)
                        navigator.push(Route.ScaleWeighing)
                    } else navigator.push(Route.ScaleDevice)
                })
            }
            row {
                NavRow(stringResource(R.string.body_metric_manual_add), icon = R.drawable.ic_edit, onClick = {
                    choosing = false
                    navigator.setManualMeasurementEditing(true)
                    adding = true
                })
            }
        }
    }
    details?.let { id ->
        rows.body.firstOrNull { it.id == id }?.let { record ->
            val reading = record.value
            OmbSheet({ details = null }) {
                Text(stringResource(R.string.lifestyle_weight_value, reading.weightKg), style = Omb.text.sheetTitle, color = Omb.colors.text)
                Text(measurementDate(reading.timestamp) + " · " + sourceName(reading.source), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                reading.bodyFatPercent?.let { percent ->
                    Text(stringResource(if (reading.fatEstimate != null) R.string.body_metric_fat_estimated_percent else R.string.body_metric_fat_recorded_percent, percent),
                        style = Omb.text.rowTitle, color = Omb.colors.text)
                }
                compositionMasses(reading)?.let {
                    Text(stringResource(R.string.body_analysis_fat_mass, it.fatKg), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    Text(stringResource(R.string.body_analysis_lean, it.fatFreeKg), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                }
                BodyExtraComposition(reading)
                reading.impedanceOhms?.let {
                    Text(stringResource(R.string.body_analysis_impedance, it), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                }
                if (reading.fatEstimate != null) Text(stringResource(R.string.scale_estimate_note), style = Omb.text.meta, color = Omb.colors.textSecondary)
                if (reading.timestamp > Instant.now().epochSecond) {
                    Text(stringResource(R.string.body_future_explain), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    PillButton(stringResource(R.string.body_future_correct), { correcting = id; details = null }, Modifier.fillMaxWidth(), enabled = !busy)
                }
                DeleteButton(stringResource(R.string.lifestyle_delete), {
                    details = null
                    deleting = id
                }, Modifier.fillMaxWidth())
            }
        }
    }
    if (adding) MeasurementEditor(body, busy, onDismiss = {
        if (!busy) {
            adding = false
            navigator.setManualMeasurementEditing(false)
        }
    },
        onBody = { value -> write { store.recordBodyMeasurement(value) } },
        onPressure = { value -> write { store.recordBloodPressure(value) } })
    correcting?.let { id ->
        rows.body.firstOrNull { it.id == id }?.let { record ->
            val today = LocalDate.now()
            val todayUtc = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val state = rememberDatePickerState(initialSelectedDateMillis = todayUtc, yearRange = 1970..today.year,
                selectableDates = object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in 86_400_000L..todayUtc
                    override fun isSelectableYear(year: Int) = year <= today.year
                })
            DatePickerDialog(onDismissRequest = { if (!busy) correcting = null },
                confirmButton = {
                    TextButton(onClick = {
                        val day = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                            ?: return@TextButton
                        val zone = ZoneId.systemDefault()
                        val originalTime = Instant.ofEpochSecond(record.value.timestamp).atZone(zone).toLocalTime()
                        val now = Instant.now().epochSecond
                        val timestamp = minOf(day.atTime(originalTime).atZone(zone).toEpochSecond(), now)
                        write { store.correctFutureBodyDate(id, timestamp, now) }
                    }, enabled = !busy && state.selectedDateMillis != null) { Text(stringResource(R.string.lifestyle_save)) }
                },
                dismissButton = { TextButton(onClick = { correcting = null }, enabled = !busy) { Text(stringResource(R.string.lifestyle_cancel)) } },
            ) { DatePicker(state = state) }
        }
    }
    deleting?.let { id ->
        OmbDialog(onDismiss = { if (!busy) deleting = null },
            title = { Text(stringResource(R.string.lifestyle_delete_title)) },
            confirmButton = {
                DeleteButton(stringResource(R.string.lifestyle_delete), {
                    write { if (body) store.deleteBodyMeasurement(id) else store.deleteBloodPressure(id) }
                }, enabled = !busy, confirmed = true)
            },
            dismissButton = { PillButton(stringResource(R.string.lifestyle_cancel), onClick = { deleting = null }, enabled = !busy, style = PillStyle.TEXT) }) {
            Text(stringResource(R.string.lifestyle_delete_message))
        }
    }
}

@Composable
private fun MeasurementEditor(body: Boolean, busy: Boolean, onDismiss: () -> Unit,
    onBody: (BodyMeasurement) -> Unit, onPressure: (BloodPressureMeasurement) -> Unit) {
    var first by rememberSaveable { mutableStateOf("") }
    var second by rememberSaveable { mutableStateOf("") }
    var pulse by rememberSaveable { mutableStateOf("") }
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
    FilledField(label, value, onChange,
        keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
        focusUnderlineOnly = true, inputTransformation = numericInput(10, decimal))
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
