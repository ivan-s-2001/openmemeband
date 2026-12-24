package club.touchtech.openmemeband.ui.nutrition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Local-only photo keyed by the diary's stable date/meal slot, not a mutable meal name.
 * Re-encoding removes EXIF/location metadata; only a bounded JPEG is retained. */
internal class MealPhotoStore(private val context: Context, date: LocalDate, meal: Meal) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "meal-photos/${date.toEpochDay()}-${meal.name}.jpg"))

    fun load(): Bitmap? = synchronized(lock) {
        try {
            file.openRead().use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun save(uri: Uri) = synchronized(lock) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val side = maxOf(info.size.width, info.size.height)
            if (side > MAX_SIDE) {
                val scale = MAX_SIDE.toFloat() / side
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        }
        try {
            check(file.baseFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
            val output = file.startWrite()
            try {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output))
                file.finishWrite(output)
            } catch (failure: Exception) {
                file.failWrite(output)
                throw failure
            }
            changes.update { it + 1 }
        } finally {
            bitmap.recycle()
        }
    }

    fun remove() = synchronized(lock) {
        file.delete()
        check(!file.baseFile.exists())
        changes.update { it + 1 }
    }

    companion object {
        val changes = MutableStateFlow(0L)
        private const val MAX_SIDE = 1600
        private val lock = Any()
    }
}

/** Full camera output lives in a scoped FileProvider cache path only until copied/normalized.
 * Retain the current token on recreation; discard abandoned captures at the next meal photo screen. */
private fun captureFile(context: Context, token: String): File {
    require(runCatching { UUID.fromString(token).toString() == token }.getOrDefault(false))
    return File(context.cacheDir, "shared/meal-photo/$token.jpg")
}

private val capturesInUse = mutableSetOf<String>()

private fun clearAbandonedCaptures(context: Context, active: String?) {
    synchronized(capturesInUse) {
        File(context.cacheDir, "shared/meal-photo").listFiles()?.forEach { file ->
            if (file.name != "$active.jpg" && file.name !in capturesInUse && file.isFile) file.delete()
        }
    }
}

@Composable
internal fun MealPhotoCard(meal: Meal, date: LocalDate, canAdd: Boolean) {
    val context = LocalContext.current
    val app = context.applicationContext
    val store = remember(app, date, meal) { MealPhotoStore(app, date, meal) }
    val scope = rememberCoroutineScope()
    var bitmap by remember(store) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(store) { mutableStateOf(true) }
    var busy by remember(store) { mutableStateOf(false) }
    val revision by MealPhotoStore.changes.collectAsState()
    var failed by remember(store) { mutableStateOf(false) }
    var options by rememberSaveable(date.toEpochDay(), meal.name) { mutableStateOf(false) }
    var confirmRemove by rememberSaveable(date.toEpochDay(), meal.name) { mutableStateOf(false) }
    var pendingCapture by rememberSaveable(date.toEpochDay(), meal.name) { mutableStateOf<String?>(null) }

    LaunchedEffect(store) {
        withContext(Dispatchers.IO) { clearAbandonedCaptures(app, pendingCapture) }
    }
    LaunchedEffect(store, revision) {
        bitmap = withContext(Dispatchers.IO) { store.load() }
        loading = false
    }

    fun importPhoto(uri: Uri, capture: File? = null) {
        busy = true
        failed = false
        if (capture != null) synchronized(capturesInUse) { capturesInUse.add(capture.name) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(Dispatchers.IO) { store.save(uri) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                if (capture != null) {
                    synchronized(capturesInUse) {
                        capture.delete()
                        capturesInUse.remove(capture.name)
                    }
                    pendingCapture = null
                }
                busy = false
            }
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) importPhoto(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingCapture?.let { captureFile(app, it) }
        if (success && file != null) {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            importPhoto(uri, file)
        } else {
            file?.delete()
            pendingCapture = null
        }
    }
    fun openCamera() {
        try {
            val token = UUID.randomUUID().toString()
            val file = captureFile(app, token)
            check(file.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
            pendingCapture = token
            camera.launch(FileProvider.getUriForFile(app, "${app.packageName}.files", file))
        } catch (_: Exception) {
            pendingCapture?.let { captureFile(app, it).delete() }
            pendingCapture = null
            failed = true
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) openCamera() else failed = true
    }

    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), stringResource(R.string.meal_photo_title), Modifier.fillMaxWidth()
            .heightIn(max = 280.dp).clip(OmbShapes.tile), contentScale = ContentScale.Fit)
    }
    if (canAdd || image != null) {
        PillButton(stringResource(if (image == null) R.string.meal_photo_add else R.string.meal_photo_manage),
            { options = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL,
            enabled = !busy && !loading, icon = R.drawable.ic_image)
    }
    if (failed) Text(stringResource(R.string.meal_photo_error), style = Omb.text.rowSub, color = Omb.colors.error)

    if (options) OmbSheet({ options = false }) {
        Text(stringResource(R.string.meal_photo_title), style = Omb.text.screenTitle, color = Omb.colors.text)
        Text(stringResource(R.string.meal_photo_private), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (canAdd) {
            PillButton(stringResource(R.string.meal_photo_camera), {
                options = false
                failed = false
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
                else permission.launch(Manifest.permission.CAMERA)
            }, Modifier.fillMaxWidth())
            PillButton(stringResource(R.string.meal_photo_gallery), {
                options = false
                failed = false
                try {
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (_: Exception) {
                    failed = true
                }
            }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        }
        if (image != null) DeleteButton(stringResource(R.string.meal_photo_delete), {
            options = false
            confirmRemove = true
        }, Modifier.fillMaxWidth())
    }
    if (confirmRemove) OmbSheet({ confirmRemove = false }) {
        Text(stringResource(R.string.meal_photo_delete_confirm), style = Omb.text.screenTitle, color = Omb.colors.text)
        DeleteButton(stringResource(R.string.meal_photo_delete), {
            confirmRemove = false
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { store.remove() }
                    bitmap = null
                    failed = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                } finally {
                    busy = false
                }
            }
        }, Modifier.fillMaxWidth(), confirmed = true)
        PillButton(stringResource(R.string.meal_photo_cancel), { confirmRemove = false }, Modifier.fillMaxWidth(),
            style = PillStyle.TEXT)
    }
}
