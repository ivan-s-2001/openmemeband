package club.touchtech.openmemeband.features

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.data.BandConnection
import club.touchtech.openmemeband.diagnostics.LogBook
import club.touchtech.openmemeband.protocol.features.BandApp
import club.touchtech.openmemeband.protocol.features.BandFilesFormat
import club.touchtech.openmemeband.protocol.features.DataUpload
import club.touchtech.openmemeband.protocol.features.Incoming
import club.touchtech.openmemeband.protocol.features.QuickApps
import club.touchtech.openmemeband.protocol.features.WatchFace
import club.touchtech.openmemeband.protocol.features.Watchfaces
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where an install or other face/app action stands, for the card. */
sealed interface FileJob {
    data object Idle : FileJob
    data class Working(val step: String, val progress: Float? = null) : FileJob
    data class Done(val message: String, override val at: Long = SystemClock.elapsedRealtime()) : FileJob, Finished
    data class Failed(val message: String, override val at: Long = SystemClock.elapsedRealtime()) : FileJob, Finished

    /** A result; [at] is when it came in (elapsed realtime), so its card's timer runs from then, not from when it's shown. */
    sealed interface Finished {
        val at: Long
    }
}

/**
 * Watch faces and quick apps on the band: list, switch, delete, and install from a file the user
 * picks (docs/protocol/spec-watchfaces-apps.md §5). One job at a time. The file format is
 * unconfirmed on the Band 10, so each face file's header goes to the log.
 */
class BandFiles(
    private val context: Context,
    private val connection: BandConnection,
    private val scope: CoroutineScope,
    private val iconUploadBusy: () -> Boolean,
) {
    private val _faces = MutableStateFlow<List<WatchFace>?>(null)
    val faces: StateFlow<List<WatchFace>?> = _faces.asStateFlow()

    private val _apps = MutableStateFlow<List<BandApp>?>(null)
    val apps: StateFlow<List<BandApp>?> = _apps.asStateFlow()

    private val _job = MutableStateFlow<FileJob>(FileJob.Idle)
    val job: StateFlow<FileJob> = _job.asStateFlow()

    /** Face previews and app icons taken from files installed through this app. */
    val previews = FacePreviews(context, scope)

    private val replies = MutableSharedFlow<Incoming>(extraBufferCapacity = 32)
    private var running: Job? = null

    @Volatile private var bandCancelled = false

    /** True between our 22/0 request and the band's answer, so the answer comes here and not to the icons. */
    @Volatile var awaitingUploadAnswer = false
        private set

    /** A face or app upload is under way; icon uploads wait. */
    val busy: Boolean get() = running?.isActive == true

    private class Stop(message: String) : Exception(message)

    fun refresh() {
        connection.send(Watchfaces.listRequest(), "watch face list request")
        connection.send(QuickApps.listRequest(), "band app list request")
    }

    fun onDisconnected() {
        _faces.value = null
        _apps.value = null
    }

    fun onBand(event: Incoming) {
        when (event) {
            is Incoming.FaceList -> {
                _faces.value = event.faces
                LogBook.i("Band has ${event.faces.size} watch faces (${event.faces.count { it.canRemove }} removable)")
            }
            is Incoming.AppList -> {
                _apps.value = event.apps.sortedBy { it.name.lowercase() }
                LogBook.i("Band has ${event.apps.size} apps (${event.apps.count { it.canRemove }} removable)")
            }
            is Incoming.UploadAnswer -> awaitingUploadAnswer = false
            Incoming.UploadCancelled -> {
                bandCancelled = true
                LogBook.w("Band cancelled the upload")
            }
            else -> Unit
        }
        replies.tryEmit(event)
    }

    fun setCurrentFace(face: WatchFace) = job(context.getString(R.string.band_file_message_1)) {
        val ok = request(Watchfaces.setCurrent(face.id), "set watch face", SHORT_MS) { (it as? Incoming.FaceAnswer)?.takeIf { a -> a.subtype == Watchfaces.SUB_SET } }
        refreshFaces()
        if (ok?.ok != true) throw Stop(context.getString(R.string.band_file_message_2))
        context.getString(R.string.band_file_message_3)
    }

    fun deleteFace(face: WatchFace) = job(context.getString(R.string.band_file_message_4)) {
        if (!face.canRemove || face.current) throw Stop(context.getString(R.string.band_file_message_5))
        val ok = request(Watchfaces.delete(face.id), "delete watch face", SHORT_MS) { (it as? Incoming.FaceAnswer)?.takeIf { a -> a.subtype == Watchfaces.SUB_DELETE } }
        refreshFaces()
        if (ok?.ok != true) throw Stop(context.getString(R.string.band_file_message_6))
        previews.deleteFace(face.id)
        context.getString(R.string.band_file_message_7)
    }

    fun uninstallApp(app: BandApp) = job(context.getString(R.string.band_file_message_8)) {
        if (!app.canRemove) throw Stop(context.getString(R.string.band_file_message_9))
        if (!connection.send(QuickApps.uninstall(app), "uninstall band app")) throw Stop(context.getString(R.string.band_file_message_10))
        // The band often doesn't answer; give it a moment, then check the list.
        withTimeoutOrNull(3_000) { replies.mapNotNull { it as? Incoming.AppChanged }.first() }
        val apps = refreshApps()
        if (apps?.any { it.packageName == app.packageName } == true) throw Stop(context.getString(R.string.band_file_message_11))
        context.getString(R.string.band_file_message_12)
    }

    fun installFace(uri: Uri) = job(context.getString(R.string.band_file_message_13)) {
        var data = read(uri)
        val file = BandFilesFormat.face(data)
        LogBook.i("Face file: ${data.size} bytes, format ${file?.format ?: "unknown"}, has id ${file?.id != null}, header ${BandFilesFormat.header(data)}")
        if (file == null) throw Stop(context.getString(R.string.band_file_message_14))
        var id = file.id ?: throw Stop(context.getString(R.string.band_file_message_15))
        if (BandFilesFormat.isPlaceholderId(id)) {
            // An all-zero ID would clash with any other face that has one; give this copy its own.
            id = BandFilesFormat.randomId(id.length)
            data = BandFilesFormat.withId(data, id)
            LogBook.i("Face file had a placeholder ID; gave it a new ${id.length}-digit one")
        }

        _job.value = FileJob.Working(context.getString(R.string.band_file_message_16))
        val prep = request(Watchfaces.prepare(id, data.size), "watch face install request", SHORT_MS) { it as? Incoming.FacePrepared }
            ?: throw Stop(context.getString(R.string.band_file_message_17))
        LogBook.i("Band answered the face install request: status ${prep.status}, can replace ${prep.canReplace}")
        when {
            prep.status == Watchfaces.ALREADY_INSTALLED -> {
                request(Watchfaces.setCurrent(id), "set watch face", SHORT_MS) { it as? Incoming.FaceAnswer }
                refreshFaces()
                withContext(Dispatchers.IO) { previews.saveFace(id, data) }
                return@job context.getString(R.string.band_file_message_18)
            }
            prep.status != Watchfaces.OK -> throw Stop(faceStatusText(prep.status, prep.canReplace))
        }

        upload(DataUpload.TYPE_WATCHFACE, data, "watch face")

        _job.value = FileJob.Working(context.getString(R.string.band_file_message_19), 0.99f)
        val result = withTimeoutOrNull(RESULT_MS) { replies.mapNotNull { it as? Incoming.FaceInstalled }.first() }
        LogBook.i("Face install result: ${result?.let { "code ${it.code}, same id ${it.id == id}" } ?: "none within ${RESULT_MS / 1000} s"}")
        if (result != null && result.code !in 2..3) throw Stop(faceStatusText(result.code, false))
        if (result?.code != 3) request(Watchfaces.setCurrent(id), "set watch face", SHORT_MS) { it as? Incoming.FaceAnswer }
        val faces = refreshFaces()
        if (faces != null && faces.none { it.id == id }) throw Stop(context.getString(R.string.band_file_message_20))
        withContext(Dispatchers.IO) { previews.saveFace(id, data) }
        context.getString(R.string.band_file_face_installed, file.name ?: id)
    }

    fun installApp(uri: Uri) = job(context.getString(R.string.band_file_message_13)) {
        val data = read(uri)
        val app = BandFilesFormat.app(data) ?: throw Stop(context.getString(R.string.band_file_message_21))
        LogBook.i("App file: ${data.size} bytes, version code ${app.versionCode}")

        _job.value = FileJob.Working(context.getString(R.string.band_file_message_16))
        val prep = request(QuickApps.prepare(app.packageName, app.versionCode, data.size), "band app install request", SHORT_MS) { it as? Incoming.AppPrepared }
            ?: throw Stop(context.getString(R.string.band_file_message_17))
        LogBook.i("Band answered the app install request: status ${prep.status}")
        if (prep.status != 0) throw Stop(context.getString(R.string.band_file_rejected, prep.status))

        upload(DataUpload.TYPE_APP, data, "band app")

        _job.value = FileJob.Working(context.getString(R.string.band_file_message_19), 0.99f)
        val done = withTimeoutOrNull(RESULT_MS) { replies.mapNotNull { (it as? Incoming.AppChanged)?.takeIf { c -> c.subtype != QuickApps.SUB_UNINSTALL } }.first() }
        LogBook.i("App install result: ${if (done != null) "installed notice" else "none within ${RESULT_MS / 1000} s"}")
        val apps = refreshApps()
        if (apps != null && apps.none { it.packageName == app.packageName }) throw Stop(context.getString(R.string.band_file_message_22))
        withContext(Dispatchers.IO) { previews.saveAppIcon(app.packageName, data) }
        context.getString(R.string.band_file_app_installed, app.name)
    }

    fun clearResult() {
        if (_job.value is FileJob.Done || _job.value is FileJob.Failed) _job.value = FileJob.Idle
    }

    private fun job(first: String, block: suspend () -> String) {
        if (busy) return
        if (!connection.isReady) {
            _job.value = FileJob.Failed(context.getString(R.string.band_file_message_10))
            return
        }
        _job.value = FileJob.Working(first)
        running = scope.launch {
            _job.value = try {
                FileJob.Done(block())
            } catch (e: Stop) {
                FileJob.Failed(e.message ?: context.getString(R.string.band_file_message_23))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogBook.w("Face/app job failed", e)
                FileJob.Failed(context.getString(R.string.band_file_error, e.javaClass.simpleName))
            } finally {
                awaitingUploadAnswer = false
            }
            (_job.value as? FileJob.Failed)?.let { LogBook.w("Face/app job: ${it.message}") }
        }
    }

    private suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > BandFilesFormat.MAX_BYTES) throw Stop(context.getString(R.string.band_file_message_24))
            }
            out.toByteArray()
        } ?: throw Stop(context.getString(R.string.band_file_message_25))
    }.also { if (it.isEmpty()) throw Stop(context.getString(R.string.band_file_message_26)) }

    /** Sends [bytes] and waits up to [timeoutMs] for the first reply [pick] accepts. */
    private suspend fun <T> request(bytes: ByteArray, label: String, timeoutMs: Long, pick: (Incoming) -> T?): T? = coroutineScope {
        val answer = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(timeoutMs) { replies.mapNotNull(pick).first() } }
        if (!connection.send(bytes, label)) {
            answer.cancel()
            throw Stop(context.getString(R.string.band_file_message_10))
        }
        answer.await()
    }

    private suspend fun refreshFaces(): List<WatchFace>? =
        request(Watchfaces.listRequest(), "watch face list request", SHORT_MS) { (it as? Incoming.FaceList)?.faces }

    private suspend fun refreshApps(): List<BandApp>? =
        request(QuickApps.listRequest(), "band app list request", SHORT_MS) { (it as? Incoming.AppList)?.apps }

    private suspend fun upload(type: Int, data: ByteArray, what: String) {
        // Let an icon upload that's already waiting finish first.
        var waited = 0
        while (iconUploadBusy() && waited < 10_000) {
            delay(200)
            waited += 200
        }
        _job.value = FileJob.Working(context.getString(R.string.band_file_message_27))
        bandCancelled = false
        awaitingUploadAnswer = true
        val md5 = DataUpload.md5(data)
        val ack = request(DataUpload.request(type, data), "$what upload request (${data.size} bytes)", SHORT_MS) { (it as? Incoming.UploadAnswer)?.ack }
            ?: throw Stop(context.getString(R.string.band_file_message_28))
        LogBook.i("Band answered the $what upload: errno ${ack.errno}, resume ${ack.resumePosition}, chunk ${ack.chunkSize}")
        if (ack.errno != 0) throw Stop(context.getString(R.string.band_file_upload_refused, ack.errno))
        if (ack.md5 != null && !ack.md5.contentEquals(md5)) throw Stop(context.getString(R.string.band_file_message_29))
        if (ack.resumePosition > 0) throw Stop(context.getString(R.string.band_file_message_30))

        val parts = DataUpload.parts(type, data, 0, ack.chunkSize)
        val done = CompletableDeferred<String?>()
        _job.value = FileJob.Working(context.getString(R.string.band_file_message_31), 0f)
        val started = connection.sendBulkPaced(
            parts,
            what,
            cancelled = { bandCancelled },
            onProgress = { sent, total -> _job.value = FileJob.Working(context.getString(R.string.band_file_message_31), sent.toFloat() / total * 0.98f) },
            onDone = { done.complete(it) },
        )
        if (!started) throw Stop(context.getString(R.string.band_file_message_10))
        done.await()?.let { throw Stop(context.getString(R.string.band_file_send_stopped, it)) }
    }

    private fun faceStatusText(code: Int, canReplace: Boolean): String = when (code) {
        Watchfaces.BUSY -> context.getString(R.string.band_file_message_32)
        Watchfaces.NO_SPACE -> if (canReplace) context.getString(R.string.band_file_message_33) else context.getString(R.string.band_file_message_34)
        Watchfaces.LOW_BATTERY -> context.getString(R.string.band_file_message_35)
        Watchfaces.TOO_MANY -> context.getString(R.string.band_file_message_36)
        else -> if (canReplace) context.getString(R.string.band_file_message_33) else context.getString(R.string.band_file_install_failed, code)
    }

    fun report(): List<String> = listOf(
        "Watch faces: ${_faces.value?.size ?: "not read"}; apps: ${_apps.value?.size ?: "not read"}; last job: ${_job.value.javaClass.simpleName}",
    )

    private companion object {
        const val SHORT_MS = 8_000L
        const val RESULT_MS = 80_000L
    }
}
