package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.Nutrients

private val extraColumns = listOf("fiber", "sugars", "salt", "saturated_fat")

/** V21 only adds nullable columns. Old records have unknown extras, not invented zeros. */
internal fun addNutritionExtraColumns(db: SQLiteDatabase) {
    val tables = listOf("nutrition_foods", "nutrition_ingredients", "nutrition_entries", "nutrition_batches",
        "nutrition_batch_ingredients", "nutrition_recipe_slots", "nutrition_future_plan")
    for (table in tables) {
        val prefix = if (table == "nutrition_recipe_slots") "estimate_" else ""
        val existing = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildSet {
                while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name")))
            }
        }
        for (field in extraColumns) {
            val column = prefix + field
            if (column !in existing) db.execSQL("ALTER TABLE $table ADD COLUMN $column REAL")
        }
    }
}

internal fun Cursor.withNutritionExtras(base: Nutrients, prefix: String = ""): Nutrients {
    fun extra(name: String): Double? = getColumnIndexOrThrow(prefix + name).let { if (isNull(it)) null else getDouble(it) }
    return base.copy(fiber = extra("fiber"), sugars = extra("sugars"), salt = extra("salt"), saturatedFat = extra("saturated_fat"))
}

internal fun ContentValues.putNutritionExtras(value: Nutrients?, prefix: String = "") {
    put(prefix + "fiber", value?.fiber); put(prefix + "sugars", value?.sugars)
    put(prefix + "salt", value?.salt); put(prefix + "saturated_fat", value?.saturatedFat)
}
