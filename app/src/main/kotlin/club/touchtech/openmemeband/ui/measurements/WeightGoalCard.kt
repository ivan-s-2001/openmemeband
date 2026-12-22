package club.touchtech.openmemeband.ui.measurements

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.ForecastSource
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.WeightEncouragement
import club.touchtech.openmemeband.features.weightGoalProgress
import club.touchtech.openmemeband.features.weightTargetAllowed
import club.touchtech.openmemeband.health.RecordedBodyMeasurement
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.SwitchListRow
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.Track
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
internal fun WeightGoalCard(goals: HealthLifestyleGoals, records: List<RecordedBodyMeasurement>, age: Int?, height: Int?,
    onEdit: () -> Unit) {
    val c = Omb.colors
    val zone = ZoneId.systemDefault()
    val now = Instant.now().epochSecond
    val target = goals.targetWeightKg
    val configured = goals.bodyDirection == BodyGoalDirection.MAINTAIN ||
        (goals.bodyDirection != null && target != null)
    val adult = age != null && age in 20..120 && height != null && height in 100..250 &&
        weightTargetAllowed(goals.bodyDirection, target, age, height, null, goals)
    val progress = remember(goals, records, LocalDate.now(), zone, adult) {
        weightGoalProgress(goals, records.map { it.value }, now, zone, adult)
    }
    val trajectory = remember(goals, records, progress, zone) { goalTrajectory(goals, records.map { it.value }, progress, now, zone) }
    DetailCard {
        CardHeader(stringResource(R.string.body_metric_weight_plan)) {
            if (configured) IconButton(onClick = onEdit) {
                Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.profile_weight_nutrition), tint = c.primary)
            }
        }
        if (!configured) {
            Text(stringResource(R.string.weight_goal_prompt), style = Omb.text.body, color = c.textSecondary)
            PillButton(stringResource(R.string.weight_goal_set), onEdit, Modifier.fillMaxWidth(), icon = R.drawable.ic_target, large = true)
        } else {
            if (goals.bodyDirection == BodyGoalDirection.MAINTAIN) {
                Text(stringResource(R.string.lifestyle_maintain), style = Omb.text.figureM, color = c.primary)
            } else if (target != null) {
                Text(stringResource(R.string.body_metric_target_value, target), style = Omb.text.figureL, color = c.primary)
            }
            val fraction = progress.progress
            if (fraction != null || progress.remainingKg != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(progress.remainingKg?.let { stringResource(R.string.weight_goal_remaining, it) }
                        ?: stringResource(R.string.weight_goal_completed), style = Omb.text.rowTitle, color = c.text, modifier = Modifier.weight(1f))
                    if (fraction != null) Text(stringResource(R.string.weight_goal_percent, (fraction * 100).roundToInt()), style = Omb.text.figureM, color = c.primary)
                }
                if (fraction != null) Track(fraction.toFloat(), c.primary.copy(alpha = .15f), c.primary, 8.dp, Modifier.fillMaxWidth())
            }
            progress.currentKg?.let {
                Text(stringResource(if (progress.usingTrend) R.string.weight_goal_trend_basis else R.string.weight_goal_latest_basis, it),
                    style = Omb.text.meta, color = c.textSecondary)
            }
            trajectory?.let { WeightTrajectoryChart(it) }
            if (progress.baseline == null) Text(stringResource(R.string.weight_goal_no_baseline), style = Omb.text.rowSub, color = c.textSecondary)
            val forecast = progress.forecast
            if (forecast != null) {
                val today = LocalDate.now()
                val formatter = DateTimeFormatter.ofPattern("LLLL yyyy", LocalConfiguration.current.locales[0])
                val first = today.plusWeeks(forecast.minWeeks.toLong()).format(formatter)
                val last = today.plusWeeks(forecast.maxWeeks.toLong()).format(formatter)
                Text(if (first == last) stringResource(R.string.weight_goal_when_one, first)
                else stringResource(R.string.weight_goal_when_range, first, last), style = Omb.text.cardTitle, color = c.text)
                Text(stringResource(if (forecast.source == ForecastSource.TREND) R.string.weight_goal_forecast_trend else R.string.weight_goal_forecast_plan),
                    style = Omb.text.meta, color = c.textSecondary)
            } else if (progress.remainingKg?.let { it > .05 } == true) {
                Text(stringResource(when {
                    age == null || height == null -> R.string.weight_goal_need_profile
                    !adult -> R.string.weight_goal_forecast_unavailable
                    else -> R.string.weight_goal_no_forecast
                }), style = Omb.text.rowSub, color = c.textSecondary)
            }
            if (goals.weightMotivationEnabled) {
                val message = when (progress.encouragement) {
                    WeightEncouragement.BEGIN -> R.string.weight_goal_motivation_begin
                    WeightEncouragement.RECORDING -> R.string.weight_goal_motivation_recording
                    WeightEncouragement.MOVING -> R.string.weight_goal_motivation_moving
                    WeightEncouragement.NEAR -> R.string.weight_goal_motivation_near
                    WeightEncouragement.REACHED -> R.string.weight_goal_motivation_reached
                    WeightEncouragement.STEADY -> R.string.weight_goal_motivation_steady
                    WeightEncouragement.MAINTAIN -> R.string.weight_goal_motivation_maintain
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(message), style = Omb.text.cardTitle, color = c.text)
                    progress.nextMilestoneKg?.let {
                        Text(stringResource(R.string.weight_goal_next_milestone, it), style = Omb.text.rowSub, color = c.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeightTrajectoryChart(trajectory: GoalTrajectory) {
    val c = Omb.colors
    val label = stringResource(R.string.goal_trajectory_accessible)
    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    Canvas(Modifier.fillMaxWidth().height(116.dp).semantics { contentDescription = label }) {
        val pad = 7.dp.toPx()
        fun coordinate(point: GoalPoint) = Offset(
            pad + trajectory.x(point.date) * (size.width - 2 * pad),
            pad + trajectory.y(point.kg) * (size.height - 2 * pad),
        )
        val targetY = coordinate(GoalPoint(trajectory.first, trajectory.targetKg)).y
        drawLine(c.textSecondary.copy(alpha = .55f), Offset(pad, targetY), Offset(size.width - pad, targetY), 1.dp.toPx(), pathEffect = dash)
        trajectory.points.zipWithNext().forEach { (a, b) ->
            drawLine(c.primary, coordinate(a), coordinate(b), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
        trajectory.points.forEach { drawCircle(c.primary, 2.7.dp.toPx(), coordinate(it)) }
        trajectory.projection?.let { forecast ->
            val start = coordinate(forecast.anchor)
            val early = coordinate(GoalPoint(forecast.earliest, trajectory.targetKg))
            val late = coordinate(GoalPoint(forecast.latest, trajectory.targetKg))
            val projectionColor = c.onMintContainer
            drawLine(projectionColor, start, early, 1.5.dp.toPx(), pathEffect = dash)
            if (early != late) {
                drawLine(projectionColor, start, late, 1.5.dp.toPx(), pathEffect = dash)
                drawLine(projectionColor.copy(alpha = .45f), early, late, 5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val fmt = DateTimeFormatter.ofPattern("d MMM yy", LocalConfiguration.current.locales[0])
        Text(trajectory.first.format(fmt), style = Omb.text.meta, color = c.textSecondary)
        if (trajectory.first != trajectory.last) Text(trajectory.last.format(fmt), style = Omb.text.meta, color = c.textSecondary)
    }
    Text(stringResource(R.string.goal_trajectory_legend), style = Omb.text.meta, color = c.textSecondary)
    if (trajectory.projection != null) Text(stringResource(if (trajectory.projection.source == ForecastSource.PLAN)
        R.string.goal_trajectory_plan else R.string.goal_trajectory_forecast), style = Omb.text.meta, color = c.onMintContainer)
}

@Composable
internal fun WeightGoalEditor(current: HealthLifestyleGoals, observed: Double?, age: Int?, height: Int?, busy: Boolean,
    onSave: (BodyGoalDirection?, Double?, Double?, Boolean) -> Unit, onDismiss: () -> Unit) {
    var direction by rememberSaveable { mutableStateOf(current.bodyDirection) }
    var target by rememberSaveable { mutableStateOf(current.targetWeightKg?.toString().orEmpty()) }
    var pace by rememberSaveable { mutableStateOf(current.paceKgPerWeek?.takeIf { it in .01..1.0 }?.toString().orEmpty()) }
    var motivation by rememberSaveable { mutableStateOf(current.weightMotivationEnabled) }
    val changing = direction == BodyGoalDirection.LOSE || direction == BodyGoalDirection.GAIN
    val targetNumber = target.trim().replace(',', '.').toDoubleOrNull()
    val paceNumber = pace.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in .01..1.0 }
    val valid = direction != null && weightTargetAllowed(direction, targetNumber, age, height, observed, current) &&
        (!changing || pace.isBlank() || paceNumber != null)
    OmbSheet(onDismiss) {
        Text(stringResource(R.string.body_metric_weight_plan), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Segmented(listOf<Pair<BodyGoalDirection?, String>>(
            BodyGoalDirection.LOSE to stringResource(R.string.weight_goal_lose),
            BodyGoalDirection.MAINTAIN to stringResource(R.string.weight_goal_keep),
            BodyGoalDirection.GAIN to stringResource(R.string.weight_goal_gain),
        ), direction, { direction = it }, Modifier.fillMaxWidth(), equalWidth = true)
        if (changing) {
            FilledField(stringResource(R.string.lifestyle_target_weight), target, { value ->
                target = value.filter { it.isDigit() || it == '.' || it == ',' }.take(8)
            }, keyboardType = KeyboardType.Decimal, focusUnderlineOnly = true)
            FilledField(stringResource(R.string.weight_goal_optional_pace), pace, { value ->
                pace = value.filter { it.isDigit() || it == '.' || it == ',' }.take(6)
            }, keyboardType = KeyboardType.Decimal, focusUnderlineOnly = true)
            if (target.isNotBlank() && !weightTargetAllowed(direction, targetNumber, age, height, observed, current))
                Text(stringResource(R.string.weight_goal_invalid), style = Omb.text.rowSub, color = Omb.colors.error)
            Text(stringResource(R.string.weight_goal_health_note), style = Omb.text.meta, color = Omb.colors.textSecondary)
        }
        SwitchListRow(stringResource(R.string.weight_goal_motivation), checked = motivation, enabled = !busy) { motivation = it }
        PillButton(stringResource(R.string.lifestyle_save), {
            onSave(direction, targetNumber.takeIf { changing }, paceNumber.takeIf { changing }, motivation)
        }, Modifier.fillMaxWidth(), enabled = valid && !busy, large = true)
        if (current.bodyDirection != null) PillButton(stringResource(R.string.weight_goal_clear), {
            onSave(null, null, null, motivation)
        }, Modifier.fillMaxWidth(), enabled = !busy, style = PillStyle.TEXT)
    }
}
