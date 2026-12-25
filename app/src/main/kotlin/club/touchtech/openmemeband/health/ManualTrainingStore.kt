package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymAppointment
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymProgram
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.TrainingInterval
import club.touchtech.openmemeband.training.applyAction
import club.touchtech.openmemeband.training.cleanGymAliases
import club.touchtech.openmemeband.training.uniqueWorkoutDays
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** Called by HealthStore on fresh creation and schema 6 upgrade.
 * The existing database backup includes manual training. Band workouts are untouched.
 */
internal fun createManualTrainingTables(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS manual_training_records (id TEXT PRIMARY KEY, started_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
    db.execSQL("CREATE INDEX IF NOT EXISTS manual_training_start ON manual_training_records(started_at)")
}

internal fun createTrainingLibraryTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS manual_training_library (id TEXT PRIMARY KEY, kind TEXT NOT NULL, payload TEXT NOT NULL)")
}

private const val LIBRARY = "manual_training_library"
private const val DRAFT_ID = "draft"
private const val TABLE = "manual_training_records"

internal class ManualTrainingStore(private val health: HealthStore) {
    fun load(): GymState {
        val db = health.readableDatabase
        val saved = readDraft(db)
        val draft = if (saved?.pausedAt != null) apply(GymAction.ResumeLegacyPause, System.currentTimeMillis()).draft else saved
        val history = db.query(TABLE, arrayOf("payload"), "id != ?", arrayOf(DRAFT_ID), null, null, "updated_at DESC").use { cursor ->
            buildList { while (cursor.moveToNext()) add(readSession(JSONObject(cursor.getString(0)))) }
        }
        return db.libraryState().copy(draft = draft, history = history)
    }

    /** Reads the current draft inside the write transaction (not stale UI state).
     * On finish, insert the completed session and delete the draft in the same commit.
     * Returned history may be partial; removal explicitly loads the full authoritative history.
     */
    fun apply(action: GymAction, now: Long, inGym: Boolean? = null): GymState {
        val db = health.writableDatabase
        val result: GymState
        var changed = false
        db.beginTransaction()
        try {
            val history = if ((action is GymAction.AddSingles && action.initialRounds != null) || (action is GymAction.AddBlock && action.initialRounds != null) || action is GymAction.SaveExercise || action is GymAction.NormalizeExercise || action is GymAction.NormalizeExercises || action is GymAction.QuickAdd || action is GymAction.AddToBlock || action is GymAction.SaveSession || action is GymAction.RemoveSession || action is GymAction.RepeatSession || action is GymAction.StartAppointment || action is GymAction.RemoveAppointment || action is GymAction.MoveAppointment) {
                db.query(TABLE, arrayOf("payload"), "id != ?", arrayOf(DRAFT_ID), null, null, null).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(readSession(JSONObject(cursor.getString(0)))) }
                }
            } else emptyList()
            val current = db.libraryState().copy(draft = readDraft(db), history = history)
            result = current.applyAction(action, now)
            if (result != current) {
                val draft = result.draft
                if (current.draft == null && draft != null && inGym != null) db.setTrainingLocation(draft.id, inGym)
                if (action == GymAction.Discard && current.draft != null && draft == null) db.removeTrainingVisit(current.draft.id)
                if (draft != current.draft) {
                    if (draft == null) db.delete(TABLE, "id = ?", arrayOf(DRAFT_ID))
                    else db.put(DRAFT_ID, draft.startMillis, now, draft.json())
                }
                if (action is GymAction.RemoveSession && current.history.any { it.id == action.id } && result.history.none { it.id == action.id }) {
                    check(db.delete(TABLE, "id = ?", arrayOf("session:${action.id}")) == 1)
                    db.removeTrainingVisit(action.id)
                }
                result.history.filterNot { session -> current.history.any { it == session } }.forEach { session ->
                    db.put("session:${session.id}", session.startMillis, session.endMillis, session.json())
                    if (action == GymAction.Finish) db.finishTrainingVisit(session.id,
                        java.time.Instant.ofEpochMilli(session.startMillis).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
                }
                if (result.programs != current.programs || result.appointments != current.appointments) db.writeLibrary(result)
                if (result.exerciseAliases != current.exerciseAliases) db.writeAliases(result.exerciseAliases)
                result.customExercises.filter { item -> current.customExercises.none { it == item } }.forEach { db.writeTrainingExercise(it, now) }
                changed = true
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (changed) health.notifyChanged()
        return result
    }

    private fun SQLiteDatabase.libraryState(): GymState {
        val programs = mutableListOf<GymProgram>()
        val appointments = mutableListOf<GymAppointment>()
        val exercises = trainingExercises()
        val aliases = mutableMapOf<String, List<String>>()
        query(LIBRARY, arrayOf("kind", "payload"), null, null, null, null, null).use { c ->
            while (c.moveToNext()) {
                val json = JSONObject(c.getString(1))
                when (c.getString(0)) {
                    "alias" -> {
                        val names = json.getJSONArray("names")
                        aliases[json.getString("exercise")] = cleanGymAliases((0 until names.length()).map(names::getString))
                    }
                    "program" -> programs.add(readProgram(json))
                    "appointment" -> appointments.add(GymAppointment(json.getString("id"), LocalDate.parse(json.getString("date")),
                        readProgram(json.getJSONObject("program"))))
                }
            }
        }
        return GymState(programs = programs, appointments = appointments, customExercises = exercises, exerciseAliases = aliases)
    }

    private fun SQLiteDatabase.writeLibrary(state: GymState) {
        delete(LIBRARY, "kind IN (?, ?)", arrayOf("program", "appointment"))
        fun put(kind: String, id: String, payload: JSONObject) {
            check(insertOrThrow(LIBRARY, null, ContentValues().apply {
                put("id", "$kind:$id"); put("kind", kind); put("payload", payload.toString())
            }) != -1L)
        }
        state.programs.forEach { put("program", it.id, it.json()) }
        state.appointments.forEach {
            put("appointment", it.id, JSONObject().put("id", it.id).put("date", it.date.toString()).put("program", it.program.json()))
        }
    }

    private fun SQLiteDatabase.writeAliases(aliases: Map<String, List<String>>) {
        delete(LIBRARY, "kind = ?", arrayOf("alias"))
        aliases.forEach { (id, names) ->
            check(insertOrThrow(LIBRARY, null, ContentValues().apply {
                put("id", "alias:$id")
                put("kind", "alias")
                put("payload", JSONObject().put("exercise", id).put("names", JSONArray(names)).toString())
            }) != -1L)
        }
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
