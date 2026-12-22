package club.touchtech.openmemeband.ui.settings

import androidx.compose.runtime.Composable
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.family.FamilyPage
import club.touchtech.openmemeband.ui.nav.SettingsPage

/** One Settings sub-page, pushed over Settings. */
@Composable
fun SettingsSubScreen(page: SettingsPage) {
    when (page) {
        SettingsPage.FAMILY -> FamilyPage()
        SettingsPage.HEALTH_REMINDERS -> HealthRemindersPage()
        SettingsPage.HEALTH_TRACKING -> HealthTrackingPage()
        SettingsPage.CONNECTION -> ConnectionPage()
        SettingsPage.DATA_BACKUPS -> if (BuildConfig.NUTRITION_ONLY) NutritionBackupsPage() else DataBackupsPage()
        SettingsPage.UPDATES -> UpdatesPage()
        SettingsPage.DEVELOPER -> DeveloperPage()
        SettingsPage.HEART_RATE -> HeartRatePage()
        SettingsPage.SLEEP_TRACKING -> SleepTrackingPage()
        SettingsPage.BLOOD_OXYGEN -> BloodOxygenPage()
        SettingsPage.STRESS -> StressPage()
        SettingsPage.PROFILE -> ProfilePage()
        SettingsPage.PROFILE_PERSONAL -> ProfilePersonalPage()
        SettingsPage.PROFILE_ASSESSMENT -> ProfileAssessmentPage()
        SettingsPage.PROFILE_BODY -> ProfileBodyPage()
        SettingsPage.PROFILE_ACTIVITY -> if (BuildConfig.NUTRITION_ONLY) ManualWorkoutGoalPage() else ProfileActivityPage()
        SettingsPage.PROFILE_NUTRITION -> ProfileNutritionPage()
        SettingsPage.HEALTH_CONNECT -> HealthConnectPage()
        SettingsPage.SYNCED_DATA -> SyncedDataPage()
        SettingsPage.IMPORT_MI_FITNESS -> ImportMiFitnessPage()
        SettingsPage.INSPECTOR -> InspectorPage()
    }
}
