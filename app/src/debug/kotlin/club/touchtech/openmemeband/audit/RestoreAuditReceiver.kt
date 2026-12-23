package club.touchtech.openmemeband.audit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import club.touchtech.openmemeband.backup.AppBackup
import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.FeatureSettings
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.HealthPlanJournal
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.commitHealthPlan
import club.touchtech.openmemeband.health.pendingHealthPlan
import club.touchtech.openmemeband.health.recordBodyMeasurement
import club.touchtech.openmemeband.health.saveNutritionSettings
import club.touchtech.openmemeband.protocol.features.UserProfile
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.ui.nutrition.OfflinePackagedFoods
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking

/** Only in the isolated audit branch's debug APK. Never merge this receiver into main. */
class RestoreAuditReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            val result = runCatching {
                val store = HealthStore.get(context)
                when (intent.getStringExtra("op")) {
                    "seed" -> {
                        val name = requireNotNull(intent.getStringExtra("name"))
                        require(name in setOf("BEFORE", "AFTER"))
                        val db = store.writableDatabase
                        db.execSQL("DELETE FROM nutrition_foods WHERE name IN ('BEFORE','AFTER')")
                        db.execSQL("INSERT INTO nutrition_foods(name,kcal,protein,fat,carbs) VALUES (?,100,10,5,10)", arrayOf(name))
                        "OK seed $name"
                    }
                    "backup" -> {
                        val count = AppBackup.backup(context, Uri.fromFile(File(context.filesDir, "restore-audit.zip")))
                        "OK backup $count"
                    }
                    "stage" -> {
                        val file = requireNotNull(intent.getStringExtra("file"))
                        require(file in setOf("restore-audit.zip", "missing.zip", "corrupt.zip", "schema.zip", "v22.zip"))
                        "OK stage " + when (AppBackup.stageRestore(context, Uri.fromFile(File(context.filesDir, file)))) {
                            is AppBackup.RestoreResult.Staged -> "staged"
                            AppBackup.RestoreResult.NotABackup -> "rejected"
                            AppBackup.RestoreResult.TooNew -> "too-new"
                        }
                    }
                    "read" -> {
                        val db = store.writableDatabase
                        val name = db.rawQuery("SELECT name FROM nutrition_foods WHERE name IN ('BEFORE','AFTER')", null).use {
                            check(it.moveToFirst())
                            val value = it.getString(0)
                            check(!it.moveToNext()); value
                        }
                        db.rawQuery("PRAGMA integrity_check", null).use { check(it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext()) }
                        "OK read $name version ${db.version}"
                    }
                    "search" -> {
                        val seed = OfflinePackagedFoods(context)
                        val typo = seed.search("сры", "ru")
                        val partial = seed.search("461009", "ru")
                        check(typo.any { it.name.lowercase().contains("сыр") })
                        check(partial.isNotEmpty() && partial.all { it.barcode?.startsWith("461009") == true })
                        val complete = seed.search("4600080299132", "ru").single()
                        check(complete.kcal == 550.0 && complete.sugars == 50.0 && complete.salt == 0.25 && complete.saturatedFat == 20.0)
                        val incomplete = seed.search("46001290", "ru").single()
                        check(incomplete.kcal == null && incomplete.protein == null)
                        "OK search typo ${typo.size} prefix ${partial.size} extras and missing"
                    }
                    "journal_seed" -> runBlocking {
                        val settings = FeatureSettings(context)
                        val baseline = UserProfile(170, 80f, LocalDate.of(1990, 1, 1), 1)
                        settings.update { it.copy(profile = baseline, lifestyleGoals = HealthLifestyleGoals()) }
                        val old = settings.current()
                        val journal = HealthPlanJournal("audit-plan", old.profile, old.lifestyleGoals,
                            baseline.copy(heightCm = 175), old.lifestyleGoals.copy(bodyDirection = BodyGoalDirection.MAINTAIN))
                        val targets = NutritionTargets(kcal = 1800.0)
                        val now = Instant.now().epochSecond
                        store.commitHealthPlan(journal, null, BodyMeasurement(now - 60, 80.0), NutritionSettings(manual = targets), targets, LocalDate.now())
                        // Later independent observations must survive journal recovery.
                        val later = NutritionTargets(kcal = 2100.0)
                        store.saveNutritionSettings(NutritionSettings(manual = later), later)
                        store.recordBodyMeasurement(BodyMeasurement(now - 30, 79.8, sourceId = "audit-late"))
                        settings.update { it.copy(profile = it.profile?.copy(goalSteps = 9999)) }
                        check(store.pendingHealthPlan()?.id == "audit-plan")
                        "OK journal pending"
                    }
                    "journal_read" -> runBlocking {
                        val settings = FeatureSettings(context).current()
                        check(store.pendingHealthPlan() == null)
                        check(settings.profile?.heightCm == 175 && settings.profile?.goalSteps == 9999)
                        check(settings.lifestyleGoals.bodyDirection == BodyGoalDirection.MAINTAIN)
                        val db = store.writableDatabase
                        db.rawQuery("SELECT count(*) FROM body_measurements WHERE source_id IN ('health-plan:audit-plan','audit-late')", null).use {
                            check(it.moveToFirst() && it.getInt(0) == 2)
                        }
                        db.rawQuery("SELECT kcal FROM nutrition_targets WHERE id=1", null).use {
                            check(it.moveToFirst() && it.getDouble(0) == 2100.0)
                        }
                        "OK journal recovered, subsequent weight and nutrition preserved"
                    }
                    else -> error("Unknown operation")
                }
            }.fold({ it }, { "ERR ${it.javaClass.simpleName}: ${it.message}" })
            File(context.cacheDir, "restore-audit-result.txt").writeText(result)
            pending.finish()
        }.start()
    }
}
