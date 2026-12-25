package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.time.LocalDate

internal fun createGymMembershipTables(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS gym_tariffs (
        id INTEGER PRIMARY KEY AUTOINCREMENT, gym TEXT NOT NULL, name TEXT NOT NULL,
        visits INTEGER CHECK(visits IS NULL OR visits BETWEEN 1 AND 10000),
        price_kopecks INTEGER NOT NULL CHECK(price_kopecks >= 0), days INTEGER NOT NULL CHECK(days BETWEEN 1 AND 3650))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS gym_terms (
        id INTEGER PRIMARY KEY AUTOINCREMENT, tariff_id INTEGER NOT NULL,
        gym TEXT NOT NULL, name TEXT NOT NULL, visits INTEGER CHECK(visits IS NULL OR visits BETWEEN 1 AND 10000),
        price_kopecks INTEGER NOT NULL CHECK(price_kopecks >= 0), days INTEGER NOT NULL CHECK(days BETWEEN 1 AND 3650),
        start_day INTEGER NOT NULL, end_day INTEGER NOT NULL CHECK(end_day >= start_day),
        UNIQUE(tariff_id,start_day))""")
    db.execSQL("""CREATE TABLE IF NOT EXISTS gym_visits (
        id INTEGER PRIMARY KEY AUTOINCREMENT, term_id INTEGER NOT NULL, day INTEGER NOT NULL,
        voided_at INTEGER, FOREIGN KEY(term_id) REFERENCES gym_terms(id))""")
    db.execSQL("""CREATE UNIQUE INDEX IF NOT EXISTS gym_visits_once ON gym_visits(term_id,day) WHERE voided_at IS NULL""")
    db.execSQL("""CREATE TRIGGER IF NOT EXISTS gym_visit_guard BEFORE INSERT ON gym_visits
        WHEN NOT EXISTS(SELECT 1 FROM gym_terms t WHERE t.id=NEW.term_id AND NEW.day BETWEEN t.start_day AND t.end_day
        AND (t.visits IS NULL OR t.visits > (SELECT COUNT(*) FROM gym_visits v WHERE v.term_id=t.id AND v.voided_at IS NULL)))
        BEGIN SELECT RAISE(ABORT,'Membership not valid or no visits left'); END""")
}

private fun Cursor.tariff(offset: Int = 0) = GymTariff(getLong(offset), getString(offset + 1), getString(offset + 2),
    if (isNull(offset + 3)) null else getInt(offset + 3), getLong(offset + 4), getInt(offset + 5))

private fun GymTariff.values() = ContentValues().apply {
    put("gym", gym.trim()); put("name", name.trim()); put("visits", visits); put("price_kopecks", priceKopecks); put("days", days)
}
internal fun HealthStore.gymMembershipData(): GymMembershipData {
    val db = readableDatabase
    db.beginTransactionNonExclusive()
    try {
        val tariffs = db.rawQuery("SELECT id,gym,name,visits,price_kopecks,days FROM gym_tariffs ORDER BY gym,name", null).use { c ->
            buildList { while (c.moveToNext()) add(c.tariff()) }
        }
        val terms = db.rawQuery("""SELECT t.id,t.tariff_id,t.gym,t.name,t.visits,t.price_kopecks,t.days,t.start_day,t.end_day,
            (SELECT COUNT(*) FROM gym_visits v WHERE v.term_id=t.id AND v.voided_at IS NULL)
            FROM gym_terms t ORDER BY t.start_day DESC,t.id DESC""", null).use { c ->
            buildList { while (c.moveToNext()) add(GymTerm(c.getLong(0), c.tariff(1), LocalDate.ofEpochDay(c.getLong(7)), LocalDate.ofEpochDay(c.getLong(8)), c.getInt(9))) }
        }
        val visits = db.rawQuery("SELECT id,term_id,day,voided_at FROM gym_visits ORDER BY day DESC,id DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(GymVisit(c.getLong(0), c.getLong(1), LocalDate.ofEpochDay(c.getLong(2)), !c.isNull(3))) }
        }
        db.setTransactionSuccessful()
        return GymMembershipData(tariffs, terms, visits)
    } finally { db.endTransaction() }
}

internal fun HealthStore.saveGymTariff(tariff: GymTariff): Long {
    val db = writableDatabase
    val id = if (tariff.id == 0L) db.insertOrThrow("gym_tariffs", null, tariff.values())
    else tariff.id.also { check(db.update("gym_tariffs", tariff.values(), "id=?", arrayOf(it.toString())) == 1) }
    notifyChanged()
    return id
}

/** Snapshot the current tariff, never make a payment or modify past terms. */
private fun SQLiteDatabase.insertGymTerm(tariffId: Long, start: LocalDate): Long {
    val tariff = rawQuery("SELECT id,gym,name,visits,price_kopecks,days FROM gym_tariffs WHERE id=?", arrayOf(tariffId.toString())).use { c ->
        check(c.moveToFirst()); c.tariff()
    }
    return insertOrThrow("gym_terms", null, tariff.values().apply {
        put("tariff_id", tariff.id); put("start_day", start.toEpochDay()); put("end_day", start.plusDays(tariff.days.toLong() - 1).toEpochDay())
    })
}

internal fun HealthStore.addGymTerm(tariffId: Long, start: LocalDate): Long {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val id = db.insertGymTerm(tariffId, start)
        db.setTransactionSuccessful()
        return id
    } finally { db.endTransaction(); notifyChanged() }
}

/** First membership or newly agreed conditions: save the tariff and its paid term together.
 * Cancelling the form creates neither, and a failed term cannot leave a stray tariff. */
internal fun HealthStore.addNewGymTerm(tariff: GymTariff, start: LocalDate): Long {
    require(tariff.id == 0L)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val tariffId = db.insertOrThrow("gym_tariffs", null, tariff.values())
        val termId = db.insertGymTerm(tariffId, start)
        db.setTransactionSuccessful()
        return termId
    } finally { db.endTransaction(); notifyChanged() }
}

internal fun HealthStore.recordGymVisit(termId: Long, day: LocalDate) {
    require(day <= LocalDate.now())
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.insertOrThrow("gym_visits", null, ContentValues().apply { put("term_id", termId); put("day", day.toEpochDay()) })
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); notifyChanged() }
}

/** Undo the mistaken deduction only; do not delete any workout or membership history. */
internal fun HealthStore.undoGymVisit(id: Long): Boolean {
    val result = writableDatabase.update("gym_visits", ContentValues().apply { put("voided_at", System.currentTimeMillis()) },
        "id=? AND voided_at IS NULL", arrayOf(id.toString())) == 1
    if (result) notifyChanged()
    return result
}

/** Retain legacy tariffs and visits in old backups, but new memberships are self-contained terms. */
private fun MembershipPurchase.values() = ContentValues().apply {
    put("gym", name.trim())
    put("name", name.trim())
    put("visits", visits)
    put("price_kopecks", priceKopecks ?: 0L)
    put("days", days ?: 1)
    put("start_day", start.toEpochDay())
    put("end_day", end.toEpochDay())
}

internal fun HealthStore.saveMembership(purchase: MembershipPurchase, termId: Long? = null) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        if (termId == null) {
            // Do not create a second usable pass over the same dates.
            val overlaps = db.rawQuery("""SELECT 1 FROM gym_terms t WHERE t.start_day <= ? AND t.end_day >= ?
                AND (t.visits IS NULL OR t.visits > (SELECT COUNT(*) FROM gym_visits v WHERE v.term_id=t.id AND v.voided_at IS NULL)) LIMIT 1""",
                arrayOf(purchase.end.toEpochDay().toString(), purchase.start.toEpochDay().toString())).use { it.moveToFirst() }
            require(!overlaps)
            // Reserve a legacy snapshot key without creating a reusable tariff.
            val key = db.rawQuery("SELECT MAX(COALESCE((SELECT MAX(id) FROM gym_tariffs),0),COALESCE((SELECT MAX(tariff_id) FROM gym_terms),0))+1", null).use {
                check(it.moveToFirst())
                it.getLong(0)
            }
            db.insertOrThrow("gym_terms", null, purchase.values().apply { put("tariff_id", key) })
        } else {
            // Corrections must not invalidate previously recorded visits or create negative credit.
            val logs = db.rawQuery("SELECT COUNT(*),MIN(day),MAX(day) FROM gym_visits WHERE term_id=? AND voided_at IS NULL", arrayOf(termId.toString())).use {
                check(it.moveToFirst())
                Triple(it.getInt(0), it.getLong(1), it.getLong(2))
            }
            require(purchase.visits == null || purchase.visits >= logs.first)
            require(logs.first == 0 || (logs.second >= purchase.start.toEpochDay() && logs.third <= purchase.end.toEpochDay()))
            check(db.update("gym_terms", purchase.values(), "id=?", arrayOf(termId.toString())) == 1)
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); notifyChanged() }
}

/** Only an unused mistaken purchase may be removed; visit history is never erased. */
internal fun HealthStore.removeUnusedMembership(termId: Long) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        check(db.delete("gym_terms", "id=? AND NOT EXISTS(SELECT 1 FROM gym_visits WHERE term_id=?)", arrayOf(termId.toString(), termId.toString())) == 1)
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); notifyChanged() }
}

/** Location is stored with the draft identity. A receipt belongs to a completed gym day, not a click. */
internal fun createGymTrainingVisitTables(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS gym_training_locations (session_id TEXT PRIMARY KEY, in_gym INTEGER NOT NULL, visit_id INTEGER)")
    db.execSQL("CREATE TABLE IF NOT EXISTS gym_automatic_visits (visit_id INTEGER PRIMARY KEY)")
}

internal fun SQLiteDatabase.setTrainingLocation(sessionId: String, inGym: Boolean) {
    insertOrThrow("gym_training_locations", null, ContentValues().apply {
        put("session_id", sessionId); put("in_gym", if (inGym) 1 else 0)
    })
}

internal fun SQLiteDatabase.finishTrainingVisit(sessionId: String, day: LocalDate) {
    val gym = rawQuery("SELECT in_gym FROM gym_training_locations WHERE session_id=?", arrayOf(sessionId)).use { it.moveToFirst() && it.getInt(0) == 1 }
    if (!gym || day > LocalDate.now()) return
    // One gym visit per day: a manual mark or another completed workout already covers today.
    val epoch = day.toEpochDay().toString()
    val existing = rawQuery("SELECT id FROM gym_visits WHERE day=? AND voided_at IS NULL ORDER BY id LIMIT 1", arrayOf(epoch)).use {
        if (it.moveToFirst()) it.getLong(0) else null
    }
    val visit = existing ?: run {
        val term = rawQuery("""SELECT t.id FROM gym_terms t WHERE ? BETWEEN t.start_day AND t.end_day
            AND (t.visits IS NULL OR t.visits > (SELECT COUNT(*) FROM gym_visits v WHERE v.term_id=t.id AND v.voided_at IS NULL))
            ORDER BY t.end_day,t.id LIMIT 1""", arrayOf(epoch)).use { if (it.moveToFirst()) it.getLong(0) else null } ?: return
        val id = insertOrThrow("gym_visits", null, ContentValues().apply { put("term_id", term); put("day", day.toEpochDay()) })
        insertOrThrow("gym_automatic_visits", null, ContentValues().apply { put("visit_id", id) })
        id
    }
    update("gym_training_locations", ContentValues().apply { put("visit_id", visit) }, "session_id=?", arrayOf(sessionId))
}

internal fun SQLiteDatabase.removeTrainingVisit(sessionId: String) {
    val visit = rawQuery("SELECT visit_id FROM gym_training_locations WHERE session_id=?", arrayOf(sessionId)).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }
    delete("gym_training_locations", "session_id=?", arrayOf(sessionId))
    if (visit != null) {
        // Only restore an automatically deducted visit if no other saved workout still uses it.
        update("gym_visits", ContentValues().apply { put("voided_at", System.currentTimeMillis()) },
            "id=? AND voided_at IS NULL AND EXISTS(SELECT 1 FROM gym_automatic_visits WHERE visit_id=?) AND NOT EXISTS(SELECT 1 FROM gym_training_locations WHERE visit_id=?)",
            Array(3) { visit.toString() })
    }
}

internal fun SQLiteDatabase.trainingLocation(sessionId: String): Boolean? =
    rawQuery("SELECT in_gym FROM gym_training_locations WHERE session_id=?", arrayOf(sessionId)).use {
        if (it.moveToFirst()) it.getInt(0) == 1 else null
    }

internal fun HealthStore.trainingLocation(sessionId: String): Boolean? = readableDatabase.trainingLocation(sessionId)

internal fun HealthStore.correctTrainingLocation(sessionId: String, inGym: Boolean) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val start = db.rawQuery("SELECT started_at FROM manual_training_records WHERE id=?", arrayOf("session:$sessionId")).use {
            check(it.moveToFirst())
            java.time.Instant.ofEpochMilli(it.getLong(0)).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        }
        if (db.trainingLocation(sessionId) != inGym) {
            db.removeTrainingVisit(sessionId)
            db.setTrainingLocation(sessionId, inGym)
            db.finishTrainingVisit(sessionId, start)
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); notifyChanged() }
}
