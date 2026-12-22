package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.nutritionDayCompletion
import club.touchtech.openmemeband.health.nutritionInsights
import club.touchtech.openmemeband.health.setNutritionDayComplete
import club.touchtech.openmemeband.protocol.nutrition.NutritionDayStatus
import club.touchtech.openmemeband.protocol.nutrition.NutritionInsightSummary
import club.touchtech.openmemeband.protocol.nutrition.NutritionWeightTrend
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.SwitchListRow
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.Bar
import club.touchtech.openmemeband.ui.today.Bars
import club.touchtech.openmemeband.ui.today.LegendItem
import club.touchtech.openmemeband.ui.today.dateRange
import club.touchtech.openmemeband.ui.today.dayName
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Optional status at the end of the diary. Never infer completeness from a calorie total. */
@Composable
internal fun NutritionDayCompletionControl(date: LocalDate) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val updates = remember(store, date) {
        store.changes.map { date to runCatching { store.nutritionDayCompletion(date) } }.flowOn(Dispatchers.IO)
    }
    val result by updates.collectAsStateWithLifecycle(initialValue = null)
    val status = result?.takeIf { it.first == date }?.second
    val value = status?.getOrNull()
    val scope = rememberCoroutineScope()
    var busy by remember(date) { mutableStateOf(false) }
    var failed by remember(date) { mutableStateOf(false) }
    RowGroup {
        row {
            SwitchListRow(
                title = stringResource(R.string.nutrition_insight_complete_day),
                subtitle = stringResource(when {
                    status?.isFailure == true -> R.string.nutrition_insight_load_failed
                    value == null -> R.string.nutrition_loading
                    !value.hasEntries -> R.string.nutrition_insight_empty_day
                    else -> R.string.nutrition_insight_complete_explanation
                }),
                checked = value?.confirmed == true,
                enabled = value?.hasEntries == true && !busy,
                onChange = { complete ->
                    if (!busy) {
                        busy = true
                        failed = false
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { store.setNutritionDayComplete(date, complete) }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                failed = true
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            )
        }
    }
    ErrorLine(failed)
}

@Composable
internal fun NutritionInsightsScreen(end: LocalDate, onBack: () -> Unit, onDay: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    var days by rememberSaveable(end.toString()) { mutableStateOf(7) }
    val updates = remember(store, end, days) {
        val period = days
        store.changes.map { period to runCatching { store.nutritionInsights(end, period) } }.flowOn(Dispatchers.IO)
    }
    val state by updates.collectAsStateWithLifecycle(initialValue = null)
    val result = state?.takeIf { it.first == days }?.second
    val data = result?.getOrNull()
    val c = Omb.colors
    NutritionPage(stringResource(R.string.nutrition_insight_title), onBack, subtitle = dateRange(end.minusDays(days.toLong() - 1), end)) {
        Segmented(listOf(7 to stringResource(R.string.nutrition_insight_week), 30 to stringResource(R.string.nutrition_insight_month)),
            days, { days = it }, Modifier.fillMaxWidth(), equalWidth = true)
        if (result?.isFailure == true) {
            Text(stringResource(R.string.nutrition_insight_load_failed), color = c.textSecondary, style = Omb.text.body)
        } else if (data == null) {
            Text(stringResource(R.string.nutrition_loading), color = c.textSecondary, style = Omb.text.body)
        } else {
            InsightAverage(data.summary)
            if (data.summary.days.any { it.observed != null }) InsightChart(data.summary)
            if (data.topFoods.isNotEmpty()) {
                SectionTitle(stringResource(R.string.nutrition_insight_top_foods))
                RowGroup {
                    for (food in data.topFoods) row {
                        ListRow(food.name, food.brand, trailing = {
                            Text(stringResource(R.string.nutrition_kcal_value, fmt(food.kcal, 0)),
                                style = Omb.text.figureM, color = c.text)
                        })
                    }
                }
                Text(stringResource(R.string.nutrition_insight_top_foods_sub), style = Omb.text.rowSub, color = c.textSecondary)
            }
            InsightWeight(data.weight)
            SectionTitle(stringResource(R.string.nutrition_insight_by_day))
            RowGroup {
                for (day in data.summary.days.asReversed()) row {
                    val status = insightStatusLabel(day.status)
                    val logged = day.observed
                    val energy = logged?.let { stringResource(R.string.nutrition_kcal_value, fmt(it.kcal, 0)) }
                    val details = if (energy != null) {
                        val goal = day.targets?.kcal
                        if (goal != null) stringResource(R.string.nutrition_insight_day_with_goal, status, energy, fmt(goal, 0))
                        else stringResource(R.string.nutrition_insight_day_logged, status, energy)
                    } else status
                    ListRow(dayName(day.date), details, onClick = { onDay(day.date) }, trailing = {
                        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.textSecondary)
                    })
                }
            }
        }
    }
}

@Composable
private fun InsightAverage(summary: NutritionInsightSummary) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.surfaceContainer).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.nutrition_insight_average), color = c.text, style = Omb.text.hero)
        val average = summary.meanComplete
        Text(average?.let { stringResource(R.string.nutrition_kcal_value, fmt(it.kcal, 0)) } ?: "—",
            color = c.primary, style = Omb.text.figureXL)
        if (average != null) Text(stringResource(R.string.nutrition_estimate_macros,
            fmt(average.protein, 0), fmt(average.fat, 0), fmt(average.carbs, 0)), color = c.text, style = Omb.text.rowSub)
        Text(stringResource(R.string.nutrition_insight_coverage, summary.completeCount, summary.days.size,
            summary.incompleteCount, summary.missingCount), color = c.textSecondary, style = Omb.text.rowSub)
        Text(stringResource(R.string.nutrition_insight_average_explanation), color = c.textSecondary, style = Omb.text.rowSub)
        val comparison = summary.energyComparison
        if (comparison != null) {
            Text(stringResource(R.string.nutrition_insight_goal_comparison, comparison.days,
                fmt(comparison.meanRecorded, 0), fmt(comparison.meanGoal, 0)), color = c.text, style = Omb.text.rowSub)
        } else if (average != null) {
            Text(stringResource(R.string.nutrition_insight_no_goal_history), color = c.textSecondary, style = Omb.text.rowSub)
        }
    }
}

/** Native daily bars distinguish a recorded amount from an empty diary stub. */
@Composable
private fun InsightChart(summary: NutritionInsightSummary) {
    val c = Omb.colors
    val maximum = summary.days.maxOf { it.observed?.kcal ?: 0.0 }
    val scale = maximum.coerceAtLeast(1.0)
    val part = c.primary.copy(alpha = .40f)
    val empty = c.textSecondary.copy(alpha = .25f)
    val bars = summary.days.map { day ->
        Bar(day.observed?.kcal?.let { (it / scale).toFloat() }, when (day.status) {
            NutritionDayStatus.COMPLETE -> c.primary
            NutritionDayStatus.INCOMPLETE -> part
            NutritionDayStatus.NO_ENTRIES -> empty
        })
    }
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val label = stringResource(R.string.nutrition_insight_chart)
        Text(label, color = c.text, style = Omb.text.cardTitle)
        Text(stringResource(R.string.nutrition_kcal_value, fmt(maximum, 0)), color = c.textSecondary, style = Omb.text.meta)
        Bars(bars, 100.dp, label, gap = if (bars.size > 7) 2.dp else 4.dp, radius = 4.dp, tip = { index ->
            val day = summary.days[index]
            val status = insightStatusLabel(day.status)
            val amount = day.observed?.let { stringResource(R.string.nutrition_kcal_value, fmt(it.kcal, 0)) }
            listOfNotNull(dayName(day.date), amount, status).joinToString(" · ")
        })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            LegendItem(c.primary, insightStatusLabel(NutritionDayStatus.COMPLETE))
            LegendItem(part, insightStatusLabel(NutritionDayStatus.INCOMPLETE))
            LegendItem(empty, insightStatusLabel(NutritionDayStatus.NO_ENTRIES))
        }
    }
}

@Composable
private fun insightStatusLabel(status: NutritionDayStatus): String = stringResource(when (status) {
    NutritionDayStatus.COMPLETE -> R.string.nutrition_insight_status_complete
    NutritionDayStatus.INCOMPLETE -> R.string.nutrition_insight_status_partial
    NutritionDayStatus.NO_ENTRIES -> R.string.nutrition_insight_status_missing
})

@Composable
private fun InsightWeight(trend: NutritionWeightTrend?) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.nutrition_insight_weight), color = c.text, style = Omb.text.cardTitle)
        if (trend == null) {
            Text(stringResource(R.string.nutrition_insight_weight_insufficient), color = c.textSecondary, style = Omb.text.rowSub)
        } else {
            val earlier = fmt(trend.earlierKg)
            val recent = fmt(trend.recentKg)
            val change = (if (trend.changeKg >= 0.05) "+" else "") + fmt(if (kotlin.math.abs(trend.changeKg) < 0.05) 0.0 else trend.changeKg)
            Text(stringResource(R.string.nutrition_insight_weight_delta, change), color = c.primary, style = Omb.text.figureL)
            Text(stringResource(R.string.nutrition_insight_weight_windows, earlier, recent, trend.earlierDays, trend.recentDays),
                color = c.text, style = Omb.text.rowSub)
        }
        Text(stringResource(R.string.nutrition_insight_weight_explanation), color = c.textSecondary, style = Omb.text.rowSub)
    }
}
