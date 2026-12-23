package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/** V22 is additive. The old nutrition_future_plan table and prior marks are left untouched. */
internal fun createManualShoppingTable(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS nutrition_shopping_notes (
        id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, amount TEXT, purchased INTEGER NOT NULL DEFAULT 0 CHECK(purchased IN (0,1)),
        name_key TEXT NOT NULL, amount_key TEXT NOT NULL)""")
    db.execSQL("CREATE INDEX IF NOT EXISTS nutrition_shopping_notes_unbought ON nutrition_shopping_notes(purchased,name_key,amount_key)")
}

internal fun HealthStore.manualShoppingItems(): List<ManualShoppingItem> =
    readableDatabase.rawQuery("SELECT id,name,amount,purchased FROM nutrition_shopping_notes ORDER BY id", null).use { c ->
        buildList { while (c.moveToNext()) add(ManualShoppingItem(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3) != 0)) }
    }

internal fun HealthStore.saveManualShopping(item: ManualShoppingItem) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val values = ContentValues().apply {
            put("name", item.name); put("amount", item.amount); put("name_key", item.nameKey); put("amount_key", item.amountKey)
        }
        if (item.id == 0L) {
            // Repeated taps or the exact same unbought note are idempotent.
            // Different written amounts and already bought rows remain independent.
            val exists = db.rawQuery("SELECT 1 FROM nutrition_shopping_notes WHERE purchased=0 AND name_key=? AND amount_key=?",
                arrayOf(item.nameKey, item.amountKey)).use { it.moveToFirst() }
            if (!exists) db.insertOrThrow("nutrition_shopping_notes", null, values)
        } else {
            // Editing text never flips a concurrent checkbox change.
            check(db.update("nutrition_shopping_notes", values, "id=?", arrayOf(item.id.toString())) == 1)
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

internal fun HealthStore.setShoppingPurchased(id: Long, purchased: Boolean) {
    require(id > 0)
    check(writableDatabase.update("nutrition_shopping_notes", ContentValues().apply { put("purchased", if (purchased) 1 else 0) },
        "id=?", arrayOf(id.toString())) == 1)
    notifyChanged()
}

internal fun HealthStore.removeManualShopping(id: Long) {
    require(id > 0)
    writableDatabase.delete("nutrition_shopping_notes", "id=?", arrayOf(id.toString()))
    notifyChanged()
}
