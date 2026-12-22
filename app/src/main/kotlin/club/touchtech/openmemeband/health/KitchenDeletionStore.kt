package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.family.FamilyRole

/** V13: archive only objects still needed by historical records. No existing records are removed. */
internal fun addKitchenArchiveColumns(db: SQLiteDatabase) {
    for (table in listOf("nutrition_recipe_templates", "nutrition_batches")) {
        val columns = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        if ("archived" !in columns) db.execSQL("ALTER TABLE $table ADD COLUMN archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1))")
    }
}

private fun SQLiteDatabase.exists(sql: String, args: Array<String>): Boolean =
    rawQuery(sql, args).use { it.moveToFirst() }

private fun SQLiteDatabase.hasTable(table: String): Boolean =
    exists("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table))

/** Recheck persisted sharing/pending state under the same writer transaction as the removal.
 * Owner explicitly unshares first; authoritative family snapshots then omit the mapping.
 * Receipts are intentionally untouched, including accepted deductions awaiting a guest retry.
 */
private fun SQLiteDatabase.checkKitchenDeletion(kind: String, id: Long, role: FamilyRole) {
    check(inTransaction())
    if (role is FamilyRole.Owner && hasTable("family_objects")) {
        check(!exists("SELECT 1 FROM family_objects WHERE group_id=? AND kind=? AND local_id=?",
            arrayOf(role.group.toString(), kind, id.toString()))) { "Unshare this family item first" }
    }
    if (role is FamilyRole.Guest) {
        val args = arrayOf(role.invite.group.toString(), role.invite.peer.toString())
        for (table in listOf("family_pending", "family_rejected_dish")) {
            if (hasTable(table)) check(!exists("SELECT 1 FROM $table WHERE group_id=? AND peer=?", args)) {
                "Finish the pending family operation first"
            }
        }
        // The durable outbox retains accepted/rejected history. Only still-pending or unresolved
        // conflict records can prevent deletion, never accepted/resolved/abandoned receipts.
        if (hasTable("family_ops")) check(!exists(
            "SELECT 1 FROM family_ops WHERE group_id=? AND peer=? AND state IN ('PENDING','CONFLICT')", args,
        )) { "Resolve the pending family operation first" }
    }
}

private fun SQLiteDatabase.removeInactiveFamilyMappings(kind: String, id: Long) {
    if (!hasTable("family_objects")) return
    // Current owner sharing was explicitly removed and any pending guest request resolved.
    // Old, inactive group mappings must not point at a physically deleted local item.
    val kinds = if (kind == "recipe") arrayOf("recipe", "guestrecipe") else arrayOf("batch", "guestbatch")
    delete("family_objects", "local_id=? AND kind IN (?,?)", arrayOf(id.toString(), kinds[0], kinds[1]))
}

/** A referenced recipe stays as an archive; prepared dish names and original ingredient snapshots
 * remain available independently. An entirely unused recipe can be physically removed.
 */
internal fun HealthStore.deleteRecipeTemplate(id: Long, role: FamilyRole) {
    require(id > 0)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val args = arrayOf(id.toString())
        db.checkKitchenDeletion("recipe", id, role)
        check(db.exists("SELECT 1 FROM nutrition_recipe_templates WHERE id=? AND archived=0", args))
        db.removeInactiveFamilyMappings("recipe", id)
        if (keepRecipeArchive(db.exists("SELECT 1 FROM nutrition_batches WHERE recipe_id=?", args))) {
            check(db.update("nutrition_recipe_templates", ContentValues().apply { put("archived", 1) },
                "id=?", args) == 1)
        } else {
            db.delete("nutrition_recipe_slots", "template_id=?", args)
            check(db.delete("nutrition_recipe_templates", "id=?", args) == 1)
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

/** Used batches keep their immutable recipe and diary snapshots, but the remaining stock is
 * permanently discarded. Diary edits after this point can never resurrect deleted stock.
 */
internal fun HealthStore.deletePreparedDish(id: Long, role: FamilyRole) {
    require(id > 0)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val args = arrayOf(id.toString())
        db.checkKitchenDeletion("batch", id, role)
        val batch = db.preparedDish(id)
        db.removeInactiveFamilyMappings("batch", id)
        // Even a fully returned, previously accepted family deduction is durable history.
        val familyHistory = db.hasTable("family_owner_deductions") &&
            db.exists("SELECT 1 FROM family_owner_deductions WHERE local_batch=?", args)
        val used = keepBatchArchive(batch.cookedUnits, batch.remainingUnits,
            db.exists("SELECT 1 FROM nutrition_batch_entries WHERE batch_id=?", args),
            db.exists("SELECT 1 FROM nutrition_batch_family WHERE batch_id=?", args) || familyHistory)
        if (used) {
            if (batch.remainingUnits > 0) db.insertOrThrow("nutrition_batch_family", null, ContentValues().apply {
                put("batch_id", id); put("units", batch.remainingUnits); put("created_at", System.currentTimeMillis())
            })
            check(db.update("nutrition_batches", ContentValues().apply {
                put("archived", 1); put("remaining_units", 0)
            }, "id=?", args) == 1)
        } else {
            db.delete("nutrition_batch_plan", "batch_id=?", args)
            db.delete("nutrition_batch_ingredients", "batch_id=?", args)
            check(db.delete("nutrition_batches", "id=?", args) == 1)
            // Garbage collect a previously archived recipe only when its final batch reference is gone.
            val recipeArgs = arrayOf(batch.recipeId.toString())
            if (db.exists("SELECT 1 FROM nutrition_recipe_templates WHERE id=? AND archived=1", recipeArgs) &&
                !db.exists("SELECT 1 FROM nutrition_batches WHERE recipe_id=?", recipeArgs)) {
                db.delete("nutrition_recipe_slots", "template_id=?", recipeArgs)
                db.delete("nutrition_recipe_templates", "id=?", recipeArgs)
            }
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    notifyChanged()
}

internal fun SQLiteDatabase.hasActiveBatch(id: Long): Boolean =
    exists("SELECT 1 FROM nutrition_batches WHERE id=? AND archived=0", arrayOf(id.toString()))
