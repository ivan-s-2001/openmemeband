package club.touchtech.openmemeband.features

import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.round

internal data class WeightGoalBaseline(val kg: Double, val timestamp: Long)

/** Change the weight-related portion of the one shared health plan. Other profile goals are untouched. */
internal fun HealthLifestyleGoals.reviseWeightGoal(direction: BodyGoalDirection?, targetKg: Double?, paceKgPerWeek: Double?,
    now: Long, baseline: WeightGoalBaseline?): HealthLifestyleGoals {
    val target = targetKg.takeIf { direction == BodyGoalDirection.LOSE || direction == BodyGoalDirection.GAIN }
    val pace = paceKgPerWeek.takeIf { direction == BodyGoalDirection.LOSE || direction == BodyGoalDirection.GAIN }
    val revision = direction != bodyDirection || target != targetWeightKg || weightGoalStartedAt == null
    val known = baseline?.takeIf { it.kg.isFinite() && it.kg in 20.0..300.0 && it.timestamp in (now - 14 * 86400L)..now }
    return copy(bodyDirection = direction, targetWeightKg = target, paceKgPerWeek = pace,
        weightGoalStartedAt = if (direction == null) null else if (revision) now else weightGoalStartedAt,
        weightGoalBaselineKg = if (direction == null) null else if (revision) known?.kg else weightGoalBaselineKg,
        weightGoalBaselineAt = if (direction == null) null else if (revision) known?.timestamp else weightGoalBaselineAt)
}

internal fun weightTargetAllowed(direction: BodyGoalDirection?, target: Double?, age: Int?, height: Int?,
    observed: Double?, existing: HealthLifestyleGoals): Boolean {
    if (direction == null || direction == BodyGoalDirection.MAINTAIN) return true
    if (target == null || !target.isFinite() || target !in 20.0..300.0) return false
    if (age == null || age !in 20..120 || height == null || height !in 100..250) return false
    if (direction == BodyGoalDirection.LOSE) {
        val minimum = 18.5 * (height / 100.0) * (height / 100.0)
        if (target < minimum) return false
    }
    if (existing.bodyDirection == direction && existing.targetWeightKg == target) return true
    return observed == null || when (direction) {
        BodyGoalDirection.LOSE -> target < observed
        BodyGoalDirection.GAIN -> target > observed
        BodyGoalDirection.MAINTAIN -> true
    }
}

internal enum class WeightEncouragement { BEGIN, RECORDING, MOVING, NEAR, REACHED, STEADY, MAINTAIN }
internal enum class ForecastSource { TREND, PLAN }

internal data class WeightForecast(val source: ForecastSource, val minWeeks: Int, val maxWeeks: Int)

internal data class WeightGoalProgress(
    val baseline: WeightGoalBaseline?,
    val currentKg: Double?,
    val usingTrend: Boolean,
    val remainingKg: Double?,
    val progress: Double?,
    val nextMilestoneKg: Double?,
    val distinctDays: Int,
    val encouragement: WeightEncouragement,
    val forecast: WeightForecast?,
)

/** Real observations only. Daily medians reduce duplicate readings and scale noise. */
internal fun weightGoalProgress(goals: HealthLifestyleGoals, readings: List<BodyMeasurement>, now: Long, zone: ZoneId,
    adultForecast: Boolean): WeightGoalProgress {
    val direction = goals.bodyDirection
    val target = goals.targetWeightKg?.takeIf { it.isFinite() && it in 20.0..300.0 }
    val started = goals.weightGoalStartedAt?.takeIf { it <= now }
    val valid = readings.filter { it.timestamp <= now && it.weightKg in 20.0..300.0 }.sortedBy { it.timestamp }
    val inGoal = if (started == null) emptyList() else valid.filter { it.timestamp >= started }
    val baseline = if (started == null) null else
        goals.weightGoalBaselineKg?.let { kg -> goals.weightGoalBaselineAt?.takeIf { it <= started }?.let { WeightGoalBaseline(kg, it) } }
            ?: inGoal.firstOrNull()?.let { WeightGoalBaseline(it.weightKg, it.timestamp) }
    fun date(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone).toLocalDate()
    val today = date(now)
    val dailies = inGoal.groupBy { date(it.timestamp) }.map { (day, rows) -> day to median(rows.map { it.weightKg }) }.sortedBy { it.first }
    val latest = valid.lastOrNull()
    val currentObservation = listOfNotNull(latest?.let { WeightGoalBaseline(it.weightKg, it.timestamp) }, baseline).maxByOrNull { it.timestamp }
    val recent = dailies.filter { it.first >= today.minusDays(13) }
    val fresh = currentObservation?.let { ChronoUnit.DAYS.between(date(it.timestamp), today) <= 14 } == true
    val trendCurrent = recent.size >= 3 && fresh
    val current = if (trendCurrent) median(recent.map { it.second }) else currentObservation?.kg
    val sign = if (direction == BodyGoalDirection.LOSE) -1 else 1
    val moving = direction == BodyGoalDirection.LOSE || direction == BodyGoalDirection.GAIN
    val remaining = if (moving && current != null && target != null) maxOf(0.0, (target - current) * sign) else null
    val initialDistance = if (baseline != null && target != null && moving) (target - baseline.kg) * sign else null
    val progress = if (remaining != null && initialDistance != null && initialDistance > .05)
        (1 - remaining / initialDistance).coerceIn(0.0, 1.0) else null
    val next = if (baseline != null && initialDistance != null && initialDistance >= 1 && progress != null && progress < 1)
        listOf(.25, .5, .75, 1.0).firstOrNull { it > progress + .001 }?.let {
            round((baseline.kg + initialDistance * sign * it) * 10) / 10
        } else null
    val encouragement = when {
        direction == BodyGoalDirection.MAINTAIN -> WeightEncouragement.MAINTAIN
        remaining != null && remaining <= .05 && fresh -> WeightEncouragement.REACHED
        progress != null && progress >= .75 && fresh -> WeightEncouragement.NEAR
        progress != null && progress >= .25 && fresh -> WeightEncouragement.MOVING
        dailies.isEmpty() -> WeightEncouragement.BEGIN
        dailies.size < 4 -> WeightEncouragement.RECORDING
        else -> WeightEncouragement.STEADY
    }
    val forecast = if (adultForecast && fresh && moving && remaining != null && remaining > .05 && baseline != null) {
        val recentSeries = dailies.filter { it.first >= today.minusDays(60) }
        trendForecast(recentSeries, today, remaining, sign) ?: goals.paceKgPerWeek
            ?.takeIf { recentSeries.size < 4 && it.isFinite() && it in .01..1.0 }?.let { forecastRange(ForecastSource.PLAN, remaining, it * .75, it * 1.25) }
    } else null
    return WeightGoalProgress(baseline, current, trendCurrent, remaining, progress, next, dailies.size, encouragement, forecast)
}

private fun median(values: List<Double>): Double {
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
}

/** Not a physiological simulation. The robust pairwise slope is only a provisional
 * extrapolation when a sufficiently long, consistent series moves toward the goal. */
private fun trendForecast(points: List<Pair<LocalDate, Double>>, today: LocalDate, remaining: Double, sign: Int): WeightForecast? {
    if (points.size < 4 || ChronoUnit.DAYS.between(points.first().first, points.last().first) < 21 ||
        ChronoUnit.DAYS.between(points.last().first, today) > 10) return null
    val slopes = buildList {
        for (i in points.indices) for (j in i + 1 until points.size) {
            val days = ChronoUnit.DAYS.between(points[i].first, points[j].first)
            if (days >= 7) add((points[j].second - points[i].second) * sign * 7 / days)
        }
    }.sorted()
    if (slopes.size < 3 || slopes.count { it > .05 }.toDouble() / slopes.size < .75) return null
    val speed = median(slopes)
    val low = minOf(speed * .75, slopes[slopes.size / 4])
    val high = maxOf(speed * 1.25, slopes[slopes.size * 3 / 4])
    if (low <= .05 || speed > 1 || high > 1.5) return null
    return forecastRange(ForecastSource.TREND, remaining, low, high)
}

private fun forecastRange(source: ForecastSource, remaining: Double, slow: Double, fast: Double): WeightForecast? {
    if (slow <= 0 || fast <= 0 || remaining / slow > 104) return null
    val minimum = maxOf(1, ceil(remaining / fast).toInt())
    val maximum = maxOf(minimum, ceil(remaining / slow).toInt())
    return WeightForecast(source, minimum, maximum)
}
