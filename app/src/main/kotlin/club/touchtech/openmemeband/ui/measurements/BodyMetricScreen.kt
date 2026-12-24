package club.touchtech.openmemeband.ui.measurements

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.WeightGoalProgress
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.RecordedBodyMeasurement
import club.touchtech.openmemeband.ui.components.ChartScrub
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.TileCard
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.FigureOf
import club.touchtech.openmemeband.ui.today.HeroStat
import club.touchtech.openmemeband.ui.today.Track
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The same tile hero, period selector, chart card/scrub and grouped rows as other health metrics. */
internal fun LazyListScope.bodyMetricContent(
    records: List<RecordedBodyMeasurement>,
    loaded: Boolean,
    failed: Boolean,
    latest: BodyMeasurement?,
    composition: BodyMeasurement?,
    goalProgress: WeightGoalProgress?,
    chart: BodyChartSnapshot?,
    moreHistory: Boolean,
    onMoreHistory: () -> Unit,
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
    val now = Instant.now().epochSecond
    val currentRecords = records.filter { it.value.timestamp <= now }
    val futureRecords = records.filter { it.value.timestamp > now }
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
    }
    if (latest != null) {
        item(key = "weight_trend") {
            BodyTrend(chart, metric, onMetric)
        }
    }
    item(key = "weight_goal") {
        if (goalProgress != null) WeightGoalCard(goals, goalProgress, age, height, onGoal)
    }
    if (latest != null) {
        item(key = "weight_bmi") { BodyReferenceCard(latest, age, height, sex) }
        item(key = "weight_composition") {
            BodyCompositionCard(latest, composition)
        }
    }
    if (futureRecords.isNotEmpty()) {
        item(key = "future_weight_warning") {
            DetailCard {
                CardHeader(stringResource(R.string.body_future_title, futureRecords.size))
                Text(stringResource(R.string.body_future_explain), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
        }
        items(futureRecords, key = { "future_body_${it.id}" }) { record ->
            RowGroup {
                row {
                    ListRow(stringResource(R.string.lifestyle_weight_value, record.value.weightKg),
                        measurementDate(record.value.timestamp) + " · " + stringResource(R.string.body_future_correct),
                        onClick = { onDetails(record.id) })
                }
            }
        }
    }
    if (currentRecords.isNotEmpty()) item(key = "weight_history_title") { SectionTitle(stringResource(R.string.lifestyle_history)) }
    items(currentRecords, key = { "body_${it.id}" }) { record ->
        val v = record.value
        RowGroup {
            row {
                ListRow(
                    title = stringResource(R.string.lifestyle_weight_value, v.weightKg),
                    subtitle = listOfNotNull(
                        measurementDate(v.timestamp), sourceName(v.source),
                        v.bodyFatPercent?.let { percentage ->
                            stringResource(if (v.fatEstimate != null) R.string.body_metric_fat_estimated_percent else R.string.body_metric_fat_recorded_percent, percentage)
                        },
                    ).joinToString(" · "),
                    onClick = { onDetails(record.id) },
                )
            }
        }
    }
    if (moreHistory) item(key = "weight_history_more") {
        PillButton(stringResource(R.string.body_history_more), onMoreHistory, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
    }
}

@Composable
private fun WeightHero(reading: BodyMeasurement, onAdd: () -> Unit) {
    val c = Omb.colors
    TileCard(color = c.primaryContainer, modifier = Modifier.fillMaxWidth(), padding = 20.dp,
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
private fun BodyReferenceCard(latest: BodyMeasurement, age: Int?, height: Int?, sex: Int?) {
    val c = Omb.colors
    val bmi = screeningBmi(latest.weightKg, age, height)
    DetailCard {
        CardHeader(stringResource(R.string.body_analysis_title), trailing = {
            ReferenceInfoButton(R.string.body_analysis_title, intArrayOf(R.string.assessment_bmi_limitations, R.string.reference_bmi_context, R.string.body_analysis_resting_note))
        })
        if (bmi != null) {
            BmiReadout(bmi.value)
            Text(stringResource(R.string.body_analysis_bmi_note), style = Omb.text.meta, color = c.textSecondary)
        } else {
            Text(stringResource(R.string.body_analysis_bmi_unavailable), style = Omb.text.rowSub, color = c.textSecondary)
        }
        restingEnergyEstimate(latest.weightKg, age, height, sex)?.let { resting ->
            Text(stringResource(R.string.body_analysis_resting_energy, resting), style = Omb.text.rowTitle, color = c.text)
        }
    }
}

@Composable
private fun BodyCompositionCard(latest: BodyMeasurement, composition: BodyMeasurement?) {
    val c = Omb.colors
    DetailCard {
        CardHeader(stringResource(R.string.body_metric_composition), trailing = {
            ReferenceInfoButton(R.string.body_metric_composition, intArrayOf(
                R.string.body_analysis_lean_note, R.string.body_analysis_water_note, R.string.scale_estimate_note,
                R.string.body_analysis_bone_note, R.string.body_analysis_soft_lean_note, R.string.body_analysis_unsupported,
            ))
        })
        if (composition != null) {
            val fat = compositionMasses(composition)
            if (fat != null) {
                val label = stringResource(if (composition.fatEstimate != null) R.string.body_metric_estimated else R.string.body_metric_supplied)
                Text(measurementDay(composition.timestamp) + " · " + label, style = Omb.text.rowSub, color = c.textSecondary)
                Track(fat.fraction.toFloat(), c.primaryContainer, c.primary, 9.dp, Modifier.fillMaxWidth())
                BodyStatPair(
                    stringResource(R.string.body_metric_fat_pct), stringResource(R.string.body_metric_percentage, composition.bodyFatPercent!!),
                    stringResource(R.string.body_metric_fat_kg), stringResource(R.string.lifestyle_weight_value, fat.fatKg),
                )
                Text(stringResource(R.string.body_analysis_lean, fat.fatFreeKg), style = Omb.text.rowTitle, color = c.text)

                BodyExtraComposition(composition)
                if (composition.timestamp != latest.timestamp) {
                    Text(stringResource(R.string.body_analysis_prior), style = Omb.text.meta, color = c.textSecondary)
                }
            }
        } else {
            Text(stringResource(R.string.body_analysis_no_composition), style = Omb.text.body, color = c.textSecondary)
        }
    }
}

/** Details are shared by the latest card and a historical observation. */
@Composable
internal fun BodyExtraComposition(reading: BodyMeasurement) {
    val estimate = legacyComposition(reading) ?: return
    val c = Omb.colors
    estimate.waterPercent?.let {
        BodyStatRow(stringResource(R.string.body_analysis_water_label), stringResource(R.string.body_metric_percentage, it))
    }
    estimate.boneMassKg?.let {
        BodyStatRow(stringResource(R.string.body_analysis_bone_label), stringResource(R.string.lifestyle_weight_value, it))
    }
    estimate.softLeanMassKg?.let {
        BodyStatRow(stringResource(R.string.body_analysis_soft_lean_label), stringResource(R.string.lifestyle_weight_value, it))
    }
    if (estimate.waterPercent != null || estimate.boneMassKg != null || estimate.softLeanMassKg != null) {
        Text(stringResource(R.string.body_analysis_composition_approx), style = Omb.text.meta, color = c.textSecondary)
    }
}

@Composable
private fun BodyTrend(chart: BodyChartSnapshot?, metric: BodyMetric, onMetric: (BodyMetric) -> Unit) {
    val points = chart?.points.orEmpty()
    val c = Omb.colors
    DetailCard {
        CardHeader(stringResource(R.string.body_metric_trend))
        // The default is weight. A consistent compact selector keeps the other indicators
        // available without seven competing tabs or long Russian labels squeezing each other.
        var choosing by remember { mutableStateOf(false) }
        RowGroup {
            row {
                ListRow(metricLabel(metric), onClick = { choosing = true }, trailing = {
                    Icon(painterResource(R.drawable.ic_expand_more), stringResource(R.string.body_metric_select), tint = c.textSecondary)
                })
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }, containerColor = c.surfaceContainer) {
                    BodyMetric.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(metricLabel(option)) }, onClick = { choosing = false; onMetric(option) })
                    }
                }
            }
        }
        if (chart == null) {
            Text(stringResource(R.string.body_metric_loading), style = Omb.text.rowSub, color = c.textSecondary)
        } else if (chart.failed) {
            Text(stringResource(R.string.lifestyle_error), style = Omb.text.rowSub, color = c.textSecondary)
        } else if (points.isEmpty()) {
            Text(stringResource(R.string.body_metric_no_values), style = Omb.text.body, color = c.textSecondary)
        } else {
            val first = points.first()
            val last = points.last()
            val showsChange = bodyChartShowsChange(metric)
            if (!showsChange) BodyStatPair(stringResource(R.string.body_chart_last), metricValue(metric, last.value),
                stringResource(R.string.body_metric_readings), chart.count.toString())
            else if (points.size > 1) BodyStatPair(stringResource(R.string.body_chart_first), metricValue(metric, first.value),
                stringResource(R.string.body_chart_last), metricValue(metric, last.value))
            else BodyStatRow(stringResource(R.string.body_chart_last), metricValue(metric, last.value))
            BodyPointChart(points, metric)
            if (showsChange && first.reading.timestamp < last.reading.timestamp) {
                BodyStatPair(stringResource(R.string.body_metric_change),
                    stringResource(if (metric.percent) R.string.body_metric_delta_pct else R.string.body_metric_delta_kg, last.value - first.value),
                    stringResource(R.string.body_metric_readings), chart.count.toString())
            }
            if (chart.count > points.size) Text(stringResource(R.string.body_chart_sampled), style = Omb.text.meta, color = c.textSecondary)
            if (!showsChange) Text(stringResource(R.string.body_metric_legacy_chart_note), style = Omb.text.meta, color = c.textSecondary)
            else if (chart.count == 1) Text(stringResource(R.string.body_metric_no_trend), style = Omb.text.meta, color = c.textSecondary)
            if (showsChange && metric != BodyMetric.WEIGHT && points.any { it.reading.fatEstimate != null }) {
                Text(stringResource(R.string.body_metric_fat_chart_note), style = Omb.text.meta, color = c.textSecondary)
            }
        }
    }
}

@Composable
private fun BodyStatPair(label1: String, value1: String, label2: String, value2: String) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 270.dp || LocalDensity.current.fontScale > 1.25f) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BodyStatRow(label1, value1)
                BodyStatRow(label2, value2)
            }
        } else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HeroStat(label1, value1, Modifier.weight(1f), color = c.text)
            HeroStat(label2, value2, Modifier.weight(1f), color = c.text)
        }
    }
}

@Composable
private fun BodyStatRow(label: String, value: String) {
    val c = Omb.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = Omb.text.rowSub, color = c.textSecondary, modifier = Modifier.weight(1f))
        Text(value, style = Omb.text.cardTitle, color = c.text, textAlign = TextAlign.End)
    }
}

@Composable
private fun BodyPointChart(points: List<BodyMetricPoint>, metric: BodyMetric) {
    val c = Omb.colors
    val axis = remember(points, metric) { bodyChartAxis(points.map { it.value }, metric) } ?: return
    val accent = if (metric == BodyMetric.WEIGHT) c.primary else c.onMintContainer
    val grid = c.textSecondary.copy(alpha = 0.18f)
    val background = c.surfaceContainer
    fun fraction(i: Int) = 0.045f + 0.91f * points[i].x
    val locale = LocalConfiguration.current.locales[0]
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yy", locale)
    fun axisDate(timestamp: Long) = Instant.ofEpochSecond(timestamp).atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormatter)
    val start = points.first().reading.timestamp
    val end = points.last().reading.timestamp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ChartScrub(
                slots = points.size, modifier = Modifier.fillMaxWidth(), center = ::fraction,
                slotAt = { x -> nearestBodyPoint(points, ((x - 0.045f) / 0.91f).coerceIn(0f, 1f)) },
                tip = { i ->
                    points.getOrNull(i)?.let { p ->
                        listOfNotNull(measurementDate(p.reading.timestamp), metricValue(metric, p.value),
                            sourceName(p.reading.source),
                            stringResource(R.string.body_metric_estimated).takeIf { metric != BodyMetric.WEIGHT && p.reading.fatEstimate != null }).joinToString(" · ")
                    }
                },
            ) { picked ->
                Canvas(Modifier.fillMaxWidth().height(170.dp)) {
                    fun position(i: Int) = Offset(size.width * fraction(i), size.height * (.07f + axis.y(points[i].value) * .86f))
                    for (i in 0..2) {
                        val y = size.height * (.07f + i * .43f)
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    }
                    picked?.takeIf { it in points.indices }?.let {
                        val x = position(it).x
                        drawLine(c.textSecondary.copy(alpha = .4f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    }
                    for (i in 1 until points.size) {
                        if (bodyChartConnected(metric, points[i - 1], points[i])) drawLine(accent, position(i - 1), position(i),
                            strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    }
                    points.indices.forEach { i ->
                        val p = position(i)
                        val estimate = metric != BodyMetric.WEIGHT && points[i].reading.fatEstimate != null
                        val radius = if (picked == i) 5.dp.toPx() else 3.3.dp.toPx()
                        if (estimate) {
                            drawCircle(background, radius = radius, center = p)
                            drawCircle(accent, radius = radius, center = p, style = Stroke(1.5.dp.toPx()))
                        } else drawCircle(accent, radius = radius, center = p)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(axisDate(start), style = Omb.text.meta, color = c.textSecondary, modifier = Modifier.weight(1f))
                if (axisDate(end) != axisDate(start)) Text(axisDate(end), style = Omb.text.meta, color = c.textSecondary,
                    modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            }
        }
        Column(Modifier.height(170.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
            axis.ticks.forEach { tick ->
                Text(metricValue(metric, tick), style = Omb.text.meta, color = c.textSecondary)
            }
        }
    }
}

@Composable
private fun metricLabel(metric: BodyMetric): String = stringResource(when (metric) {
    BodyMetric.WEIGHT -> R.string.body_metric_weight
    BodyMetric.FAT_PERCENT -> R.string.body_metric_fat_pct
    BodyMetric.FAT_MASS -> R.string.body_metric_fat_kg
    BodyMetric.FAT_FREE_MASS -> R.string.body_metric_lean_kg
    BodyMetric.WATER_PERCENT -> R.string.body_analysis_water_label
    BodyMetric.BONE_MASS -> R.string.body_analysis_bone_label
    BodyMetric.SOFT_LEAN_MASS -> R.string.body_analysis_soft_lean_label
})

@Composable
private fun metricValue(metric: BodyMetric, value: Double): String =
    stringResource(if (metric.percent) R.string.body_metric_percentage else R.string.lifestyle_weight_value, value)

private fun weightNumber(value: Double): String = NumberFormat.getNumberInstance().apply {
    minimumFractionDigits = 1
    maximumFractionDigits = 1
}.format(value)
