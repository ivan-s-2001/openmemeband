package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.reminders.needsTrainingReview
import org.json.JSONObject

/** Read completed sessions from this local day only; don't repeatedly remind about old history. */
internal fun HealthStore.hasTrainingReviewDue(fromMillis: Long, toMillis: Long): Boolean {
    val db = readableDatabase
    val definitions = db.trainingExercises().associateBy { it.id }
    return db.query("manual_training_records", arrayOf("payload"),
        "id != ? AND updated_at >= ? AND updated_at < ?",
        arrayOf("draft", fromMillis.toString(), toMillis.toString()), null, null, null).use { cursor ->
        while (cursor.moveToNext()) {
            if (needsTrainingReview(readSession(JSONObject(cursor.getString(0))), definitions, fromMillis, toMillis)) return@use true
        }
        false
    }
}
