package club.touchtech.openmemeband.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.family.FamilyConnection
import club.touchtech.openmemeband.family.FamilyManager
import club.touchtech.openmemeband.family.FamilyRole
import club.touchtech.openmemeband.features.ThemeMode
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.devices.ScaleRegistration
import club.touchtech.openmemeband.ui.devices.rememberScaleRegistration
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.update.UpdateStatusRow
import club.touchtech.openmemeband.updater

@Composable
internal fun ScaleSettingsRow() {
    val context = LocalContext.current
    val registration = remember(context) { ScaleRegistration(context) }
    val scale = rememberScaleRegistration(registration)
    val navigation = nav
    SettingsNavRow(stringResource(R.string.devices_scale), stringResource(if (scale != null) R.string.scale_added_status else R.string.devices_scale_not_added),
        icon = R.drawable.ic_scale, iconContainer = Omb.colors.mintContainer, iconContent = Omb.colors.onMintContainer) {
        navigation.push(Route.ScaleDevice)
    }
}

@Composable
internal fun FamilySettingsRow() {
    val context = LocalContext.current
    val manager = remember { FamilyManager.get(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    val navigation = nav
    val subtitle = stringResource(when {
        state.role == FamilyRole.None -> R.string.nutrition_profile_family_connect
        state.conflicts.isNotEmpty() || state.productConflicts.isNotEmpty() || state.rejectedDish != null -> R.string.nutrition_profile_family_attention
        state.pending -> R.string.nutrition_profile_family_pending
        state.connection == FamilyConnection.CONNECTED && state.viaBluetooth -> R.string.family_bluetooth_connected
        state.connection == FamilyConnection.CONNECTED -> R.string.family_connected
        state.connection == FamilyConnection.AVAILABLE -> R.string.family_host_ready
        else -> R.string.family_offline
    })
    SettingsNavRow(stringResource(R.string.family_title), subtitle, icon = R.drawable.ic_ios_share) {
        navigation.push(Route.SettingsSub(SettingsPage.FAMILY))
    }
}

/** Shared profile footer. No navigation hop for basic app preferences. The legacy
 * settings route remains safe for restored navigation, but the normal lite profile exposes
 * these sections directly. Full edition keeps its existing dedicated Settings screen. */
internal fun LazyListScope.nutritionAppSettingsSections(theme: ThemeMode, updatesEnabled: Boolean, onTheme: (ThemeMode) -> Unit) {
    item(key = "profile_app_title") { SectionTitle(stringResource(R.string.nutrition_profile_app)) }
    item(key = "profile_app_theme") { RowGroup { row { ThemeRow(theme, onTheme) } } }
    if (updatesEnabled) item(key = "profile_app_updates") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.upd_section))
            RowGroup {
                row { UpdateStatusRow() }
                row { UpdateAutoCheckRow() }
            }
        }
    }
    item(key = "profile_app_data") {
        val navigation = nav
        var credits by rememberSaveable { mutableStateOf(false) }
        RowGroup {
            row {
                SettingsNavRow(stringResource(R.string.settings_data_hub_title), stringResource(R.string.backup_sub), R.drawable.ic_history) {
                    navigation.push(Route.SettingsSub(SettingsPage.DATA_BACKUPS))
                }
            }
            row { CatalogCreditsRow { credits = true } }
        }
        if (credits) CatalogCreditsSheet { credits = false }
    }
    // A signed build's update row already displays the installed version.
    if (!updatesEnabled) item(key = "profile_app_version") {
        Text(stringResource(R.string.settings_footer, BuildConfig.VERSION_NAME), style = Omb.text.meta,
            color = Omb.colors.textSecondary, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    }
}

@Composable
internal fun NutritionSettingsScreen(features: FeaturesViewModel = viewModel()) {
    val navigation = nav
    val s by features.settings.collectAsStateWithLifecycle()
    val updatesEnabled = LocalContext.current.updater.enabled
    PushedScreen(stringResource(R.string.settings_title), onBack = { navigation.back() }) {
        nutritionAppSettingsSections(s.themeMode, updatesEnabled) { mode -> features.update { it.copy(themeMode = mode) } }
    }
}

@Composable
internal fun NutritionBackupsPage() {
    val navigation = nav
    PushedScreen(stringResource(R.string.settings_data_hub_title), onBack = { navigation.back() }) {
        settingsSection(R.string.settings_data_section_backup) { row { BackupRow() }; row { RestoreRow() } }
    }
}
