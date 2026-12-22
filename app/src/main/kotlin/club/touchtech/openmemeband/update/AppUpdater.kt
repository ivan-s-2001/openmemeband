package club.touchtech.openmemeband.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.diagnostics.LogBook
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Legacy Nightly installations now follow stable releases from the same fork. */
enum class UpdateChannel { STABLE, NIGHTLY }

enum class UpdateError { CHECK_FAILED, DOWNLOAD_FAILED, BAD_FILE, INSTALL_FAILED }

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Long) : UpdateState

    /** The channel has no release yet. */
    data object NoRelease : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState

    /** [progress] is 0..1, or null while the size is unknown. */
    data class Downloading(val info: UpdateInfo, val progress: Float?) : UpdateState

    /** Downloaded and checked; waiting for (or back from) the system's install prompt. */
    data class Ready(val info: UpdateInfo) : UpdateState
    data class Installing(val info: UpdateInfo) : UpdateState
    data class Failed(val error: UpdateError, val info: UpdateInfo?) : UpdateState
}

/** The build an [UpdateState] is about, if any. */
val UpdateState.info: UpdateInfo?
    get() = when (this) {
        is UpdateState.Available -> info
        is UpdateState.Downloading -> info
        is UpdateState.Ready -> info
        is UpdateState.Installing -> info
        is UpdateState.Failed -> info
        else -> null
    }

/**
 * Updates the app from its channel's GitHub release: reads the release's update.json, downloads
 * the APK, checks its SHA-256, package, version and signing certificate, then hands it to the
 * system installer, which asks the user. Only GitHub is contacted, and only to fetch those files.
 */
class AppUpdater(private val context: Context) {
    /** The channel this build was published on, set by CI. Local, pull-request and store builds have none. */
    val builtFor: UpdateChannel? = channelOf(BuildConfig.UPDATE_CHANNEL)

    /** False for builds without a channel; the UI then hides everything about updates. */
    private val expectedPackage = if (BuildConfig.NUTRITION_ONLY) UpdatePolicy.NUTRITION_PACKAGE else UpdatePolicy.PACKAGE
    val enabled = builtFor != null && !BuildConfig.DEBUG && BuildConfig.APPLICATION_ID == expectedPackage

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private val _channel = MutableStateFlow(UpdateChannel.STABLE)

    /** All published fork installations follow the single stable channel. */
    val channel: StateFlow<UpdateChannel> = _channel.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.cacheDir, "updates")
    private var job: Job? = null

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _autoCheck = MutableStateFlow(prefs.getBoolean(K_AUTO, true))
    val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    private val dismissed = MutableStateFlow(prefs.getLong(K_DISMISSED, 0L))

    /** The version whose Today card was closed; Settings still offers it. */
    val dismissedVersion: StateFlow<Long> = dismissed.asStateFlow()

    /** The system's install prompt, for the UI to open; see [confirmShown]. */
    private val _confirm = MutableStateFlow<Intent?>(null)
    val confirm: StateFlow<Intent?> = _confirm.asStateFlow()

    init {
        if (enabled) scope.launch { restoreDownload() }
    }

    fun setAutoCheck(on: Boolean) {
        prefs.edit().putBoolean(K_AUTO, on).apply()
        _autoCheck.value = on
        if (on) checkIfDue()
    }

    fun dismiss(versionCode: Long) {
        prefs.edit().putLong(K_DISMISSED, versionCode).apply()
        dismissed.value = versionCode
    }

    /** Checks when automatic checks are on and the last one was long enough ago. */
    fun checkIfDue() {
        if (!enabled || !_autoCheck.value) return
        val elapsed = System.currentTimeMillis() - prefs.getLong(K_LAST_CHECK, 0L)
        if (elapsed in 0 until CHECK_EVERY_MS) return
        check()
    }

    fun check() {
        if (!enabled || job?.isActive == true) return
        val before = _state.value
        if (before is UpdateState.Ready || before is UpdateState.Installing) return
        job = scope.launch {
            _state.value = UpdateState.Checking
            // Throttle even failed automatic checks while retaining the manual Check action.
            prefs.edit().putLong(K_LAST_CHECK, System.currentTimeMillis()).apply()
            val result = runCatching { fetchLatest() }
            _state.value = result.fold(
                onSuccess = { info ->
                    when {
                        info == null -> UpdateState.NoRelease
                        UpdatePolicy.newer(info, BuildConfig.VERSION_CODE.toLong()) -> UpdateState.Available(info)
                        else -> UpdateState.UpToDate(System.currentTimeMillis())
                    }
                },
                onFailure = {
                    LogBook.w("Update check failed", it)
                    UpdateState.Failed(UpdateError.CHECK_FAILED, null)
                },
            )
            (_state.value as? UpdateState.Available)?.let { LogBook.i("Update available: ${it.info.versionCode} (installed ${BuildConfig.VERSION_CODE})") }
        }
    }

    /** Downloads (unless already done) and installs the available build. Needs the install permission. */
    fun downloadAndInstall() {
        val info = _state.value.info ?: return
        if (!enabled || !UpdatePolicy.newer(info, BuildConfig.VERSION_CODE.toLong()) || job?.isActive == true) return
        job = scope.launch {
            val apk = apkFile(info)
            if (!apk.isFile) {
                _state.value = UpdateState.Downloading(info, null)
                val ok = runCatching { download(info) }.onFailure { LogBook.w("Update download failed", it) }
                if (ok.isFailure) {
                    val error = if (ok.exceptionOrNull() is BadFile) UpdateError.BAD_FILE else UpdateError.DOWNLOAD_FAILED
                    _state.value = UpdateState.Failed(error, info)
                    return@launch
                }
            } else {
                // A cached APK must pass the same checks as a newly downloaded one.
                if (runCatching { verifyDownloaded(apk, info) }.isFailure) {
                    dir.listFiles()?.forEach { it.delete() }
                    _state.value = UpdateState.Failed(UpdateError.BAD_FILE, info)
                    return@launch
                }
            }
            _state.value = UpdateState.Ready(info)
            runCatching { install(apk, info) }.onFailure {
                LogBook.w("Update install failed", it)
                _state.value = UpdateState.Failed(UpdateError.INSTALL_FAILED, info)
            }
        }
    }

    fun confirmShown() {
        _confirm.value = null
    }

    /** From [InstallResultReceiver]. On success the app is replaced, so that case never arrives. */
    internal fun onInstallStatus(status: Int, confirmIntent: Intent?) {
        val info = _state.value.info
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> _confirm.value = confirmIntent
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = info?.let { UpdateState.Ready(it) } ?: UpdateState.Idle
            else -> {
                LogBook.w("Update install failed: status $status")
                _state.value = UpdateState.Failed(UpdateError.INSTALL_FAILED, info)
            }
        }
    }

    // ------------------------------------------------------------------ Network

    /** The fork's newest stable build, or null until one has been published. */
    private fun fetchLatest(): UpdateInfo? {
        if (expectedPackage != UpdatePolicy.NUTRITION_PACKAGE) return fetchManifest(UpdatePolicy.manifestUrl(expectedPackage))
        // The source repository is the build authority. The separate nutrition release feed
        // normally contains that identical APK, but its scheduled mirror can briefly lag.
        val upstreamResult = runCatching { fetchManifest(UpdatePolicy.NUTRITION_MANIFEST_URL) }
        val upstream = upstreamResult.getOrNull()
        if (upstream != null && !UpdatePolicy.newer(upstream, BuildConfig.VERSION_CODE.toLong())) return upstream
        val mirrorResult = runCatching { fetchManifest(UpdatePolicy.NUTRITION_MIRROR_MANIFEST_URL) }
        val mirror = mirrorResult.getOrNull()
        if (upstream != null) return UpdatePolicy.preferNutritionMirror(upstream, mirror)
        if (mirror != null) return mirror
        return upstreamResult.getOrThrow() ?: mirrorResult.getOrThrow()
    }

    private fun fetchManifest(url: String): UpdateInfo? {
        val text = try {
            get(url).use { conn ->
                if (conn.contentLengthLong > UpdatePolicy.MAX_MANIFEST_BYTES) throw BadFile("manifest size")
                conn.inputStream.use(UpdatePolicy::readManifest)
            }
        } catch (_: FileNotFoundException) {
            return null
        }
        return parse(text, expectedPackage)
    }

    private fun download(info: UpdateInfo) {
        UpdatePolicy.validate(info, expectedPackage)
        dir.listFiles()?.forEach { it.delete() }
        dir.mkdirs()
        val part = File(dir, "download.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        try {
            get(info.url).use { conn ->
                val advertised = conn.contentLengthLong
                if (advertised > 0 && advertised != info.size) throw BadFile("size")
                conn.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var shown = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > info.size || done > UpdatePolicy.MAX_APK_BYTES) throw BadFile("too large")
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            val percent = (done * 100 / info.size).toInt()
                            if (percent != shown) {
                                shown = percent
                                _state.value = UpdateState.Downloading(info, (done.toFloat() / info.size).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!UpdatePolicy.hashMatches(done, hash, info)) throw BadFile("size or hash")
            verifyArchive(part, info)
            val apk = apkFile(info)
            if (!part.renameTo(apk)) throw BadFile("cache")
            try {
                File(dir, "update.json").writeText(info.toJson())
            } catch (e: Exception) {
                apk.delete()
                throw e
            }
        } finally {
            part.delete()
        }
    }

    private fun get(url: String): HttpURLConnection {
        var current = URL(url)
        repeat(6) {
            if (!UpdatePolicy.trustedRedirect(current.toString())) throw BadFile("redirect")
            val conn = current.openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("User-Agent", "OpenMemeBand")
            val code = conn.responseCode
            if (code == 200) return conn
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (code == 404) throw FileNotFoundException()
            if (code !in listOf(301, 302, 303, 307, 308) || location.isNullOrBlank()) error("HTTP $code")
            current = URL(current, location)
        }
        error("Too many redirects")
    }

    private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T = try {
        block(this)
    } finally {
        disconnect()
    }

    // ------------------------------------------------------------------ Checks

    private fun verifyDownloaded(file: File, info: UpdateInfo) {
        UpdatePolicy.validate(info, expectedPackage)
        if (file.length() != info.size) throw BadFile("size")
        val hash = file.inputStream().use(UpdatePolicy::sha256)
        if (!UpdatePolicy.hashMatches(file.length(), hash, info)) throw BadFile("hash")
        verifyArchive(file, info)
    }

    /** The file must be this app, the advertised version, and signed with the installed app's key. */
    @Suppress("DEPRECATION") // the PackageInfoFlags overloads are API 33+
    private fun verifyArchive(file: File, info: UpdateInfo) {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: throw BadFile("unreadable")
        if (archive.packageName != context.packageName || archive.packageName != info.packageName) throw BadFile("package")
        if (archive.longVersionCode != info.versionCode || archive.versionName != info.versionName ||
            !UpdatePolicy.newer(info, BuildConfig.VERSION_CODE.toLong())) throw BadFile("version")
        val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val theirs = archive.signingInfo?.apkContentsSigners?.fingerprints()
        val ours = installed.signingInfo?.apkContentsSigners?.fingerprints()
        // Android refuses a differently signed update anyway; this just says so before the prompt.
        val expected = setOf(info.certificateSha256.lowercase())
        if (theirs == null || ours == null || theirs != ours || theirs != expected) throw BadFile("signature")
    }

    private fun Array<Signature>.fingerprints(): Set<String> = mapTo(mutableSetOf()) { sig ->
        MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------------ Install

    private fun install(apk: File, info: UpdateInfo) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
            // Mutable so the installer can add the status and the confirm intent; explicit, so that's safe.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, id, intent, flags)
            _state.value = UpdateState.Installing(info)
            session.commit(pending.intentSender)
        }
    }

    // ------------------------------------------------------------------ Cache

    private fun apkFile(info: UpdateInfo) = File(dir, "update-${info.versionCode}.apk")

    /** A build downloaded before the app was closed (e.g. while granting the permission) is offered again. */
    private fun restoreDownload() {
        val info = runCatching { parse(File(dir, "update.json").inputStream().use(UpdatePolicy::readManifest), expectedPackage) }.getOrNull()
        if (info == null || !UpdatePolicy.newer(info, BuildConfig.VERSION_CODE.toLong()) ||
            !apkFile(info).isFile || runCatching { verifyDownloaded(apkFile(info), info) }.isFailure) {
            dir.listFiles()?.forEach { it.delete() }
            return
        }
        if (_state.value == UpdateState.Idle) _state.value = UpdateState.Ready(info)
    }

    private class BadFile(what: String) : Exception(what)

    companion object {
        const val REPO = UpdatePolicy.REPO
        private const val CHECK_EVERY_MS = 15 * 60 * 1000L
        private const val K_AUTO = "auto_check"
        private const val K_LAST_CHECK = "last_check"
        private const val K_DISMISSED = "dismissed_version"

        private fun channelOf(name: String?) = when (name) {
            "stable" -> UpdateChannel.STABLE
            "nightly" -> UpdateChannel.NIGHTLY
            else -> null
        }

        internal fun parse(text: String, expectedPackage: String = UpdatePolicy.PACKAGE): UpdateInfo {
            val j = JSONObject(text)
            require(j.getString("channel") == "stable") { "unexpected update channel" }
            fun exactLong(key: String): Long {
                val value = j.get(key)
                require(value is Number && value.toDouble().isFinite() && value.toDouble() == value.toLong().toDouble()) { "bad numeric field" }
                return value.toLong()
            }
            val info = UpdateInfo(
                versionCode = exactLong("versionCode"),
                versionName = j.getString("versionName"),
                url = j.getString("url"),
                sha256 = j.getString("sha256"),
                size = exactLong("size"),
                packageName = j.getString("packageName"),
                certificateSha256 = j.getString("certificateSha256"),
                changelog = j.optString("changelog", "").trim().ifEmpty { null },
            )
            return UpdatePolicy.validate(info, expectedPackage)
        }

        private fun UpdateInfo.toJson() = JSONObject()
            .put("versionCode", versionCode)
            .put("versionName", versionName)
            .put("url", url)
            .put("sha256", sha256)
            .put("size", size)
            .put("packageName", packageName)
            .put("certificateSha256", certificateSha256)
            .put("channel", "stable")
            .apply { if (changelog != null) put("changelog", changelog) }
            .toString()
    }
}
