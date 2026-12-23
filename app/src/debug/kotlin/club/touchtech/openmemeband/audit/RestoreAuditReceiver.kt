package club.touchtech.openmemeband.audit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import club.touchtech.openmemeband.backup.AppBackup
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.ui.nutrition.OfflinePackagedFoods
import java.io.File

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
                        require(file in setOf("restore-audit.zip", "missing.zip", "corrupt.zip", "schema.zip"))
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
                        "OK search typo ${typo.size} prefix ${partial.size}"
                    }
                    else -> error("Unknown operation")
                }
            }.fold({ it }, { "ERR ${it.javaClass.simpleName}: ${it.message}" })
            File(context.cacheDir, "restore-audit-result.txt").writeText(result)
            pending.finish()
        }.start()
    }
}
