package club.touchtech.openmemeband.ui.nutrition

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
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

/** Inline camera card, opened only after the user explicitly selects scanning. */
@Composable
internal fun LiveBarcodeScanner(onResult: (String) -> Unit, onDismiss: () -> Unit, onPhoto: (() -> Unit)? = null, qrMode: Boolean = false) {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasPermission()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf(false) }
    var cameraRetry by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        denied = !allowed
    }
    fun requestPermission() {
        requested = true
        permission.launch(Manifest.permission.CAMERA)
    }
    LaunchedEffect(hasCamera) {
        if (hasCamera && !granted && !requested) requestPermission()
    }
    // Permission may also be granted or revoked in Android's application settings.
    LaunchedEffect(lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) granted = hasPermission()
    }
    val permanentlyDenied = denied && context.findActivity()?.let {
        !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
    } == true

    Column(Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (qrMode) R.string.nutrition_share_scan else R.string.nutrition_scan_camera), Modifier.weight(1f), style = Omb.text.body, color = Omb.colors.text)
            IconButton(onClick = onDismiss) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.nutrition_scan_close), tint = Omb.colors.textSecondary)
            }
        }
        when {
            !hasCamera -> Text(stringResource(R.string.nutrition_scan_unavailable), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            !granted -> {
                Text(stringResource(R.string.nutrition_scan_permission), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                PillButton(stringResource(if (permanentlyDenied) R.string.nutrition_scan_open_settings else R.string.nutrition_scan_grant), {
                    if (permanentlyDenied) {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                    } else requestPermission()
                }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            }
            cameraError -> {
                Text(stringResource(R.string.nutrition_scan_unavailable), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                PillButton(stringResource(R.string.nutrition_scan_retry), { cameraError = false; cameraRetry++ }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            }
            else -> {
                key(cameraRetry) {
                    BarcodePreview(onResult = onResult, onError = { cameraError = true }, qrMode = qrMode)
                }
                Text(stringResource(if (qrMode) R.string.nutrition_share_scan_hint else R.string.nutrition_scan_align), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
        }
        if (onPhoto != null) PillButton(stringResource(if (qrMode) R.string.nutrition_share_photo else R.string.nutrition_barcode_image), onPhoto, Modifier.fillMaxWidth(),
            icon = R.drawable.ic_image, style = PillStyle.TONAL)
    }
}

@Composable
private fun BarcodePreview(onResult: (String) -> Unit, onError: () -> Unit, qrMode: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val result by rememberUpdatedState(onResult)
    val error by rememberUpdatedState(onError)
    val view = remember(context) {
        PreviewView(context).apply {
            // TextureView, not SurfaceView: clipping and the native Compose guide stay in sync.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    DisposableEffect(view, owner, qrMode) {
        val active = AtomicBoolean(true)
        val delivered = AtomicBoolean(false)
        val executor = Executors.newSingleThreadExecutor()
        val decoder = LiveBarcodeDecoder(qrMode)
        val preview = Preview.Builder().build()
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            ).build())
            .build()
        var provider: ProcessCameraProvider? = null
        var bound: Camera? = null
        var lastFrameAt = 0L // Analyzer thread only.
        val stateObserver = Observer<CameraState> { state ->
            if (active.get() && state.error != null) error()
        }
        val torchObserver = Observer<Int> { state ->
            if (active.get()) torchOn = state == TorchState.ON
        }
        analysis.setAnalyzer(executor) { image ->
            try {
                val now = SystemClock.elapsedRealtime()
                // No backlog and at most ~8 decodes per second; every frame is always closed.
                if (active.get() && !delivered.get() && now - lastFrameAt >= 120) {
                    lastFrameAt = now
                    val plane = image.planes.firstOrNull()
                    val crop = image.cropRect
                    val code = plane?.let {
                        decoder.decode(it.buffer, it.rowStride, it.pixelStride, crop.left, crop.top,
                            crop.width(), crop.height(), image.imageInfo.rotationDegrees)
                    }
                    if (code != null && delivered.compareAndSet(false, true)) mainExecutor.execute {
                        if (active.get() && owner.lifecycle.currentState == Lifecycle.State.RESUMED) result(code)
                        else delivered.set(false)
                    }
                }
            } catch (_: RuntimeException) {
                // A malformed frame must not stop preview or leave its buffer pinned.
            } finally {
                image.close()
            }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (active.get()) {
                try {
                    val p = future.get()
                    provider = p
                    val selector = when {
                        p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> null
                    }
                    if (selector == null) error() else {
                        // The viewport gives preview and analyzer the same visible sensor crop.
                        view.doOnLayout {
                            if (active.get() && owner.lifecycle.currentState != Lifecycle.State.DESTROYED) {
                                try {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                        error()
                                        return@doOnLayout
                                    }
                                    preview.setSurfaceProvider(view.surfaceProvider)
                                    val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(analysis)
                                    view.viewPort?.let { group.setViewPort(it) }
                                    val c = p.bindToLifecycle(owner, selector, group.build())
                                    bound = c
                                    camera = c
                                    c.cameraInfo.cameraState.observe(owner, stateObserver)
                                    c.cameraInfo.torchState.observe(owner, torchObserver)
                                } catch (_: Exception) {
                                    if (active.get()) error()
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (active.get()) error()
                }
            }
        }, mainExecutor)
        onDispose {
            active.set(false)
            bound?.cameraInfo?.cameraState?.removeObserver(stateObserver)
            bound?.cameraInfo?.torchState?.removeObserver(torchObserver)
            // Stop only this scanner's use cases; do not touch anyone else's camera binding.
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            executor.shutdown()
        }
    }
    Box(Modifier.fillMaxWidth().height(if (qrMode) 300.dp else 238.dp).clip(OmbShapes.inner).background(Color.Black)) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val halfSide = minOf(size.width, size.height) * 0.4f
            val left = if (qrMode) size.width / 2f - halfSide else size.width * 0.1f
            val right = if (qrMode) size.width / 2f + halfSide else size.width * 0.9f
            val top = if (qrMode) size.height / 2f - halfSide else size.height * 0.32f
            val bottom = if (qrMode) size.height / 2f + halfSide else size.height * 0.68f
            val corner = 18.dp.toPx()
            val stroke = 3.dp.toPx()
            for ((x, dx) in listOf(left to 1f, right to -1f)) {
                for ((y, dy) in listOf(top to 1f, bottom to -1f)) {
                    drawLine(Color.White, Offset(x, y), Offset(x + corner * dx, y), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(x, y), Offset(x, y + corner * dy), strokeWidth = stroke, cap = StrokeCap.Round)
                }
            }
        }
        val c = camera
        if (c?.cameraInfo?.hasFlashUnit() == true) {
            PillButton(stringResource(if (torchOn) R.string.nutrition_scan_torch_off else R.string.nutrition_scan_torch_on), {
                c.cameraControl.enableTorch(!torchOn)
            }, Modifier.align(Alignment.TopEnd).padding(8.dp), style = PillStyle.TONAL,
                container = Color.Black.copy(alpha = 0.72f), content = Color.White)
        }
    }
}
