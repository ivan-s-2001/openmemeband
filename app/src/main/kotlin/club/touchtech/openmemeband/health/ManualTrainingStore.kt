package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.TrainingInterval
import club.touchtech.openmemeband.training.applyAction
import club.touchtech.openmemeband.training.uniqueWorkoutDays
import org.json.JSONArray
import org.json.JSONObject

/** Called by HealthStore on fresh creation and schema 6 upgrade.
 * The existing database backup includes manual training. Band workouts are untouched.
 */
internal fun createManualTrainingTables(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS manual_training_records (id TEXT PRIMARY KEY, started_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
    db.execSQL("CREATE INDEX IF NOT EXISTS manual_training_start ON manual_training_records(started_at)")
}

private const val DRAFT_ID = "draft"
private const val TABLE = "manual_training_records"
private const val SCHEMA = 1

internal class ManualTrainingStore(private val health: HealthStore) {
    fun load(): GymState {
        val db = health.readableDatabase
        val draft = readDraft(db)
        val history = db.query(TABLE, arrayOf("payload"), "id != ?", arrayOf(DRAFT_ID), null, null, "updated_at DESC").use { cursor ->
            buildList { while (cursor.moveToNext()) add(readSession(JSONObject(cursor.getString(0)))) }
        }
        return GymState(draft, history)
    }

    /** Reads the current draft inside the write transaction (not stale UI state).
     * On finish, insert the completed session and delete the draft in the same commit.
     * Returned history is only the newly committed session, if any.
     */
    fun apply(action: GymAction, now: Long): GymState {
        val db = health.writableDatabase
        val result: GymState
        var changed = false
        db.beginTransaction()
        try {
            val current = GymState(readDraft(db))
            result = current.applyAction(action, now)
            if (result != current) {
                val draft = result.draft
                if (draft == null) db.delete(TABLE, "id = ?", arrayOf(DRAFT_ID))
                else db.put(DRAFT_ID, draft.startMillis, now, draft.json())
                result.history.forEach { session -> db.put("session:${session.id}", session.startMillis, session.endMillis, session.json()) }
                changed = true
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (changed) health.notifyChanged()
        return result
    }

    private fun readDraft(db: SQLiteDatabase): GymDraft? =
        db.query(TABLE, arrayOf("payload"), "id = ?", arrayOf(DRAFT_ID), null, null, null).use {
            if (it.moveToFirst()) readDraft(JSONObject(it.getString(0))) else null
        }

    private fun SQLiteDatabase.put(id: String, started: Long, timestamp: Long, payload: JSONObject) {
        val values = ContentValues().apply {
            put("id", id)
            put("started_at", started)
            put("updated_at", timestamp)
            put("payload", payload.toString())
        }
        check(insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }
}

private fun JSONObject.nullableLong(key: String) = if (isNull(key)) null else getLong(key)
private fun JSONObject.nullableInt(key: String) = if (isNull(key)) null else getInt(key)
private fun JSONObject.nullableString(key: String) = if (isNull(key)) null else getString(key)
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun <T> List<T>.asJson(encode: (T) -> Any) = JSONArray().also { a -> forEach { a.put(encode(it)) } }
private fun JSONObject.schema() { require(getInt("version") == SCHEMA) { "Unsupported manual training schema" } }

private fun GymBlock.json() = JSONObject().put("id", id).put("group", group.name).put("exercises", exerciseIds.asJson { it })
private fun readBlock(o: JSONObject): GymBlock {
    val a = o.getJSONArray("exercises")
    return GymBlock(o.getString("id"), GymGroup.valueOf(o.getString("group")), (0 until a.length()).map { a.getString(it) })
}
private fun GymEntry.json() = JSONObject()
    .put("id", id).put("block", slot.blockId).put("round", slot.round).put("exercise", slot.exerciseId)
    .put("at", atMillis).put("reps", value.reps ?: JSONObject.NULL).put("grams", value.grams ?: JSONObject.NULL)
    .put("seconds", value.seconds ?: JSONObject.NULL)
private fun readEntry(o: JSONObject) = GymEntry(o.getString("id"), GymSlot(o.getString("block"), o.getInt("round"), o.getString("exercise")),
    GymValue(o.nullableInt("reps"), o.nullableInt("grams"), o.nullableInt("seconds")), o.getLong("at"))

private fun GymDraft.json() = JSONObject().put("version", SCHEMA).put("id", id).put("start", startMillis)
    .put("blocks", blocks.asJson(GymBlock::json)).put("selected", selectedBlockId ?: JSONObject.NULL)
    .put("entries", entries.asJson(GymEntry::json)).put("paused", pausedAt ?: JSONObject.NULL).put("paused_ms", pausedMillis)
    .put("rest_until", restUntil ?: JSONObject.NULL).put("rest_s", restSeconds).put("cardio_start", cardioStartedAt ?: JSONObject.NULL)
private fun readDraft(o: JSONObject): GymDraft {
    o.schema()
    return GymDraft(o.getString("id"), o.getLong("start"), o.getJSONArray("blocks").objects().map(::readBlock),
        o.nullableString("selected"), o.getJSONArray("entries").objects().map(::readEntry), o.nullableLong("paused"),
        o.getLong("paused_ms"), o.nullableLong("rest_until"), o.getInt("rest_s"), o.nullableLong("cardio_start"))
}
private fun GymSession.json() = JSONObject().put("version", SCHEMA).put("id", id).put("start", startMillis)
    .put("end", endMillis).put("duration", durationSeconds).put("blocks", blocks.asJson(GymBlock::json))
    .put("entries", entries.asJson(GymEntry::json))
private fun readSession(o: JSONObject): GymSession {
    o.schema()
    return GymSession(o.getString("id"), o.getLong("start"), o.getLong("end"), o.getLong("duration"),
        o.getJSONArray("blocks").objects().map(::readBlock), o.getJSONArray("entries").objects().map(::readEntry))
}

internal fun HealthStore.trainingCounts(fromSeconds: Long, toSeconds: Long, zone: java.time.ZoneId, includeDevice: Boolean = true): Map<java.time.LocalDate, Int> {
    val rows = mutableListOf<TrainingInterval>()
    val db = readableDatabase
    if (includeDevice) db.rawQuery("SELECT start, end_ts FROM workouts WHERE start < ? AND end_ts > ?",
        arrayOf(toSeconds.toString(), fromSeconds.toString())).use { cursor ->
        while (cursor.moveToNext()) rows.add(TrainingInterval(cursor.getLong(0) * 1000, cursor.getLong(1) * 1000, true))
    }
    db.rawQuery("SELECT started_at, updated_at FROM manual_training_records WHERE id != ? AND started_at < ? AND updated_at > ?",
        arrayOf(DRAFT_ID, (toSeconds * 1000).toString(), (fromSeconds * 1000).toString())).use { cursor ->
        while (cursor.moveToNext()) rows.add(TrainingInterval(cursor.getLong(0), cursor.getLong(1), false))
    }
    return uniqueWorkoutDays(rows, zone)
}
