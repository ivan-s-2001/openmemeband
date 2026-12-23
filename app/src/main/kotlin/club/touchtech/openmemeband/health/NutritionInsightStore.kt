package club.touchtech.openmemeband.health

import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.DatedWeight
import club.touchtech.openmemeband.protocol.nutrition.ExtraNutrientCoverage
import club.touchtech.openmemeband.protocol.nutrition.NutrientCoverage
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionInsightDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionInsightSummary
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.NutritionWeightTrend
import club.touchtech.openmemeband.protocol.nutrition.nutritionInsightSummary
import club.touchtech.openmemeband.protocol.nutrition.nutritionWeightTrend
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Explicit diary completeness is private, not a family object. Include it in local backup. */
internal fun createNutritionInsightTables(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS nutrition_day_complete (day TEXT PRIMARY KEY NOT NULL)")
    // All diary writers, including family imports and future move/copy actions, invalidate
    // confirmation in the same transaction. An edited day must be explicitly confirmed again.
    db.execSQL("""CREATE TRIGGER IF NOT EXISTS nutrition_insight_insert AFTER INSERT ON nutrition_entries
        BEGIN DELETE FROM nutrition_day_complete WHERE day = NEW.day; END""")
    db.execSQL("""CREATE TRIGGER IF NOT EXISTS nutrition_insight_update AFTER UPDATE ON nutrition_entries
        BEGIN DELETE FROM nutrition_day_complete WHERE day = OLD.day OR day = NEW.day; END""")
    db.execSQL("""CREATE TRIGGER IF NOT EXISTS nutrition_insight_delete AFTER DELETE ON nutrition_entries
        BEGIN DELETE FROM nutrition_day_complete WHERE day = OLD.day; END""")
}

internal data class NutritionDayCompletion(val hasEntries: Boolean, val confirmed: Boolean)

internal fun HealthStore.nutritionDayCompletion(date: LocalDate): NutritionDayCompletion =
    readableDatabase.rawQuery(
        """SELECT EXISTS(SELECT 1 FROM nutrition_entries WHERE day = ?),
            EXISTS(SELECT 1 FROM nutrition_day_complete WHERE day = ?)""",
        arrayOf(date.toString(), date.toString()),
    ).use { cursor ->
        check(cursor.moveToFirst())
        val hasEntries = cursor.getInt(0) != 0
        NutritionDayCompletion(hasEntries, hasEntries && cursor.getInt(1) != 0)
    }

internal fun HealthStore.setNutritionDayComplete(date: LocalDate, complete: Boolean) {
    require(!date.isAfter(LocalDate.now()))
    val db = writableDatabase
    db.beginTransaction()
    try {
        if (complete) {
            // Empty days are never silently counted as zero intake.
            check(nutritionDayCompletion(date).hasEntries)
            db.execSQL("INSERT OR IGNORE INTO nutrition_day_complete(day) VALUES(?)", arrayOf(date.toString()))
        } else {
            db.delete("nutrition_day_complete", "day = ?", arrayOf(date.toString()))
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

internal data class NutritionFoodContribution(val name: String, val brand: String?, val kcal: Double)
internal data class NutritionInsightsData(
    val summary: NutritionInsightSummary,
    val weight: NutritionWeightTrend?,
    val topFoods: List<NutritionFoodContribution>,
    val extras: ExtraNutrientCoverage,
)

internal fun HealthStore.nutritionInsights(end: LocalDate, days: Int): NutritionInsightsData {
    require(days in 1..31 && !end.isAfter(LocalDate.now()))
    val start = end.minusDays(days.toLong() - 1)
    val db = readableDatabase
    db.beginTransactionNonExclusive()
    try {
        // LEFT JOIN on per-day aggregates preserves exact per-entry snapshots; no current product
        // lookup, no substitution of today's targets for missing snapshots, no false zero days.
        val entries = db.rawQuery(
            """SELECT totals.day, totals.energy, totals.protein, totals.fat, totals.carbs,
                CASE WHEN c.day IS NOT NULL THEN 1 ELSE 0 END, t.kcal, t.protein, t.fat, t.carbs, t.water_ml
                FROM (SELECT day, SUM(kcal * (grams / 100.0)) AS energy,
                    SUM(protein * (grams / 100.0)) AS protein, SUM(fat * (grams / 100.0)) AS fat,
                    SUM(carbs * (grams / 100.0)) AS carbs
                    FROM nutrition_entries WHERE day BETWEEN ? AND ? GROUP BY day) AS totals
                LEFT JOIN nutrition_day_targets AS t ON t.day = totals.day
                LEFT JOIN nutrition_day_complete AS c ON c.day = totals.day ORDER BY totals.day""",
            arrayOf(start.toString(), end.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    fun number(index: Int): Double? = cursor.getDouble(index).takeUnless { cursor.isNull(index) }
                    add(NutritionInsightDay(LocalDate.parse(cursor.getString(0)),
                        Nutrients(cursor.getDouble(1), cursor.getDouble(2), cursor.getDouble(3), cursor.getDouble(4)),
                        cursor.getInt(5) != 0, NutritionTargets(number(6), number(7), number(8), number(9), number(10)?.toInt())))
                }
            }
        }
        val zone = ZoneId.systemDefault()
        val from = end.minusDays(29).atStartOfDay(zone).toEpochSecond()
        val until = minOf(end.plusDays(1).atStartOfDay(zone).toEpochSecond(), Instant.now().epochSecond + 1)
        val weights = db.rawQuery(
            "SELECT ts, weight FROM body_measurements WHERE ts >= ? AND ts < ? ORDER BY ts",
            arrayOf(from.toString(), until.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(DatedWeight(Instant.ofEpochSecond(cursor.getLong(0)).atZone(zone).toLocalDate(), cursor.getDouble(1)))
                }
            }
        }
        // Use the immutable diary labels and original facts; never rewrite history from the library.
        val top = db.rawQuery(
            """SELECT e.name, e.brand, SUM(e.kcal * e.grams / 100.0) AS energy
                FROM nutrition_entries e JOIN nutrition_day_complete c ON c.day = e.day
                WHERE e.day BETWEEN ? AND ? GROUP BY e.name, e.brand
                HAVING energy > 0 ORDER BY energy DESC, e.name, e.brand LIMIT 3""",
            arrayOf(start.toString(), end.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(NutritionFoodContribution(cursor.getString(0),
                    cursor.getString(1), cursor.getDouble(2)))
            }
        }
        // Period totals are over recorded entries, not a daily goal or an implied whole diet.
        val extras = db.rawQuery("""SELECT COUNT(*),
            SUM(fiber*grams/100.0), COUNT(fiber), SUM(sugars*grams/100.0), COUNT(sugars),
            SUM(salt*grams/100.0), COUNT(salt), SUM(saturated_fat*grams/100.0), COUNT(saturated_fat)
            FROM nutrition_entries WHERE day BETWEEN ? AND ?""", arrayOf(start.toString(), end.toString())).use { c ->
            check(c.moveToFirst())
            fun coverage(i: Int) = NutrientCoverage(c.getDouble(i).takeUnless { c.isNull(i) }, c.getInt(i + 1), c.getInt(0))
            ExtraNutrientCoverage(coverage(1), coverage(3), coverage(5), coverage(7))
        }
        val result = NutritionInsightsData(nutritionInsightSummary(start, end, entries), nutritionWeightTrend(end, weights), top, extras)
        db.setTransactionSuccessful()
        return result
    } finally { db.endTransaction() }
}
