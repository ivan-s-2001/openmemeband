package club.touchtech.openmemeband.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Xml
import android.widget.Toast
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.diagnostics.LogBook
import club.touchtech.openmemeband.health.HealthStore
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.json.JSONTokener
import org.xmlpull.v1.XmlPullParser

/**
 * Backs up the app's own data to one zip file, and restores it into this or another install (for
 * example from a test build into the release app). A backup holds the health database, QR codes,
 * cycle data, watch-face previews and the app's settings.
 *
 * Left out on purpose: the band and its auth key (sealed by this phone's Keystore, so unreadable
 * anywhere else; set the band up again after restoring), update settings, and logs.
 *
 * Restoring replaces the data in two steps: [stageRestore] checks the file and unpacks it to a
 * staging folder; once the user confirms, [confirmAndRestart] marks it ready and restarts the app,
 * and [applyPending] moves it into place before anything opens the database or reads settings.
 * An unconfirmed staging folder is thrown away at the next start.
 */
object AppBackup {
    private const val FORMAT = 1
    private const val MANIFEST = "openmemeband-backup.json"

    /** Paths under the app's data folder that a backup covers; entries ending in "/" are folders. */
    private val PATHS = listOf(
        "databases/health.db",
        "databases/health.db-wal",
        "files/datastore/features.preferences_pb",
        "files/qr_codes.json",
        "files/cycle.json",
        "files/face-previews/",
        "shared_prefs/activity_sync.xml",
        "shared_prefs/band_card.xml",
        "shared_prefs/band_support.xml",
        "shared_prefs/calendar_feed.xml",
        "shared_prefs/health_connect.xml",
        "shared_prefs/phone_gps.xml",
        "shared_prefs/star_nudge.xml",
    )

    /** What's in a backup, from its manifest. */
    data class Summary(val createdAt: Long, val versionName: String, val files: Int)

    sealed interface RestoreResult {
        data class Staged(val summary: Summary) : RestoreResult

        /** Not a backup from this app, or damaged. */
        data object NotABackup : RestoreResult

        /** Made by a newer version whose database this one can't read; update the app first. */
        data object TooNew : RestoreResult
    }

    /** Writes a backup to [uri]. Returns how many files it holds. */
    fun backup(context: Context, uri: Uri): Int {
        val base = context.dataDir
        val tmp = File(context.cacheDir, "backup").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            // A consistent copy of the database (and its write-ahead log) while nothing writes to it.
            HealthStore.get(context).snapshotTo(File(tmp, "databases"))
            val files = PATHS.filterNot { it.startsWith("databases/") }.flatMap { expand(base, it) } +
                listOf("databases/health.db", "databases/health.db-wal").filter { File(tmp, it).isFile }
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("can't write")
            ZipOutputStream(out.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest(files.size).toString(2).toByteArray())
                zip.closeEntry()
                for (path in files) {
                    val source = if (path.startsWith("databases/")) File(tmp, path) else File(base, path)
                    zip.putNextEntry(ZipEntry(path))
                    source.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            LogBook.i("Backup written: ${files.size} files")
            return files.size
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Checks the backup at [uri] and unpacks it to the staging folder; nothing changes until [confirmAndRestart]. */
    @Synchronized
    fun stageRestore(context: Context, uri: Uri): RestoreResult {
        val staging = staging(context)
        val transaction = transaction(context)
        // Never discard an interrupted confirmed transaction.
        if (File(staging, ".phase").isFile) return RestoreResult.NotABackup
        transaction.discard()
        check(staging.mkdirs())
        val fresh = File(staging, "new")
        check(fresh.mkdir())
        var accepted = false
        try {
            val archive = File(staging, "archive.zip")
            val input = context.contentResolver.openInputStream(uri) ?: return RestoreResult.NotABackup
            input.use { RestoreArchive.copy(it, archive, RestoreArchive.MAX_ARCHIVE) }
            val count = RestoreArchive.extract(archive, fresh, MANIFEST, ::covered)
            check(archive.delete())
            val manifestFile = File(fresh, MANIFEST)
            val m = JSONObject(manifestFile.readText())
            require(m.optString("app") == "OpenMemeBand" && m.optInt("format") == FORMAT && count > 0)
            require(m.optString("edition", "full") == if (BuildConfig.NUTRITION_ONLY) "nutrition" else "full")
            require(m.optInt("files", -1) == count)
            val version = m.optInt("databaseVersion", -1)
            if (version > HealthStore.SCHEMA_VERSION) return RestoreResult.TooNew
            require(version >= 1)
            val db = File(fresh, "databases/health.db")
            HealthStore.validateBackup(context, db, version)
            validateSettings(fresh)
            check(manifestFile.delete())
            RestoreArchive.seal(fresh, File(staging, ".verified"))
            accepted = true
            return RestoreResult.Staged(Summary(m.optLong("createdAt"), m.optString("versionName"), count))
        } catch (e: Exception) {
            LogBook.w("Restore: validation failed", e)
            return RestoreResult.NotABackup
        } finally {
            if (!accepted) runCatching { transaction.discard() }
        }
    }

    private fun validateSettings(fresh: File) {
        for (path in PATHS.filter { it.endsWith(".json") || it.endsWith(".xml") || it.endsWith(".preferences_pb") }) {
            val file = File(fresh, path)
            if (!file.isFile) continue
            require(file.length() <= 32L * 1024 * 1024)
            when {
                path.endsWith(".preferences_pb") -> {
                    // Use the real DataStore parser on the extracted copy, not the live settings.
                    val job = SupervisorJob()
                    runBlocking {
                        try {
                            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO), produceFile = { file })
                            withTimeout(15_000) { store.data.first() }
                        } finally { job.cancelAndJoin() }
                    }
                }
                path.endsWith(".json") -> JSONTokener(file.readText()).let { tokener ->
                    val parsed = tokener.nextValue()
                    require(parsed is JSONObject || parsed is org.json.JSONArray)
                    require(tokener.nextClean() == 0.toChar())
                }
                path.endsWith(".xml") -> {
                    val parser = Xml.newPullParser()
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
                    file.inputStream().use { stream ->
                        parser.setInput(stream, "UTF-8")
                        var event = parser.eventType
                        var root = false
                        while (event != XmlPullParser.END_DOCUMENT) {
                            if (event == XmlPullParser.START_TAG && parser.depth == 1) {
                                require(!root && parser.name == "map")
                                root = true
                            }
                            event = parser.nextToken()
                            require(event != XmlPullParser.DOCDECL)
                        }
                        require(root)
                    }
                }
            }
        }
    }

    /** Startup runs before consumers open SQLite or settings. Interrupted applications roll back. */
    @Synchronized
    fun applyPending(context: Context) {
        val transaction = transaction(context)
        val staging = staging(context)
        if (!File(staging, ".phase").exists()) {
            transaction.discard()
            return
        }
        // Pairing is deliberately reset only AFTER a committed replacement: older stock/receipts
        // must never become authoritative in the current group, while failed restores keep pairing.
        val outcome = transaction.apply(validateFresh = { RestoreArchive.verify(File(staging, "new"), File(staging, ".verified")) }) {
            check(context.getSharedPreferences("local_family", Context.MODE_PRIVATE).edit().clear().commit())
        }
        if (outcome == RestoreTransaction.Outcome.ROLLED_BACK) {
            LogBook.w("Restore rolled back; previous data preserved")
            Toast.makeText(context, R.string.restore_rolled_back, Toast.LENGTH_LONG).show()
        }
    }

    @Synchronized
    fun cancelStaged(context: Context) {
        if (!File(staging(context), ".phase").exists()) transaction(context).discard()
    }

    @Synchronized
    fun confirmAndRestart(context: Context) {
        val staging = staging(context)
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        if (!File(staging, ".verified").isFile || File(staging, ".phase").exists()) return
        transaction(context).ready()
        context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    private fun staging(context: Context) = File(context.noBackupFilesDir, "restore")

    private fun transaction(context: Context) = RestoreTransaction(context.dataDir, staging(context),
        PATHS.map { it.trimEnd('/') } + listOf("databases/health.db-shm", "databases/health.db-journal"))

    private fun covered(path: String): Boolean {
        if (".." in path || path.startsWith("/") || "\\" in path) return false
        return PATHS.any { if (it.endsWith("/")) path.startsWith(it) && path.length > it.length else path == it }
    }

    /** The files a covered path stands for: itself if it exists, or a folder's files. */
    private fun expand(base: File, path: String): List<String> {
        val file = File(base, path.trimEnd('/'))
        return when {
            path.endsWith("/") -> file.walkTopDown().filter { it.isFile }.map { it.relativeTo(base).invariantSeparatorsPath }.toList()
            file.isFile -> listOf(path)
            else -> emptyList()
        }
    }

    private fun manifest(files: Int) = JSONObject()
        .put("app", "OpenMemeBand")
        .apply { if (BuildConfig.NUTRITION_ONLY) put("edition", "nutrition") }
        .put("format", FORMAT)
        .put("versionName", BuildConfig.VERSION_NAME)
        .put("versionCode", BuildConfig.VERSION_CODE)
        .put("databaseVersion", HealthStore.SCHEMA_VERSION)
        .put("createdAt", System.currentTimeMillis())
        .put("files", files)
}
