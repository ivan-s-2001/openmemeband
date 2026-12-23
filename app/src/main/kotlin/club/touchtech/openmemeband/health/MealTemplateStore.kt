package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.ui.nutrition.MealTemplate
import club.touchtech.openmemeband.ui.nutrition.NutritionShareCodec
import club.touchtech.openmemeband.ui.nutrition.NutritionSharePayload
import club.touchtech.openmemeband.ui.nutrition.templatePortions
import java.time.LocalDate

/** V18 only adds local named snapshots and an exactly-once meal basket receipt. */
internal fun createMealTemplateTables(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_meal_templates (
        id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, payload TEXT NOT NULL)""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_meal_basket_ops (
        operation TEXT PRIMARY KEY, digest TEXT NOT NULL)""")
}

internal fun HealthStore.nutritionMealTemplates(): List<MealTemplate> =
    readableDatabase.rawQuery("SELECT id,name,payload FROM nutrition_meal_templates ORDER BY name COLLATE NOCASE,id", null).use { c ->
        buildList {
            while (c.moveToNext()) {
                val payload = NutritionShareCodec.decode(c.getString(2)) as NutritionSharePayload.MealContents
                add(MealTemplate(c.getLong(0), c.getString(1), payload.portions))
            }
        }
    }

internal fun HealthStore.saveMealTemplateFromDiary(name: String, day: LocalDate, meal: Meal): MealTemplate {
    require(!day.isAfter(LocalDate.now()))
    val title = nutritionName(name)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val portions = templatePortions(nutritionDay(day).meal(meal))
        val payload = NutritionShareCodec.encode(NutritionSharePayload.MealContents(meal, portions))
        val decoded = (NutritionShareCodec.decode(payload) as NutritionSharePayload.MealContents).portions
        val existing = nutritionMealTemplates().firstOrNull { it.name.equals(title, ignoreCase = true) }
        if (existing != null) {
            require(existing.portions == decoded) { "Template name already exists" }
            db.setTransactionSuccessful()
            return existing
        }
        val id = db.insertOrThrow("nutrition_meal_templates", null, ContentValues().apply { put("name", title); put("payload", payload) })
        db.setTransactionSuccessful()
        return MealTemplate(id, title, decoded)
    } finally { db.endTransaction(); notifyChanged() }
}

internal fun HealthStore.renameMealTemplate(id: Long, name: String) {
    val title = nutritionName(name)
    val db = writableDatabase
    db.beginTransaction()
    try {
        require(nutritionMealTemplates().none { it.id != id && it.name.equals(title, ignoreCase = true) })
        check(db.update("nutrition_meal_templates", ContentValues().apply { put("name", title) }, "id=?", arrayOf(id.toString())) == 1)
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); notifyChanged() }
}

internal fun HealthStore.deleteMealTemplate(id: Long) {
    check(writableDatabase.delete("nutrition_meal_templates", "id=?", arrayOf(id.toString())) == 1)
    notifyChanged()
}
