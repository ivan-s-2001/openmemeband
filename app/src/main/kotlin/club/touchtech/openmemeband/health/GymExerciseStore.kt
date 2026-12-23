package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.training.GymExercise
import org.json.JSONObject

private const val TABLE = "training_exercises"

/** Independent local definitions; historical sets and plans keep their own snapshots.
 * Legacy rows are migrated without changing the existing IDs or touching session payloads. */
internal fun createTrainingExerciseTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS training_exercises (id TEXT PRIMARY KEY, name TEXT NOT NULL, category TEXT NOT NULL, measure TEXT NOT NULL, muscle TEXT NOT NULL, source TEXT NOT NULL CHECK (source = 'USER'), origin_id TEXT, archived INTEGER NOT NULL DEFAULT 0 CHECK (archived IN (0,1)), created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
    db.execSQL("CREATE INDEX IF NOT EXISTS training_exercise_search ON training_exercises(archived, category, muscle, measure, name)")
    val legacy = db.query("manual_training_library", arrayOf("id", "payload"), "kind = ?", arrayOf("exercise"), null, null, null).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.getString(0) to readExercise(JSONObject(cursor.getString(1)))) }
    }
    legacy.forEach { (rowId, exercise) ->
        val exists = db.query(TABLE, arrayOf("id"), "id = ?", arrayOf(exercise.id), null, null, null).use { it.moveToFirst() }
        if (!exists) db.writeTrainingExercise(exercise, System.currentTimeMillis())
        db.delete("manual_training_library", "id = ? AND kind = ?", arrayOf(rowId, "exercise"))
    }
}

internal fun SQLiteDatabase.trainingExercises(): List<GymExercise> =
    query(TABLE, arrayOf("payload"), null, null, null, null, "created_at, id").use { cursor ->
        buildList { while (cursor.moveToNext()) add(readExercise(JSONObject(cursor.getString(0)))) }
    }

internal fun SQLiteDatabase.writeTrainingExercise(exercise: GymExercise, now: Long) {
    val existingCreatedAt = query(TABLE, arrayOf("created_at"), "id = ?", arrayOf(exercise.id), null, null, null).use {
        if (it.moveToFirst()) it.getLong(0) else now
    }
    val values = ContentValues().apply {
        put("id", exercise.id)
        put("name", checkNotNull(exercise.customName))
        put("category", exercise.category.name)
        put("measure", exercise.measure.name)
        put("muscle", exercise.muscle.name)
        put("source", exercise.source.name)
        put("origin_id", exercise.originId)
        put("archived", if (exercise.archived) 1 else 0)
        put("created_at", existingCreatedAt)
        put("updated_at", now)
        put("payload", exercise.json().toString())
    }
    check(insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
}
