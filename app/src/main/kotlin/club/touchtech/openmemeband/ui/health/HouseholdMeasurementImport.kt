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

/** Explicit foreground import. This screen never writes until the user checks the result.
 * Unknown PICOOC models are deliberately manual-only: we claim no compatibility. */
@Composable
fun ScaleDeviceActions(
    onBody: (BodyMeasurement) -> Unit,
    profile: UserProfile? = null,
) {
    val context = LocalContext.current
    val reader = remember(context) { HouseholdMeasurements(context) }
    val scope = rememberCoroutineScope()
    val registration = remember(context) { ScaleRegistration(context) }
    val registered = rememberScaleRegistration(registration)
    var pendingRead by remember { mutableStateOf(false) }
    val model = XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2
    var open by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<Job?>(null) }
    var devices by remember { mutableStateOf(emptyList<HouseholdMeasurements.ScaleDevice>()) }
    var selected by remember { mutableStateOf<HouseholdMeasurements.ScaleDevice?>(null) }
    var candidate by remember { mutableStateOf<BodyMeasurement?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun reset() {
        task?.cancel()
        task = null
        open = false
        searching = false
        devices = emptyList()
        selected = null
        candidate = null
        error = null
    }

    fun search() {
        task?.cancel()
        open = true
        searching = true
        devices = emptyList()
        selected = null
        candidate = null
        error = null
        task = scope.launch {
            try {
                devices = reader.findScales(model)
                if (devices.isEmpty()) error = R.string.household_no_scale
            } catch (e: CancellationException) { throw e } catch (_: Exception) { error = R.string.household_bluetooth_error } finally { searching = false }
        }
    }

    fun read(device: HouseholdMeasurements.ScaleDevice) {
        task?.cancel()
        open = true
        searching = true
        selected = device
        candidate = null
        error = null
        task = scope.launch {
            try {
                val measured = reader.readXiaomiScale(device.address, model)
                candidate = measured.withLegacyFatEstimate(profile)
            } catch (_: TimeoutCancellationException) { error = R.string.household_no_reading } catch (e: CancellationException) { throw e } catch (_: Exception) { error = R.string.household_bluetooth_error } finally { searching = false }
        }
    }

    val nearby = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    fun runRequested() {
        val device = registered
        if (pendingRead && device != null) read(device) else search()
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (nearby.all { p -> ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED }) runRequested()
        else { open = true; searching = false; error = R.string.household_permission_error }
    }
    fun start(reading: Boolean) {
        pendingRead = reading
        if (nearby.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) runRequested()
        else launcher.launch(nearby)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (registered != null) {
            PillButton(
                text = stringResource(R.string.household_scale_import),
                onClick = { start(true) },
                modifier = Modifier.fillMaxWidth(),
                large = true,
            )
            PillButton(
                text = stringResource(R.string.devices_change_scale),
                onClick = { start(false) },
                modifier = Modifier.fillMaxWidth(),
                style = PillStyle.TONAL,
            )
        } else {
            PillButton(
                text = stringResource(R.string.devices_add_scale),
                onClick = { start(false) },
                modifier = Modifier.fillMaxWidth(),
                large = true,
            )
        }
    }
    if (!open) return
    val current = candidate
    OmbDialog(
        onDismiss = ::reset,
        title = { Text(stringResource(R.string.household_scale_title)) },
        confirmButton = {
            when {
                current != null -> PillButton(stringResource(R.string.household_save_own), onClick = {
                    onBody(current)
                    reset()
                })
                error != null -> PillButton(stringResource(R.string.household_retry), onClick = {
                    start(pendingRead)
                })
                else -> Unit
            }
        },
        dismissButton = { PillButton(stringResource(R.string.household_cancel), onClick = ::reset, style = PillStyle.TEXT) },
    ) {
        when {
            current != null -> {
                Text(stringResource(R.string.household_confirm, current.weightKg), style = Omb.text.rowTitle)
                current.impedanceOhms?.let { Text(stringResource(R.string.household_impedance, it)) }
                val fatPercent = current.bodyFatPercent
                val fatMassKg = current.fatMassKg
                if (current.fatEstimate != null && fatPercent != null && fatMassKg != null) {
                    Text(stringResource(R.string.household_estimated_fat, fatPercent, fatMassKg),
                        style = Omb.text.rowTitle)
                    Text(stringResource(R.string.household_estimate_caveat), color = Omb.colors.textSecondary)
                    PillButton(stringResource(R.string.household_save_without_fat),
                        onClick = { onBody(current.copy(bodyFatPercent = null, fatEstimate = null)); reset() },
                        style = PillStyle.OUTLINED)
                } else Text(stringResource(R.string.household_no_fat))
                if (current.sourceId == null) Text(stringResource(R.string.household_phone_time), color = Omb.colors.textSecondary)
                Text(stringResource(R.string.household_read_time,
                    DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(current.timestamp))))
                Text(stringResource(R.string.household_confirm_own), color = Omb.colors.textSecondary)
            }
            searching -> {
                Text(stringResource(if (selected == null) R.string.household_wake_scale else R.string.household_step_on))
                Text(stringResource(R.string.household_bia_warning), color = Omb.colors.textSecondary)
                CircularProgressIndicator()
            }
            error != null -> Text(stringResource(error!!), color = Omb.colors.textSecondary)
            else -> {
                Text(stringResource(R.string.household_choose_scale))
                devices.forEach { device ->
                    // Association is local device configuration; no weight or raw address is added to health data.
                    PillButton(device.name?.let { "$it · ${device.address.takeLast(8)}" } ?: device.address,
                        onClick = { registration.save(device); reset() },
                        modifier = Modifier.fillMaxWidth(), style = PillStyle.OUTLINED)
                }
            }
        }
    }
}

/** Snapshot of the existing profile at this observation, never from defaults or another family member. */
private fun BodyMeasurement.withLegacyFatEstimate(profile: UserProfile?): BodyMeasurement {
    val p = profile ?: return this
    val impedance = impedanceOhms ?: return this
    val measuredOn = Instant.ofEpochSecond(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
    val age = Period.between(p.birthday, measuredOn).years
    val input = LegacyScaleFatEstimator.Input(weightKg, impedance, p.heightCm, age, p.sex)
    val estimate = LegacyScaleFatEstimator.estimate(input) ?: return this
    return copy(bodyFatPercent = estimate.fatPercent, fatEstimate = FatEstimateInputs(LegacyScaleFatEstimator.ALGORITHM_ID, input.heightCm, input.ageYears, input.sex))
}
