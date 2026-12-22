package club.touchtech.openmemeband.ui.trends

import club.touchtech.openmemeband.health.BloodPressureMeasurement
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.protocol.nutrition.NutritionInsightSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class WaterTrendDay(val date: LocalDate, val ml: Int, val targetMl: Int?)

data class PersonalTrendData(
    val body: List<BodyMeasurement> = emptyList(),
    val composition: BodyMeasurement? = null,
    val pressure: List<BloodPressureMeasurement> = emptyList(),
    val nutrition: NutritionInsightSummary? = null,
    val water: List<WaterTrendDay> = emptyList(),
) {
    val hasData: Boolean
        get() = body.isNotEmpty() || pressure.isNotEmpty() || water.isNotEmpty() ||
            nutrition?.days?.any { it.observed != null } == true

    val waterMean: Int? get() = water.takeIf { it.isNotEmpty() }?.map { it.ml }?.average()?.toInt()
    val waterGoalDays: Int get() = water.count { it.targetMl != null && it.targetMl > 0 }
    val waterGoalMet: Int get() = water.count { it.targetMl != null && it.targetMl > 0 && it.ml >= it.targetMl }
}

internal fun <T> dailyLatest(
    rows: List<T>,
    first: LocalDate,
    last: LocalDate,
    zone: ZoneId,
    timestamp: (T) -> Long,
): List<T> = rows.sortedBy { timestamp(it) }
    .groupBy { Instant.ofEpochSecond(timestamp(it)).atZone(zone).toLocalDate() }
    .filterKeys { it in first..last }
    .values.map { it.last() }

/** No change is implied by multiple weigh-ins on the same calendar day. */
internal fun weightChange(body: List<BodyMeasurement>): Double? {
    if (body.size < 2) return null
    return body.last().weightKg - body.first().weightKg
}
