package club.touchtech.openmemeband.ui.devices

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.household.WeighingStage
import club.touchtech.openmemeband.ui.LocalSnackbar
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.withLegacyFatEstimate
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.settings.ProfileQuestionnaireViewModel
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.GoalRing
import kotlinx.coroutines.launch

/** One full-screen weighing session; the screen does not create its own BLE connection. */
@Composable
internal fun ScaleWeighingScreen(vm: ScaleWeighingViewModel = viewModel(), features: FeaturesViewModel = viewModel(),
    questionnaire: ProfileQuestionnaireViewModel = viewModel()) {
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
    val failed = stage == WeighingStage.TIMED_OUT || stage == WeighingStage.INTERRUPTED ||
        (stage == WeighingStage.READY && candidate == null)
    fun leave() {
        if (!saving) {
            vm.dismiss()
            if (Route.ProfileQuestionnaire in navigator.stack) questionnaire.cancelScale()
            navigator.back()
        }
    }

    val stageLabel = stringResource(when (stage) {
        WeighingStage.WAITING -> R.string.scale_waiting
        WeighingStage.WEIGHING -> R.string.scale_stabilizing
        WeighingStage.COMPOSITION -> R.string.scale_composition_progress
        WeighingStage.READY -> if (failed) R.string.household_no_reading else R.string.scale_result_ready
        WeighingStage.TIMED_OUT -> R.string.household_no_reading
        WeighingStage.INTERRUPTED -> R.string.household_bluetooth_error
    })
    PushedScreen(stringResource(R.string.scale_weigh_title), onBack = ::leave) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.mintContainer).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!failed) {
                    // Only actual session milestones. No elapsed-time progress or estimated sensor percentage.
                    val progress = when (stage) {
                        WeighingStage.WAITING, WeighingStage.TIMED_OUT, WeighingStage.INTERRUPTED -> 0f
                        WeighingStage.WEIGHING -> 1f / 3f
                        WeighingStage.COMPOSITION -> 2f / 3f
                        WeighingStage.READY -> 1f
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val diameter = minOf(maxWidth, 176.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                        Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
                            GoalRing(progress, c.onMintContainer.copy(alpha = .14f), c.onMintContainer, diameter = diameter)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(reading?.let { stringResource(R.string.scale_weight_number, it.weightKg) } ?: "—",
                                    style = Omb.text.figureL, color = c.onMintContainer, textAlign = TextAlign.Center)
                                Text(stringResource(R.string.tile_kg), style = Omb.text.rowTitle, color = c.onMintContainer)
                            }
                        }
                    }
                }
                Text(stageLabel, color = c.onMintContainer, style = Omb.text.cardTitle, textAlign = TextAlign.Center)
                if (stage == WeighingStage.WEIGHING || stage == WeighingStage.COMPOSITION) {
                    Text(stringResource(R.string.scale_stay_still), style = Omb.text.body, color = c.onMintContainer, textAlign = TextAlign.Center)
                }
                if (candidate != null) {
                    val fatPercent = candidate.bodyFatPercent
                    val fatMassKg = candidate.fatMassKg
                    if (candidate.fatEstimate != null && fatPercent != null && fatMassKg != null) {
                        Text(stringResource(R.string.household_estimated_fat, fatPercent, fatMassKg),
                            style = Omb.text.cardTitle, color = c.onMintContainer, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.scale_estimate_note), style = Omb.text.meta,
                            color = c.onMintContainer, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        if (candidate != null) item {
            fun save(value: club.touchtech.openmemeband.health.BodyMeasurement) {
                vm.save(value) {
                    if (Route.ProfileQuestionnaire in navigator.stack && questionnaire.acceptMeasurement(value)) {
                        // Return directly, including when setup of a new scale was the intermediate page.
                        while (navigator.top != Route.ProfileQuestionnaire && navigator.stack.isNotEmpty()) navigator.back()
                    } else if (navigator.top == Route.ScaleWeighing) navigator.back()
                    scope.launch { snackbar.showSnackbar(savedMessage) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (candidate.fatEstimate == null) {
                    Text(stringResource(R.string.scale_weight_only), color = c.textSecondary, style = Omb.text.rowSub)
                }
                Text(stringResource(R.string.scale_confirm_required), style = Omb.text.rowSub, color = c.textSecondary)
                if (candidate.sourceId == null) {
                    Text(stringResource(R.string.scale_phone_time_short), style = Omb.text.meta, color = c.textSecondary)
                }
                if (saveFailed) Text(stringResource(R.string.lifestyle_error), color = c.error, style = Omb.text.rowSub)
                PillButton(stringResource(R.string.scale_save_own_short), { save(candidate) }, Modifier.fillMaxWidth(), enabled = !saving, large = true)
                if (candidate.fatEstimate != null) {
                    PillButton(stringResource(R.string.scale_save_weight_only),
                        { save(candidate.copy(bodyFatPercent = null, fatEstimate = null)) },
                        Modifier.fillMaxWidth(), enabled = !saving, style = PillStyle.TONAL)
                }
                PillButton(stringResource(R.string.scale_not_mine), ::leave, Modifier.fillMaxWidth(), enabled = !saving, style = PillStyle.TEXT)
            }
        } else {
            if (failed && registered != null) item {
                PillButton(stringResource(R.string.household_retry), { vm.startManual(registered) }, Modifier.fillMaxWidth(), large = true)
            }
            if (!failed) item {
                Text(stringResource(R.string.household_bia_warning), color = c.textSecondary, style = Omb.text.rowSub)
            }
            item { PillButton(stringResource(R.string.household_cancel), ::leave, Modifier.fillMaxWidth(), style = PillStyle.TEXT) }
        }
    }
}
