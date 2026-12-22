package club.touchtech.openmemeband.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.BloodPressureMeasurement
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.bloodPressureMeasurements
import club.touchtech.openmemeband.health.bodyMeasurements
import club.touchtech.openmemeband.health.nutritionDay
import club.touchtech.openmemeband.health.nutritionWater
import club.touchtech.openmemeband.ui.lists.ListsEntryViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class LifestyleTileData(
    val body: BodyMeasurement? = null,
    val pressure: BloodPressureMeasurement? = null,
    val calories: Double? = null,
    val water: Int? = null,
    val failed: Boolean = false,
)

@Composable
internal fun LifestyleTiles(date: LocalDate) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val changes by store.changes.collectAsStateWithLifecycle()
    // Pager pages are dated; never show a future measurement or today's food on yesterday's page.
    val data by produceState(LifestyleTileData(), store, date, changes) {
        value = try {
            withContext(Dispatchers.IO) {
                val end = date.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
                val diary = store.nutritionDay(date)
                LifestyleTileData(
                    body = store.bodyMeasurements(limit = 1, beforeExclusive = end).firstOrNull()?.value,
                    pressure = store.bloodPressureMeasurements(limit = 1, beforeExclusive = end).firstOrNull()?.value,
                    calories = diary.total.kcal.takeIf { diary.entries.isNotEmpty() },
                    water = store.nutritionWater(date).takeIf { it > 0 },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LifestyleTileData(failed = true)
        }
    }
    val navigator = nav
    val c = Omb.colors
    val body = data.body
    val pressure = data.pressure
    val empty = stringResource(if (data.failed) R.string.lifestyle_error else R.string.today_no_readings)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SummaryTile(
            R.drawable.ic_scale, stringResource(R.string.tile_weight),
            body?.let { stringResource(R.string.lifestyle_weight_value, it.weightKg) } ?: "—",
            body?.let {
                val mass = it.fatMassKg
                val dateLabel = readingDate(it.timestamp)
                if (mass != null) stringResource(
                    if (it.fatEstimate != null) R.string.tile_fat_estimated else R.string.tile_fat_mass,
                    mass,
                ) + " · " + dateLabel else dateLabel
            } ?: empty,
            c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f),
        ) { navigator.push(Route.BodyMeasurements) }
        SummaryTile(
            R.drawable.ic_monitor_heart, stringResource(R.string.tile_pressure),
            pressure?.let { "${it.systolicMmHg}/${it.diastolicMmHg}" } ?: "—",
            pressure?.let { stringResource(R.string.tile_pressure_unit, readingDate(it.timestamp)) } ?: empty,
            c.roseContainer, c.onRoseContainer, Modifier.weight(1f),
        ) { navigator.push(Route.BloodPressure) }
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SummaryTile(
            R.drawable.ic_restaurant, stringResource(R.string.nutrition_title),
            data.calories?.let { stringResource(R.string.nutrition_kcal_value, formatInt(it.roundToInt())) } ?: "—",
            stringResource(R.string.tile_nutrition_water, data.water?.let { stringResource(R.string.nutrition_water_ml, it) } ?: "—"),
            c.sunContainer, c.onSunContainer, Modifier.weight(1f),
        ) { navigator.push(Route.Nutrition(date)) }
    }
}

private fun readingDate(timestamp: Long): String =
    Instant.ofEpochSecond(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))

@Composable
internal fun CycleTodayTile(vm: ListsEntryViewModel = viewModel()) {
    val data by vm.cycle.collectAsStateWithLifecycle()
    val navigator = nav
    val c = Omb.colors
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        SummaryTile(
            R.drawable.ic_water_drop, stringResource(R.string.cycle_title),
            stringResource(if (data.enabled) R.string.cycle_row_on else R.string.cycle_row_off),
            stringResource(R.string.tile_cycle_journal),
            c.roseContainer, c.onRoseContainer, Modifier.weight(1f),
        ) { navigator.push(Route.Cycle) }
    }
}
