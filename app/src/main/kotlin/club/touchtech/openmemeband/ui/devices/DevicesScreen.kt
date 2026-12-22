package club.touchtech.openmemeband.ui.devices

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.data.LinkState
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.recordBodyMeasurement
import club.touchtech.openmemeband.ui.LocalSnackbar
import club.touchtech.openmemeband.ui.band.CardMode
import club.touchtech.openmemeband.ui.band.bandModelName
import club.touchtech.openmemeband.ui.band.cardMode
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.ScaleDeviceActions
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.setup.SetupViewModel
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.today.SummaryTile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DevicesTab(setup: SetupViewModel = viewModel()) {
    val context = LocalContext.current
    val registration = remember(context) { ScaleRegistration(context) }
    val scale = rememberScaleRegistration(registration)
    val automatic = rememberScaleAutomatic(registration)
    val state by setup.state.collectAsStateWithLifecycle()
    val navigator = nav
    val c = Omb.colors
    val link = state.link as? LinkState.Connected
    val hasBand = state.band != null
    val hasScale = scale != null
    val status = when (cardMode(state)) {
        CardMode.Connected -> link?.battery?.levelPercent?.let { stringResource(R.string.devices_band_battery, it) }
            ?: stringResource(R.string.devices_connected)
        CardMode.NotSetUp -> stringResource(R.string.devices_setup_incomplete)
        CardMode.Stopped -> stringResource(R.string.devices_not_connected)
        CardMode.Busy -> stringResource(R.string.devices_connecting)
        is CardMode.Error -> stringResource(R.string.devices_connection_error)
    }
    TabScreen {
        item {
            TabHeader(stringResource(R.string.tab_devices), stringResource(R.string.devices_subtitle), subtitleIcon = null) {
                IconButton(onClick = { navigator.push(Route.Settings) }) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings_title), tint = c.text)
                }
            }
        }
        if (hasBand || hasScale) {
            item { SectionTitle(stringResource(R.string.devices_my_devices)) }
            if (hasBand) item {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    SummaryTile(
                        R.drawable.ic_watch, stringResource(R.string.devices_band),
                        bandModelName(link?.info?.model, state.band?.name) ?: stringResource(R.string.band_your_band),
                        status, c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f),
                    ) { navigator.push(Route.BandDevice) }
                }
            }
            if (scale != null) item {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    SummaryTile(
                        R.drawable.ic_scale, stringResource(R.string.devices_scale),
                        stringResource(R.string.household_scale_title),
                        stringResource(if (automatic) R.string.devices_saved_scale_status else R.string.scale_manual_status),
                        c.mintContainer, c.onMintContainer, Modifier.weight(1f),
                    ) { navigator.push(Route.ScaleDevice) }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.devices_add_section)) }
        if (!hasBand) item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                SummaryTile(
                    R.drawable.ic_watch, stringResource(R.string.devices_band),
                    stringResource(R.string.devices_add_band), stringResource(R.string.devices_band_hint),
                    c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f),
                ) { navigator.push(Route.Setup) }
            }
        }
        if (!hasScale) item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                SummaryTile(
                    R.drawable.ic_scale, stringResource(R.string.devices_scale),
                    stringResource(R.string.devices_add_scale), stringResource(R.string.household_scale_title),
                    c.mintContainer, c.onMintContainer, Modifier.weight(1f),
                ) { navigator.push(Route.ScaleDevice) }
            }
        }
        // No fictional connected state or unsupported pairing action for an unidentified PICOOC model.
        item {
            Column(
                Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.devices_pressure_monitor), style = Omb.text.cardTitle, color = c.text)
                Text(stringResource(R.string.devices_pressure_unavailable), style = Omb.text.body, color = c.textSecondary)
            }
        }
    }
}

@Composable
fun ScaleDeviceScreen() {
    val questionnaire: club.touchtech.openmemeband.ui.settings.ProfileQuestionnaireViewModel = viewModel()
    val context = LocalContext.current
    val registration = remember(context) { ScaleRegistration(context) }
    val scale = rememberScaleRegistration(registration)
    val automatic = rememberScaleAutomatic(registration)
    val navigator = nav
    LaunchedEffect(scale, navigator.top) {
        if (scale != null && navigator.top == Route.ScaleDevice && Route.ProfileQuestionnaire in navigator.stack &&
            questionnaire.scaleRequest == club.touchtech.openmemeband.ui.settings.WizardScaleRequest.REGISTERING) {
            // The chosen device is now genuinely registered; the wizard resumes its requested measurement.
            navigator.back()
        }
    }
    var confirming by remember { mutableStateOf(false) }
    PushedScreen(stringResource(R.string.devices_scale), onBack = { navigator.back() }) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(OmbShapes.hero).background(Omb.colors.mintContainer).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_scale), null, tint = Omb.colors.onMintContainer)
                Text(stringResource(R.string.household_scale_title), style = Omb.text.cardTitle, color = Omb.colors.onMintContainer)
                Text(
                    stringResource(if (scale != null) R.string.scale_added_status else R.string.devices_scale_not_added),
                    style = Omb.text.body, color = Omb.colors.onMintContainer,
                )
            }
        }
        item {
            ScaleDeviceActions()
        }
        if (scale != null) item {
            club.touchtech.openmemeband.ui.components.RowGroup {
                row {
                    club.touchtech.openmemeband.ui.components.SwitchListRow(
                        stringResource(R.string.scale_automatic_title), stringResource(R.string.scale_automatic_explain),
                        checked = automatic, icon = R.drawable.ic_scale, onChange = registration::setAutomatic,
                    )
                }
            }
        }
        if (scale != null) item {
            Text(stringResource(R.string.household_bia_warning), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        if (scale != null) item {
            PillButton(
                stringResource(R.string.devices_forget_scale),
                onClick = { confirming = true },
                modifier = Modifier.fillMaxWidth(),
                style = PillStyle.TEXT,
            )
        }
    }
    if (confirming) OmbDialog(
        onDismiss = { confirming = false },
        title = { Text(stringResource(R.string.devices_forget_scale)) },
        confirmButton = {
            PillButton(stringResource(R.string.devices_remove), onClick = { registration.forget(); confirming = false })
        },
        dismissButton = {
            PillButton(stringResource(R.string.lifestyle_cancel), onClick = { confirming = false }, style = PillStyle.TEXT)
        },
    ) {
        Text(stringResource(R.string.devices_forget_explain))
    }
}
