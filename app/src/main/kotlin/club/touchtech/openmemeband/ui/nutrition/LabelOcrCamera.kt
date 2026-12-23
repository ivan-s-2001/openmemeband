package club.touchtech.openmemeband.ui.nutrition

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import android.util.Size
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.settings.findActivity
import club.touchtech.openmemeband.ui.theme.Omb
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun LabelOcrCamera(onText: (LabelOcrResult) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateAsState()
    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasPermission()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> granted = allowed; denied = !allowed }
    fun request() { requested = true; permission.launch(Manifest.permission.CAMERA) }
    LaunchedEffect(hasCamera) { if (hasCamera && !granted && !requested) request() }
    LaunchedEffect(lifecycle) { if (lifecycle == Lifecycle.State.RESUMED) granted = hasPermission() }
    if (!hasCamera) {
        Text(stringResource(R.string.nutrition_scan_unavailable), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
    } else if (!granted) {
        Text(stringResource(R.string.nutrition_scan_permission), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
        val permanentlyDenied = denied && context.findActivity()?.let { !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == true
        PillButton(stringResource(if (permanentlyDenied) R.string.nutrition_scan_open_settings else R.string.nutrition_scan_grant), {
            if (permanentlyDenied) runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
            else request()
        }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
    } else {
        var retry by remember { mutableIntStateOf(0) }
        key(retry) { LabelCameraPreview(onText, onRetry = { retry++ }) }
    }
}

@Composable
private fun LabelCameraPreview(onText: (LabelOcrResult) -> Unit, onRetry: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val textCallback by rememberUpdatedState(onText)
    val main = remember(context) { ContextCompat.getMainExecutor(context) }
    val view = remember(context) { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FIT_CENTER } }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val live = remember(view, owner) { AtomicBoolean(true) }
    val worker = remember(view, owner) { Executors.newSingleThreadExecutor() }
    DisposableEffect(view, owner) {
        val preview = Preview.Builder().build()
        val shot = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1600, 1200), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
            ).build()).build()
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (live.get()) {
                try {
                    check(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                    val p = future.get()
                    provider = p
                    val selector = if (p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                    else CameraSelector.DEFAULT_FRONT_CAMERA
                    preview.setSurfaceProvider(view.surfaceProvider)
                    val boundCamera = p.bindToLifecycle(owner, selector, preview, shot)
                    camera = boundCamera
                    view.setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_UP && !capturing && live.get()) {
                            v.performClick()
                            val point = view.meteringPointFactory.createPoint(event.x, event.y)
                            if (boundCamera.cameraInfo.isFocusMeteringSupported(FocusMeteringAction.Builder(point).build())) {
                                boundCamera.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                            }
                        }
                        true
                    }
                    capture = shot
                } catch (_: Exception) { error = true }
            }
        }, main)
        onDispose {
            live.set(false)
            view.setOnTouchListener(null)
            camera?.let { if (it.cameraInfo.hasFlashUnit()) it.cameraControl.enableTorch(false) }
            provider?.unbind(preview, shot)
            worker.shutdown()
        }
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().height(260.dp).clip(OmbShapes.group))
    Text(stringResource(R.string.nutrition_label_camera_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (camera?.cameraInfo?.hasFlashUnit() == true) {
        PillButton(stringResource(if (torch) R.string.nutrition_label_torch_off else R.string.nutrition_label_torch_on), {
            val control = camera?.cameraControl
            val next = !torch
            if (control != null && !capturing) {
                val change = control.enableTorch(next)
                change.addListener({ if (live.get() && runCatching { change.get() }.isSuccess) torch = next }, main)
            }
        }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !capturing, icon = R.drawable.ic_brightness_high)
    }
    if (error) Text(stringResource(R.string.nutrition_label_camera_error), style = Omb.text.rowSub, color = Omb.colors.error)
    if (error && capture == null) {
        PillButton(stringResource(R.string.nutrition_scan_retry), onRetry, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
    } else PillButton(stringResource(if (capturing) R.string.nutrition_label_reading else R.string.nutrition_label_read), {
        val shot = capture
        if (!capturing && shot != null && live.get()) {
            capturing = true
            error = false
            view.display?.rotation?.let { shot.targetRotation = it }
            try {
                shot.takePicture(main, object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        if (!live.get()) { image.close(); return }
                        // Capture and camera lifecycle callbacks are serialized on main; the worker
                        // never receives a new image after disposal.
                        worker.execute {
                            var bitmap: Bitmap? = null
                            var rotated: Bitmap? = null
                            val result = try {
                                val original = image.toBitmap()
                                bitmap = original
                                val rotation = image.imageInfo.rotationDegrees
                                rotated = if (rotation == 0) original else Bitmap.createBitmap(original, 0, 0, original.width, original.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
                                if (live.get()) LocalLabelOcr.recognize(context.applicationContext, requireNotNull(rotated), live::get) else null
                            } catch (_: Exception) { null } catch (_: LinkageError) { null } finally {
                                if (rotated !== bitmap) rotated?.recycle()
                                bitmap?.recycle()
                                image.close()
                            }
                            main.execute {
                                if (live.get()) {
                                    capturing = false
                                    if (result == null || result.raw.isBlank()) error = true else textCallback(result)
                                }
                            }
                        }
                    }
                    override fun onError(exception: ImageCaptureException) {
                        if (live.get()) { capturing = false; error = true }
                    }
                })
            } catch (_: RuntimeException) {
                capturing = false
                error = true
            }
        }
    }, Modifier.fillMaxWidth(), enabled = capture != null && !capturing, icon = R.drawable.ic_image)
}
