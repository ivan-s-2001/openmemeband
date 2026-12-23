package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.FoodRecipe
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionMacroStrategy
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.RecipeIngredient
import club.touchtech.openmemeband.protocol.nutrition.decodeCatalogLabel
import club.touchtech.openmemeband.protocol.nutrition.hasPlausibleNutritionMass
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import club.touchtech.openmemeband.ui.nutrition.MealBasketLine
import club.touchtech.openmemeband.ui.nutrition.validateBasket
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

/**
 * Additive v8 upgrade. All three are local snapshots. A missing source remains unknown for
 * legacy records, instead of guessing that a previously saved product came from one catalog.
 */
internal fun addNutritionCatalogColumns(db: SQLiteDatabase) {
    for (table in listOf("nutrition_foods", "nutrition_entries", "nutrition_batch_ingredients")) {
        val existing = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        for (column in listOf("brand", "catalog_source", "catalog_source_id")) {
            if (column !in existing) db.execSQL("ALTER TABLE $table ADD COLUMN $column TEXT")
        }
    }
}

/** v10: persist the selected automatic macro split. Existing targets and all historical
 * nutrition_day_targets snapshots stay unchanged. */
internal fun addNutritionStrategyColumn(db: SQLiteDatabase) {
    val existing = db.rawQuery("PRAGMA table_info(nutrition_targets)", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
    }
    if ("strategy" !in existing) db.execSQL("ALTER TABLE nutrition_targets ADD COLUMN strategy TEXT NOT NULL DEFAULT 'BALANCED'")
}

internal fun Cursor.catalogText(column: String): String? = getColumnIndexOrThrow(column).let {
    if (isNull(it)) null else getString(it)
}

/** Normalize legacy escaped API text when read, without rewriting historical diary facts or IDs. */
internal fun catalogDisplayLabel(value: String): String = decodeCatalogLabel(value).trim().ifBlank { value }
internal fun Cursor.catalogLabel(column: String): String? = catalogText(column)?.let(::catalogDisplayLabel)

internal fun ContentValues.putCatalog(brand: String?, source: String?, sourceId: String?) {
    put("brand", brand)
    put("catalog_source", source)
    put("catalog_source_id", sourceId)
}

private fun Cursor.number(column: String): Double = getDouble(getColumnIndexOrThrow(column))
private fun Cursor.text(column: String): String = getString(getColumnIndexOrThrow(column))
private fun Cursor.nullableNumber(column: String): Double? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getDouble(it) }
private fun Cursor.facts(): FoodFacts = FoodFacts(withNutritionExtras(Nutrients(number("kcal"), number("protein"), number("fat"), number("carbs"))))
private fun ContentValues.putFacts(facts: FoodFacts) {
    put("kcal", facts.per100.kcal); put("protein", facts.per100.protein); put("fat", facts.per100.fat); put("carbs", facts.per100.carbs)
    putNutritionExtras(facts.per100)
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
                    add(FoodProduct(id, catalogDisplayLabel(c.text("name")), recipe?.facts ?: c.facts(), c.getString(c.getColumnIndexOrThrow("barcode")), recipe,
                        c.catalogLabel("brand"), c.catalogText("catalog_source"), c.catalogText("catalog_source_id")))
                }
            }
        }
        db.setTransactionSuccessful()
        return products
    } finally { db.endTransaction() }
}

/** Transactional save: ingredient snapshots and the recipe's nutrition density stay in sync. */
private fun writeNutritionFood(db: SQLiteDatabase, food: FoodProduct): FoodProduct {
    if (food.recipe == null && !food.facts.per100.hasPlausibleNutritionMass()) {
        // Preserve the ability to rename legacy labels without rewriting their historical facts.
        val unchanged = food.id > 0 && db.rawQuery("SELECT * FROM nutrition_foods WHERE id = ?", arrayOf(food.id.toString())).use {
            it.moveToNext() && it.facts() == food.facts
        }
        require(unchanged) { "Invalid macronutrient mass" }
    }
    food.barcode?.let { supplied ->
        // Keep the actual label string, while preventing zero-prefixed GTIN duplicates.
        db.rawQuery("SELECT id, barcode FROM nutrition_foods WHERE barcode IS NOT NULL AND id != ?", arrayOf(food.id.toString())).use { c ->
            while (c.moveToNext()) {
                require(lookupBarcodeKey(c.getString(1)) != lookupBarcodeKey(supplied)) { "Barcode already exists" }
            }
        }
    }
    val values = ContentValues().apply {
        put("name", nutritionName(catalogDisplayLabel(food.name))); put("barcode", food.barcode); putFacts(food.facts)
        put("cooked_grams", food.recipe?.cookedGrams)
        putCatalog(food.brand, food.catalogSource, food.catalogSourceId)
    }
    val id = if (food.id == 0L) db.insertOrThrow("nutrition_foods", null, values) else food.id.also {
        check(db.update("nutrition_foods", values, "id = ?", arrayOf(it.toString())) == 1)
    }
    db.delete("nutrition_ingredients", "recipe_id = ?", arrayOf(id.toString()))
    food.recipe?.ingredients?.forEachIndexed { index, ingredient ->
        db.insertOrThrow("nutrition_ingredients", null, ContentValues().apply {
            put("recipe_id", id); put("ordinal", index); put("name", ingredient.name); put("grams", ingredient.grams)
            putFacts(ingredient.facts)
        })
    }
    return food.copy(id = id, name = catalogDisplayLabel(food.name), brand = food.brand?.let(::catalogDisplayLabel))
}

internal fun HealthStore.saveNutritionFood(food: FoodProduct, preferences: ProductPreferences? = null): FoodProduct {
    val db = writableDatabase
    db.beginTransaction()
    val result: FoodProduct
    try {
        result = writeNutritionFood(db, food)
        if (preferences != null && result.recipe == null) db.writeNutritionProductPreferences(result.id, preferences)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
    return result
}

/** Local preferences, included in normal SQLite backups. Do not copy guessed conversions from a catalogue. */
internal fun createNutritionPreferenceTables(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_product_preferences (
        food_id INTEGER PRIMARY KEY, favorite INTEGER NOT NULL DEFAULT 0,
        serving_grams REAL, piece_grams REAL, package_grams REAL, grams_per_ml REAL)""")
    db.execSQL("CREATE INDEX IF NOT EXISTS nutrition_entries_food ON nutrition_entries(food_id, id)")
}

/** V19: user-defined masses extend the existing preferences without rewriting old values. */
internal fun addProductMeasureColumns(db: SQLiteDatabase) {
    val existing = db.rawQuery("PRAGMA table_info(nutrition_product_preferences)", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
    }
    for (column in listOf("glass_grams", "cup_grams", "tablespoon_grams", "teaspoon_grams", "custom_grams")) {
        if (column !in existing) db.execSQL("ALTER TABLE nutrition_product_preferences ADD COLUMN $column REAL")
    }
    if ("custom_name" !in existing) db.execSQL("ALTER TABLE nutrition_product_preferences ADD COLUMN custom_name TEXT")
}

internal fun HealthStore.nutritionProductPreferences(): Map<Long, ProductPreferences> =
    readableDatabase.rawQuery("SELECT * FROM nutrition_product_preferences", null).use { c ->
        buildMap {
            while (c.moveToNext()) put(c.getLong(c.getColumnIndexOrThrow("food_id")), ProductPreferences(
                c.getInt(c.getColumnIndexOrThrow("favorite")) != 0, c.nullableNumber("serving_grams"),
                c.nullableNumber("piece_grams"), c.nullableNumber("package_grams"), c.nullableNumber("grams_per_ml"),
                c.nullableNumber("glass_grams"), c.nullableNumber("cup_grams"), c.nullableNumber("tablespoon_grams"),
                c.nullableNumber("teaspoon_grams"), c.getString(c.getColumnIndexOrThrow("custom_name")), c.nullableNumber("custom_grams"),
            ))
        }
    }

internal fun HealthStore.saveNutritionProductPreferences(id: Long, preferences: ProductPreferences) {
    require(id > 0)
    val db = writableDatabase
    db.beginTransaction()
    try {
        check(db.rawQuery("SELECT 1 FROM nutrition_foods WHERE id = ? AND cooked_grams IS NULL", arrayOf(id.toString())).use { it.moveToFirst() })
        db.writeNutritionProductPreferences(id, preferences)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Used within the calling transaction, including first-time catalogue product logging. */
internal fun SQLiteDatabase.writeNutritionProductPreferences(id: Long, preferences: ProductPreferences) {
    check(insertWithOnConflict("nutrition_product_preferences", null, ContentValues().apply {
        put("food_id", id); put("favorite", if (preferences.favorite) 1 else 0)
        put("serving_grams", preferences.servingGrams); put("piece_grams", preferences.pieceGrams)
        put("package_grams", preferences.packageGrams); put("grams_per_ml", preferences.gramsPerMl)
        put("glass_grams", preferences.glassGrams); put("cup_grams", preferences.cupGrams)
        put("tablespoon_grams", preferences.tablespoonGrams); put("teaspoon_grams", preferences.teaspoonGrams)
        put("custom_name", preferences.customName); put("custom_grams", preferences.customGrams)
    }, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
}

/** The most recently recorded actual portion per saved product, including backdated diary entry. */
internal fun HealthStore.lastNutritionPortions(): Map<Long, Double> =
    readableDatabase.rawQuery("""SELECT e.food_id, e.grams FROM nutrition_entries e
        JOIN (SELECT food_id, MAX(id) AS latest FROM nutrition_entries WHERE food_id IS NOT NULL GROUP BY food_id) p ON e.id = p.latest""", null)
        .use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getDouble(1)) } }

/** Recently logged actual products: no synthetic or prepared-batch entries. */
internal fun HealthStore.recentNutritionProductIds(limit: Int = 12): List<Long> =
    readableDatabase.rawQuery(
        "SELECT food_id FROM nutrition_entries WHERE food_id IS NOT NULL GROUP BY food_id ORDER BY MAX(id) DESC LIMIT ?",
        arrayOf(limit.coerceIn(1, 50).toString()),
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }

/** Marks for the diary calendar: a recorded food entry and positive water, not inferred goals. */
internal data class NutritionDayMark(val food: Boolean, val water: Boolean)

/** One bounded indexed query, without decoding every entry for the seven-day strip. */
internal fun HealthStore.nutritionDayMarks(first: LocalDate, last: LocalDate): Map<LocalDate, NutritionDayMark> =
    readableDatabase.rawQuery(
        """SELECT day, MAX(food), MAX(water) FROM (
            SELECT day, 1 AS food, 0 AS water FROM nutrition_entries WHERE day BETWEEN ? AND ? GROUP BY day
            UNION ALL
            SELECT day, 0 AS food, 1 AS water FROM nutrition_water WHERE day BETWEEN ? AND ? AND ml > 0
        ) GROUP BY day""",
        arrayOf(first.toString(), last.toString(), first.toString(), last.toString()),
    ).use { cursor ->
        buildMap {
            while (cursor.moveToNext()) put(LocalDate.parse(cursor.getString(0)), NutritionDayMark(cursor.getInt(1) != 0, cursor.getInt(2) != 0))
        }
    }

internal fun HealthStore.nutritionDay(date: LocalDate): NutritionDay {
    val entries = readableDatabase.rawQuery("SELECT e.*, b.batch_id FROM nutrition_entries e LEFT JOIN nutrition_batch_entries b ON b.entry_id = e.id WHERE e.day = ? ORDER BY e.id", arrayOf(date.toString())).use { c ->
        buildList {
            while (c.moveToNext()) {
                val foodIndex = c.getColumnIndexOrThrow("food_id")
                add(FoodEntry(c.getLong(c.getColumnIndexOrThrow("id")), date, Meal.valueOf(c.text("meal")),
                    if (c.isNull(foodIndex)) null else c.getLong(foodIndex), catalogDisplayLabel(c.text("name")), c.facts(), c.number("grams"),
                    c.getColumnIndexOrThrow("batch_id").let { if (c.isNull(it)) null else c.getLong(it) },
                    c.catalogLabel("brand"), c.catalogText("catalog_source"), c.catalogText("catalog_source_id")))
            }
        }
    }
    return NutritionDay(date, entries)
}

internal fun SQLiteDatabase.insertNutritionEntry(entry: FoodEntry): Long =
    insertOrThrow("nutrition_entries", null, ContentValues().apply {
        put("day", entry.day.toString()); put("meal", entry.meal.name); put("food_id", entry.productId)
        put("name", catalogDisplayLabel(entry.name)); put("grams", entry.grams); putFacts(entry.facts)
        putCatalog(entry.brand, entry.catalogSource, entry.catalogSourceId)
    })

internal fun HealthStore.logNutritionFood(entry: FoodEntry, targets: NutritionTargets) {
    require(entry.id == 0L && entry.batchId == null)
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.snapshotNutritionTargets(entry.day, targets)
        db.insertNutritionEntry(entry)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** One transaction: catalog additions, diary rows, inventory deductions and retry marker. */
internal fun HealthStore.logMealBasket(operation: java.util.UUID, lines: List<MealBasketLine>, day: LocalDate, meal: Meal,
    targets: NutritionTargets): List<FoodProduct> {
    validateBasket(lines, day)
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest("$day|$meal|$lines".toByteArray()).joinToString("") { "%02x".format(it) }
    val db = writableDatabase
    db.beginTransaction()
    try {
        val previous = db.rawQuery("SELECT digest FROM nutrition_meal_basket_ops WHERE operation=?", arrayOf(operation.toString())).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        if (previous != null) {
            require(previous == digest) { "Already recorded a different meal" }
            db.setTransactionSuccessful()
            return emptyList()
        }
        require(meal in (recordedMealPlan(day) ?: MealPlan.DEFAULT).weights)
        if (day == LocalDate.now()) db.snapshotNutritionTargets(day, targets)
        val known = nutritionFoods().filter { it.recipe == null }.toMutableList()
        val added = mutableListOf<FoodProduct>()
        for (line in lines) when (line) {
            is MealBasketLine.Product -> {
                val food = line.food
                val saved = if (line.saveToCatalog) {
                    val existing = known.firstOrNull { local ->
                        food.barcode?.let { code -> local.barcode?.let(::lookupBarcodeKey) == lookupBarcodeKey(code) }
                            ?: (local.barcode == null && local.name == food.name && local.brand == food.brand && local.facts == food.facts)
                    }
                    if (existing != null) {
                        require(existing.name == food.name && existing.brand == food.brand && existing.facts == food.facts)
                        existing
                    } else writeNutritionFood(db, food).also { known.add(it); added.add(it) }
                } else food
                if (line.saveToCatalog && line.preferences != null && saved.id > 0) {
                    val existing = nutritionProductPreferences()[saved.id] ?: ProductPreferences()
                    val merged = existing.mergeMissing(line.preferences).copy(favorite = existing.favorite || line.preferences.favorite)
                    db.writeNutritionProductPreferences(saved.id, merged)
                }
                db.insertNutritionEntry(saved.entry(day, meal, line.grams))
            }
            is MealBasketLine.Batch -> {
                val batch = db.preparedDish(line.expected.id)
                check(line.matches(batch)) { "Prepared dish changed" }
                val units = BatchMass.units(line.grams)
                db.changeBatchStock(batch.id, 0, units)
                val entryId = db.insertNutritionEntry(line.entry(day, meal))
                db.insertOrThrow("nutrition_batch_entries", null, ContentValues().apply {
                    put("entry_id", entryId); put("batch_id", batch.id); put("units", units)
                })
            }
            is MealBasketLine.Snapshot -> db.insertNutritionEntry(line.entry(day, meal))
        }
        db.insertOrThrow("nutrition_meal_basket_ops", null, ContentValues().apply { put("operation", operation.toString()); put("digest", digest) })
        db.setTransactionSuccessful()
        return added
    } finally { db.endTransaction(); notifyChanged() }
}

/** Import a selected meal atomically as detached snapshots, without touching either inventory. */
internal fun HealthStore.importSharedMeal(entries: List<FoodEntry>, day: LocalDate, meal: Meal, targets: NutritionTargets) {
    require(entries.isNotEmpty())
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.snapshotNutritionTargets(day, targets)
        for (entry in entries) db.insertNutritionEntry(entry.copy(id = 0, day = day, meal = meal, productId = null, batchId = null))
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Copy selected, explicitly confirmed diary snapshots in one write.
 * No kitchen stock or receipt is copied; the user logs an actual shared batch via the stock picker. */
internal fun HealthStore.copyNutritionEntries(entries: List<FoodEntry>, day: LocalDate, meal: Meal, targets: NutritionTargets) {
    require(entries.isNotEmpty() && entries.all { it.id > 0 } && entries.map { it.id }.distinct().size == entries.size)
    require(!day.isAfter(LocalDate.now()))
    val db = writableDatabase
    db.beginTransaction()
    try {
        if (day == LocalDate.now()) db.snapshotNutritionTargets(day, targets)
        entries.forEach { db.insertNutritionEntry(detachedDiaryCopy(it, day, meal)) }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Copy a whole meal after rechecking the live source and destination inside the write transaction.
 * Existing matching portions are kept; historic receipts are detached rather than deducted again. */
internal fun HealthStore.copyNutritionMeal(source: MealCopySlot, destination: MealCopySlot,
    lines: List<MealCopyLine>, targets: NutritionTargets) {
    val today = LocalDate.now()
    validateMealCopy(source, destination, today, lines)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val plan = recordedMealPlan(destination.day) ?: MealPlan.DEFAULT
        require(destination.meal in plan.weights)
        validateMealCopySource(lines, nutritionDay(source.day).meal(source.meal))
        val pending = uncopiedMealLines(lines, nutritionDay(destination.day).meal(destination.meal))
        if (pending.isNotEmpty()) {
            if (destination.day == today) db.snapshotNutritionTargets(destination.day, targets)
            pending.forEach { line ->
                db.insertNutritionEntry(detachedDiaryCopy(line.original, destination.day, destination.meal, line.grams))
            }
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Date/meal correction for an already recorded serving. Retain the same entry, facts and stock link. */
internal fun HealthStore.moveNutritionEntry(entry: FoodEntry, day: LocalDate, meal: Meal, targets: NutritionTargets) {
    require(canTransferDiaryEntry(entry, day, meal, LocalDate.now()))
    val db = writableDatabase
    db.beginTransaction()
    try {
        if (day == LocalDate.now()) db.snapshotNutritionTargets(day, targets)
        check(db.update("nutrition_entries", ContentValues().apply { put("day", day.toString()); put("meal", meal.name) },
            "id = ? AND day = ? AND meal = ?", arrayOf(entry.id.toString(), entry.day.toString(), entry.meal.name)) == 1)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Confirm a previously unseen complete catalogue product and log its portion together. */
internal fun HealthStore.saveAndLogNutritionFood(food: FoodProduct, day: LocalDate, meal: Meal, grams: Double, targets: NutritionTargets, preferences: ProductPreferences? = null) {
    require(food.id == 0L && food.recipe == null)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val saved = writeNutritionFood(db, food)
        if (preferences != null && preferences != ProductPreferences()) db.writeNutritionProductPreferences(saved.id, preferences)
        db.snapshotNutritionTargets(day, targets)
        db.insertNutritionEntry(saved.entry(day, meal, grams))
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** One atomic stock deduction + immutable diary snapshot; a failed write cannot lose inventory. */
internal fun HealthStore.logPreparedDish(batchId: Long, day: LocalDate, meal: Meal, grams: Double, targets: NutritionTargets) {
    val units = BatchMass.units(grams)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val batch = db.preparedDish(batchId)
        db.changeBatchStock(batchId, 0, units)
        db.snapshotNutritionTargets(day, targets)
        val entryId = db.insertNutritionEntry(FoodEntry(0, day, meal, null, batch.name, batch.facts, grams, batch.id))
        db.insertOrThrow("nutrition_batch_entries", null, ContentValues().apply {
            put("entry_id", entryId); put("batch_id", batchId); put("units", units)
        })
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

internal fun HealthStore.updateNutritionEntry(entry: FoodEntry, grams: Double, meal: Meal) {
    validGrams(grams)
    val db = writableDatabase
    db.beginTransaction()
    try {
        // Fetch the persisted link, not the possibly stale UI snapshot.
        val link = db.batchDiaryLink(entry.id)
        // An archived batch is an immutable historical reference, never a stock account.
        if (link != null && db.hasActiveBatch(link.batchId)) {
            val units = BatchMass.units(grams)
            db.changeBatchStock(link.batchId, link.units, units)
            check(db.update("nutrition_batch_entries", ContentValues().apply { put("units", units) },
                "entry_id = ?", arrayOf(entry.id.toString())) == 1)
        }
        check(db.update("nutrition_entries", ContentValues().apply {
            put("grams", grams); put("meal", meal.name)
        }, "id = ?", arrayOf(entry.id.toString())) == 1)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

internal fun HealthStore.removeNutritionEntry(id: Long) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val link = db.batchDiaryLink(id)
        if (link != null) {
            if (db.hasActiveBatch(link.batchId)) db.changeBatchStock(link.batchId, link.units, 0)
            check(db.delete("nutrition_batch_entries", "entry_id = ?", arrayOf(id.toString())) == 1)
        }
        val deleted = db.delete("nutrition_entries", "id = ?", arrayOf(id.toString()))
        check(link == null || deleted == 1)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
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
        if (c.moveToFirst()) NutritionSettings(NutritionGoalMode.valueOf(c.text("mode")), c.targets(), NutritionMacroStrategy.fromStored(c.text("strategy")))
        // An untouched profile defaults to calculation as soon as its shared inputs are ready.
        // Explicitly saved manual settings are read verbatim above, including older backups.
        else NutritionSettings(NutritionGoalMode.ESTIMATED)
    }

/** Manual preferences, not the estimated total; callers resolving the profile use nutritionSettings. */
internal fun HealthStore.nutritionTargets(): NutritionTargets = nutritionSettings().manual

internal fun HealthStore.saveNutritionSettings(settings: NutritionSettings, effective: NutritionTargets) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.writeNutritionSettings(settings, effective, LocalDate.now())
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Called only inside the local SQLite transaction for this day. */
internal fun SQLiteDatabase.writeNutritionSettings(settings: NutritionSettings, effective: NutritionTargets, day: LocalDate) {
    insertWithOnConflict("nutrition_targets", null, ContentValues().apply {
        put("id", 1); putTargets(settings.manual); put("mode", settings.mode.name); put("strategy", settings.strategy.name)
    }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
    snapshotMealPlan(day)
    // Commit-day snapshot only. Recovery never replays this write.
    insertWithOnConflict("nutrition_day_targets", null, ContentValues().apply {
        put("day", day.toString()); putTargets(effective)
    }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
}

internal fun SQLiteDatabase.snapshotNutritionTargets(date: LocalDate, targets: NutritionTargets) {
    snapshotMealPlan(date)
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

internal fun HealthStore.adjustNutritionWater(date: LocalDate, deltaMl: Int, targets: NutritionTargets) =
    updateNutritionWater(date, targets) { current -> waterTotalAfterChange(current, deltaMl) }

internal fun HealthStore.correctNutritionWater(date: LocalDate, expected: Int, total: Int, targets: NutritionTargets) =
    updateNutritionWater(date, targets) { current -> waterTotalAfterCorrection(current, expected, total) }

private fun HealthStore.updateNutritionWater(date: LocalDate, targets: NutritionTargets, change: (Int) -> Int?) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val total = requireNotNull(change(nutritionWater(date)))
        if (date == LocalDate.now()) db.snapshotNutritionTargets(date, targets)
        db.insertWithOnConflict("nutrition_water", null, ContentValues().apply {
            put("day", date.toString()); put("ml", total)
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}
