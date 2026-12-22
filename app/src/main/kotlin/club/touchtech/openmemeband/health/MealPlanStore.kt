package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import java.time.LocalDate

/** New tables only. Original four slots and all diary rows remain untouched. */
internal fun createMealPlanTables(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_meal_plan (
        meal TEXT PRIMARY KEY, weight INTEGER NOT NULL CHECK(weight BETWEEN 1 AND 100))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_day_meal_plan (
        day TEXT NOT NULL, meal TEXT NOT NULL, weight INTEGER NOT NULL CHECK(weight BETWEEN 1 AND 100),
        PRIMARY KEY(day, meal))""")
    for ((meal, weight) in MealPlan.DEFAULT.weights) {
        db.insertWithOnConflict("nutrition_meal_plan", null, ContentValues().apply {
            put("meal", meal.name); put("weight", weight)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        // A pre-v12 diary never had a meal-level goal. Do not invent historical targets.
    }
}

private fun SQLiteDatabase.mealPlan(date: LocalDate? = null): MealPlan? {
    val result = rawQuery(
        if (date == null) "SELECT meal, weight FROM nutrition_meal_plan" else "SELECT meal, weight FROM nutrition_day_meal_plan WHERE day = ?",
        if (date == null) null else arrayOf(date.toString()),
    ).use { cursor ->
        buildMap {
            while (cursor.moveToNext()) {
                val slot = Meal.entries.firstOrNull { it.name == cursor.getString(0) } ?: continue
                val weight = cursor.getInt(1)
                if (weight in 1..100) put(slot, weight)
            }
        }
    }
    return result.takeIf { it.isNotEmpty() }?.let(::MealPlan)
}

internal fun HealthStore.currentMealPlan(): MealPlan = readableDatabase.mealPlan() ?: MealPlan.DEFAULT

/** Old diary days without a real meal-plan snapshot have no per-meal calorie goal. */
internal fun HealthStore.recordedMealPlan(date: LocalDate): MealPlan? =
    if (date == LocalDate.now()) currentMealPlan() else readableDatabase.mealPlan(date)

internal fun SQLiteDatabase.snapshotMealPlan(date: LocalDate) {
    val today = date == LocalDate.now()
    if (!today) return
    // Only the actual configured plan for today is snapshotted. A historical edit must not
    // create a fictional meal-level plan for the past.
    val plan = mealPlan() ?: MealPlan.DEFAULT
    delete("nutrition_day_meal_plan", "day = ?", arrayOf(date.toString()))
    for ((meal, weight) in plan.weights) {
        insertOrThrow("nutrition_day_meal_plan", null, ContentValues().apply {
            put("day", date.toString()); put("meal", meal.name); put("weight", weight)
        })
    }
}

internal fun HealthStore.saveMealPlan(plan: MealPlan) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.delete("nutrition_meal_plan", null, null)
        for ((meal, weight) in plan.weights) {
            db.insertOrThrow("nutrition_meal_plan", null, ContentValues().apply {
                put("meal", meal.name); put("weight", weight)
            })
        }
        // Today's visible plan changes immediately; previous days are immutable.
        db.snapshotMealPlan(LocalDate.now())
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}
