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
