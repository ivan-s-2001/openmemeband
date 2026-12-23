package club.touchtech.openmemeband

import android.app.Application
import club.touchtech.openmemeband.backup.AppBackup
import club.touchtech.openmemeband.data.BandManager
import club.touchtech.openmemeband.data.CompanionLink
import club.touchtech.openmemeband.data.LastSeenStore
import club.touchtech.openmemeband.data.StarNudge
import club.touchtech.openmemeband.diagnostics.LogBook
import club.touchtech.openmemeband.features.FeatureHub
import club.touchtech.openmemeband.features.FeatureSettings
import club.touchtech.openmemeband.features.recoverHealthPlan
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.reminders.HealthReminders
import club.touchtech.openmemeband.reminders.ReminderStore
import club.touchtech.openmemeband.update.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class OpenMemeBandApp : Application() {
    val manager: BandManager by lazy { BandManager(this) }
    val features: FeatureHub by lazy { FeatureHub(this, manager) }
    val lastSeen: LastSeenStore by lazy { LastSeenStore(this, manager.link) }
    val starNudge: StarNudge by lazy { StarNudge(this, manager.link) }
    val updater: AppUpdater by lazy { AppUpdater(this) }

    override fun onCreate() {
        super.onCreate()
        LogBook.init(this)
        club.touchtech.openmemeband.ui.nutrition.OpenFoodFactsLookup.initialize(this)
        // Before anything opens the database or reads settings.
        AppBackup.applyPending(this)
        // Existing databases may hold one durable plan intent after a process interruption.
        // Apply it before either flavor exposes the profile. A conflict stays pending for
        // explicit review; SQLite nutrition/weight entries are never replayed.
        if (getDatabasePath("health.db").exists()) {
            runCatching { runBlocking(Dispatchers.IO) { recoverHealthPlan(FeatureSettings(this@OpenMemeBandApp), HealthStore.get(this@OpenMemeBandApp)) } }
                .onFailure { LogBook.w("Health plan recovery deferred", it) }
        }
        val reminders = ReminderStore(this).settings()
        if (reminders.enabled) runCatching { HealthReminders.configure(this, reminders) }
        if (!BuildConfig.NUTRITION_ONLY) {
            features.start()
            lastSeen
            starNudge
            CompanionLink.observeAll(this)
            manager.resumeIfEnabled()
        }
    }
}

val android.content.Context.bandManager: BandManager
    get() = (applicationContext as OpenMemeBandApp).manager

val android.content.Context.features: FeatureHub
    get() = (applicationContext as OpenMemeBandApp).features

val android.content.Context.lastSeen: LastSeenStore
    get() = (applicationContext as OpenMemeBandApp).lastSeen

val android.content.Context.starNudge: StarNudge
    get() = (applicationContext as OpenMemeBandApp).starNudge

val android.content.Context.updater: AppUpdater
    get() = (applicationContext as OpenMemeBandApp).updater
