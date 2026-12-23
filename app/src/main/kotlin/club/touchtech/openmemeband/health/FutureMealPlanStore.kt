package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.PlannedFoodKind
import club.touchtech.openmemeband.protocol.nutrition.PlannedMealFood
import club.touchtech.openmemeband.protocol.nutrition.planningWeek
import java.time.LocalDate

/** Completely private planning data. Included in health.db backups, never in the family journal or stock. */
internal fun createFutureMealPlanTable(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_future_plan (
        id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL, meal TEXT NOT NULL, name TEXT NOT NULL,
        kind TEXT NOT NULL CHECK(kind IN ('PRODUCT', 'RECIPE', 'BATCH')), quantity REAL NOT NULL CHECK(quantity > 0 AND quantity <= 100000),
        kcal REAL, protein REAL, fat REAL, carbs REAL, food_id INTEGER, recipe_id INTEGER, brand TEXT)""")
    db.execSQL("CREATE INDEX IF NOT EXISTS nutrition_future_plan_day ON nutrition_future_plan(day, id)")
}

private fun Cursor.futureMeal(): PlannedMealFood {
    fun optionalLong(column: Int): Long? = if (isNull(column)) null else getLong(column)
    val baseline = if ((6..9).any { isNull(it) }) null else withNutritionExtras(Nutrients(getDouble(6), getDouble(7), getDouble(8), getDouble(9)))
    return PlannedMealFood(getLong(0), LocalDate.parse(getString(1)), Meal.valueOf(getString(2)), getString(3),
        PlannedFoodKind.valueOf(getString(4)), getDouble(5), baseline, optionalLong(10), optionalLong(11), getString(12))
}

private const val PLAN_COLUMNS = "id, day, meal, name, kind, quantity, kcal, protein, fat, carbs, food_id, recipe_id, brand, fiber, sugars, salt, saturated_fat"

internal fun HealthStore.futureMealPlan(day: LocalDate): List<PlannedMealFood> =
    readableDatabase.rawQuery("SELECT $PLAN_COLUMNS FROM nutrition_future_plan WHERE day = ? ORDER BY id", arrayOf(day.toString())).use { c ->
        buildList { while (c.moveToNext()) add(c.futureMeal()) }
    }

internal fun HealthStore.futureMealWeek(today: LocalDate): List<PlannedMealFood> =
    readableDatabase.rawQuery("SELECT $PLAN_COLUMNS FROM nutrition_future_plan WHERE day >= ? AND day <= ? ORDER BY day, id",
        arrayOf(today.toString(), planningWeek(today).last().toString())).use { c ->
        buildList { while (c.moveToNext()) add(c.futureMeal()) }
    }

private fun SQLiteDatabase.futureMeal(id: Long): PlannedMealFood =
    rawQuery("SELECT $PLAN_COLUMNS FROM nutrition_future_plan WHERE id = ?", arrayOf(id.toString())).use {
        check(it.moveToFirst()) { "Planned item no longer exists" }
        it.futureMeal()
    }

internal fun HealthStore.saveFutureMeal(item: PlannedMealFood) {
    val now = LocalDate.now()
    require(item.day <= planningWeek(now).last())
    val db = writableDatabase
    db.beginTransaction()
    try {
        if (item.id == 0L) {
            require(item.day >= now)
            db.insertOrThrow("nutrition_future_plan", null, ContentValues().apply {
                put("day", item.day.toString()); put("meal", item.meal.name); put("name", item.name); put("kind", item.kind.name)
                put("quantity", item.quantity); put("kcal", item.baseline?.kcal); put("protein", item.baseline?.protein)
                put("fat", item.baseline?.fat); put("carbs", item.baseline?.carbs); put("food_id", item.productId)
                put("recipe_id", item.recipeId); put("brand", item.brand)
                putNutritionExtras(item.baseline)
            })
        } else {
            // Editing a plan cannot silently substitute a different product or recipe.
            val saved = db.futureMeal(item.id)
            require(saved.copy(quantity = item.quantity) == item)
            check(db.update("nutrition_future_plan", ContentValues().apply { put("quantity", item.quantity) },
                "id = ?", arrayOf(item.id.toString())) == 1)
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

internal fun HealthStore.removeFutureMeal(id: Long) {
    writableDatabase.delete("nutrition_future_plan", "id = ?", arrayOf(id.toString()))
    notifyChanged()
}

/** One actual product portion, one plan removal, one transaction. Repeating an already accepted
 * confirmation cannot log it twice. Only explicit confirmation is permitted to reach this method. */
internal fun HealthStore.confirmFutureProduct(id: Long, actualGrams: Double, targets: NutritionTargets) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val today = LocalDate.now()
        val item = db.futureMeal(id)
        val actual = item.actualProduct(actualGrams, today)
        db.snapshotNutritionTargets(item.day, if (item.day == today) targets else nutritionDayTargets(item.day) ?: NutritionTargets())
        db.insertNutritionEntry(actual)
        check(db.delete("nutrition_future_plan", "id = ?", arrayOf(id.toString())) == 1)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Use the actual, current local batch, never the estimate or a stale stock amount.
 * Shared guest batches continue to use the normal authenticated family logging flow. */
internal fun HealthStore.confirmFutureBatch(id: Long, batchId: Long, actualGrams: Double, targets: NutritionTargets) {
    val units = BatchMass.units(actualGrams)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val today = LocalDate.now()
        val item = db.futureMeal(id)
        val batch = db.preparedDish(batchId)
        val actual = item.actualBatch(batch, actualGrams, today)
        db.changeBatchStock(batch.id, 0L, units)
        db.snapshotNutritionTargets(item.day, if (item.day == today) targets else nutritionDayTargets(item.day) ?: NutritionTargets())
        val entry = db.insertNutritionEntry(actual)
        db.insertOrThrow("nutrition_batch_entries", null, ContentValues().apply {
            put("entry_id", entry); put("batch_id", batch.id); put("units", units)
        })
        check(db.delete("nutrition_future_plan", "id = ?", arrayOf(id.toString())) == 1)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}
