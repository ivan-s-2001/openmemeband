package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.time.Instant

/** Additive schema: these are user records, not re-parsable band-derived data. */
internal fun createBodyMeasurementTables(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS body_measurements (
        id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, weight REAL NOT NULL,
        fat REAL, impedance REAL, source TEXT NOT NULL, source_id TEXT,
        fat_algorithm TEXT, fat_height INTEGER, fat_age INTEGER, fat_sex INTEGER,
        UNIQUE(source, source_id))""")
    db.execSQL("CREATE INDEX IF NOT EXISTS body_ts ON body_measurements(ts DESC, id DESC)")
    db.execSQL("""CREATE TABLE IF NOT EXISTS blood_pressure_measurements (
        id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, systolic INTEGER NOT NULL,
        diastolic INTEGER NOT NULL, pulse INTEGER, user_slot INTEGER, source TEXT NOT NULL,
        source_id TEXT, UNIQUE(source, source_id))""")
    db.execSQL("CREATE INDEX IF NOT EXISTS pressure_ts ON blood_pressure_measurements(ts DESC, id DESC)")
}

data class RecordedBodyMeasurement(val id: Long, val value: BodyMeasurement)
data class RecordedBloodPressure(val id: Long, val value: BloodPressureMeasurement)

fun HealthStore.recordBodyMeasurement(value: BodyMeasurement): Long = insertMeasurement(
    "body_measurements", value.source, value.sourceId, ContentValues().apply {
        put("ts", value.timestamp)
        put("weight", value.weightKg)
        put("fat", value.bodyFatPercent)
        put("impedance", value.impedanceOhms)
        put("fat_algorithm", value.fatEstimate?.algorithm)
        put("fat_height", value.fatEstimate?.heightCm)
        put("fat_age", value.fatEstimate?.ageYears)
        put("fat_sex", value.fatEstimate?.sex)
    },
).also { id ->
    // Scale packets can deliver the impedance later. Never overwrite an earlier
    // observed or user-supplied value, or change a stored estimate's inputs.
    if (value.source == MeasurementSource.BLE && value.sourceId != null) {
        val db = writableDatabase
        if (value.impedanceOhms != null) {
            val filled = db.update("body_measurements", ContentValues().apply { put("impedance", value.impedanceOhms) },
                "id = ? AND impedance IS NULL", arrayOf(id.toString()))
            if (filled > 0) notifyBodyChanged()
        }
        if (value.fatEstimate != null && value.bodyFatPercent != null) {
            val estimate = value.fatEstimate
            val filled = db.update("body_measurements", ContentValues().apply {
                put("fat", value.bodyFatPercent); put("fat_algorithm", estimate.algorithm)
                put("fat_height", estimate.heightCm); put("fat_age", estimate.ageYears); put("fat_sex", estimate.sex)
            }, "id = ? AND fat IS NULL AND impedance = ?", arrayOf(id.toString(), value.impedanceOhms.toString()))
            if (filled > 0) notifyBodyChanged()
        }
    }
}

fun HealthStore.recordBloodPressure(value: BloodPressureMeasurement): Long = insertMeasurement(
    "blood_pressure_measurements", value.source, value.sourceId, ContentValues().apply {
        put("ts", value.timestamp)
        put("systolic", value.systolicMmHg)
        put("diastolic", value.diastolicMmHg)
        put("pulse", value.pulseBpm)
        put("user_slot", value.userSlot)
    },
)

/** A device-provided stable ID deduplicates replayed observations; manual
 * observations have null IDs and remain separate even at the same instant. */
private fun HealthStore.insertMeasurement(table: String, source: MeasurementSource,
    sourceId: String?, values: ContentValues): Long {
    values.put("source", source.name)
    values.put("source_id", sourceId)
    val db = writableDatabase
    val inserted = db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE)
    if (inserted > 0) {
        if (table == "body_measurements") notifyBodyChanged() else notifyChanged()
        return inserted
    }
    checkNotNull(sourceId) { "Measurement was not saved" }
    return db.rawQuery("SELECT id FROM $table WHERE source = ? AND source_id = ?",
        arrayOf(source.name, sourceId)).use { cursor ->
        check(cursor.moveToFirst()) { "Measurement was not saved" }
        cursor.getLong(0)
    }
}

/** Cursor by both timestamp and id preserves entries recorded at the same second across pages. */
fun HealthStore.bodyMeasurements(
    limit: Int = 200,
    beforeExclusive: Long = Long.MAX_VALUE,
    beforeId: Long? = null,
    includeFuture: Boolean = false,
    fromInclusive: Long = 1L,
    withFatOnly: Boolean = false,
): List<RecordedBodyMeasurement> {
    val bound = bodyQueryBound(beforeExclusive, beforeId, Instant.now().epochSecond, includeFuture)
    val where = if (bound.beforeId == null) "ts < ?" else "(ts < ? OR (ts = ? AND id < ?))"
    val count = limit.coerceIn(1, 2000).toString()
    val args = if (bound.beforeId == null) arrayOf(bound.beforeExclusive.toString(), fromInclusive.toString(), count)
    else arrayOf(bound.beforeExclusive.toString(), bound.beforeExclusive.toString(), bound.beforeId.toString(), fromInclusive.toString(), count)
    return readableDatabase.rawQuery("SELECT id, ts, weight, fat, impedance, source, source_id, fat_algorithm, fat_height, fat_age, fat_sex " +
        "FROM body_measurements WHERE ($where) AND ts >= ? " + (if (withFatOnly) "AND fat IS NOT NULL " else "") +
        "ORDER BY ts DESC, id DESC LIMIT ?", args)
        .use { c ->
            buildList {
                while (c.moveToNext()) add(RecordedBodyMeasurement(c.getLong(0),
                    BodyMeasurement(c.getLong(1), c.getDouble(2), c.doubleOrNull(3),
                        c.doubleOrNull(4), MeasurementSource.valueOf(c.getString(5)), c.getString(6),
                        c.getString(7)?.let { FatEstimateInputs(it, c.getInt(8), c.getInt(9), c.getInt(10)) })))
            }
        }
}

/** Actual endpoint dates for a selected metric, used to allocate bounded chart buckets. */
internal fun HealthStore.bodyChartBounds(from: Long, now: Long, withFatOnly: Boolean): Pair<Long, Long>? =
    readableDatabase.rawQuery("SELECT MIN(ts), MAX(ts) FROM body_measurements WHERE ts >= ? AND ts <= ?" +
        (if (withFatOnly) " AND fat IS NOT NULL" else ""), arrayOf(from.toString(), now.toString())).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) to c.getLong(1) else null
    }

fun HealthStore.bloodPressureMeasurements(limit: Int = 200, beforeExclusive: Long = Long.MAX_VALUE): List<RecordedBloodPressure> =
    readableDatabase.rawQuery("SELECT id, ts, systolic, diastolic, pulse, user_slot, source, source_id " +
        "FROM blood_pressure_measurements WHERE ts < ? ORDER BY ts DESC, id DESC LIMIT ?", arrayOf(beforeExclusive.toString(), limit.coerceIn(1, 2000).toString()))
        .use { c ->
            buildList {
                while (c.moveToNext()) add(RecordedBloodPressure(c.getLong(0),
                    BloodPressureMeasurement(c.getLong(1), c.getInt(2), c.getInt(3), c.intOrNull(4),
                        c.intOrNull(5), MeasurementSource.valueOf(c.getString(6)), c.getString(7))))
            }
        }

/** Explicit date correction for an already stored future record. Keep source/provenance unchanged. */
internal fun HealthStore.correctFutureBodyDate(id: Long, timestamp: Long, now: Long = Instant.now().epochSecond) {
    require(timestamp in 1..now)
    val changed = writableDatabase.update("body_measurements", ContentValues().apply { put("ts", timestamp) },
        "id = ? AND ts > ?", arrayOf(id.toString(), now.toString()))
    check(changed == 1) { "Measurement date was not corrected" }
    notifyBodyChanged()
}

fun HealthStore.deleteBodyMeasurement(id: Long) {
    if (writableDatabase.delete("body_measurements", "id = ?", arrayOf(id.toString())) > 0) notifyBodyChanged()
}

fun HealthStore.deleteBloodPressure(id: Long) {
    if (writableDatabase.delete("blood_pressure_measurements", "id = ?", arrayOf(id.toString())) > 0) notifyChanged()
}

private fun Cursor.doubleOrNull(index: Int): Double? = if (isNull(index)) null else getDouble(index)
private fun Cursor.intOrNull(index: Int): Int? = if (isNull(index)) null else getInt(index)
