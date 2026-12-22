package club.touchtech.openmemeband.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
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
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.ui.components.InfoChip
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.chartCard
import club.touchtech.openmemeband.ui.components.corners
import club.touchtech.openmemeband.ui.lists.ListsEntryViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbType
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LifestyleTileData(
    val body: List<BodyMeasurement> = emptyList(),
    val pressure: List<BloodPressureMeasurement> = emptyList(),
    val nutrition: Nutrients? = null,
    val water: Int? = null,
    val failed: Boolean = false,
)

@Composable
internal fun rememberLifestyleData(date: LocalDate): LifestyleTileData {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val changes by store.changes.collectAsStateWithLifecycle()
    // Pager pages are dated; never show a future measurement or today's food on yesterday's page.
    return produceState(LifestyleTileData(), store, date, changes) {
        value = try {
            withContext(Dispatchers.IO) {
                val end = date.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
                val diary = store.nutritionDay(date)
                LifestyleTileData(
                    body = store.bodyMeasurements(limit = 12, beforeExclusive = end).map { it.value }.asReversed(),
                    pressure = store.bloodPressureMeasurements(limit = 12, beforeExclusive = end).map { it.value }.asReversed(),
                    nutrition = diary.total.takeIf { diary.entries.isNotEmpty() },
                    water = store.nutritionWater(date).takeIf { it > 0 },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LifestyleTileData(failed = true)
        }
    }.value
}

/** Full-width overview in the same visual language as StepsTile, not a second diary. */
@Composable
internal fun NutritionActivityTile(date: LocalDate, data: LifestyleTileData, activeKcal: Int?) {
    val navigator = nav
    val c = Omb.colors
    val total = data.nutrition
    Column(
        Modifier.fillMaxWidth().chartCard(OmbShapes.tile).clip(OmbShapes.tile).background(c.sunContainer)
            .clickable(role = Role.Button) { navigator.openNutrition(date) }.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TileTitle(R.drawable.ic_restaurant, stringResource(R.string.tile_food_activity), c.onSunContainer)
            TileChevron(c.onSunContainer)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(total?.kcal?.let { formatInt(it.roundToInt()) } ?: "—", style = OmbType.figureXL, color = c.onSunContainer)
                Text(stringResource(R.string.tile_food_kcal), style = Omb.text.meta, color = c.onSunContainer)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(activeKcal?.let(::formatInt) ?: "—", style = OmbType.figureL, color = c.onSunContainer)
                Text(stringResource(R.string.tile_active_kcal), style = Omb.text.meta, color = c.onSunContainer, textAlign = TextAlign.End)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            data.water?.let { InfoChip(stringResource(R.string.nutrition_water_ml, it), R.drawable.ic_water_drop, content = c.onSunContainer) }
            Text(
                total?.let {
                    stringResource(R.string.nutrition_estimate_macros, formatInt(it.protein.roundToInt()), formatInt(it.fat.roundToInt()), formatInt(it.carbs.roundToInt()))
                } ?: stringResource(if (data.failed) R.string.lifestyle_error else R.string.tile_food_no_entries),
                style = Omb.text.meta, color = c.onSunContainer,
            )
        }
    }
}

/** Real measurement dates, native mirrored shapes, figures, arrows, chart and footer. */
@Composable
internal fun HouseholdTiles(data: LifestyleTileData) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        WeightTile(data.body, data.failed, Modifier.weight(1f))
        PressureTile(data.pressure, data.failed, Modifier.weight(1f))
    }
}

@Composable
private fun WeightTile(readings: List<BodyMeasurement>, failed: Boolean, modifier: Modifier) {
    val c = Omb.colors
    val navigator = nav
    val last = readings.lastOrNull()
    val color = c.onPrimaryContainer
    Tile(c.primaryContainer, corners(32.dp, 32.dp, 64.dp, 32.dp), modifier, onClick = { navigator.push(Route.BodyMeasurements) }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TileTitle(R.drawable.ic_scale, stringResource(R.string.tile_weight), color)
            TileChevron(color)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(last?.let { decimalWeight(it.weightKg) } ?: "—", style = OmbType.figureL, color = color, maxLines = 1)
            if (last != null) Text(stringResource(R.string.tile_kg), style = Omb.text.chip.copy(fontWeight = Omb.text.meta.fontWeight), color = color, modifier = Modifier.padding(bottom = 3.dp))
        }
        MetricSparkline(listOf(MetricSparkSeries(readings.map { it.timestamp to it.weightKg.toFloat() }, color)),
            stringResource(R.string.lifestyle_weight_trend), minRange = 1f)
        Spacer(Modifier.weight(1f))
        val fat = last?.fatMassKg
        if (fat != null && last != null) Text(stringResource(if (last.fatEstimate != null) R.string.tile_fat_estimated else R.string.tile_fat_mass, fat),
            style = Omb.text.meta, color = color)
        Text(last?.let { readingDate(it.timestamp) } ?: stringResource(if (failed) R.string.lifestyle_error else R.string.today_no_readings),
            style = Omb.text.meta, color = color)
    }
}

@Composable
private fun PressureTile(readings: List<BloodPressureMeasurement>, failed: Boolean, modifier: Modifier) {
    val c = Omb.colors
    val navigator = nav
    val last = readings.lastOrNull()
    val color = c.onRoseContainer
    Tile(c.roseContainer, corners(32.dp, 32.dp, 32.dp, 64.dp), modifier, end = true, onClick = { navigator.push(Route.BloodPressure) }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
            TileChevron(color)
            TileTitle(R.drawable.ic_monitor_heart, stringResource(R.string.tile_pressure), color)
        }
        Text(last?.let { "${it.systolicMmHg}/${it.diastolicMmHg}" } ?: "—", style = OmbType.figureL, color = color, maxLines = 1)
        MetricSparkline(
            listOf(
                MetricSparkSeries(readings.map { it.timestamp to it.systolicMmHg.toFloat() }, color),
                MetricSparkSeries(readings.map { it.timestamp to it.diastolicMmHg.toFloat() }, color.copy(alpha = 0.45f)),
            ), stringResource(R.string.tile_pressure_trend),
        )
        Spacer(Modifier.weight(1f))
        Text(last?.let { stringResource(R.string.tile_pressure_unit, readingDate(it.timestamp)) }
            ?: stringResource(if (failed) R.string.lifestyle_error else R.string.today_no_readings),
            style = Omb.text.meta, color = color, textAlign = TextAlign.End)
    }
}

private fun decimalWeight(value: Double): String = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

private fun readingDate(timestamp: Long): String =
    Instant.ofEpochSecond(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))

@Composable
internal fun CycleTodayTile(vm: ListsEntryViewModel = viewModel()) {
    val data by vm.cycle.collectAsStateWithLifecycle()
    val navigator = nav
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().chartCard(OmbShapes.tile).clip(OmbShapes.tile).background(c.roseContainer)
            .clickable(role = Role.Button) { navigator.push(Route.Cycle) }.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TileTitle(R.drawable.ic_water_drop, stringResource(R.string.cycle_title), c.onRoseContainer)
            TileChevron(c.onRoseContainer)
        }
        Text(stringResource(if (data.enabled) R.string.cycle_row_on else R.string.cycle_row_off), style = OmbType.figureM, color = c.onRoseContainer)
    }
}
