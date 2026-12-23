package club.touchtech.openmemeband.ui.devices

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.data.PairedDevices
import club.touchtech.openmemeband.protocol.household.WeighingStage
import club.touchtech.openmemeband.ui.health.scaleHasPermissions
import club.touchtech.openmemeband.ui.nav.Navigator
import club.touchtech.openmemeband.ui.nav.Route
import kotlinx.coroutines.delay

/** Foreground only, no background service and no unsolicited Android activity launches. */
@Composable
internal fun ScaleWatchHost(navigator: Navigator, vm: ScaleWeighingViewModel = viewModel()) {
    val context = LocalContext.current
    val registration = remember(context) { ScaleRegistration(context) }
    val registered = rememberScaleRegistration(registration)
    val automatic = rememberScaleAutomatic(registration)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val session by vm.session.collectAsStateWithLifecycle()
    val discovering by vm.discovering.collectAsStateWithLifecycle()
    var bluetoothReady by remember { mutableStateOf(false) }
    // Only check when the user has registered a scale and the app is visible. Permission
    // and adapter state can change in system settings while the app is in the foreground.
    LaunchedEffect(resumed, registered) {
        if (!resumed || registered == null) {
            bluetoothReady = false
            return@LaunchedEffect
        }
        while (true) {
            bluetoothReady = scaleHasPermissions(context) && runCatching { PairedDevices.isBluetoothOn(context) }.getOrDefault(false)
            delay(2_000)
        }
    }

    val top = navigator.top
    val weighing = top == Route.ScaleWeighing
    // Do not discard an unrelated unsaved editor or interrupt setup/training.
    val eligible = top == null || top == Route.BodyMeasurements || top == Route.ScaleDevice || weighing
    // An explicit measurement after registering a scale must not wait for the background
    // two-second availability poll or interrupt a session that was just requested.
    val ready = if (weighing && registered != null && resumed) {
        scaleHasPermissions(context) && runCatching { PairedDevices.isBluetoothOn(context) }.getOrDefault(false)
    } else bluetoothReady
    val enabled = resumed && !navigator.setupRoot && ready && !discovering && eligible &&
        (weighing || (automatic && !navigator.manualMeasurementEditing))
    LaunchedEffect(registered, enabled) { vm.configure(registered, enabled) }
    DisposableEffect(vm) { onDispose { vm.stopForeground() } }

    var shownId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(top, session?.id, session?.stage, enabled) {
        val current = session
        if (weighing) {
            shownId = current?.id ?: shownId
            return@LaunchedEffect
        }
        if (shownId != null && current?.id == shownId) {
            // Handles Android back gestures as well as the visible Back control.
            vm.dismiss()
            shownId = null
            return@LaunchedEffect
        }
        shownId = null
        if (enabled && automatic && current?.stage in setOf(WeighingStage.WEIGHING, WeighingStage.COMPOSITION, WeighingStage.READY)) {
            if (navigator.pushAutomaticScale()) shownId = current?.id
        }
    }
}
