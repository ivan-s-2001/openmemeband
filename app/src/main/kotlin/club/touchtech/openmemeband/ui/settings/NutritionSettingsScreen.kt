package club.touchtech.openmemeband.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.family.FamilyConnection
import club.touchtech.openmemeband.family.FamilyManager
import club.touchtech.openmemeband.family.FamilyRole
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.devices.ScaleRegistration
import club.touchtech.openmemeband.ui.devices.rememberScaleRegistration
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.updater

@Composable
private fun ScaleRow() {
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
private fun FamilyRow() {
    val context = LocalContext.current
    val manager = remember { FamilyManager.get(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    val navigation = nav
    val subtitle = stringResource(when {
        state.role == FamilyRole.None -> R.string.nutrition_app_family_setup
        state.pending -> R.string.family_pending
        state.connection == FamilyConnection.CONNECTED -> R.string.family_connected
        state.connection == FamilyConnection.AVAILABLE -> R.string.family_host_ready
        else -> R.string.family_offline
    })
    SettingsNavRow(stringResource(R.string.family_title), subtitle, icon = R.drawable.ic_ios_share) {
        navigation.push(Route.SettingsSub(SettingsPage.FAMILY))
    }
}

/** Only the scale and the shared family connection belong in the nutrition edition's Devices tab. */
@Composable
internal fun NutritionDevicesTab() {
    val navigation = nav
    TabScreen {
        item {
            TabHeader(stringResource(R.string.tab_devices)) {
                IconButton(onClick = { navigation.push(Route.Settings) }) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings_title), tint = Omb.colors.text)
                }
            }
        }
        item { RowGroup { row { ScaleRow() }; row { FamilyRow() } } }
    }
}

@Composable
internal fun NutritionSettingsScreen(features: FeaturesViewModel = viewModel()) {
    val navigation = nav
    val settings by features.settings.collectAsStateWithLifecycle()
    val health by features.healthProfile.collectAsStateWithLifecycle()
    val updater = LocalContext.current.updater
    var credits by remember { mutableStateOf(false) }
    PushedScreen(stringResource(R.string.settings_title), onBack = { navigation.back() }) {
        item {
            RowGroup {
                row {
                    SettingsNavRow(stringResource(R.string.lifestyle_profile_goals),
                        profileSummary(settings.profile, health.currentWeightKg), R.drawable.ic_accessibility) {
                        navigation.push(Route.SettingsSub(SettingsPage.PROFILE))
                    }
                }
                row { ScaleRow() }
                row { FamilyRow() }
            }
        }
        item {
            RowGroup {
                row {
                    SettingsNavRow(stringResource(R.string.settings_data_hub_title), stringResource(R.string.backup_sub), R.drawable.ic_history) {
                        navigation.push(Route.SettingsSub(SettingsPage.DATA_BACKUPS))
                    }
                }
                row { SettingsNavRow(stringResource(R.string.nutrition_catalog_credits_title), null, R.drawable.ic_public) { credits = true } }
                if (updater.enabled) row {
                    SettingsNavRow(stringResource(R.string.upd_section), null, R.drawable.ic_download) {
                        navigation.push(Route.SettingsSub(SettingsPage.UPDATES))
                    }
                }
            }
        }
    }
    if (credits) {
        val uri = LocalUriHandler.current
        OmbSheet({ credits = false }) {
            Text(stringResource(R.string.nutrition_catalog_credits_title), style = Omb.text.sheetTitle, color = Omb.colors.text)
            Text(stringResource(R.string.nutrition_catalog_credits), style = Omb.text.body, color = Omb.colors.textSecondary)
            val offUrl = stringResource(R.string.nutrition_catalog_off_url)
            val stebiUrl = stringResource(R.string.nutrition_catalog_stebi_url)
            PillButton(offUrl, { uri.openUri(offUrl) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            PillButton(stebiUrl, { uri.openUri(stebiUrl) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        }
    }
}

@Composable
internal fun NutritionBackupsPage() {
    val navigation = nav
    PushedScreen(stringResource(R.string.settings_data_hub_title), onBack = { navigation.back() }) {
        item { RowGroup { row { BackupRow() }; row { RestoreRow() } } }
    }
}
