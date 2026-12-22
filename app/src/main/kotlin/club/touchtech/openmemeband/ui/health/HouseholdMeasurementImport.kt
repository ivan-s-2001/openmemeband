package club.touchtech.openmemeband.ui.health

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.FatEstimateInputs
import club.touchtech.openmemeband.health.HouseholdMeasurements
import club.touchtech.openmemeband.protocol.features.UserProfile
import club.touchtech.openmemeband.protocol.household.LegacyScaleFatEstimator
import club.touchtech.openmemeband.protocol.household.XiaomiScaleModel
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.devices.ScaleRegistration
import club.touchtech.openmemeband.ui.devices.rememberScaleRegistration
import club.touchtech.openmemeband.ui.theme.Omb
import java.time.Instant
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

/** Pairing is a local association of the one selected broadcaster, not a fictional GATT bond. */
@Composable
internal fun ScaleDeviceActions(vm: club.touchtech.openmemeband.ui.devices.ScaleWeighingViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val registration = remember(context) { ScaleRegistration(context) }
    val registered = rememberScaleRegistration(registration)
    val navigator = club.touchtech.openmemeband.ui.nav.nav
    var pendingRead by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<Job?>(null) }
    var devices by remember { mutableStateOf(emptyList<HouseholdMeasurements.ScaleDevice>()) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun reset() {
        task?.cancel()
        task = null
        open = false
        searching = false
        devices = emptyList()
        error = null
        vm.finishDiscovery()
    }

    fun search() {
        task?.cancel()
        open = true
        searching = true
        devices = emptyList()
        error = null
        task = scope.launch {
            try {
                devices = vm.discover()
                if (devices.isEmpty()) error = R.string.household_no_scale
            } catch (e: CancellationException) { throw e } catch (_: Exception) { error = R.string.household_bluetooth_error } finally { searching = false }
        }
    }

    val nearby = remember { scalePermissions() }
    fun runRequested() {
        val device = registered
        if (pendingRead && device != null) {
            reset()
            vm.startManual(device)
            navigator.push(club.touchtech.openmemeband.ui.nav.Route.ScaleWeighing)
        } else search()
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (scaleHasPermissions(context)) runRequested()
        else { open = true; searching = false; error = R.string.household_permission_error }
    }
    fun start(reading: Boolean) {
        pendingRead = reading
        if (scaleHasPermissions(context)) runRequested() else launcher.launch(nearby)
    }

    androidx.compose.runtime.DisposableEffect(vm) {
        onDispose { task?.cancel(); vm.finishDiscovery() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (registered != null) {
            PillButton(stringResource(R.string.scale_weigh_start), { start(true) }, Modifier.fillMaxWidth(), large = true, icon = R.drawable.ic_scale)
            PillButton(stringResource(R.string.devices_change_scale), { start(false) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        } else PillButton(stringResource(R.string.devices_add_scale), { start(false) }, Modifier.fillMaxWidth(), large = true)
    }
    if (!open) return
    OmbDialog(
        onDismiss = ::reset,
        title = { Text(stringResource(R.string.household_scale_title)) },
        confirmButton = {
            if (error != null) PillButton(stringResource(R.string.household_retry), onClick = { start(pendingRead) })
        },
        dismissButton = { PillButton(stringResource(R.string.household_cancel), onClick = ::reset, style = PillStyle.TEXT) },
    ) {
        when {
            searching -> {
                Text(stringResource(R.string.household_wake_scale))
                CircularProgressIndicator()
            }
            error != null -> Text(stringResource(error!!), color = Omb.colors.textSecondary)
            else -> {
                Text(stringResource(R.string.household_choose_scale))
                devices.forEach { device ->
                    PillButton(device.name?.let { "$it · ${device.address.takeLast(8)}" } ?: device.address,
                        onClick = { registration.save(device); reset() },
                        modifier = Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                }
            }
        }
    }
}

internal fun scalePermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

internal fun scaleHasPermissions(context: android.content.Context): Boolean =
    scalePermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

/** Snapshot of the existing profile at this observation, never from defaults or another family member. */
internal fun BodyMeasurement.withLegacyFatEstimate(profile: UserProfile?): BodyMeasurement {
    val p = profile ?: return this
    val impedance = impedanceOhms ?: return this
    val measuredOn = Instant.ofEpochSecond(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
    val age = Period.between(p.birthday, measuredOn).years
    val input = LegacyScaleFatEstimator.Input(weightKg, impedance, p.heightCm, age, p.sex)
    val estimate = LegacyScaleFatEstimator.estimate(input) ?: return this
    return copy(bodyFatPercent = estimate.fatPercent, fatEstimate = FatEstimateInputs(LegacyScaleFatEstimator.ALGORITHM_ID, input.heightCm, input.ageYears, input.sex))
}
