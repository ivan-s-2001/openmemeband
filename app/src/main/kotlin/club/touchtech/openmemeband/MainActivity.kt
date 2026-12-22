package club.touchtech.openmemeband

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.family.FamilyManager
import club.touchtech.openmemeband.reminders.ReminderLinks
import club.touchtech.openmemeband.ui.AppShell
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.theme.OpenMemeBandTheme
import club.touchtech.openmemeband.ui.theme.isAppDark

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // "Add to band QR codes" from another app's share sheet; only once, not again after rotation.
        if (savedInstanceState == null && !ReminderLinks.take(intent)) SharedToApp.take(intent)
        setContent {
            val features: FeaturesViewModel = viewModel()
            val settings by features.settings.collectAsStateWithLifecycle()
            OpenMemeBandTheme(darkTheme = isAppDark(settings.themeMode)) {
                AppShell(startOnSetup = false)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        FamilyManager.get(this).start()
    }

    override fun onResume() {
        super.onResume()
        FamilyManager.get(this).resumeBackgroundIfEnabled()
    }

    override fun onStop() {
        FamilyManager.get(this).stop()
        super.onStop()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (!ReminderLinks.take(intent)) SharedToApp.take(intent)
    }
}
