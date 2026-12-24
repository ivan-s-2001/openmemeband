package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.recap.RecapActivityDay
import club.touchtech.openmemeband.recap.RecapFoodDay
import club.touchtech.openmemeband.recap.RecapSnapshot
import club.touchtech.openmemeband.recap.RecapWeightDay
import club.touchtech.openmemeband.recap.RecapWindow
import club.touchtech.openmemeband.recap.RecapWorkoutFact
import club.touchtech.openmemeband.recap.recapTraining
import club.touchtech.openmemeband.training.gymTotals
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

/** All results come from existing local records. Empty/unconfirmed days are not imputed. */
internal suspend fun HealthStore.recap(window: RecapWindow, includeDevice: Boolean, zone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now()): RecapSnapshot {
    val start = window.start.atStartOfDay(zone).toEpochSecond()
    val end = minOf(window.endActual.atStartOfDay(zone).toEpochSecond(), now.epochSecond + 1)
    val db = readableDatabase
    val nutrition = db.rawQuery(
        """SELECT e.day, COUNT(*), SUM(e.kcal * e.grams / 100.0), CASE WHEN c.day IS NOT NULL THEN 1 ELSE 0 END
            FROM nutrition_entries e LEFT JOIN nutrition_day_complete c ON c.day = e.day
            WHERE e.day >= ? AND e.day < ? GROUP BY e.day ORDER BY e.day""",
        arrayOf(window.start.toString(), window.endActual.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(RecapFoodDay(LocalDate.parse(cursor.getString(0)), cursor.getInt(1), cursor.getInt(3) != 0, cursor.getDouble(2)))
        }
    }
    currentCoroutineContext().ensureActive()
    val sessions = db.rawQuery(
        "SELECT payload FROM manual_training_records WHERE id != 'draft' AND started_at >= ? AND started_at < ? ORDER BY started_at",
        arrayOf((start * 1000).toString(), (end * 1000).toString()),
    ).use { cursor ->
        buildList { while (cursor.moveToNext()) add(readSession(JSONObject(cursor.getString(0)))) }
    }.filter { it.entries.isNotEmpty() && it.endMillis <= now.toEpochMilli() + 1000 }
    val facts = sessions.map { RecapWorkoutFact(it.startMillis, it.endMillis, it.durationSeconds, false) } +
        if (includeDevice) workoutsInRange(start, end).filter { it.end <= now.epochSecond + 1 }.map {
            RecapWorkoutFact(it.start * 1000, it.end * 1000, it.durationS?.toLong() ?: (it.end - it.start), true)
        } else emptyList()
    val training = recapTraining(facts, zone)
    val totals = gymTotals(sessions.flatMap { it.entries })
    val weight = db.rawQuery("SELECT ts, weight FROM body_measurements WHERE ts >= ? AND ts < ? ORDER BY ts, id",
        arrayOf(start.toString(), end.toString())).use { cursor ->
        val byDay = linkedMapOf<LocalDate, Double>()
        while (cursor.moveToNext()) {
            val kg = cursor.getDouble(1)
            if (kg.isFinite() && kg > 0) byDay[Instant.ofEpochSecond(cursor.getLong(0)).atZone(zone).toLocalDate()] = kg
        }
        byDay.map { (day, kg) -> RecapWeightDay(day, kg) }
    }
    currentCoroutineContext().ensureActive()
    val activity = if (includeDevice) {
        val sleepByDay = sleeps(start, end).filter { !it.nap && it.end in start until end && it.deepMin != null && it.lightMin != null && it.remMin != null }
            .groupBy { Instant.ofEpochSecond(it.end).atZone(zone).toLocalDate() }
            .mapValues { (_, rows) -> rows.sumOf { (it.deepMin ?: 0) + (it.lightMin ?: 0) + (it.remMin ?: 0) } }
        window.days.map { day ->
            currentCoroutineContext().ensureActive()
            val from = day.atStartOfDay(zone).toEpochSecond()
            val until = minOf(day.plusDays(1).atStartOfDay(zone).toEpochSecond(), end)
            val minuteSteps = db.rawQuery("SELECT SUM(steps), COUNT(steps) FROM minutes WHERE ts >= ? AND ts < ?",
                arrayOf(from.toString(), until.toString())).use { c -> c.moveToFirst(); if (c.getInt(1) > 0) c.getLong(0) else null }
            val summarySteps = summary(from - 3 * 3600, from + 3 * 3600)?.steps?.toLong()
            RecapActivityDay(day, listOfNotNull(minuteSteps, summarySteps).maxOrNull(), sleepByDay[day])
        }.filter { it.steps != null || it.sleepMinutes != null }
    } else emptyList()
    return RecapSnapshot(window, nutrition, training, totals.sets, totals.externalKg, totals.distanceMeters, weight, activity)
}
