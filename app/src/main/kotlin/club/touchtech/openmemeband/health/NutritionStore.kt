package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.FoodRecipe
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.RecipeIngredient
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import java.time.LocalDate

/** Additive tables in the existing health.db: included in the app's local database backup. */
internal fun createNutritionTables(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_foods (
        id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, barcode TEXT,
        kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL,
        cooked_grams REAL)""")
    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS nutrition_barcode ON nutrition_foods(barcode)")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_ingredients (
        recipe_id INTEGER NOT NULL, ordinal INTEGER NOT NULL, name TEXT NOT NULL, grams REAL NOT NULL,
        kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL,
        PRIMARY KEY (recipe_id, ordinal))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_entries (
        id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL, meal TEXT NOT NULL,
        food_id INTEGER, name TEXT NOT NULL, grams REAL NOT NULL,
        kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL)""")
    db.execSQL("CREATE INDEX IF NOT EXISTS nutrition_entries_day ON nutrition_entries(day, id)")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_targets (
        id INTEGER PRIMARY KEY CHECK(id = 1), kcal REAL, protein REAL, fat REAL, carbs REAL,
        water_ml INTEGER, mode TEXT NOT NULL DEFAULT 'MANUAL')""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_day_targets (
        day TEXT PRIMARY KEY, kcal REAL, protein REAL, fat REAL, carbs REAL, water_ml INTEGER)""")
    db.execSQL("CREATE TABLE IF NOT EXISTS nutrition_water (day TEXT PRIMARY KEY, ml INTEGER NOT NULL)")
}

private fun Cursor.number(column: String): Double = getDouble(getColumnIndexOrThrow(column))
private fun Cursor.text(column: String): String = getString(getColumnIndexOrThrow(column))
private fun Cursor.nullableNumber(column: String): Double? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getDouble(it) }
private fun Cursor.facts(): FoodFacts = FoodFacts(Nutrients(number("kcal"), number("protein"), number("fat"), number("carbs")))
private fun ContentValues.putFacts(facts: FoodFacts) {
    put("kcal", facts.per100.kcal); put("protein", facts.per100.protein); put("fat", facts.per100.fat); put("carbs", facts.per100.carbs)
}

internal fun HealthStore.nutritionFoods(): List<FoodProduct> {
    val db = readableDatabase
    // Two bulk queries in the same snapshot avoid a race with recipe edits.
    db.beginTransactionNonExclusive()
    try {
        val ingredients = mutableMapOf<Long, MutableList<RecipeIngredient>>()
        db.rawQuery("SELECT * FROM nutrition_ingredients ORDER BY recipe_id, ordinal", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(c.getColumnIndexOrThrow("recipe_id"))
                ingredients.getOrPut(id) { mutableListOf() }.add(RecipeIngredient(c.text("name"), c.facts(), c.number("grams")))
            }
        }
        val products = db.rawQuery("SELECT * FROM nutrition_foods ORDER BY name COLLATE NOCASE, id", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(c.getColumnIndexOrThrow("id"))
                    val recipe = c.nullableNumber("cooked_grams")?.let { weight ->
                        FoodRecipe(requireNotNull(ingredients[id]), weight)
                    }
                    add(FoodProduct(id, c.text("name"), recipe?.facts ?: c.facts(), c.getString(c.getColumnIndexOrThrow("barcode")), recipe))
                }
            }
        }
        db.setTransactionSuccessful()
        return products
    } finally { db.endTransaction() }
}

/** Transactional save: ingredient snapshots and the recipe's nutrition density stay in sync. */
internal fun HealthStore.saveNutritionFood(food: FoodProduct): FoodProduct {
    val db = writableDatabase
    val id: Long
    db.beginTransaction()
    try {
        val values = ContentValues().apply {
            put("name", nutritionName(food.name)); put("barcode", food.barcode); putFacts(food.facts)
            put("cooked_grams", food.recipe?.cookedGrams)
        }
        id = if (food.id == 0L) db.insertOrThrow("nutrition_foods", null, values) else food.id.also {
            check(db.update("nutrition_foods", values, "id = ?", arrayOf(it.toString())) == 1)
        }
        db.delete("nutrition_ingredients", "recipe_id = ?", arrayOf(id.toString()))
        food.recipe?.ingredients?.forEachIndexed { index, ingredient ->
            db.insertOrThrow("nutrition_ingredients", null, ContentValues().apply {
                put("recipe_id", id); put("ordinal", index); put("name", ingredient.name); put("grams", ingredient.grams)
                putFacts(ingredient.facts)
            })
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
    return food.copy(id = id)
}

internal fun HealthStore.nutritionDay(date: LocalDate): NutritionDay {
    val entries = readableDatabase.rawQuery("SELECT * FROM nutrition_entries WHERE day = ? ORDER BY id", arrayOf(date.toString())).use { c ->
        buildList {
            while (c.moveToNext()) {
                val foodIndex = c.getColumnIndexOrThrow("food_id")
                add(FoodEntry(c.getLong(c.getColumnIndexOrThrow("id")), date, Meal.valueOf(c.text("meal")),
                    if (c.isNull(foodIndex)) null else c.getLong(foodIndex), c.text("name"), c.facts(), c.number("grams")))
            }
        }
    }
    return NutritionDay(date, entries)
}

internal fun HealthStore.logNutritionFood(entry: FoodEntry, targets: NutritionTargets) {
    require(entry.id == 0L)
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.snapshotNutritionTargets(entry.day, targets)
        db.insertOrThrow("nutrition_entries", null, ContentValues().apply {
            put("day", entry.day.toString()); put("meal", entry.meal.name); put("food_id", entry.productId)
            put("name", entry.name); put("grams", entry.grams); putFacts(entry.facts)
        })
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

internal fun HealthStore.updateNutritionEntry(entry: FoodEntry, grams: Double, meal: Meal) {
    validGrams(grams)
    check(writableDatabase.update("nutrition_entries", ContentValues().apply {
        put("grams", grams); put("meal", meal.name)
    }, "id = ?", arrayOf(entry.id.toString())) == 1)
    notifyChanged()
}

internal fun HealthStore.removeNutritionEntry(id: Long) {
    writableDatabase.delete("nutrition_entries", "id = ?", arrayOf(id.toString()))
    notifyChanged()
}

private fun Cursor.targets(): NutritionTargets = NutritionTargets(nullableNumber("kcal"), nullableNumber("protein"),
    nullableNumber("fat"), nullableNumber("carbs"), nullableNumber("water_ml")?.toInt())

private fun ContentValues.putTargets(targets: NutritionTargets) {
    put("kcal", targets.kcal); put("protein", targets.protein); put("fat", targets.fat); put("carbs", targets.carbs)
    put("water_ml", targets.waterMl)
}

internal fun HealthStore.nutritionSettings(): NutritionSettings =
    readableDatabase.rawQuery("SELECT * FROM nutrition_targets WHERE id = 1", null).use { c ->
        if (c.moveToFirst()) NutritionSettings(NutritionGoalMode.valueOf(c.text("mode")), c.targets())
        else NutritionSettings()
    }

/** Manual preferences, not the estimated total; callers resolving the profile use nutritionSettings. */
internal fun HealthStore.nutritionTargets(): NutritionTargets = nutritionSettings().manual

internal fun HealthStore.saveNutritionSettings(settings: NutritionSettings, effective: NutritionTargets) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.insertWithOnConflict("nutrition_targets", null, ContentValues().apply {
            put("id", 1); putTargets(settings.manual); put("mode", settings.mode.name)
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
        // A change is effective today, never retroactive on previous dates.
        db.insertWithOnConflict("nutrition_day_targets", null, ContentValues().apply {
            put("day", LocalDate.now().toString()); putTargets(effective)
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

private fun SQLiteDatabase.snapshotNutritionTargets(date: LocalDate, targets: NutritionTargets) {
    insertWithOnConflict("nutrition_day_targets", null, ContentValues().apply {
        put("day", date.toString()); putTargets(targets)
    }, if (date == LocalDate.now()) SQLiteDatabase.CONFLICT_REPLACE else SQLiteDatabase.CONFLICT_IGNORE)
}

internal fun HealthStore.nutritionDayTargets(date: LocalDate): NutritionTargets? =
    readableDatabase.rawQuery("SELECT * FROM nutrition_day_targets WHERE day = ?", arrayOf(date.toString())).use { c ->
        if (c.moveToFirst()) c.targets() else null
    }

internal fun HealthStore.nutritionWater(date: LocalDate): Int =
    readableDatabase.rawQuery("SELECT ml FROM nutrition_water WHERE day = ?", arrayOf(date.toString())).use { c ->
        if (c.moveToFirst()) c.getInt(0) else 0
    }

internal fun HealthStore.adjustNutritionWater(date: LocalDate, deltaMl: Int, targets: NutritionTargets) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val total = (nutritionWater(date) + deltaMl).coerceIn(0, 20_000)
        db.snapshotNutritionTargets(date, targets)
        db.insertWithOnConflict("nutrition_water", null, ContentValues().apply {
            put("day", date.toString()); put("ml", total)
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}
