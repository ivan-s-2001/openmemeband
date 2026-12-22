package club.touchtech.openmemeband.family

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import java.time.LocalDate
import java.util.UUID

internal data class FamilyStockConflict(val operation: UUID, val batch: UUID?, val asked: Long, val available: Long?,
    val diaryUnits: Long?, val returning: Boolean, val notified: Boolean)

internal data class FamilyDeduction(val operation: UUID, val batch: UUID, val units: Long, val returned: Long, val name: String?)

internal data class FamilyQueued(
    val request: FamilyRequest,
    val diary: FamilyDiaryDraft?,
    val diaryRecorded: Boolean,
    val diaryUnits: Long?,
)

internal fun SQLiteDatabase.ensureFamilyOperations() {
    beginTransaction()
    try {
        execSQL("""CREATE TABLE IF NOT EXISTS family_ops (
            seq INTEGER PRIMARY KEY AUTOINCREMENT, group_id TEXT NOT NULL, peer TEXT NOT NULL, operation TEXT NOT NULL,
            request BLOB NOT NULL, state TEXT NOT NULL DEFAULT 'PENDING',
            diary_batch BLOB, day TEXT, meal TEXT, kcal REAL, protein REAL, fat REAL, carbs REAL, water INTEGER,
            diary_recorded INTEGER NOT NULL DEFAULT 0, diary_units INTEGER,
            available INTEGER, returned INTEGER NOT NULL DEFAULT 0, notified INTEGER NOT NULL DEFAULT 0,
            UNIQUE(group_id,peer,operation))""")
        execSQL("""CREATE INDEX IF NOT EXISTS family_ops_queue ON family_ops(group_id,peer,state,seq)""")
        execSQL("""CREATE TABLE IF NOT EXISTS family_owner_deductions (
            group_id TEXT NOT NULL, peer TEXT NOT NULL, operation TEXT NOT NULL, batch_global TEXT NOT NULL,
            local_batch INTEGER NOT NULL, family_entry INTEGER NOT NULL, units INTEGER NOT NULL,
            returned INTEGER NOT NULL DEFAULT 0 CHECK(returned>=0 AND returned<=units),
            PRIMARY KEY(group_id,peer,operation))""")
        // Migrate the original one-operation outbox without inventing a diary write or changing operation ID.
        val old = rawQuery("SELECT * FROM family_pending", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val request = FamilyWire.request(c.getBlob(c.getColumnIndexOrThrow("request")))
                    val values = ContentValues().apply {
                        put("group_id", c.getString(c.getColumnIndexOrThrow("group_id")))
                        put("peer", c.getString(c.getColumnIndexOrThrow("peer")))
                        put("operation", request.operationId().toString())
                        put("request", FamilyWire.encode(request))
                        val idx = c.getColumnIndexOrThrow("diary_batch")
                        if (!c.isNull(idx)) {
                            put("diary_batch", c.getBlob(idx))
                            put("day", c.getString(c.getColumnIndexOrThrow("day")))
                            put("meal", c.getString(c.getColumnIndexOrThrow("meal")))
                            for (name in listOf("kcal", "protein", "fat", "carbs", "water")) {
                                val col = c.getColumnIndexOrThrow(name)
                                if (!c.isNull(col)) put(name, c.getDouble(col))
                            }
                            if (request is FamilyRequest.Consume) put("diary_units", request.units)
                        }
                    }
                    add(values)
                }
            }
        }
        for (row in old) insertWithOnConflict("family_ops", null, row, SQLiteDatabase.CONFLICT_IGNORE)
        delete("family_pending", null, null)
        setTransactionSuccessful()
    } finally { endTransaction() }
}

internal fun Cursor.queuedFamilyOp(): FamilyQueued {
    val index = getColumnIndexOrThrow("diary_batch")
    fun n(name: String): Double? = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getDouble(it) }
    val diary = if (isNull(index)) null else FamilyDiaryDraft(
        FamilyWire.response(getBlob(index)).snapshot.batches.single(),
        LocalDate.parse(getString(getColumnIndexOrThrow("day"))), Meal.valueOf(getString(getColumnIndexOrThrow("meal"))),
        NutritionTargets(n("kcal"), n("protein"), n("fat"), n("carbs"), n("water")?.toInt()),
    )
    val units = getColumnIndexOrThrow("diary_units")
    return FamilyQueued(FamilyWire.request(getBlob(getColumnIndexOrThrow("request"))), diary,
        getInt(getColumnIndexOrThrow("diary_recorded")) != 0, if (isNull(units)) null else getLong(units))
}

internal fun FamilyQueued.values(invite: FamilyInvite): ContentValues = ContentValues().apply {
    put("group_id", invite.group.toString()); put("peer", invite.peer.toString()); put("request", FamilyWire.encode(request))
    put("operation", request.operationId().toString())
    put("diary_recorded", if (diaryRecorded) 1 else 0)
    put("diary_units", diaryUnits)
    diary?.let {
        put("diary_batch", FamilyWire.encode(FamilyResponse(FamilyReceipt.NONE, FamilySnapshot(batches = listOf(it.batch)))))
        put("day", it.day.toString()); put("meal", it.meal.name)
        put("kcal", it.targets.kcal); put("protein", it.targets.protein); put("fat", it.targets.fat); put("carbs", it.targets.carbs); put("water", it.targets.waterMl)
    }
}
