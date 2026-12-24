package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import java.time.LocalDate

internal data class WaterEntry(val id: Long, val ml: Int, val recordedAt: Long?)
internal data class WaterDay(val total: Int, val goal: Int?, val entries: List<WaterEntry>)

/** Existing daily totals are retained as a single undated entry, never assigned a fictitious time. */
internal fun createWaterDiaryTable(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_water_entries (
        id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL, ml INTEGER NOT NULL CHECK(ml > 0),
        recorded_at INTEGER)""")
    db.execSQL("CREATE INDEX IF NOT EXISTS nutrition_water_entries_day ON nutrition_water_entries(day, id)")
    db.execSQL("""INSERT INTO nutrition_water_entries(day, ml, recorded_at)
        SELECT w.day, w.ml, NULL FROM nutrition_water w WHERE w.ml > 0 AND NOT EXISTS
        (SELECT 1 FROM nutrition_water_entries e WHERE e.day = w.day)""")
}

internal fun SQLiteDatabase.waterGoalForDay(day: LocalDate): Int? =
    (if (day == LocalDate.now()) rawQuery("SELECT water_ml FROM nutrition_targets WHERE id = 1", null)
    else rawQuery("SELECT water_ml FROM nutrition_day_targets WHERE day = ?", arrayOf(day.toString()))).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) else null
    }

private fun SQLiteDatabase.entries(day: LocalDate): List<WaterEntry> =
    rawQuery("SELECT id, ml, recorded_at FROM nutrition_water_entries WHERE day = ? ORDER BY id DESC", arrayOf(day.toString())).use { c ->
        buildList { while (c.moveToNext()) add(WaterEntry(c.getLong(0), c.getInt(1), if (c.isNull(2)) null else c.getLong(2))) }
    }

internal fun HealthStore.waterDiary(day: LocalDate): WaterDay {
    val db = readableDatabase
    db.beginTransactionNonExclusive()
    try {
        val result = WaterDay(nutritionWater(day), db.waterGoalForDay(day), db.entries(day))
        db.setTransactionSuccessful()
        return result
    } finally { db.endTransaction() }
}

internal fun HealthStore.addWaterEntry(day: LocalDate, ml: Int, targets: NutritionTargets) =
    changeWaterDiary(day, targets) { db, current ->
        require(ml > 0)
        val total = requireNotNull(waterTotalAfterChange(current, ml))
        db.insertOrThrow("nutrition_water_entries", null, ContentValues().apply {
            put("day", day.toString())
            put("ml", ml)
            put("recorded_at", System.currentTimeMillis())
        })
        total
    }

internal fun HealthStore.editWaterEntry(day: LocalDate, entry: WaterEntry, ml: Int, targets: NutritionTargets) =
    changeWaterDiary(day, targets) { db, current ->
        require(ml in 1..MAX_WATER_ML)
        val total = requireNotNull(waterTotalAfterEntryEdit(current, entry.ml, ml))
        check(db.update("nutrition_water_entries", ContentValues().apply { put("ml", ml) },
            "id = ? AND day = ? AND ml = ?", arrayOf(entry.id.toString(), day.toString(), entry.ml.toString())) == 1)
        total
    }

internal fun HealthStore.removeWaterEntry(day: LocalDate, entry: WaterEntry, targets: NutritionTargets) =
    changeWaterDiary(day, targets) { db, current ->
        val total = requireNotNull(waterTotalAfterEntryEdit(current, entry.ml, 0))
        check(db.delete("nutrition_water_entries", "id = ? AND day = ? AND ml = ?",
            arrayOf(entry.id.toString(), day.toString(), entry.ml.toString())) == 1)
        total
    }

private fun HealthStore.changeWaterDiary(day: LocalDate, targets: NutritionTargets, change: (SQLiteDatabase, Int) -> Int) {
    require(!day.isAfter(LocalDate.now()))
    val db = writableDatabase
    db.beginTransaction()
    try {
        val current = nutritionWater(day)
        check(db.entries(day).sumOf { it.ml.toLong() } == current.toLong())
        val total = change(db, current)
        check(db.entries(day).sumOf { it.ml.toLong() } == total.toLong())
        if (day == LocalDate.now()) {
            // Water writes must not replace unrelated targets, particularly after a concurrent profile save.
            db.snapshotNutritionTargetsIfAbsent(day, targets.copy(waterMl = db.waterGoalForDay(day)))
        }
        db.insertWithOnConflict("nutrition_water", null, ContentValues().apply {
            put("day", day.toString())
            put("ml", total)
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

private fun SQLiteDatabase.snapshotNutritionTargetsIfAbsent(day: LocalDate, targets: NutritionTargets) {
    val exists = rawQuery("SELECT 1 FROM nutrition_day_targets WHERE day = ?", arrayOf(day.toString())).use { it.moveToFirst() }
    if (!exists) snapshotNutritionTargets(day, targets)
}

/** The current goal changes the preference going forward; editing history affects only that day. */
internal fun HealthStore.setWaterGoal(day: LocalDate, expected: Int?, goal: Int?, targets: NutritionTargets) {
    require(!day.isAfter(LocalDate.now()))
    require(goal == null || goal in 1..MAX_WATER_ML)
    val db = writableDatabase
    db.beginTransaction()
    try {
        check(expected == db.waterGoalForDay(day))
        val values = ContentValues().apply { put("water_ml", goal) }
        if (day == LocalDate.now()) {
            if (db.update("nutrition_targets", values, "id = 1", null) == 0) {
                db.insertOrThrow("nutrition_targets", null, ContentValues(values).apply {
                    put("id", 1)
                    put("mode", NutritionGoalMode.ESTIMATED.name)
                })
            }
            db.snapshotNutritionTargetsIfAbsent(day, targets.copy(waterMl = goal))
        }
        if (db.update("nutrition_day_targets", values, "day = ?", arrayOf(day.toString())) == 0) {
            db.insertOrThrow("nutrition_day_targets", null, ContentValues(values).apply { put("day", day.toString()) })
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}
