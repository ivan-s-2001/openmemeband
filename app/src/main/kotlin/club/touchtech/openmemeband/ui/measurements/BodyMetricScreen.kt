package club.touchtech.openmemeband.ui.measurements

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.RecordedBodyMeasurement
import club.touchtech.openmemeband.ui.components.ChartScrub
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.FigureOf
import club.touchtech.openmemeband.ui.today.HeroStat
import club.touchtech.openmemeband.ui.today.Track
import java.text.NumberFormat
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

/** The same tile hero, period selector, chart card/scrub and grouped rows as other health metrics. */
internal fun LazyListScope.bodyMetricContent(
    records: List<RecordedBodyMeasurement>,
    loaded: Boolean,
    failed: Boolean,
    range: BodyRange,
    onRange: (BodyRange) -> Unit,
    metric: BodyMetric,
    onMetric: (BodyMetric) -> Unit,
    goals: HealthLifestyleGoals,
    age: Int?,
    height: Int?,
    sex: Int?,
    onAdd: () -> Unit,
    onGoal: () -> Unit,
    onDetails: (Long) -> Unit,
) {
    val latest = records.firstOrNull()?.value
    item(key = "weight_hero") {
        if (latest != null) {
            WeightHero(latest, onAdd)
        } else {
            DetailCard {
                Text(stringResource(when {
                    failed -> R.string.lifestyle_error
                    !loaded -> R.string.body_metric_loading
                    else -> R.string.lifestyle_empty
                }),
                    style = Omb.text.cardTitle, color = Omb.colors.text)
                if (loaded) PillButton(stringResource(R.string.body_metric_add), onAdd, Modifier.fillMaxWidth(), icon = R.drawable.ic_add)
            }
        }
        if (failed && latest != null) Text(stringResource(R.string.lifestyle_error),
            modifier = Modifier.padding(vertical = 8.dp), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    }
    item(key = "weight_goal") { WeightGoalCard(goals, records, age, height, onGoal) }
    if (latest != null) {
        item(key = "weight_range") {
            Segmented(
                options = listOf(
                    BodyRange.MONTH to stringResource(R.string.body_metric_30d),
                    BodyRange.QUARTER to stringResource(R.string.body_metric_90d),
                    BodyRange.YEAR to stringResource(R.string.body_metric_year),
                    BodyRange.ALL to stringResource(R.string.body_metric_all),
                ),
                selected = range, onSelect = onRange, modifier = Modifier.fillMaxWidth(), equalWidth = true,
            )
        }
        item(key = "weight_trend") {
            val readings = remember(records, range) { bodyReadingsInRange(records.map { it.value }, range, ZoneId.systemDefault()) }
            BodyTrend(readings, metric, onMetric)
        }
        item(key = "weight_composition") {
            val composition = records.firstOrNull { it.value.bodyFatPercent != null }?.value
            BodyAnalysisCard(latest, composition, age, height, sex)
        }
    }
    if (records.isNotEmpty()) item(key = "weight_history_title") { SectionTitle(stringResource(R.string.lifestyle_history)) }
    items(records, key = { "body_${it.id}" }) { record ->
        val v = record.value
        RowGroup {
            row {
                ListRow(
                    title = stringResource(R.string.lifestyle_weight_value, v.weightKg),
                    subtitle = listOfNotNull(
                        measurementDate(v.timestamp), sourceName(v.source),
                        v.bodyFatPercent?.let { percentage ->
                            v.fatMassKg?.let { mass ->
                                stringResource(if (v.fatEstimate != null) R.string.household_estimated_fat else R.string.body_metric_fat_summary, percentage, mass)
                            }
                        },
                    ).joinToString(" · "),
                    onClick = { onDetails(record.id) },
                )
            }
        }
    }
}

@Composable
private fun WeightHero(reading: BodyMeasurement, onAdd: () -> Unit) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.primaryContainer).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.body_metric_latest), style = Omb.text.cardTitle, color = c.onPrimaryContainer)
        FigureOf(weightNumber(reading.weightKg), stringResource(R.string.tile_kg), c.onPrimaryContainer)
        Text(measurementDate(reading.timestamp) + " · " + sourceName(reading.source),
            style = Omb.text.rowSub, color = c.onPrimaryContainer)
        PillButton(stringResource(R.string.body_metric_add), onAdd, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, style = PillStyle.TONAL)
    }
}

@Composable
internal fun BodyAnalysisCard(latest: BodyMeasurement, composition: BodyMeasurement?, age: Int?, height: Int?, sex: Int?) {
    val c = Omb.colors
    val bmi = screeningBmi(latest.weightKg, age, height)
    DetailCard {
        CardHeader(stringResource(R.string.body_analysis_title))
        if (bmi != null) {
            Text(stringResource(R.string.body_analysis_bmi), style = Omb.text.rowTitle, color = c.textSecondary)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(weightNumber(bmi.value), style = Omb.text.figureL, color = c.text)
                Text(stringResource(when (bmi.category) {
                    BmiCategory.UNDER -> R.string.body_analysis_under
                    BmiCategory.REFERENCE -> R.string.body_analysis_reference
                    BmiCategory.ABOVE -> R.string.body_analysis_above
                    BmiCategory.HIGH -> R.string.body_analysis_high
                }), style = Omb.text.body, color = c.textSecondary, modifier = Modifier.weight(1f))
            }
            Text(stringResource(R.string.body_analysis_bmi_note), style = Omb.text.meta, color = c.textSecondary)
        } else {
            Text(stringResource(R.string.body_analysis_bmi_unavailable), style = Omb.text.rowSub, color = c.textSecondary)
        }
        restingEnergyEstimate(latest.weightKg, age, height, sex)?.let { resting ->
            Text(stringResource(R.string.body_analysis_resting_energy, resting), style = Omb.text.rowTitle, color = c.text)
            Text(stringResource(R.string.body_analysis_resting_note), style = Omb.text.meta, color = c.textSecondary)
        }
        CardHeader(stringResource(R.string.body_metric_composition))
        if (composition != null) {
            val fat = compositionMasses(composition)
            if (fat != null) {
                val label = stringResource(if (composition.fatEstimate != null) R.string.body_metric_estimated else R.string.body_metric_supplied)
                Text(measurementDay(composition.timestamp) + " · " + label, style = Omb.text.rowSub, color = c.textSecondary)
                Track(fat.fraction.toFloat(), c.primaryContainer, c.primary, 9.dp, Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HeroStat(stringResource(R.string.body_metric_fat_kg), stringResource(R.string.lifestyle_weight_value, fat.fatKg), Modifier.weight(1f), color = c.text)
                    HeroStat(stringResource(R.string.body_metric_fat_pct), stringResource(R.string.body_metric_percentage, composition.bodyFatPercent!!), Modifier.weight(1f), color = c.text)
                }
                Text(stringResource(R.string.body_analysis_lean, fat.fatFreeKg), style = Omb.text.rowTitle, color = c.text)
                Text(stringResource(R.string.body_analysis_lean_note), style = Omb.text.meta, color = c.textSecondary)
                legacyWaterPercent(composition)?.let { water ->
                    Text(stringResource(R.string.body_analysis_water, water), style = Omb.text.rowTitle, color = c.text)
                    Text(stringResource(R.string.body_analysis_water_note), style = Omb.text.meta, color = c.textSecondary)
                }
                if (composition.timestamp != latest.timestamp) {
                    Text(stringResource(R.string.body_analysis_prior), style = Omb.text.meta, color = c.textSecondary)
                }
                if (composition.fatEstimate != null) Text(stringResource(R.string.scale_estimate_note), style = Omb.text.meta, color = c.textSecondary)
            }
        } else {
            Text(stringResource(R.string.body_analysis_no_composition), style = Omb.text.body, color = c.textSecondary)
        }
        Text(stringResource(R.string.body_analysis_unsupported), style = Omb.text.meta, color = c.textSecondary)
    }
}

@Composable
private fun BodyTrend(readings: List<BodyMeasurement>, metric: BodyMetric, onMetric: (BodyMetric) -> Unit) {
    val points = remember(readings, metric) { bodyMetricPoints(readings, metric) }
    val c = Omb.colors
    DetailCard {
        CardHeader(
            stringResource(R.string.body_metric_trend),
            readings.firstOrNull()?.let { first ->
                val last = readings.last()
                if (measurementDay(first.timestamp) == measurementDay(last.timestamp)) measurementDay(last.timestamp)
                else stringResource(R.string.lifestyle_date_range, measurementDay(first.timestamp), measurementDay(last.timestamp))
            },
        )
        Segmented(listOf(
            BodyMetric.WEIGHT to stringResource(R.string.body_metric_weight),
            BodyMetric.FAT_MASS to stringResource(R.string.body_metric_fat_kg),
            BodyMetric.FAT_PERCENT to stringResource(R.string.body_metric_fat_pct),
        ), metric, onMetric, modifier = Modifier.fillMaxWidth(), equalWidth = true)
        if (points.isEmpty()) {
            Text(stringResource(R.string.body_metric_no_values), style = Omb.text.body, color = c.textSecondary)
        } else {
            BodyPointChart(points, metric)
            val first = points.first()
            val last = points.last()
            if (first.reading.timestamp < last.reading.timestamp) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeroStat(stringResource(R.string.body_metric_change),
                        stringResource(if (metric == BodyMetric.FAT_PERCENT) R.string.body_metric_delta_pct else R.string.body_metric_delta_kg, last.value - first.value),
                        Modifier.weight(1f), color = c.text)
                    HeroStat(stringResource(R.string.body_metric_readings), points.size.toString(), Modifier.weight(1f), color = c.text)
                }
            }
            if (points.size == 1) Text(stringResource(R.string.body_metric_no_trend), style = Omb.text.meta, color = c.textSecondary)
            else Text(stringResource(R.string.body_metric_chart_note), style = Omb.text.meta, color = c.textSecondary)
            if (metric != BodyMetric.WEIGHT && points.any { it.reading.fatEstimate != null }) {
                Text(stringResource(R.string.body_metric_fat_chart_note), style = Omb.text.meta, color = c.textSecondary)
            }
        }
    }
}

@Composable
private fun BodyPointChart(points: List<BodyMetricPoint>, metric: BodyMetric) {
    val c = Omb.colors
    val lo = points.minOf { it.value }
    val hi = points.maxOf { it.value }
    val pad = max(0.5, (hi - lo) * 0.1)
    val bottom = max(0.0, lo - pad)
    val top = if (metric == BodyMetric.FAT_PERCENT) min(100.0, hi + pad) else hi + pad
    val extent = (top - bottom).coerceAtLeast(0.1)
    val accent = if (metric == BodyMetric.WEIGHT) c.primary else c.onMintContainer
    val grid = c.textSecondary.copy(alpha = 0.18f)
    val background = c.surfaceContainer
    fun fraction(i: Int) = 0.035f + 0.93f * points[i].x
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChartScrub(
            slots = points.size, modifier = Modifier.weight(1f), center = ::fraction,
            slotAt = { x -> nearestBodyPoint(points, ((x - 0.035f) / 0.93f).coerceIn(0f, 1f)) },
            tip = { i ->
                points.getOrNull(i)?.let { p ->
                    listOfNotNull(measurementDate(p.reading.timestamp), metricValue(metric, p.value),
                        sourceName(p.reading.source),
                        stringResource(R.string.body_metric_estimated).takeIf { metric != BodyMetric.WEIGHT && p.reading.fatEstimate != null }).joinToString(" · ")
                }
            },
        ) { picked ->
            Canvas(Modifier.fillMaxWidth().height(152.dp)) {
                fun position(i: Int): Offset = Offset(
                    size.width * fraction(i),
                    size.height * (1f - ((points[i].value - bottom) / extent).toFloat()) * 0.88f + size.height * 0.06f,
                )
                for (i in 0..2) {
                    val y = size.height * (0.06f + i * 0.44f)
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                }
                picked?.takeIf { it in points.indices }?.let {
                    val x = position(it).x
                    drawLine(c.textSecondary.copy(alpha = 0.4f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                }
                val path = Path()
                points.indices.forEach { index ->
                    val p = position(index)
                    if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                if (points.size > 1) drawPath(path, accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                points.indices.forEach { i ->
                    val p = position(i)
                    val estimate = metric != BodyMetric.WEIGHT && points[i].reading.fatEstimate != null
                    val radius = if (picked == i) 5.dp.toPx() else 3.dp.toPx()
                    if (estimate) {
                        drawCircle(background, radius = radius, center = p)
                        drawCircle(accent, radius = radius, center = p, style = Stroke(1.5.dp.toPx()))
                    } else drawCircle(accent, radius = radius, center = p)
                }
            }
        }
        Column(Modifier.height(152.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
            Text(metricValue(metric, top), style = Omb.text.meta, color = c.textSecondary)
            Text(metricValue(metric, bottom), style = Omb.text.meta, color = c.textSecondary)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val first = measurementDay(points.first().reading.timestamp)
        val last = measurementDay(points.last().reading.timestamp)
        Text(first, style = Omb.text.meta, color = c.textSecondary)
        if (last != first) Text(last, style = Omb.text.meta, color = c.textSecondary)
    }
}

@Composable
private fun metricValue(metric: BodyMetric, value: Double): String =
    stringResource(if (metric == BodyMetric.FAT_PERCENT) R.string.body_metric_percentage else R.string.lifestyle_weight_value, value)

private fun weightNumber(value: Double): String = NumberFormat.getNumberInstance().apply {
    minimumFractionDigits = 1
    maximumFractionDigits = 1
}.format(value)
