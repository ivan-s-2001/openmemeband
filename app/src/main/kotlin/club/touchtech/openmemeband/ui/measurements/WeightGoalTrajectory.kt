package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.features.ForecastSource
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.WeightGoalProgress
import club.touchtech.openmemeband.health.BodyMeasurement
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class GoalPoint(val date: LocalDate, val kg: Double)
internal data class GoalProjection(val anchor: GoalPoint, val earliest: LocalDate, val latest: LocalDate, val source: ForecastSource)
internal data class GoalTrajectory(
    val points: List<GoalPoint>,
    val targetKg: Double,
    val projection: GoalProjection?,
    val first: LocalDate,
    val last: LocalDate,
    val minKg: Double,
    val maxKg: Double,
) {
    fun x(day: LocalDate): Float = if (first == last) .5f else (ChronoUnit.DAYS.between(first, day).toDouble() /
        ChronoUnit.DAYS.between(first, last).coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)

    fun y(kg: Double): Float = ((maxKg - kg) / (maxKg - minKg)).toFloat().coerceIn(0f, 1f)
}

/** Only actual observations and a separate, optional existing forecast. No daily interpolation. */
internal fun goalTrajectory(goals: HealthLifestyleGoals, readings: List<BodyMeasurement>, progress: WeightGoalProgress,
    now: Long, zone: ZoneId): GoalTrajectory? {
    val target = goals.targetWeightKg?.takeIf { it.isFinite() && it in 20.0..300.0 } ?: return null
    val started = goals.weightGoalStartedAt?.takeIf { it <= now }
    fun date(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone).toLocalDate()
    val today = date(now)
    val rawPoints = readings.filter {
        it.timestamp <= now && it.weightKg in 20.0..300.0 &&
            (started == null || it.timestamp >= started)
    }.sortedBy { it.timestamp }
    val points = (listOfNotNull(progress.baseline?.let { GoalPoint(date(it.timestamp), it.kg) }) +
        rawPoints.map { GoalPoint(date(it.timestamp), it.weightKg) }).distinct()
    if (points.isEmpty()) return null
    val forecast = progress.forecast
    val projection = if (forecast != null && progress.currentKg != null) {
        GoalProjection(GoalPoint(today, progress.currentKg), today.plusWeeks(forecast.minWeeks.toLong()),
            today.plusWeeks(forecast.maxWeeks.toLong()), forecast.source)
    } else null
    val start = points.first().date
    val end = maxOf(points.last().date, projection?.latest ?: start)
    val values = points.map { it.kg } + target + listOfNotNull(projection?.anchor?.kg)
    val padding = maxOf(.5, (values.max() - values.min()) * .08)
    return GoalTrajectory(points, target, projection, start, end, values.min() - padding, values.max() + padding)
}
