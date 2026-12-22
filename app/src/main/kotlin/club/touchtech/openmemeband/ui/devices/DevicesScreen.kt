package club.touchtech.openmemeband.ui.devices

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.ScaleDeviceActions
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.setup.SetupViewModel
import club.touchtech.openmemeband.ui.theme.Omb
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
            item {
                RowGroup {
                    if (hasBand) row {
                        NavRow(
                            bandModelName(link?.info?.model, state.band?.name) ?: stringResource(R.string.band_your_band),
                            status, R.drawable.ic_watch,
                        ) { navigator.push(Route.BandDevice) }
                    }
                    if (scale != null) row {
                        NavRow(
                            stringResource(R.string.household_scale_title),
                            stringResource(if (automatic) R.string.devices_saved_scale_status else R.string.scale_manual_status),
                            R.drawable.ic_scale, iconContainer = c.mintContainer, iconContent = c.onMintContainer,
                        ) { navigator.push(Route.ScaleDevice) }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.devices_add_section)) }
        item {
            RowGroup {
                if (!hasBand) row {
                    NavRow(stringResource(R.string.devices_add_band), stringResource(R.string.devices_band_hint),
                        R.drawable.ic_watch) { navigator.push(Route.Setup) }
                }
                if (!hasScale) row {
                    NavRow(stringResource(R.string.devices_add_scale), stringResource(R.string.household_scale_title),
                        R.drawable.ic_scale, iconContainer = c.mintContainer, iconContent = c.onMintContainer,
                    ) { navigator.push(Route.ScaleDevice) }
                }
                // Informational only: there is no verified pairing path for the unidentified model.
                row {
                    ListRow(
                        stringResource(R.string.devices_pressure_monitor), stringResource(R.string.devices_pressure_unavailable),
                    )
                }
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
            RowGroup {
                row {
                    ListRow(
                        stringResource(R.string.household_scale_title),
                        stringResource(if (scale != null) R.string.scale_added_status else R.string.devices_scale_not_added),
                        leading = {
                            club.touchtech.openmemeband.ui.components.IconTile(
                                R.drawable.ic_scale, Omb.colors.mintContainer, Omb.colors.onMintContainer,
                            )
                        },
                    )
                }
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
                row {
                    club.touchtech.openmemeband.ui.components.DeleteButton(stringResource(R.string.devices_forget_scale),
                        onClick = { confirming = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }
        if (scale != null) item {
            Text(stringResource(R.string.household_bia_warning), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
    }
    if (confirming) OmbDialog(
        onDismiss = { confirming = false },
        title = { Text(stringResource(R.string.devices_forget_scale)) },
        confirmButton = {
            DeleteButton(stringResource(R.string.devices_remove), { registration.forget(); confirming = false }, confirmed = true)
        },
        dismissButton = {
            PillButton(stringResource(R.string.lifestyle_cancel), onClick = { confirming = false }, style = PillStyle.TEXT)
        },
    ) {
        Text(stringResource(R.string.devices_forget_explain))
    }
}
