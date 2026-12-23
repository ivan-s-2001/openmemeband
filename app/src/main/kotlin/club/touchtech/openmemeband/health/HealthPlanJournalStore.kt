package club.touchtech.openmemeband.health

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.HealthPlanJournal
import club.touchtech.openmemeband.features.decodeJournalProfile
import club.touchtech.openmemeband.features.encodeJournalProfile
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import java.time.LocalDate

internal fun createHealthPlanJournalTable(db: SQLiteDatabase) {
    db.execSQL("""CREATE TABLE IF NOT EXISTS health_plan_journal (
        singleton INTEGER PRIMARY KEY CHECK(singleton = 1),
        operation_id TEXT NOT NULL, expected_profile TEXT,
        expected_goals TEXT NOT NULL, desired_profile TEXT NOT NULL, desired_goals TEXT NOT NULL, conflicted INTEGER NOT NULL DEFAULT 0)""")
}

internal fun HealthStore.pendingHealthPlan(): HealthPlanJournal? =
    readableDatabase.rawQuery("SELECT operation_id,expected_profile,expected_goals,desired_profile,desired_goals,conflicted FROM health_plan_journal WHERE singleton=1", null)
        .use { c ->
            if (!c.moveToFirst()) null else {
                fun profile(index: Int) = decodeJournalProfile(c.getString(index)).also { require(encodeJournalProfile(it) == c.getString(index)) }
                fun goals(index: Int) = HealthLifestyleGoals.decode(c.getString(index)).also { require(HealthLifestyleGoals.encode(it) == c.getString(index)) }
                val expected = if (c.isNull(1)) null else profile(1)
                val desired = profile(3)
                require(desired.heightCm in 100..250 && desired.sex in 1..2)
                if (expected == null) require(desired.weightKg.isFinite() && desired.weightKg in 20f..300f)
                HealthPlanJournal(c.getString(0), expected, goals(2), desired, goals(4), c.getInt(5) != 0)
            }
        }

/** One durable commit. Either all three records exist (optional weight, current nutrition,
 * journal), or none do. Later recovery applies only the pending DataStore fields. */
internal fun HealthStore.commitHealthPlan(journal: HealthPlanJournal, replacePendingId: String?, weight: BodyMeasurement?,
    nutrition: NutritionSettings, effective: NutritionTargets, today: LocalDate) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val existing = db.rawQuery("SELECT operation_id FROM health_plan_journal WHERE singleton=1", null)
            .use { if (it.moveToFirst()) it.getString(0) else null }
        check(existing == replacePendingId) { "A different profile save is pending" }
        check(today == LocalDate.now()) { "The date changed before saving the profile" }
        if (weight != null) {
            require(weight.source == MeasurementSource.MANUAL)
            db.insertOrThrow("body_measurements", null, ContentValues().apply {
                put("ts", weight.timestamp); put("weight", weight.weightKg)
                put("source", MeasurementSource.MANUAL.name); put("source_id", "health-plan:" + journal.id)
            })
        }
        db.writeNutritionSettings(nutrition, effective, today)
        db.insertWithOnConflict("health_plan_journal", null, ContentValues().apply {
            put("singleton", 1); put("operation_id", journal.id)
            put("expected_profile", journal.expectedProfile?.let(::encodeJournalProfile))
            put("expected_goals", HealthLifestyleGoals.encode(journal.expectedGoals))
            put("desired_profile", encodeJournalProfile(journal.desiredProfile))
            put("desired_goals", HealthLifestyleGoals.encode(journal.desiredGoals)); put("conflicted", 0)
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
        check(today == LocalDate.now()) { "The date changed before committing the profile" }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    if (weight != null) notifyBodyChanged() else notifyChanged()
}

/** Idempotent acknowledgement, never delete a different operation. */
internal fun HealthStore.acknowledgeHealthPlan(id: String) {
    if (writableDatabase.delete("health_plan_journal", "singleton=1 AND operation_id=?", arrayOf(id)) > 0) notifyChanged()
}

/** A later edit must not make a previously rejected intent eligible again (ABA). */
internal fun HealthStore.markHealthPlanConflict(id: String) {
    if (writableDatabase.update("health_plan_journal", ContentValues().apply { put("conflicted", 1) },
            "singleton=1 AND operation_id=?", arrayOf(id)) > 0) notifyChanged()
}
