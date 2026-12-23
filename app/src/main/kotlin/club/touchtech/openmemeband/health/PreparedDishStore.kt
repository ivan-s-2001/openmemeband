package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.family.FamilyRole
import club.touchtech.openmemeband.family.FamilyWire
import club.touchtech.openmemeband.family.ensureFamilyLedger
import club.touchtech.openmemeband.protocol.nutrition.BatchIngredient
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.BatchPlanSlot
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishEditBasis
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.hasPlausibleNutritionMass
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import java.time.LocalDate

/** Version 7 adds inventories without rewriting the existing diary, labels, or legacy recipe facts. */
internal fun createRecipeBatchTables(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_recipe_templates (
        id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, legacy_food_id INTEGER UNIQUE)""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_recipe_slots (
        template_id INTEGER NOT NULL, ordinal INTEGER NOT NULL, name TEXT NOT NULL,
        planned_grams REAL NOT NULL, PRIMARY KEY(template_id, ordinal))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_batches (
        id INTEGER PRIMARY KEY AUTOINCREMENT, recipe_id INTEGER NOT NULL, name TEXT NOT NULL,
        created_at INTEGER NOT NULL, raw_grams REAL NOT NULL, cooked_units INTEGER NOT NULL,
        remaining_units INTEGER NOT NULL CHECK(remaining_units >= 0 AND remaining_units <= cooked_units),
        kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL,
        CHECK(cooked_units BETWEEN 1 AND 100000000))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_batch_ingredients (
        batch_id INTEGER NOT NULL, ordinal INTEGER NOT NULL, planned_name TEXT NOT NULL,
        product_id INTEGER NOT NULL, product_name TEXT NOT NULL, barcode TEXT, grams REAL NOT NULL,
        kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL,
        PRIMARY KEY(batch_id, ordinal))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_batch_entries (
        entry_id INTEGER PRIMARY KEY, batch_id INTEGER NOT NULL, units INTEGER NOT NULL CHECK(units > 0))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_batch_family (
        id INTEGER PRIMARY KEY AUTOINCREMENT, batch_id INTEGER NOT NULL, units INTEGER NOT NULL CHECK(units > 0),
        created_at INTEGER NOT NULL)""")
    db.execSQL("CREATE INDEX IF NOT EXISTS nutrition_batch_entries_batch ON nutrition_batch_entries(batch_id)")
    db.execSQL("CREATE INDEX IF NOT EXISTS nutrition_batch_family_batch ON nutrition_batch_family(batch_id)")
    // An old reusable cooked recipe was not evidence that food still exists in the fridge.
    // Import its plan only. Its original product and historical diary snapshots remain untouched.
    db.execSQL("""INSERT OR IGNORE INTO nutrition_recipe_templates(name, legacy_food_id)
        SELECT name, id FROM nutrition_foods WHERE cooked_grams IS NOT NULL""")
    db.execSQL("""INSERT OR IGNORE INTO nutrition_recipe_slots(template_id, ordinal, name, planned_grams)
        SELECT t.id, i.ordinal, i.name, i.grams FROM nutrition_recipe_templates t
        JOIN nutrition_ingredients i ON i.recipe_id = t.legacy_food_id""")
}

/** V11 snapshots the original recipe independently of future template changes. Old batches remain untouched. */
internal fun createBatchPlanTable(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_batch_plan (
        batch_id INTEGER NOT NULL, ordinal INTEGER NOT NULL, name TEXT NOT NULL,
        planned_grams REAL NOT NULL, actual_ordinal INTEGER,
        PRIMARY KEY(batch_id, ordinal))""")
}

internal fun HealthStore.nutritionBatchPlan(batchId: Long): List<BatchPlanSlot> =
    readableDatabase.rawQuery("SELECT name, planned_grams, actual_ordinal FROM nutrition_batch_plan WHERE batch_id = ? ORDER BY ordinal",
        arrayOf(batchId.toString())).use { c ->
        buildList { while (c.moveToNext()) add(BatchPlanSlot(c.getString(0), c.getDouble(1), if (c.isNull(2)) null else c.getInt(2))) }
    }

/** Existing templates keep their names and quantities. A legacy recipe's old known facts are only an estimate. */
internal fun addRecipeEstimateColumns(db: SQLiteDatabase) {
    val existing = db.rawQuery("PRAGMA table_info(nutrition_recipe_slots)", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
    }
    for (column in listOf("label", "source", "source_id")) {
        if ("estimate_$column" !in existing) db.execSQL("ALTER TABLE nutrition_recipe_slots ADD COLUMN estimate_$column TEXT")
    }
    for (column in listOf("kcal", "protein", "fat", "carbs")) {
        if ("estimate_$column" !in existing) db.execSQL("ALTER TABLE nutrition_recipe_slots ADD COLUMN estimate_$column REAL")
    }
    // Only during migration: preserve previously known facts without linking a product.
    if ("estimate_kcal" !in existing) {
        val join = """FROM nutrition_recipe_templates t JOIN nutrition_ingredients i ON i.recipe_id = t.legacy_food_id
            WHERE t.id = nutrition_recipe_slots.template_id AND i.ordinal = nutrition_recipe_slots.ordinal"""
        val fields = listOf("kcal", "protein", "fat", "carbs")
            .joinToString(", ") { "estimate_$it = (SELECT i.$it $join)" }
        db.execSQL("UPDATE nutrition_recipe_slots SET estimate_label = name, $fields WHERE EXISTS (SELECT 1 $join)")
    }
}

/** Additive v14: existing recipes and batches are not rewritten. */
internal fun addRecipeNotesColumn(db: SQLiteDatabase) {
    val existing = db.rawQuery("PRAGMA table_info(nutrition_recipe_templates)", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
    }
    if ("notes" !in existing) db.execSQL("ALTER TABLE nutrition_recipe_templates ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
}

private fun Cursor.slotEstimate(): RecipeEstimate? {
    val label = catalogLabel("estimate_label") ?: return null
    fun number(name: String): Double? = getColumnIndexOrThrow("estimate_$name").let { if (isNull(it)) null else getDouble(it) }
    return runCatching {
        RecipeEstimate(label, FoodFacts(withNutritionExtras(Nutrients(
            requireNotNull(number("kcal")), requireNotNull(number("protein")),
            requireNotNull(number("fat")), requireNotNull(number("carbs")),
        ), "estimate_")), catalogText("estimate_source"), catalogText("estimate_source_id"))
    }.getOrNull()
}

internal fun HealthStore.nutritionRecipeTemplates(): List<RecipeTemplate> {
    val db = readableDatabase
    db.beginTransactionNonExclusive()
    try {
        val slots = mutableMapOf<Long, MutableList<RecipeSlot>>()
        db.rawQuery("SELECT s.* FROM nutrition_recipe_slots s JOIN nutrition_recipe_templates t ON t.id=s.template_id WHERE t.archived=0 ORDER BY s.template_id, s.ordinal", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(c.getColumnIndexOrThrow("template_id"))
                slots.getOrPut(id) { mutableListOf() }.add(RecipeSlot(c.getString(c.getColumnIndexOrThrow("name")),
                    c.getDouble(c.getColumnIndexOrThrow("planned_grams")), c.slotEstimate()))
            }
        }
        val result = db.rawQuery("SELECT id, name, notes FROM nutrition_recipe_templates WHERE archived=0 ORDER BY name COLLATE NOCASE, id", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    slots[id]?.takeIf { it.isNotEmpty() }?.let { add(RecipeTemplate(id, c.getString(1), it, c.getString(2))) }
                }
            }
        }
        db.setTransactionSuccessful()
        return result
    } finally { db.endTransaction() }
}

internal fun HealthStore.saveRecipeTemplate(template: RecipeTemplate): RecipeTemplate {
    val db = writableDatabase
    val id: Long
    db.beginTransaction()
    try {
        val values = ContentValues().apply { put("name", nutritionName(template.name)); put("notes", template.notes) }
        id = if (template.id == 0L) db.insertOrThrow("nutrition_recipe_templates", null, values) else template.id.also {
            check(db.update("nutrition_recipe_templates", values, "id = ? AND archived=0", arrayOf(it.toString())) == 1)
        }
        db.delete("nutrition_recipe_slots", "template_id = ?", arrayOf(id.toString()))
        template.slots.forEachIndexed { index, slot ->
            db.insertOrThrow("nutrition_recipe_slots", null, ContentValues().apply {
                put("template_id", id); put("ordinal", index); put("name", nutritionName(slot.name)); put("planned_grams", slot.plannedGrams)
                slot.estimate?.let { estimate ->
                    put("estimate_label", estimate.label)
                    put("estimate_source", estimate.source)
                    put("estimate_source_id", estimate.sourceId)
                    put("estimate_kcal", estimate.facts.per100.kcal)
                    put("estimate_protein", estimate.facts.per100.protein)
                    put("estimate_fat", estimate.facts.per100.fat)
                    put("estimate_carbs", estimate.facts.per100.carbs)
                    putNutritionExtras(estimate.facts.per100, "estimate_")
                }
            })
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
    return template.copy(id = id)
}

private fun Cursor.batchFacts(start: Int): FoodFacts =
    FoodFacts(withNutritionExtras(Nutrients(getDouble(start), getDouble(start + 1), getDouble(start + 2), getDouble(start + 3))))

private fun ContentValues.batchFacts(facts: FoodFacts) {
    put("kcal", facts.per100.kcal); put("protein", facts.per100.protein); put("fat", facts.per100.fat); put("carbs", facts.per100.carbs)
    putNutritionExtras(facts.per100)
}

// Keep the batch's own immutable title; the linked recipe title is only used for display/export.
// Archived recipes remain available while their recorded batches exist. No schema migration.
private const val BATCH_COLUMNS = "id, recipe_id, name, created_at, raw_grams, cooked_units, remaining_units, kcal, protein, fat, carbs, " +
    "COALESCE((SELECT t.name FROM nutrition_recipe_templates t WHERE t.id=nutrition_batches.recipe_id), nutrition_batches.name), expires_on, fiber, sugars, salt, saturated_fat"

private fun Cursor.dish(): PreparedDish =
    PreparedDish(getLong(0), getLong(1), getString(2), getLong(3), getLong(5), getLong(6), getDouble(4), batchFacts(7), recipeName = getString(11),
        expiresOn = getString(12)?.let { runCatching { LocalDate.parse(it) }.getOrNull() })

internal fun HealthStore.nutritionBatches(): List<PreparedDish> =
    readableDatabase.rawQuery("SELECT $BATCH_COLUMNS FROM nutrition_batches WHERE archived=0 ORDER BY created_at DESC, id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(c.dish()) }
    }

/** These are actual persisted deductions, not a guess based on the remaining weight. */
internal data class BatchUsage(val diaryUnits: Long, val otherUnits: Long)

internal fun HealthStore.nutritionBatchUsage(batchId: Long): BatchUsage =
    readableDatabase.rawQuery(
        """SELECT
            (SELECT COALESCE(SUM(units), 0) FROM nutrition_batch_entries WHERE batch_id = ?),
            (SELECT COALESCE(SUM(units), 0) FROM nutrition_batch_family WHERE batch_id = ?)""",
        arrayOf(batchId.toString(), batchId.toString()),
    ).use { cursor ->
        check(cursor.moveToFirst())
        BatchUsage(cursor.getLong(0), cursor.getLong(1))
    }

internal fun HealthStore.nutritionBatchIngredients(batchId: Long): List<BatchIngredient> =
    readableDatabase.rawQuery("""SELECT planned_name, product_id, product_name, barcode, grams, kcal, protein, fat, carbs, brand, catalog_source, catalog_source_id, fiber, sugars, salt, saturated_fat
        FROM nutrition_batch_ingredients WHERE batch_id = ? ORDER BY ordinal""", arrayOf(batchId.toString())).use { c ->
        buildList {
            while (c.moveToNext()) add(BatchIngredient(c.getString(0), c.getLong(1), catalogDisplayLabel(c.getString(2)), c.batchFacts(5), c.getDouble(4), c.getString(3), c.catalogLabel("brand"), c.catalogText("catalog_source"), c.catalogText("catalog_source_id")))
        }
    }

/** Latest non-deleted batch, with its immutable plan and actual ingredients read together. */
internal data class PreviousRecipeBatch(val ingredients: List<BatchIngredient>, val plan: List<BatchPlanSlot>)

internal fun HealthStore.latestRecipeBatch(recipeId: Long): PreviousRecipeBatch? {
    val db = readableDatabase
    db.beginTransactionNonExclusive()
    try {
        val id = db.rawQuery(
            "SELECT id FROM nutrition_batches WHERE recipe_id=? AND archived=0 ORDER BY created_at DESC, id DESC LIMIT 1",
            arrayOf(recipeId.toString()),
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        val result = id?.let { PreviousRecipeBatch(nutritionBatchIngredients(it), nutritionBatchPlan(it)) }
        db.setTransactionSuccessful()
        return result
    } finally { db.endTransaction() }
}

internal fun SQLiteDatabase.preparedDish(id: Long): PreparedDish =
    rawQuery("SELECT $BATCH_COLUMNS FROM nutrition_batches WHERE id = ? AND archived=0", arrayOf(id.toString())).use { c ->
        check(c.moveToFirst()) { "Prepared dish not found" }
        c.dish()
    }

internal fun HealthStore.createPreparedDish(draft: PreparedDishDraft): PreparedDish {
    require(draft.facts.per100.hasPlausibleNutritionMass()) { "Cooked mass cannot hold nutrients" }
    val db = writableDatabase
    val id: Long
    db.beginTransaction()
    try {
        db.rawQuery("SELECT 1 FROM nutrition_recipe_templates WHERE id = ? AND archived=0", arrayOf(draft.recipeId.toString())).use {
            check(it.moveToFirst()) { "Recipe template not found" }
        }
        val units = BatchMass.units(draft.cookedGrams)
        id = db.insertOrThrow("nutrition_batches", null, ContentValues().apply {
            put("recipe_id", draft.recipeId); put("name", nutritionName(draft.name)); put("created_at", System.currentTimeMillis())
            put("raw_grams", draft.rawGrams); put("cooked_units", units); put("remaining_units", units); batchFacts(draft.facts)
            put("expires_on", draft.expiresOn?.toString())
        })
        draft.ingredients.forEachIndexed { index, ingredient ->
            db.insertOrThrow("nutrition_batch_ingredients", null, ContentValues().apply {
                put("batch_id", id); put("ordinal", index); put("planned_name", ingredient.plannedName); put("product_id", ingredient.productId)
                put("product_name", catalogDisplayLabel(ingredient.productName)); put("barcode", ingredient.barcode); put("grams", ingredient.grams)
                batchFacts(ingredient.facts)
                putCatalog(ingredient.brand, ingredient.catalogSource, ingredient.catalogSourceId)
            })
        }
        draft.plan.forEachIndexed { index, slot ->
            db.insertOrThrow("nutrition_batch_plan", null, ContentValues().apply {
                put("batch_id", id); put("ordinal", index); put("name", slot.name); put("planned_grams", slot.plannedGrams)
                if (slot.actualIndex == null) putNull("actual_ordinal") else put("actual_ordinal", slot.actualIndex)
            })
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
    return db.preparedDish(id)
}

/** Edit the existing batch, not a second preparation. Old diary facts and all deduction/return
 * records are immutable. Re-read stock after taking the SQLite writer lock. */
internal fun HealthStore.updatePreparedDish(basis: PreparedDishEditBasis, draft: PreparedDishDraft, role: FamilyRole): PreparedDish {
    basis.validate(draft)
    val db = writableDatabase
    val id = basis.batch.id
    val args = arrayOf(id.toString())
    db.beginTransaction()
    try {
        val current = db.preparedDish(id)
        require(draft.facts == current.facts || draft.facts.per100.hasPlausibleNutritionMass()) { "Cooked mass cannot hold nutrients" }
        val actual = nutritionBatchIngredients(id)
        val plan = nutritionBatchPlan(id)
        check(basis.matches(current, actual, plan)) { "Prepared dish changed" }
        val groups = if (db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='family_objects'", null).use { it.moveToFirst() })
            db.rawQuery("SELECT group_id,global_id FROM family_objects WHERE kind='batch' AND local_id=?", args).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) }
            } else emptyList()
        check(groups.isEmpty() || (role is FamilyRole.Owner && groups.all { it.first == role.group.toString() })) { "Only the family owner can edit shared stock" }
        if (groups.isNotEmpty()) {
            require(draft.ingredients.size <= FamilyWire.MAX_INGREDIENTS)
            db.ensureFamilyLedger()
        }
        val newUnits = BatchMass.units(draft.cookedGrams)
        val newRemaining = BatchMass.editedRemaining(current.cookedUnits, current.remainingUnits, newUnits)
        val usage = nutritionBatchUsage(id)
        check(usage.diaryUnits >= 0 && usage.otherUnits >= 0 && usage.diaryUnits + usage.otherUnits == current.cookedUnits - current.remainingUnits)
        val changed = current.name != nutritionName(draft.name) || current.cookedUnits != newUnits ||
            current.rawGrams != draft.rawGrams || current.facts != draft.facts || actual != draft.ingredients || plan != draft.plan
        if (changed) {
            check(db.update("nutrition_batches", ContentValues().apply {
                put("name", nutritionName(draft.name)); put("raw_grams", draft.rawGrams)
                put("cooked_units", newUnits); put("remaining_units", newRemaining); batchFacts(draft.facts)
            }, "id=? AND archived=0", args) == 1)
            db.delete("nutrition_batch_ingredients", "batch_id=?", args)
            draft.ingredients.forEachIndexed { index, ingredient ->
                db.insertOrThrow("nutrition_batch_ingredients", null, ContentValues().apply {
                    put("batch_id", id); put("ordinal", index); put("planned_name", ingredient.plannedName); put("product_id", ingredient.productId)
                    put("product_name", catalogDisplayLabel(ingredient.productName)); put("barcode", ingredient.barcode); put("grams", ingredient.grams)
                    batchFacts(ingredient.facts); putCatalog(ingredient.brand, ingredient.catalogSource, ingredient.catalogSourceId)
                })
            }
            // Names/quantities of the original plan are invariant; only corrected actual ordinals change.
            draft.plan.forEachIndexed { index, slot ->
                check(db.update("nutrition_batch_plan", ContentValues().apply {
                    if (slot.actualIndex == null) putNull("actual_ordinal") else put("actual_ordinal", slot.actualIndex)
                }, "batch_id=? AND ordinal=?", arrayOf(id.toString(), index.toString())) == 1)
            }
            // A changed remaining mass already emits the existing YIELD event via the stock trigger.
            // With unchanged stock, publish an atomic snapshot refresh using the v1-compatible pair.
            // The mapping, global ID, receipts and deduction/return records themselves never change.
            if (newRemaining == current.remainingUnits) for ((group, global) in groups) {
                db.execSQL("""INSERT INTO family_events(group_id,revision,global_id,kind)
                    VALUES(?,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=?),?,'UNSHARE_BATCH')""",
                    arrayOf(group, group, global))
                db.execSQL("""INSERT INTO family_events(group_id,revision,global_id,kind,stock_after)
                    VALUES(?,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=?),?,'SHARE_BATCH',?)""",
                    arrayOf<Any?>(group, group, global, newRemaining))
            }
        }
        // A date-only edit is local metadata, not a balance change or a family event.
        if (current.expiresOn != draft.expiresOn) {
            check(db.update("nutrition_batches", ContentValues().apply {
                put("expires_on", draft.expiresOn?.toString())
                putNull("expiry_reminded_on")
            }, "id=? AND archived=0", args) == 1)
        }
        val saved = db.preparedDish(id)
        db.setTransactionSuccessful()
        return saved
    } finally { db.endTransaction(); notifyChanged() }
}

/** Called only inside the same writer transaction as the diary or family operation. */
internal fun SQLiteDatabase.changeBatchStock(batchId: Long, oldUnits: Long, newUnits: Long) {
    check(inTransaction())
    val batch = preparedDish(batchId)
    val next = BatchMass.adjust(batch.cookedUnits, batch.remainingUnits, oldUnits, newUnits)
    check(update("nutrition_batches", ContentValues().apply { put("remaining_units", next) },
        "id = ?", arrayOf(batchId.toString())) == 1)
}

internal data class BatchDiaryLink(val batchId: Long, val units: Long)

internal fun SQLiteDatabase.batchDiaryLink(entryId: Long): BatchDiaryLink? =
    rawQuery("SELECT batch_id, units FROM nutrition_batch_entries WHERE entry_id = ?", arrayOf(entryId.toString())).use { c ->
        if (c.moveToFirst()) BatchDiaryLink(c.getLong(0), c.getLong(1)) else null
    }

/** Family portions/waste consume stock only, never add calories to the owner's diary. */
internal fun HealthStore.consumePreparedDish(batchId: Long, grams: Double?, finish: Boolean = false) {
    require(finish == (grams == null))
    val db = writableDatabase
    db.beginTransaction()
    try {
        val amount = if (finish) db.preparedDish(batchId).remainingUnits else BatchMass.units(requireNotNull(grams))
        if (amount > 0) {
            db.changeBatchStock(batchId, 0, amount)
            db.insertOrThrow("nutrition_batch_family", null, ContentValues().apply {
                put("batch_id", batchId); put("units", amount); put("created_at", System.currentTimeMillis())
            })
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}
