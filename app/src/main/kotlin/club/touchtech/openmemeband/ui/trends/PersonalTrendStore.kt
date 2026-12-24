package club.touchtech.openmemeband.ui.trends

import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.bloodPressureMeasurements
import club.touchtech.openmemeband.health.bodyMeasurements
import club.touchtech.openmemeband.health.nutritionInsights
import java.time.LocalDate
import java.time.ZoneId

internal fun HealthStore.personalTrends(first: LocalDate, end: LocalDate, days: Int, zone: ZoneId): PersonalTrendData {
    val to = end.plusDays(1).atStartOfDay(zone).toEpochSecond()
    // Body changes are slower and measurements need not happen every day.
    val bodyRows = bodyMeasurements(limit = 2000, beforeExclusive = to).asReversed().map { it.value }
    val body = dailyLatest(bodyRows, end.minusDays(89), end, zone) { it.timestamp }
    val fat = bodyRows.lastOrNull { it.bodyFatPercent != null && it.timestamp >= end.minusDays(89).atStartOfDay(zone).toEpochSecond() }
    val pressure = bloodPressureMeasurements(limit = 2000, beforeExclusive = to).asReversed().map { it.value }
        .filter { it.timestamp >= first.atStartOfDay(zone).toEpochSecond() }
    val water = readableDatabase.rawQuery(
        """SELECT w.day, w.ml, t.water_ml FROM nutrition_water w
           LEFT JOIN nutrition_day_targets t ON w.day = t.day
           WHERE w.day BETWEEN ? AND ? ORDER BY w.day""",
        arrayOf(first.toString(), end.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(WaterTrendDay(LocalDate.parse(cursor.getString(0)), cursor.getInt(1),
                cursor.getInt(2).takeUnless { cursor.isNull(2) }))
        }
    }
    return PersonalTrendData(body, fat, pressure, nutritionInsights(end, days).summary, water)
}
