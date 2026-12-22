package club.touchtech.openmemeband.ui.devices

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.household.WeighingStage
import club.touchtech.openmemeband.ui.LocalSnackbar
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.withLegacyFatEstimate
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.today.GoalRing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/** One full-screen weighing session; the screen does not create its own BLE connection. */
@Composable
internal fun ScaleWeighingScreen(vm: ScaleWeighingViewModel = viewModel(), features: FeaturesViewModel = viewModel()) {
    val context = LocalContext.current
    val registration = remember(context) { ScaleRegistration(context) }
    val registered = rememberScaleRegistration(registration)
    val state by vm.session.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val saveFailed by vm.saveFailed.collectAsStateWithLifecycle()
    val settings by features.settings.collectAsStateWithLifecycle()
    val navigator = nav
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val savedMessage = stringResource(R.string.devices_measurement_saved)
    val c = Omb.colors
    val stage = state?.stage ?: WeighingStage.WAITING
    val reading = state?.reading
    val candidate = state?.let(vm::measurement)?.withLegacyFatEstimate(settings.profile)
    val ready = candidate != null
    val failed = stage == WeighingStage.TIMED_OUT || stage == WeighingStage.INTERRUPTED
    fun leave() {
        if (!saving) {
            vm.dismiss()
            navigator.back()
        }
    }

    val stageLabel = stringResource(when (stage) {
        WeighingStage.WAITING -> R.string.scale_waiting
        WeighingStage.WEIGHING -> R.string.scale_stabilizing
        WeighingStage.COMPOSITION -> R.string.scale_composition_progress
        WeighingStage.READY -> R.string.scale_result_ready
        WeighingStage.TIMED_OUT -> R.string.household_no_reading
        WeighingStage.INTERRUPTED -> R.string.household_bluetooth_error
    })
    PushedScreen(stringResource(R.string.scale_weigh_title), subtitle = stringResource(R.string.household_scale_title), onBack = ::leave) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.mintContainer).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Three real milestones: weight stabilized, impedance received or unavailable,
                // review ready. This is intentionally not an estimated sensor percentage.
                val progress = when (stage) {
                    WeighingStage.WAITING, WeighingStage.TIMED_OUT, WeighingStage.INTERRUPTED -> 0f
                    WeighingStage.WEIGHING -> 1f / 3f
                    WeighingStage.COMPOSITION -> 2f / 3f
                    WeighingStage.READY -> 1f
                }
                Box(Modifier.size(196.dp), contentAlignment = Alignment.Center) {
                    GoalRing(progress, c.onMintContainer.copy(alpha = .14f), c.onMintContainer, diameter = 196.dp)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(reading?.let { stringResource(R.string.scale_weight_number, it.weightKg) } ?: "—",
                            style = Omb.text.figureL, color = c.onMintContainer, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.tile_kg), style = Omb.text.rowTitle, color = c.onMintContainer)
                    }
                }
                Text(stageLabel, color = c.onMintContainer, style = Omb.text.cardTitle, textAlign = TextAlign.Center)
                if (stage == WeighingStage.WEIGHING || stage == WeighingStage.COMPOSITION) {
                    Text(stringResource(R.string.scale_stay_still), style = Omb.text.body, color = c.onMintContainer, textAlign = TextAlign.Center)
                }
                if (stage == WeighingStage.WAITING) Text(stringResource(R.string.scale_step_on_hint),
                    style = Omb.text.body, color = c.onMintContainer, textAlign = TextAlign.Center)
            }
        }
        item { SectionTitle(stringResource(R.string.scale_progress_title)) }
        item {
            RowGroup {
                row {
                    ListRow(stringResource(R.string.scale_weight_stage),
                        subtitle = stringResource(if (stage == WeighingStage.COMPOSITION || ready) R.string.scale_weight_settled else if (stage == WeighingStage.WEIGHING) R.string.scale_in_progress else R.string.scale_pending),
                        leading = { StageIcon(stage == WeighingStage.COMPOSITION || ready, stage == WeighingStage.WEIGHING) })
                }
                row {
                    ListRow(stringResource(R.string.scale_composition_stage),
                        subtitle = stringResource(when {
                            ready && candidate?.impedanceOhms != null -> R.string.scale_impedance_received
                            ready -> R.string.scale_impedance_unavailable
                            stage == WeighingStage.COMPOSITION -> R.string.scale_in_progress
                            else -> R.string.scale_pending
                        }),
                        leading = { StageIcon(ready && candidate?.impedanceOhms != null, stage == WeighingStage.COMPOSITION) })
                }
                row {
                    ListRow(stringResource(R.string.scale_confirm_stage),
                        subtitle = stringResource(if (ready) R.string.scale_confirm_required else R.string.scale_pending),
                        leading = { StageIcon(false, ready) })
                }
            }
        }
        if (candidate != null) {
            item {
                RowGroup {
                    row { ListRow(stringResource(R.string.household_confirm, candidate.weightKg)) }
                    val fatPercent = candidate.bodyFatPercent
                    val fatMassKg = candidate.fatMassKg
                    if (candidate.fatEstimate != null && fatPercent != null && fatMassKg != null) row {
                        ListRow(stringResource(R.string.household_estimated_fat, fatPercent, fatMassKg),
                            stringResource(R.string.household_estimate_caveat))
                    } else row { ListRow(stringResource(R.string.household_no_fat)) }
                    row {
                        ListRow(stringResource(R.string.household_read_time,
                            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(candidate.timestamp))),
                            if (candidate.sourceId == null) stringResource(R.string.household_phone_time) else null)
                    }
                }
            }
            item { Text(stringResource(R.string.household_confirm_own), style = Omb.text.body, color = c.textSecondary) }
            item {
                fun save(value: club.touchtech.openmemeband.health.BodyMeasurement) {
                    vm.save(value) {
                        if (navigator.top == Route.ScaleWeighing) navigator.back()
                        scope.launch { snackbar.showSnackbar(savedMessage) }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (saveFailed) Text(stringResource(R.string.lifestyle_error), color = c.error, style = Omb.text.rowSub)
                    PillButton(stringResource(R.string.household_save_own), { save(candidate) }, Modifier.fillMaxWidth(), enabled = !saving, large = true)
                    if (candidate.fatEstimate != null) {
                        PillButton(stringResource(R.string.household_save_without_fat),
                            { save(candidate.copy(bodyFatPercent = null, fatEstimate = null)) },
                            Modifier.fillMaxWidth(), enabled = !saving, style = PillStyle.TONAL)
                    }
                    PillButton(stringResource(R.string.scale_not_mine), ::leave, Modifier.fillMaxWidth(), enabled = !saving, style = PillStyle.TEXT)
                }
            }
        } else {
            if (failed && registered != null) item {
                PillButton(stringResource(R.string.household_retry), { vm.startManual(registered) }, Modifier.fillMaxWidth(), large = true)
            }
            item { Text(stringResource(R.string.household_bia_warning), color = c.textSecondary, style = Omb.text.rowSub) }
            item { PillButton(stringResource(R.string.household_cancel), ::leave, Modifier.fillMaxWidth(), style = PillStyle.TONAL) }
        }
    }
}

@Composable
private fun StageIcon(done: Boolean, active: Boolean) {
    val c = Omb.colors
    IconTile(
        if (done) R.drawable.ic_check_circle else if (active) R.drawable.ic_sync else R.drawable.ic_scale,
        if (done) c.mintContainer else if (active) c.primaryContainer else c.surface,
        if (done) c.onMintContainer else if (active) c.onPrimaryContainer else c.textSecondary,
    )
}
