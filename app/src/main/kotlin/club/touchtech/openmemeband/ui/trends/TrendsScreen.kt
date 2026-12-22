package club.touchtech.openmemeband.ui.trends

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.weightGoalProgress
import club.touchtech.openmemeband.health.NightScore
import club.touchtech.openmemeband.ui.components.ChartScrub
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.chartCard
import club.touchtech.openmemeband.ui.components.corners
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.nav.Metric
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.Tab
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** How far back the pager goes: about ten years of weeks or 30-day periods. */
private fun pageCount(range: TrendRange) = if (range == TrendRange.WEEK) 520 else 120

/**
 * Week or month trends, one period per page: swipe right for earlier periods, left for later
 * ones (or use the arrows). The latest page is the period ending today.
 */
@Composable
fun TrendsTab() {
    val health: HealthViewModel = viewModel()
    val features: FeaturesViewModel = viewModel()
    val sync by health.sync.collectAsStateWithLifecycle()
    val settings by features.settings.collectAsStateWithLifecycle()
    val connected = bandConnected()
    LaunchedEffect(connected) { if (connected) health.syncIfStale() }
    val syncLine = syncText(sync, lower = true)
    val week = stringResource(R.string.h_trend_week)
    val month = stringResource(R.string.h_trend_month)
    var range by rememberSaveable { mutableStateOf(TrendRange.WEEK) }
    val today = LocalDate.now()
    val goals = settings.dailyGoals
    val stepGoal = settings.activityTargets[GoalKind.STEPS] ?: settings.profile?.goalSteps ?: 8_000
    val sleepGoal = settings.activityTargets[GoalKind.SLEEP] ?: 8

    Column(Modifier.fillMaxSize().background(Omb.colors.surface).windowInsetsPadding(WindowInsets.statusBars)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
            val options = listOf(TrendRange.WEEK to week, TrendRange.MONTH to month)
            if (maxWidth < 330.dp || LocalDensity.current.fontScale > 1.15f) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TabHeader(stringResource(R.string.tab_trends))
                    Segmented(options, range, { range = it }, Modifier.fillMaxWidth(), equalWidth = true)
                }
            } else {
                TabHeader(stringResource(R.string.tab_trends), subtitle = null) {
                    Segmented(options, range, { range = it })
                }
            }
        }
        // A new range starts again on the period ending today.
        key(range) {
            val count = pageCount(range)
            val pager = rememberPagerState(initialPage = count - 1) { count }
            val scope = rememberCoroutineScope()
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                verticalAlignment = Alignment.Top,
            ) { p ->
                val back = count - 1 - p
                TrendsPage(
                    range = range,
                    end = today.minusDays(back.toLong() * range.days),
                    back = back,
                    syncLine = syncLine,
                    goals = goals,
                    stepGoal = stepGoal,
                    sleepGoal = sleepGoal,
                    lifestyle = settings.lifestyleGoals,
                    onShift = { d -> scope.launch { pager.animateScrollToPage((p + d).coerceIn(0, count - 1)) } },
                )
            }
        }
    }
}

@Composable
private fun TrendsPage(range: TrendRange, end: LocalDate, back: Int, syncLine: String, goals: List<DailyGoal>, stepGoal: Int, sleepGoal: Int, lifestyle: HealthLifestyleGoals, onShift: (Int) -> Unit) {
    val vm: TrendsViewModel = viewModel()
    val navigator = nav
    val nutritionFlow: club.touchtech.openmemeband.ui.nutrition.NutritionFlowViewModel = viewModel()
    val data by remember(range, end) { vm.page(range, end) }.collectAsStateWithLifecycle()
    var info by remember { mutableStateOf<MetricInfo?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "period") { PeriodRow(range, end, back, syncLine, onShift) }
        val page = data ?: return@LazyColumn
        val t = page.trends
        val wearableEmpty = t.days.all { it.steps == null && it.sleepMin == null && it.restingHr == null && it.avgStress == null && it.avgSpo2 == null && it.activeKcal == null }
        val empty = wearableEmpty && page.workouts.all { it == 0 }
        val hasPersonalCards = page.personal.hasData || page.workouts.any { it > 0 } || (back == 0 && lifestyle.targetWeightKg != null)
        if (empty && !page.personal.hasData && page.training.isEmpty && !(back == 0 && lifestyle.targetWeightKg != null)) {
            item(key = "empty") { EmptyCard() }
            return@LazyColumn
        }
        if (goals.isNotEmpty() && !empty) item(key = "goals") { GoalsCard(goalDays(goals, page), t.range) }
        if (hasPersonalCards) item(key = "personal") {
            PersonalTrendCards(page, lifestyle, back == 0,
                onBody = { navigator.push(Route.BodyMeasurements) },
                onPressure = { navigator.push(Route.BloodPressure) },
                onNutrition = {
                    navigator.openNutrition(end)
                    nutritionFlow.open(club.touchtech.openmemeband.ui.nutrition.NutritionPanel.Insights(end))
                    navigator.push(Route.NutritionFlow)
                },
                onWater = { navigator.openNutrition(end) },
                onWorkouts = { navigator.select(Tab.WORKOUTS) },
                onGoal = { navigator.push(Route.BodyMeasurements) })
        }
        if (!wearableEmpty) {
            item(key = "sleep") { SleepTrendCard(t, page.sleepScores, sleepGoal) { navigator.push(Route.Sleep) } }
            item(key = "row1") {
                club.touchtech.openmemeband.ui.components.EqualHeightCards(listOf(true, false), minWidth = 140.dp, gap = 12.dp) { steps, modifier ->
                    if (steps) StepsTile(t, stepGoal, modifier) { navigator.push(Route.MetricDetail(Metric.STEPS)) }
                    else RestingTile(t, page.previousRestingHr, modifier) { navigator.push(Route.MetricDetail(Metric.HEART_RATE)) }
                }
            }
            t.total { it.activeKcal }?.let { total ->
                item(key = "energy") {
                    val c = Omb.colors
                    PersonalTrendCard(R.drawable.ic_local_fire_department, stringResource(R.string.personal_trend_energy),
                        stringResource(R.string.personal_trend_energy_value, total), c.sunContainer, c.onSunContainer, { navigator.push(Route.MetricDetail(Metric.CALORIES)) }) {
                        CompactTrendBars(t.days.map { it.activeKcal }, c.onSunContainer)
                    }
                }
            }
            item(key = "row2") {
                club.touchtech.openmemeband.ui.components.EqualHeightCards(listOf(true, false), minWidth = 140.dp, gap = 12.dp) { stress, modifier ->
                    if (stress) StressTile(t, modifier) { navigator.push(Route.MetricDetail(Metric.STRESS)) }
                    else Spo2Tile(t, modifier) { navigator.push(Route.MetricDetail(Metric.SPO2)) }
                }
            }
        }
        trainingSection(t, page.training) { info = it }
    }
    info?.let { MetricInfoDialog(it) { info = null } }
}

@Composable
private fun PersonalTrendCards(
    page: TrendPage, lifestyle: HealthLifestyleGoals, current: Boolean,
    onBody: () -> Unit, onPressure: () -> Unit, onNutrition: () -> Unit,
    onWorkouts: () -> Unit, onGoal: () -> Unit, onWater: () -> Unit,
) {
    val c = Omb.colors
    val p = page.personal
    val locale = uiLocale()
    fun decimal(value: Double) = String.format(locale, "%.1f", value)
    fun date(ts: Long) = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        .format(Instant.ofEpochSecond(ts).atZone(ZoneId.systemDefault()))
    fun signed(value: Double) = String.format(locale, "%+.1f", value)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        p.body.lastOrNull()?.let { body ->
            val weightChange = weightChange(p.body)
            val fat = p.composition
            PersonalTrendCard(R.drawable.ic_scale, stringResource(R.string.personal_trend_body),
                stringResource(R.string.personal_trend_weight, decimal(body.weightKg)), c.mintContainer, c.onMintContainer, onBody) {
                TileMeta(stringResource(R.string.personal_trend_current, date(body.timestamp)), c.onMintContainer)
                if (p.body.size >= 2) PersonalLine(p.body.map { it.timestamp to it.weightKg }, c.onMintContainer)
                weightChange?.let { TileMeta(stringResource(R.string.personal_trend_weight_change, signed(it)), c.onMintContainer) }
                fat?.let {
                    TileMeta(stringResource(if (it.fatEstimate != null) R.string.personal_trend_fat_estimated else R.string.personal_trend_fat,
                        decimal(requireNotNull(it.fatMassKg)), decimal(requireNotNull(it.bodyFatPercent))), c.onMintContainer)
                    if (it.timestamp != body.timestamp) TileMeta(date(it.timestamp), c.onMintContainer)
                }
            }
        }
        if (current) lifestyle.targetWeightKg?.let { target ->
            PersonalTrendCard(R.drawable.ic_flag, stringResource(R.string.personal_trend_goal),
                stringResource(R.string.personal_trend_weight_goal, decimal(target)), c.surfaceContainer, c.text, onGoal) {
                val progress = weightGoalProgress(lifestyle, p.body, Instant.now().epochSecond, ZoneId.systemDefault(), adultForecast = false)
                progress.currentKg?.let { TileMeta(stringResource(R.string.personal_trend_weight, decimal(it)), c.textSecondary) }
                progress.progress?.let { TileMeta(stringResource(R.string.personal_trend_goal_progress, (100 * it).roundToInt()), c.textSecondary) }
            }
        }
        p.nutrition?.takeIf { it.completeCount + it.incompleteCount > 0 }?.let { nutrition ->
            val mean = nutrition.meanComplete
            PersonalTrendCard(R.drawable.ic_restaurant, stringResource(R.string.personal_trend_food),
                if (mean != null) stringResource(R.string.personal_trend_food_value, mean.kcal.roundToInt())
                else stringResource(R.string.personal_trend_food_unconfirmed), c.sunContainer, c.onSunContainer, onNutrition) {
                TileMeta(stringResource(R.string.personal_trend_food_days, nutrition.completeCount + nutrition.incompleteCount, nutrition.completeCount), c.onSunContainer)
                CompactTrendBars(nutrition.days.map { if (it.confirmed) it.observed?.kcal?.roundToInt() else null }, c.onSunContainer)
                mean?.let {
                    TileMeta(stringResource(R.string.personal_trend_food_macros, it.protein.roundToInt(), it.fat.roundToInt(), it.carbs.roundToInt()), c.onSunContainer)
                }
            }
        }
        p.waterMean?.let { mean ->
            PersonalTrendCard(R.drawable.ic_water_drop, stringResource(R.string.personal_trend_water),
                stringResource(R.string.personal_trend_water_value, mean), c.primaryContainer, c.onPrimaryContainer, onWater) {
                TileMeta(stringResource(R.string.personal_trend_water_days, p.water.size), c.onPrimaryContainer)
                val waterByDate = p.water.associateBy { it.date }
                CompactTrendBars(page.trends.days.map { waterByDate[it.date]?.ml }, c.onPrimaryContainer)
                if (p.waterGoalDays > 0) TileMeta(stringResource(R.string.personal_trend_water_goal, p.waterGoalMet, p.waterGoalDays), c.onPrimaryContainer)
            }
        }
        p.pressure.lastOrNull()?.let { pressure ->
            PersonalTrendCard(R.drawable.ic_monitor_heart, stringResource(R.string.personal_trend_pressure),
                stringResource(R.string.personal_trend_pressure_value, pressure.systolicMmHg, pressure.diastolicMmHg),
                c.roseContainer, c.onRoseContainer, onPressure) {
                TileMeta(stringResource(R.string.personal_trend_current, date(pressure.timestamp)), c.onRoseContainer)
                if (p.pressure.size >= 2) {
                    PersonalLine(p.pressure.map { it.timestamp to it.systolicMmHg.toDouble() }, c.onRoseContainer,
                        secondary = p.pressure.map { it.timestamp to it.diastolicMmHg.toDouble() })
                }
                TileMeta(stringResource(R.string.personal_trend_readings, p.pressure.size), c.onRoseContainer)
            }
        }
        val count = page.workouts.sum()
        if (count > 0) {
            PersonalTrendCard(R.drawable.ic_directions_run, stringResource(R.string.personal_trend_workouts),
                stringResource(R.string.personal_trend_workout_count, count), c.mintContainer, c.onMintContainer, onWorkouts) {
                CompactTrendBars(page.workouts.map { it.takeIf { it > 0 } }, c.onMintContainer)
                TileMeta(stringResource(R.string.personal_trend_workout_days, page.workouts.count { it > 0 }), c.onMintContainer)
            }
        }
    }
}

/** Missing observations are gaps, not zeros. */
@Composable
private fun CompactTrendBars(values: List<Int?>, color: Color) {
    val max = (values.filterNotNull().maxOrNull() ?: return).coerceAtLeast(1).toFloat()
    DayBars(values = values, height = 32.dp, gap = if (values.size <= 7) 4.dp else 1.5.dp,
        corner = 3.dp, scale = { it / max }, color = { color.copy(alpha = .8f) },
        stub = color.copy(alpha = .12f), tapToPick = false)
}

/** Real measurement timestamps retain uneven spacing. No interpolated daily observations. */
@Composable
private fun PersonalLine(points: List<Pair<Long, Double>>, color: Color, secondary: List<Pair<Long, Double>> = emptyList()) {
    val sorted = points.sortedBy { it.first }
    val start = sorted.first().first
    val timeSpan = (sorted.last().first - start).coerceAtLeast(1)
    val all = sorted + secondary
    val low = all.minOf { it.second }
    val span = (all.maxOf { it.second } - low).coerceAtLeast(.1)
    Canvas(Modifier.fillMaxWidth().height(36.dp)) {
        fun point(p: Pair<Long, Double>) = androidx.compose.ui.geometry.Offset(
            ((p.first - start).toDouble() / timeSpan * size.width).toFloat(),
            (size.height - 4.dp.toPx() - (p.second - low) / span * (size.height - 8.dp.toPx())).toFloat())
        sorted.zipWithNext().forEach { (a, b) -> drawLine(color.copy(alpha = .7f), point(a), point(b), strokeWidth = 2.dp.toPx()) }
        sorted.forEach { drawCircle(color, radius = 2.dp.toPx(), center = point(it)) }
        secondary.sortedBy { it.first }.zipWithNext().forEach { (a, b) ->
            drawLine(color.copy(alpha = .55f), point(a), point(b), strokeWidth = 2.dp.toPx())
        }
        secondary.forEach { drawCircle(color.copy(alpha = .55f), radius = 2.dp.toPx(), center = point(it)) }
    }
}

@Composable
private fun PersonalTrendCard(
    @DrawableRes icon: Int, title: String, figure: String, container: Color, on: Color,
    onClick: () -> Unit, details: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(OmbShapes.group).background(container).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TileTitle(icon, title, on) }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = on, modifier = Modifier.size(20.dp))
        }
        Text(figure, style = Omb.text.cardTitle.copy(fontSize = 21.sp), color = on)
        details()
    }
}

// ------------------------------------------------------------------ Period

/** The period's dates and how far back it is, between arrows to the period before and after. */
@Composable
private fun PeriodRow(range: TrendRange, end: LocalDate, back: Int, syncLine: String, onShift: (Int) -> Unit) {
    val locale = uiLocale()
    val today = LocalDate.now()
    val start = end.minusDays(range.days - 1L)
    val periodWhen = when {
        back <= 0 -> stringResource(if (range == TrendRange.WEEK) R.string.trends_last_7_days else R.string.trends_last_30_days)
        range == TrendRange.WEEK -> pluralStringResource(R.plurals.trends_weeks_back, back, back)
        else -> stringResource(R.string.trends_days_back, ChronoUnit.DAYS.between(end, today).toInt())
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundNav(R.drawable.ic_chevron_left, stringResource(R.string.trends_prev_period), enabled = back < pageCount(range) - 1) { onShift(-1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(periodLabel(start, end, today, locale), style = Omb.text.cardTitle.copy(fontSize = 17.sp), color = Omb.colors.text)
            Text(
                stringResource(R.string.trends_period_sub, periodWhen, syncLine),
                style = Omb.text.meta,
                color = Omb.colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
        RoundNav(R.drawable.ic_chevron_right, stringResource(R.string.trends_next_period), enabled = back > 0) { onShift(1) }
    }
}

@Composable
private fun periodLabel(start: LocalDate, end: LocalDate, today: LocalDate, locale: Locale): String {
    val withYear = start.year != end.year || end.year != today.year
    val full = DateTimeFormatter.ofPattern(if (withYear) "d MMM yyyy" else "d MMM", locale)
    val first = when {
        withYear && start.year != end.year -> full.format(start)
        start.month == end.month -> DateTimeFormatter.ofPattern("d", locale).format(start)
        else -> DateTimeFormatter.ofPattern("d MMM", locale).format(start)
    }
    return stringResource(R.string.trends_range, first, full.format(end))
}

@Composable
private fun EmptyCard() {
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.trends_empty_title), style = Omb.text.cardTitle, color = Omb.colors.text)
        Text(stringResource(R.string.trends_empty_body), style = Omb.text.body, color = Omb.colors.textSecondary)
    }
}

// ------------------------------------------------------------------ Goals

@DrawableRes
internal fun GoalKind.icon(): Int = when (this) {
    GoalKind.CALORIES -> R.drawable.ic_local_fire_department
    GoalKind.SLEEP -> R.drawable.ic_bedtime
    GoalKind.WORKOUT -> R.drawable.ic_directions_run
    GoalKind.STEPS -> R.drawable.ic_directions_walk
    GoalKind.STANDING -> R.drawable.ic_accessibility
    GoalKind.DISTANCE -> R.drawable.ic_straighten
}

private fun GoalKind.label(): Int = when (this) {
    GoalKind.CALORIES -> R.string.trends_goal_calories
    GoalKind.SLEEP -> R.string.trends_goal_sleep
    GoalKind.WORKOUT -> R.string.trends_goal_workout
    GoalKind.STEPS -> R.string.trends_goal_steps
    GoalKind.STANDING -> R.string.trends_goal_standing
    GoalKind.DISTANCE -> R.string.trends_goal_distance
}

private fun GoalKind.inSentence(): Int = when (this) {
    GoalKind.CALORIES -> R.string.trends_goal_in_calories
    GoalKind.SLEEP -> R.string.trends_goal_in_sleep
    GoalKind.WORKOUT -> R.string.trends_goal_in_workout
    GoalKind.STEPS -> R.string.trends_goal_in_steps
    GoalKind.STANDING -> R.string.trends_goal_in_standing
    GoalKind.DISTANCE -> R.string.trends_goal_in_distance
}

@Composable
private fun joined(names: List<String>): String = when (names.size) {
    1 -> names[0]
    2 -> stringResource(R.string.trends_join_two, names[0], names[1])
    else -> stringResource(R.string.trends_join_three, names[0], names[1], names.drop(2).joinToString(", "))
}

/** "Workouts on track. Sleep fell short most nights." */
@Composable
private fun goalSentence(rows: List<GoalDays>, range: TrendRange): String {
    val locale = uiLocale()
    val verdicts = rows.map { it to it.verdict() }
    val on = verdicts.filter { it.second == GoalVerdict.ON_TRACK }.map { it.first.goal.kind }
    val short = verdicts.filter { it.second == GoalVerdict.SHORT }.map { it.first.goal.kind }
    val parts = mutableListOf<String>()
    if (on.isNotEmpty()) {
        parts += if (on.size == rows.size && rows.size > 1) {
            stringResource(R.string.trends_all_on_track)
        } else {
            stringResource(R.string.trends_on_track, joined(on.map { stringResource(it.inSentence()) }))
        }
    }
    if (short.isNotEmpty()) {
        val names = joined(short.map { stringResource(it.inSentence()) })
        parts += stringResource(if (short == listOf(GoalKind.SLEEP)) R.string.trends_short_nights else R.string.trends_short_days, names)
    }
    if (parts.isEmpty()) {
        parts += when {
            verdicts.all { it.second == GoalVerdict.UNKNOWN } -> stringResource(R.string.trends_no_goal_data)
            range == TrendRange.WEEK -> stringResource(R.string.trends_mixed_week)
            else -> stringResource(R.string.trends_mixed_month)
        }
    }
    return parts.joinToString(" ") { p -> p.replaceFirstChar { it.titlecase(locale) } }
}

@Composable
private fun GoalsCard(rows: List<GoalDays>, range: TrendRange) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primary).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            goalSentence(rows, range),
            style = Omb.text.hero.copy(fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.55).sp),
            color = c.onPrimary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { GoalRow(it, range) }
        }
    }
}

@Composable
private fun GoalRow(row: GoalDays, range: TrendRange) {
    val c = Omb.colors
    val faint = c.onPrimary.copy(alpha = 0.15f)
    val hit = if (c.isDark) c.onPrimary else c.sunContainer
    val name = stringResource(row.goal.kind.label())
    val days = row.hasData.size
    val description = if (row.met == null) {
        stringResource(R.string.trends_goal_row_unknown_desc, name)
    } else {
        stringResource(R.string.trends_goal_row_desc, name, row.count, days)
    }
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(faint), contentAlignment = Alignment.Center) {
            Icon(painterResource(row.goal.kind.icon()), null, Modifier.size(18.dp), tint = c.onPrimary)
        }
        Text(name, style = Omb.text.chip, color = c.onPrimary, modifier = Modifier.width(72.dp))
        val met = row.met ?: List(days) { false }
        if (range == TrendRange.WEEK) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                met.forEach { Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(5.dp)).background(if (it) hit else faint)) }
            }
        } else {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                met.forEach { Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(3.dp)).background(if (it) hit else faint)) }
            }
        }
        Text(
            if (row.met == null) stringResource(R.string.trends_goal_unknown) else stringResource(R.string.trends_goal_count, row.count, days),
            style = Omb.text.figureS.copy(fontSize = 18.sp),
            color = c.onPrimary,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(if (range == TrendRange.WEEK) 36.dp else 52.dp),
        )
    }
}

// ------------------------------------------------------------------ Sleep

@Composable
private fun SleepTrendCard(t: Trends, scores: List<NightScore?>, goalHours: Int, onClick: () -> Unit) {
    val c = Omb.colors
    val on = c.onPrimaryContainer
    val nights = t.days.count { it.sleepMin != null }
    Column(
        Modifier.fillMaxWidth().chartCard(OmbShapes.tile).clip(OmbShapes.tile).background(c.primaryContainer).clickable(onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TileTitle(R.drawable.ic_bedtime, stringResource(R.string.trends_sleep_avg), on)
                Text(
                    t.average { it.sleepMin }?.let { hm(it) } ?: stringResource(R.string.trends_none),
                    style = Omb.text.figureL.copy(fontSize = 36.sp, lineHeight = 40.sp, letterSpacing = (-0.9).sp),
                    color = on,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val nightsText = pluralStringResource(R.plurals.trends_nights, nights, nights)
                val deep = t.average { it.deepMin }
                val rem = t.average { it.remMin }
                val scored = scores.filterNotNull()
                if (scored.isNotEmpty()) {
                    val avg = Math.round(scored.map { it.value }.average()).toInt()
                    SmallChip(stringResource(R.string.trends_score_chip, avg))
                }
                if (deep != null) SmallChip(stringResource(R.string.trends_deep_chip, hm(deep)))
                SmallChip(if (rem != null) stringResource(R.string.trends_chip_join, stringResource(R.string.trends_rem_chip, hm(rem)), nightsText) else nightsText)
            }
        }
        NightlyChart(t, goalHours)
    }
}

@Composable
private fun SmallChip(text: String) {
    val c = Omb.colors
    Box(
        Modifier.heightIn(min = 28.dp).clip(CircleShape).background(if (c.isDark) c.surface.copy(alpha = 0.4f) else c.surface).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Omb.text.meta.copy(fontWeight = FontWeight.ExtraBold), color = c.onPrimaryContainer)
    }
}

/** Bars per night against a dashed goal line; nights that met the goal are in primary. */
@Composable
private fun NightlyChart(t: Trends, goalHours: Int) {
    val c = Omb.colors
    val on = c.onPrimaryContainer
    val locale = uiLocale()
    val week = t.range == TrendRange.WEEK
    val goalMin = goalHours * 60
    val barMax = 76.dp
    // The goal sits at 80 % of the bar height unless a night was longer.
    val scaleMin = maxOf(goalMin / 0.8f, (t.days.mapNotNull { it.sleepMin }.maxOrNull() ?: 0).toFloat())
    val goalH = barMax * (goalMin / scaleMin)
    val labelStyle = Omb.text.meta.copy(lineHeight = 16.sp)
    val dim = on.copy(alpha = if (c.isDark) 0.5f else 0.7f)
    Box(Modifier.fillMaxWidth().height(100.dp)) {
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(end = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DayBars(
                values = t.days.map { it.sleepMin },
                height = barMax,
                gap = if (week) 10.dp else 2.dp,
                corner = if (week) 10.dp else 3.dp,
                scale = { it / scaleMin },
                color = { if (it >= goalMin) c.primary else dim },
                stub = on.copy(alpha = 0.15f),
                tapToPick = false,
            ) { i -> dayTip(t, i, t.days.getOrNull(i)?.sleepMin?.let { hm(it) }) }
            AxisLabels(t, week, locale, labelStyle, on, gap = 10.dp)
        }
        Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(end = 28.dp, bottom = 20.dp + goalH).height(2.dp)) {
            drawLine(
                on.copy(alpha = 0.4f),
                start = androidx.compose.ui.geometry.Offset(0f, size.height / 2),
                end = androidx.compose.ui.geometry.Offset(size.width, size.height / 2),
                strokeWidth = size.height,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
        }
        Text(
            stringResource(R.string.trends_goal_hours, goalHours),
            style = labelStyle.copy(fontWeight = FontWeight.ExtraBold),
            color = on,
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = (20.dp + goalH - 7.dp).coerceAtLeast(0.dp)),
        )
    }
}

/** One narrow weekday letter per bar for a week; first, middle and last date for a month. */
@Composable
private fun AxisLabels(t: Trends, week: Boolean, locale: Locale, style: androidx.compose.ui.text.TextStyle, color: Color, gap: androidx.compose.ui.unit.Dp) {
    if (week) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            t.days.forEach {
                Text(
                    it.date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                    style = style,
                    color = color,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    } else {
        val f = DateTimeFormatter.ofPattern("d MMM", locale)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(t.days.first(), t.days[t.days.size / 2], t.days.last()).forEach { Text(f.format(it.date), style = style, color = color) }
        }
    }
}

// ------------------------------------------------------------------ Tiles

@Composable
private fun Tile(shape: Shape, container: Color, end: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxHeight().chartCard(shape).clip(shape).background(container).clickable(onClick = onClick).padding(16.dp),
        horizontalAlignment = if (end) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun TileMeta(text: String, color: Color, end: Boolean = false) {
    Text(text, style = Omb.text.meta, color = color, textAlign = if (end) TextAlign.End else TextAlign.Start)
}

private fun dayName(d: TrendDay, range: TrendRange, locale: Locale): String =
    if (range == TrendRange.WEEK) d.date.dayOfWeek.getDisplayName(TextStyle.FULL, locale) else DateTimeFormatter.ofPattern("d MMM", locale).format(d.date)

@Composable
private fun StepsTile(t: Trends, goal: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = Omb.colors
    val on = c.onMintContainer
    val locale = uiLocale()
    val numbers = NumberFormat.getIntegerInstance(locale)
    val week = t.range == TrendRange.WEEK
    val max = maxOf(goal, t.days.mapNotNull { it.steps }.maxOrNull() ?: 0).toFloat()
    Tile(corners(32.dp, 32.dp, 64.dp, 32.dp), c.mintContainer, end = false, modifier, onClick) {
        TileTitle(R.drawable.ic_directions_walk, stringResource(R.string.trends_steps), on)
        Text(t.average { it.steps }?.let { numbers.format(it) } ?: stringResource(R.string.trends_none), style = tileFigure, color = on)
        DayBars(
            values = t.days.map { it.steps },
            height = 56.dp,
            gap = if (week) 4.dp else 1.5.dp,
            corner = if (week) 6.dp else 2.dp,
            scale = { it / max },
            color = { if (it >= goal) on else on.copy(alpha = 0.4f) },
            stub = on.copy(alpha = 0.15f),
            tapToPick = false,
        ) { i -> dayTip(t, i, t.days.getOrNull(i)?.steps?.let { numbers.format(it) }) }
        val total = t.total { it.steps }
        if (total != null) {
            val km = t.total { it.distanceM }?.let { stringResource(R.string.trends_km, String.format(locale, "%.1f", it / 1000.0)) }
            TileMeta(
                if (km != null) stringResource(R.string.trends_steps_meta, numbers.format(total), km) else stringResource(R.string.trends_steps_total, numbers.format(total)),
                on,
            )
            TileMeta(stringResource(R.string.trends_goal_met_days, t.days.count { (it.steps ?: 0) >= goal }, t.days.size), on)
        } else {
            TileMeta(stringResource(R.string.trends_no_data), on)
        }
    }
}

@Composable
private fun RestingTile(t: Trends, previous: Int?, modifier: Modifier, onClick: () -> Unit) {
    val c = Omb.colors
    val on = c.onRoseContainer
    val locale = uiLocale()
    val avg = t.average { it.restingHr }
    Tile(corners(32.dp, 32.dp, 32.dp, 64.dp), c.roseContainer, end = true, modifier, onClick) {
        TileTitle(R.drawable.ic_favorite, stringResource(R.string.trends_resting_hr), on)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(avg?.toString() ?: stringResource(R.string.trends_none), style = tileFigure, color = on, modifier = Modifier.alignByBaseline())
            if (avg != null) Text(stringResource(R.string.trends_bpm), style = Omb.text.chip.copy(fontWeight = FontWeight.Bold), color = on, modifier = Modifier.alignByBaseline())
        }
        val resting = t.days.map { it.restingHr }
        ChartScrub(
            slots = if (resting.all { it == null }) 0 else resting.size,
            tip = { i -> dayTip(t, i, resting.getOrNull(i)?.let { stringResource(R.string.today_bpm_value, it) }) },
            modifier = Modifier.fillMaxWidth(),
            center = { i -> if (resting.size <= 1) 0.5f else i / (resting.size - 1f) },
            tapToPick = false,
            guide = on.copy(alpha = 0.35f),
        ) { Sparkline(resting, on, Modifier.fillMaxWidth().height(56.dp)) }
        val lowest = t.days.filter { it.restingHr != null }.minByOrNull { it.restingHr!! }
        if (lowest == null || avg == null) {
            TileMeta(stringResource(R.string.trends_no_data), on, end = true)
        } else {
            TileMeta(stringResource(R.string.trends_lowest_on, lowest.restingHr!!, dayName(lowest, t.range, locale)), on, end = true)
            if (previous != null) {
                val diff = avg - previous
                val week = t.range == TrendRange.WEEK
                TileMeta(
                    when {
                        diff < 0 -> stringResource(if (week) R.string.trends_below_last_week else R.string.trends_below_last_month, -diff)
                        diff > 0 -> stringResource(if (week) R.string.trends_above_last_week else R.string.trends_above_last_month, diff)
                        else -> stringResource(if (week) R.string.trends_same_last_week else R.string.trends_same_last_month)
                    },
                    on,
                    end = true,
                )
            }
        }
    }
}

/** A line through the days that have a value (gaps are bridged). */
@Composable
private fun Sparkline(values: List<Int?>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val pts = values.withIndex().filter { it.value != null }
        if (pts.isEmpty()) return@Canvas
        val lo = pts.minOf { it.value!! } - 2f
        val hi = pts.maxOf { it.value!! } + 2f
        val pad = 4.dp.toPx()
        fun x(i: Int) = if (values.size <= 1) size.width / 2 else size.width * i / (values.size - 1)
        fun y(v: Int) = pad + (size.height - 2 * pad) * (1f - (v - lo) / (hi - lo))
        if (pts.size == 1) {
            drawCircle(color, radius = 3.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x(pts[0].index), y(pts[0].value!!)))
            return@Canvas
        }
        val path = Path()
        pts.forEachIndexed { k, p -> if (k == 0) path.moveTo(x(p.index), y(p.value!!)) else path.lineTo(x(p.index), y(p.value!!)) }
        drawPath(path, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun StressTile(t: Trends, modifier: Modifier, onClick: () -> Unit) {
    val c = Omb.colors
    val on = c.onSunContainer
    val locale = uiLocale()
    val week = t.range == TrendRange.WEEK
    val max = maxOf(1, t.days.mapNotNull { it.avgStress }.maxOrNull() ?: 0).toFloat()
    Tile(corners(32.dp, 64.dp, 32.dp, 32.dp), c.sunContainer, end = false, modifier, onClick) {
        TileTitle(R.drawable.ic_bolt, stringResource(R.string.trends_stress), on)
        Text(t.average { it.avgStress }?.toString() ?: stringResource(R.string.trends_none), style = tileFigure, color = on)
        DayBars(
            values = t.days.map { it.avgStress },
            height = 40.dp,
            gap = if (week) 4.dp else 1.5.dp,
            corner = if (week) 6.dp else 2.dp,
            scale = { it / max },
            color = { on.copy(alpha = 0.7f) },
            stub = on.copy(alpha = 0.15f),
            tapToPick = false,
        ) { i -> dayTip(t, i, t.days.getOrNull(i)?.avgStress?.toString()) }
        Spacer(Modifier.weight(1f))
        val highest = t.days.filter { it.avgStress != null }.maxByOrNull { it.avgStress!! }
        TileMeta(highest?.let { stringResource(R.string.trends_highest_on, dayName(it, t.range, locale)) } ?: stringResource(R.string.trends_no_data), on)
    }
}

@Composable
private fun Spo2Tile(t: Trends, modifier: Modifier, onClick: () -> Unit) {
    val c = Omb.colors
    val week = t.range == TrendRange.WEEK
    val values = t.days.map { it.avgSpo2 }
    val present = values.filterNotNull()
    val lo = minOf(90, present.minOrNull() ?: 90)
    Tile(corners(64.dp, 32.dp, 32.dp, 32.dp), c.surfaceContainer, end = true, modifier, onClick) {
        TileTitle(R.drawable.ic_water_drop, stringResource(R.string.trends_spo2), iconTint = c.primary, labelColor = c.text)
        Text(t.average { it.avgSpo2 }?.let { stringResource(R.string.trends_percent, it) } ?: stringResource(R.string.trends_none), style = tileFigure, color = c.text)
        DayBars(
            values = values,
            height = 40.dp,
            gap = if (week) 6.dp else 2.dp,
            corner = 6.dp,
            scale = { 0.2f + 0.8f * (it - lo) / (100f - lo).coerceAtLeast(1f) },
            color = { c.primary },
            stub = c.primary.copy(alpha = 0.15f),
            barWidth = if (week) 12.dp else null,
            tapToPick = false,
        ) { i -> dayTip(t, i, values.getOrNull(i)?.let { stringResource(R.string.trends_percent, it) }) }
        Spacer(Modifier.weight(1f))
        val text = when {
            present.isEmpty() -> stringResource(R.string.trends_no_data)
            present.max() - present.min() <= 2 -> stringResource(if (week) R.string.trends_steady_week else R.string.trends_steady_month)
            else -> stringResource(R.string.trends_spo2_range, present.min(), present.max())
        }
        TileMeta(text, c.textSecondary, end = true)
    }
}
