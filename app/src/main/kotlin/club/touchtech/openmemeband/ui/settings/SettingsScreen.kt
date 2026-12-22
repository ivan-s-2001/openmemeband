package club.touchtech.openmemeband.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.ThemeMode
import club.touchtech.openmemeband.health.HealthConnectExport
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PermissionSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.setup.SetupViewModel
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.update.UpdateState
import club.touchtech.openmemeband.updater

/** Settings by user intent; hardware configuration stays on the Devices tab. */
@Composable
fun SettingsScreen(
    features: FeaturesViewModel = viewModel(),
    health: HealthViewModel = viewModel(),
    setup: SetupViewModel = viewModel(),
    settingsVm: SettingsViewModel = viewModel(),
) {
    val navigator = nav
    val updatesEnabled = LocalContext.current.updater.enabled
    val s by features.settings.collectAsStateWithLifecycle()
    val healthProfile by features.healthProfile.collectAsStateWithLifecycle()
    val setupState by setup.state.collectAsStateWithLifecycle()
    var showDataLicenses by remember { mutableStateOf(false) }

    PushedScreen(stringResource(R.string.settings_title), onBack = { navigator.back() }) {
        settingsSection(R.string.settings_structure_personal) {
            row {
                SettingsNavRow(
                    stringResource(R.string.lifestyle_profile_goals),
                    profileSummary(s.profile, healthProfile.currentWeightKg),
                    icon = R.drawable.ic_accessibility,
                    iconContainer = Omb.colors.primaryContainer,
                    iconContent = Omb.colors.onPrimaryContainer,
                ) { navigator.push(Route.SettingsSub(SettingsPage.PROFILE)) }
            }
            row { FamilySettingsRow() }
        }

        settingsSection(R.string.settings_structure_tracking) {
            row { ReminderSettingsRow() }
            row { PhoneGpsRow(health) }
        }

        settingsSection(R.string.settings_structure_data) {
            row { HealthConnectHubRow(health) }
            row {
                val counts by produceState<Map<String, Int>?>(null) { value = health.counts() }
                val sub = counts?.let { stringResource(R.string.settings_data_summary, it["raw_files"] ?: 0, it["sleep"] ?: 0, it["workouts"] ?: 0) }
                    ?: stringResource(R.string.settings_data_hub_sub_fallback)
                SettingsNavRow(
                    stringResource(R.string.settings_data_hub_title),
                    sub,
                    icon = R.drawable.ic_history,
                    iconContainer = Omb.colors.mintContainer,
                    iconContent = Omb.colors.onMintContainer,
                ) { navigator.push(Route.SettingsSub(SettingsPage.DATA_BACKUPS)) }
            }
        }

        settingsSection(R.string.settings_section_app) {
            row { ThemeRow(s.themeMode) { mode -> features.update { it.copy(themeMode = mode) } } }
            if (updatesEnabled) row { UpdateSettingsRow() }
        }

        settingsSection(R.string.settings_structure_about) {
            row { CatalogCreditsRow { showDataLicenses = true } }
            row {
                val n = setupState.inbox.size
                SettingsNavRow(
                    stringResource(R.string.settings_developer_hub_title),
                    if (n == 0) stringResource(R.string.settings_developer_hub_sub) else pluralStringResource(R.plurals.settings_developer_hub_sub_count, n, n),
                    icon = R.drawable.ic_tune,
                    iconContainer = Omb.colors.primaryContainer,
                    iconContent = Omb.colors.onPrimaryContainer,
                ) { navigator.push(Route.SettingsSub(SettingsPage.DEVELOPER)) }
            }
        }

        item {
            Text(
                stringResource(R.string.settings_footer, settingsVm.appVersion),
                style = Omb.text.meta.copy(fontWeight = Omb.text.rowSub.fontWeight),
                color = Omb.colors.textSecondary,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            )
        }
    }

    if (showDataLicenses) CatalogCreditsSheet { showDataLicenses = false }
}

@Composable
internal fun ReminderSettingsRow() {
    val navigator = nav
    SettingsNavRow(
        stringResource(R.string.reminder_title),
        stringResource(R.string.reminder_link_hint),
        icon = R.drawable.ic_notifications,
    ) { navigator.push(Route.SettingsSub(SettingsPage.HEALTH_REMINDERS)) }
}

@Composable
internal fun UpdateSettingsRow() {
    val navigator = nav
    val updater = LocalContext.current.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val channel by updater.channel.collectAsStateWithLifecycle()
    val highlight = state is UpdateState.Available || state is UpdateState.Ready
    SettingsNavRow(
        stringResource(R.string.upd_section),
        updatesHubSummary(state, channel),
        icon = R.drawable.ic_download,
        iconContainer = if (highlight) Omb.colors.sunContainer else Omb.colors.primaryContainer,
        iconContent = if (highlight) Omb.colors.onSunContainer else Omb.colors.onPrimaryContainer,
    ) { navigator.push(Route.SettingsSub(SettingsPage.UPDATES)) }
}

@Composable
internal fun CatalogCreditsRow(open: () -> Unit) {
    SettingsNavRow(
        stringResource(R.string.nutrition_catalog_credits_title),
        null,
        icon = R.drawable.ic_public,
        iconContainer = Omb.colors.mintContainer,
        iconContent = Omb.colors.onMintContainer,
        onClick = open,
    )
}

@Composable
internal fun CatalogCreditsSheet(onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    OmbSheet(onDismiss) {
        Text(stringResource(R.string.nutrition_catalog_credits_title), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.nutrition_catalog_credits), style = Omb.text.body, color = Omb.colors.textSecondary)
        val offUrl = stringResource(R.string.nutrition_catalog_off_url)
        val stebiUrl = stringResource(R.string.nutrition_catalog_stebi_url)
        PillButton(stringResource(R.string.settings_structure_open_food_facts), { uri.openUri(offUrl) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        PillButton(stringResource(R.string.settings_structure_stebi), { uri.openUri(stebiUrl) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
    }
}

// ------------------------------------------------------------------ Theme

/** The theme choice as a row of the App group: title, then three equal pills. */
@Composable
internal fun ThemeRow(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.settings_theme), style = Omb.text.rowTitle, color = Omb.colors.text)
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeOption(R.drawable.ic_light_mode, stringResource(R.string.settings_theme_light), selected == ThemeMode.LIGHT, Modifier.weight(1f)) { onSelect(ThemeMode.LIGHT) }
            ThemeOption(R.drawable.ic_dark_mode, stringResource(R.string.settings_theme_dark), selected == ThemeMode.DARK, Modifier.weight(1f)) { onSelect(ThemeMode.DARK) }
            ThemeOption(R.drawable.ic_brightness_auto, stringResource(R.string.settings_structure_theme_auto), selected == ThemeMode.SYSTEM, Modifier.weight(1f)) { onSelect(ThemeMode.SYSTEM) }
        }
    }
}

@Composable
private fun ThemeOption(@DrawableRes icon: Int, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Omb.colors
    val bg = if (on) c.primary else c.surface
    val fg = if (on) c.onPrimary else c.text
    Column(
        modifier
            .heightIn(min = 60.dp)
            .fillMaxHeight()
            .clip(OmbShapes.inner)
            .background(bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = on }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = fg)
        Text(label, style = Omb.text.rowSub.copy(fontWeight = Omb.text.chip.fontWeight), color = fg, textAlign = TextAlign.Center)
    }
}

// ------------------------------------------------------------------ Health Connect and GPS

/** Health Connect at a glance: whether it's on, exporting, partly allowed, or not set up. Opens its page. */
@Composable
private fun HealthConnectHubRow(health: HealthViewModel) {
    val navigator = nav
    val enabled by health.healthConnectEnabledFlow.collectAsStateWithLifecycle()
    val status by health.healthConnect.collectAsStateWithLifecycle()
    val tick = rememberSettingsResumeTick()
    val availability = remember(tick) { health.healthConnectAvailability() }
    val available = availability == HealthConnectExport.Availability.AVAILABLE
    val granted by produceState(emptySet<String>(), tick, status, available) {
        value = if (available) runCatching { health.healthConnectGranted() }.getOrDefault(emptySet()) else emptySet()
    }
    val all = HealthConnectExport.PERMISSIONS.size
    val sub = when {
        !available -> stringResource(R.string.settings_hc_unavailable)
        status.running -> stringResource(R.string.settings_hc_status_exporting)
        enabled && granted.isNotEmpty() ->
            if (granted.size < all) {
                stringResource(R.string.settings_hc_status_on_partial, granted.size, all, lastExportLine(status.lastExportMillis))
            } else {
                stringResource(R.string.settings_hc_status_on, lastExportLine(status.lastExportMillis))
            }
        granted.isEmpty() -> stringResource(R.string.settings_hc_status_setup)
        else -> stringResource(R.string.settings_hc_status_off)
    }
    SettingsNavRow(
        stringResource(R.string.h_hc_title),
        sub,
        icon = R.drawable.ic_sync,
        iconContainer = if (available) Omb.colors.mintContainer else Omb.colors.surface,
        iconContent = if (available) Omb.colors.onMintContainer else Omb.colors.textSecondary,
    ) { navigator.push(Route.SettingsSub(SettingsPage.HEALTH_CONNECT)) }
}

@Composable
private fun PhoneGpsRow(health: HealthViewModel) {
    val context = LocalContext.current
    val tick = rememberSettingsResumeTick()
    val enabled by health.phoneGpsEnabledFlow.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    val backgroundLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val fineLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        refresh++
        // Android only offers "all the time" once "while in use" is granted.
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            runCatching { backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }.onFailure { context.openAppDetails() }
        }
    }
    val fine = remember(tick, refresh) { context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) }
    val background = remember(tick, refresh) { context.hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
    val sub = when {
        !enabled -> stringResource(R.string.settings_gps_off)
        fine && background -> stringResource(R.string.settings_gps_always)
        fine -> stringResource(R.string.settings_gps_in_use)
        else -> stringResource(R.string.h_gps_need_location)
    }
    SettingsSwitchRow(
        stringResource(R.string.h_gps_title),
        sub,
        checked = enabled,
        icon = R.drawable.ic_gps_fixed,
        iconContainer = Omb.colors.primaryContainer,
        iconContent = Omb.colors.onPrimaryContainer,
        onRowClick = { if (enabled && !background) asking = true else health.setPhoneGps(!enabled) },
    ) { on ->
        health.setPhoneGps(on)
        if (on && !background) asking = true
    }
    if (asking) {
        PermissionSheet(
            locationPermissionSpec(),
            onAllow = {
                asking = false
                if (!fine) {
                    fineLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                } else {
                    runCatching { backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }.onFailure { context.openAppDetails() }
                }
            },
            onDismiss = { asking = false },
        )
    }
}
