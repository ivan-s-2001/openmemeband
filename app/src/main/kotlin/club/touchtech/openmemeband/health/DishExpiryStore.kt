package club.touchtech.openmemeband.health

import android.database.sqlite.SQLiteDatabase
import java.time.LocalDate

/** V20 additive local metadata. No changes to nutrition facts, stock history or family protocol. */
internal fun addDishExpiryColumns(db: SQLiteDatabase) {
    db.execSQL("ALTER TABLE nutrition_batches ADD COLUMN expires_on TEXT")
    db.execSQL("ALTER TABLE nutrition_batches ADD COLUMN expiry_reminded_on TEXT")
}

/** The owner's date is a reminder, not an externally validated food-safety estimate. */
private const val DUE = "archived=0 AND remaining_units>0 AND expires_on IS NOT NULL AND expires_on<=? AND (expiry_reminded_on IS NULL OR expiry_reminded_on<>expires_on)"

internal fun HealthStore.hasDueDishExpiry(today: LocalDate): Boolean =
    readableDatabase.rawQuery("SELECT EXISTS(SELECT 1 FROM nutrition_batches WHERE $DUE)",
        arrayOf(today.plusDays(1).toString())).use { it.moveToFirst() && it.getInt(0) != 0 }

/** Persist the exact current date before dispatch. Multiple active dishes produce one generic
 * notification; consumed, archived, edited-away and previously notified dates are excluded. */
internal fun HealthStore.markDueDishExpiry(today: LocalDate): Boolean {
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.execSQL("UPDATE nutrition_batches SET expiry_reminded_on=expires_on WHERE $DUE", arrayOf(today.plusDays(1).toString()))
        val changed = db.rawQuery("SELECT changes()", null).use { it.moveToFirst() && it.getInt(0) > 0 }
        db.setTransactionSuccessful()
        return changed
    } finally { db.endTransaction() }
}
