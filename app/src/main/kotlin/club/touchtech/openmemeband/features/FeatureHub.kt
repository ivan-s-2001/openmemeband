package club.touchtech.openmemeband.features

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.data.BandManager
import club.touchtech.openmemeband.data.LinkState
import club.touchtech.openmemeband.diagnostics.LogBook
import club.touchtech.openmemeband.health.HealthHub
import club.touchtech.openmemeband.health.commitHealthPlan
import club.touchtech.openmemeband.health.currentHealthProfile
import club.touchtech.openmemeband.health.recordBodyMeasurement
import club.touchtech.openmemeband.lastSeen
import club.touchtech.openmemeband.protocol.features.DeviceSettings
import club.touchtech.openmemeband.protocol.features.Incoming
import club.touchtech.openmemeband.protocol.features.SettingKind
import club.touchtech.openmemeband.protocol.features.UserProfile
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns every band feature beyond the link itself, routes what the band sends to the right one,
 * and lets each push its state after login.
 */
class FeatureHub(private val context: Context, private val manager: BandManager) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> LogBook.w("Feature task failed", e) },
    )
    val store = FeatureSettings(context)
    val state: StateFlow<FeatureState> = store.state.stateIn(scope, SharingStarted.Eagerly, FeatureState())
    private val current: () -> FeatureState = { state.value }

    private val connection = manager.connection

    /** What the saved band has answered before, so features it doesn't offer stay hidden. */
    // Full builds retain their original eager construction; the nutrition app creates only the local data it uses.
    private fun <T> feature(factory: () -> T): Lazy<T> = lazy(factory).also { if (!BuildConfig.NUTRITION_ONLY) it.value }

    val support by feature {
        BandSupport(
            context,
            scope,
            manager.settings.settings.map { it.band?.address },
            context.lastSeen.value.map { it.model },
        )
    }
    val notifications by feature { NotificationForwarder(context, connection, scope, current) }
    val calls by feature { CallAlerts(context, connection, current) }
    val find by feature { FindAndSilent(context, connection, scope, current) }
    val weather by feature { WeatherFeed(context, connection, scope, current, ::update) }
    val music by feature { MusicControl(context, connection, current) }
    val alarms by feature { BandAlarms(connection) }
    val schedule by feature { BandSchedule(connection, scope) { connection.capabilities.value?.tasks } }
    val bandSettings by feature { BandSettingsSync(connection, scope, support) { connection.capabilities.value } }
    val icons by feature { AppIcons(context, connection) { notifications.recentApps.value + state.value.allowedApps } }
    val files by feature { BandFiles(context, connection, scope) { icons.busy } }
    val bandApps by feature { BandAppLink(connection, scope, files.apps) }
    val navigation by feature { MapsNavigation(context, bandApps, scope, current) }
    val qrCodes by feature { QrCodes(context, bandApps, scope) }
    val health by feature { HealthHub(context, connection, scope) }
    val calendar by feature { CalendarFeed(context, connection, scope, current) }
    val contacts by feature { BandContacts(context, connection, scope, current) }
    val sos by feature { EmergencyContacts(connection, scope, support) }
    val cycle by feature { CycleTracker(context, connection, scope) { cycleAllowed(state.value) } }
    val camera by feature { CameraRemoteSwitch(connection, scope, support) }

    private var holidayAsks = 0

    private val ringerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (connection.isReady) find.sendSilentMode()
        }
    }

    /** When the phone's language changes, the band follows. */
    private val localeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (connection.isReady) syncLanguage()
        }
    }

    /** Sends the phone's language if it differs from what we last sent. */
    private fun syncLanguage() {
        val code = bandSettings.phoneLanguage()
        if (code == state.value.bandLanguage) return
        if (bandSettings.matchPhoneLanguage() != null) update { it.copy(bandLanguage = code) }
    }

    enum class ProfileSyncStatus { OFF, WAITING, REQUESTED, UNSUPPORTED_WEIGHT }
    private val _profileSyncStatus = MutableStateFlow(ProfileSyncStatus.OFF)
    val profileSyncStatus = _profileSyncStatus.asStateFlow()
    private val profileSyncMutex = Mutex()
    private var lastProfilePacket: ByteArray? = null

    /** Sync strictly when the existing profile-and-goals sharing switch is enabled.
     * The wire payload is a projection; a measured weight never overwrites the local baseline.
     * Suppress repeated identical writes during the same authenticated connection. */
    private suspend fun sendProfile(): Boolean = profileSyncMutex.withLock {
        // Never send a mixed profile after an interrupted plan save.
        try {
            if (recoverHealthPlan(store, health.store) != null) return@withLock false
        } catch (e: CancellationException) { throw e } catch (e: Exception) { LogBook.w("Health plan recovery deferred", e); return@withLock false }
        val snapshot = store.current()
        if (!snapshot.sendGoalsToBand) {
            _profileSyncStatus.value = ProfileSyncStatus.OFF
            lastProfilePacket = null
            return@withLock false
        }
        if (!connection.isReady || snapshot.profile == null) {
            _profileSyncStatus.value = ProfileSyncStatus.WAITING
            return@withLock false
        }
        val projection = try {
            health.store.currentHealthProfile(snapshot.profile).forBand(snapshot.activityTargets)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _profileSyncStatus.value = ProfileSyncStatus.WAITING
            return@withLock false
        }
        if (projection == null) {
            _profileSyncStatus.value = ProfileSyncStatus.UNSUPPORTED_WEIGHT
            return@withLock false
        }
        // Settings can have changed during the local disk read.
        val latestSettings = store.current()
        if (latestSettings.profile != snapshot.profile || !latestSettings.sendGoalsToBand ||
            latestSettings.activityTargets != snapshot.activityTargets) return@withLock false
        val packet = DeviceSettings.userInfo(projection)
        if (lastProfilePacket?.contentEquals(packet) == true) return@withLock true
        val sent = connection.send(packet, "profile and goals")
        if (sent) lastProfilePacket = packet
        _profileSyncStatus.value = if (sent) ProfileSyncStatus.REQUESTED else ProfileSyncStatus.WAITING
        sent
    }

    /** Local profile edit plus an actual manual measurement when weight changes.
     * Hold the projection gate until both local stores are up to date; no intermediate
     * Bluetooth write with old demographics and new weight. */
    suspend fun saveHealthProfile(profile: UserProfile) = profileSyncMutex.withLock {
        recoverHealthPlan(store, health.store)
        val existing = store.current().profile
        val current = withContext(Dispatchers.IO) { health.store.currentHealthProfile(existing) }
        current.manualWeightChange(profile.weightKg.toDouble(), Instant.now().epochSecond)?.let { measurement ->
            withContext(Dispatchers.IO) { health.store.recordBodyMeasurement(measurement) }
        }
        store.update { state ->
            state.copy(profile = profile.copy(weightKg = state.profile?.weightKg ?: profile.weightKg))
        }
    }

    /** A lightweight weight-screen edit changes only the canonical goal, never the personal profile. */
    internal suspend fun saveWeightGoal(direction: BodyGoalDirection?, targetKg: Double?, paceKgPerWeek: Double?,
        motivation: Boolean) = profileSyncMutex.withLock {
        recoverHealthPlan(store, health.store)
        val existing = store.current()
        val observed = withContext(Dispatchers.IO) { health.store.currentHealthProfile(existing.profile) }
        val latest = observed.latestBody
        val age = existing.profile?.birthday?.let { Period.between(it, LocalDate.now()).years }
        require(weightTargetAllowed(direction, targetKg, age, existing.profile?.heightCm, observed.currentWeightKg, existing.lifestyleGoals))
        val now = Instant.now().epochSecond
        val baseline = latest?.let { WeightGoalBaseline(it.weightKg, it.timestamp) }
        store.update { state ->
            state.copy(lifestyleGoals = state.lifestyleGoals.reviseWeightGoal(direction, targetKg, paceKgPerWeek, now, baseline)
                .copy(weightMotivationEnabled = motivation))
        }
    }

    /** Recover before a questionnaire reads its editable snapshot. */
    internal suspend fun recoverHealthPlanForUi(): String? = profileSyncMutex.withLock {
        recoverHealthPlan(store, health.store)
    }

    /** SQLite weight, today's nutrition and durable recovery intent commit atomically.
     * The pending intent applies only DataStore fields via compare-and-merge. */
    internal suspend fun saveHealthPlan(profile: UserProfile, weightKg: Double, manualWeight: Boolean,
        goals: HealthLifestyleGoals, nutrition: NutritionSettings, effective: NutritionTargets) = profileSyncMutex.withLock {
        // A new explicit save may replace a conflicting previous intent, but only after
        // recovery has determined that applying it would overwrite newer profile values.
        val conflict = recoverHealthPlan(store, health.store)
        val existingState = store.current()
        val existing = existingState.profile
        val today = LocalDate.now()
        val age = Period.between(profile.birthday, today).years
        if (goals.bodyDirection == BodyGoalDirection.LOSE || goals.bodyDirection == BodyGoalDirection.GAIN) {
            require(age in 20..120)
            require(goals.targetWeightKg == null || weightTargetAllowed(goals.bodyDirection, goals.targetWeightKg,
                age, profile.heightCm, weightKg, existingState.lifestyleGoals))
        }
        val current = withContext(Dispatchers.IO) { health.store.currentHealthProfile(existing) }
        val now = Instant.now().epochSecond
        val measurement = if (manualWeight) current.manualWeightChange(weightKg, now) else {
            require(current.currentWeightKg?.let { kotlin.math.abs(it - weightKg) < 0.05 } == true)
            null
        }
        val personal = existing?.copy(heightCm = profile.heightCm, birthday = profile.birthday, sex = profile.sex) ?: profile
        val revised = existingState.lifestyleGoals.reviseWeightGoal(goals.bodyDirection, goals.targetWeightKg,
            goals.paceKgPerWeek, now, WeightGoalBaseline(weightKg, now)).copy(activityLevel = goals.activityLevel)
        val journal = HealthPlanJournal(UUID.randomUUID().toString(), existing, existingState.lifestyleGoals, personal, revised)
        withContext(Dispatchers.IO) { health.store.commitHealthPlan(journal, conflict, measurement, nutrition, effective, today) }
        check(recoverHealthPlan(store, health.store) == null) { "A newer profile edit requires review" }
    }

    fun start() {
        calls.start()
        find.start()
        music.start()
        ContextCompat.registerReceiver(
            context,
            ringerReceiver,
            IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_EXPORTED,
        )
        ContextCompat.registerReceiver(context, localeReceiver, IntentFilter(Intent.ACTION_LOCALE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        manager.addReporter(::report)
        health.start()
        calendar.start()
        contacts.start()
        // 0.0.16 kept a phone copy of the band's to-dos; the band is the only store now.
        scope.launch { listOf("todos.json", "todos.json.tmp").forEach { File(context.filesDir, it).delete() } }

        scope.launch {
            connection.incoming.collect { event ->
                runCatching { dispatch(event) }.onFailure { LogBook.w("Handling ${event.javaClass.simpleName} failed", it) }
            }
        }
        scope.launch {
            connection.ready.collect {
                // Give the band a moment after login; it sends its own burst of requests first.
                delay(POST_LOGIN_DELAY_MS)
                runCatching { weather.onReady() }.onFailure { LogBook.w("Weather setup failed", it) }
                runCatching { find.sendSilentMode() }
                runCatching { alarms.refresh() }
                runCatching { schedule.refresh() }
                runCatching { files.refresh() }
                // The camera read goes after the settings reads: the band drops a second System request sent in a burst.
                runCatching { bandSettings.refreshAll { runCatching { camera.onReady() } } }
                runCatching { calls.onReady() }
                runCatching { sendProfile() }
                runCatching { syncLanguage() }
                runCatching { calendar.onReady() }.onFailure { LogBook.w("Calendar sync failed", it) }
                runCatching { contacts.onReady() }.onFailure { LogBook.w("Contacts sync failed", it) }
                runCatching { sos.onReady() }.onFailure { LogBook.w("SOS read failed", it) }
                runCatching { cycle.onReady() }.onFailure { LogBook.w("Cycle sync failed", it) }
                runCatching { health.onReady() }.onFailure { LogBook.w("Activity sync start failed", it) }
            }
        }
        scope.launch {
            manager.link.collect {
                if (it !is LinkState.Connected) {
                    profileSyncMutex.withLock {
                        lastProfilePacket = null
                        _profileSyncStatus.value = if (state.value.sendGoalsToBand) ProfileSyncStatus.WAITING else ProfileSyncStatus.OFF
                    }
                    alarms.onDisconnected()
                    schedule.onDisconnected()
                    files.onDisconnected()
                    bandApps.onDisconnected()
                    bandSettings.onDisconnected()
                    icons.reset()
                    health.onDisconnected()
                    calendar.onDisconnected()
                    contacts.onDisconnected()
                    sos.onDisconnected()
                    cycle.onDisconnected()
                    camera.onDisconnected()
                }
            }
        }
        scope.launch {
            // Refresh while connected; the band also asks on its own (10/3).
            while (true) {
                delay(WEATHER_REFRESH_MS)
                if (connection.isReady) weather.pushFresh()
            }
        }
        scope.launch {
            // Weather place or units changed (follow mode moves the place too): redo the band setup right away.
            state.distinctUntilChangedBy { Triple(it.weatherOn, it.weatherPlace, it.fahrenheit) }.drop(1).collect {
                // onReady re-reads the band's list; its answer triggers one push (fetching if the place changed).
                if (connection.isReady) weather.onReady()
            }
        }
    }

    init {
        if (!BuildConfig.NUTRITION_ONLY) {
            scope.launch {
                state.distinctUntilChangedBy { it.calendarOn }.drop(1).collect { calendar.refresh() }
            }
            scope.launch {
                state.distinctUntilChangedBy { it.favouritesOn }.drop(1).collect { contacts.refresh() }
            }
            scope.launch {
                // Body writes have their own revision; ordinary band-health syncs do not re-read/re-send profile.
                val projectionInputs = state.map { Triple(it.profile, it.sendGoalsToBand, it.activityTargets) }.distinctUntilChanged()
                combine(projectionInputs, health.store.bodyChanges) { _, _ -> Unit }.collect { sendProfile() }
            }
            scope.launch {
                // Profile no longer male: cycle tracking may send again (it stops by itself the other way).
                state.distinctUntilChangedBy { cycleAllowed(it) }.drop(1).collect { if (cycleAllowed(it) && connection.isReady) cycle.onReady() }
            }
        }
    }

    /**
     * Developer probe for the display settings the Band 10 doesn't answer: logs the capability word
     * and reads always-on display, raise to wake and sleep mode again, one at a time. Codes only.
     */
    fun probeDisplay(): Boolean {
        if (!connection.isReady) return false
        val caps = connection.capabilities.value
        LogBook.i("Probe: capabilities ${caps ?: "none"}; always-on display bit ${caps?.alwaysOnDisplay ?: "unknown"}, tasks bit ${caps?.tasks ?: "unknown"}")
        bandSettings.probe(listOf(SettingKind.ALWAYS_ON_DISPLAY, SettingKind.RAISE_TO_WAKE, SettingKind.SLEEP_MODE))
        return true
    }

    fun update(change: (FeatureState) -> FeatureState) {
        scope.launch { store.update(change) }
    }

    private fun dispatch(event: Incoming) {
        when (event) {
            is Incoming.DismissedOnBand, is Incoming.OpenOnPhone -> notifications.onBand(event)
            is Incoming.UploadAnswer -> if (files.awaitingUploadAnswer) files.onBand(event) else icons.onBand(event)
            is Incoming.IconRequest -> if (files.busy) LogBook.i("Skipped an icon request during a face/app upload") else icons.onBand(event)
            is Incoming.IconQuery -> icons.onBand(event)
            Incoming.UploadCancelled, is Incoming.FaceList, is Incoming.FaceAnswer, is Incoming.FacePrepared, is Incoming.FaceInstalled,
            is Incoming.AppList -> {
                files.onBand(event)
                bandApps.onBand(event)
                navigation.onBandAppsChanged()
            }
            is Incoming.AppPrepared, is Incoming.AppChanged -> files.onBand(event)
            is Incoming.AppStatusRequest, is Incoming.AppMessage -> bandApps.onBand(event)
            Incoming.RejectCall, Incoming.MuteCall, is Incoming.SmsReply, is Incoming.CannedReplies -> calls.onBand(event)
            Incoming.BandFound, is Incoming.FindPhone, Incoming.SilentModeQuery, is Incoming.SilentModeSet, is Incoming.WearingMode ->
                find.onBand(event)
            is Incoming.WeatherRequest, is Incoming.WeatherLocations -> weather.onBand(event)
            Incoming.MusicRequest, is Incoming.MediaButton -> music.onBand(event)
            is Incoming.AlarmList, is Incoming.AlarmsChanged -> alarms.onBand(event)
            is Incoming.WorldClockList, is Incoming.WorldClocksChanged, is Incoming.TaskList, is Incoming.TasksChanged, is Incoming.TaskMarked ->
                schedule.onBand(event)
            is Incoming.EmergencyInfo, is Incoming.EmergencyChanged, is Incoming.SosHelp, Incoming.SosHelpEnded -> sos.onBand(event)
            is Incoming.CycleRecords -> cycle.onBand(event)
            is Incoming.Ignored -> Unit // read and left unanswered on purpose, see the specs
            is Incoming.VibrationList, is Incoming.VibrationPlayed -> Unit // only asked for by the 0.0.20-alpha1 probe
            is Incoming.Setting -> bandSettings.onBand(event)
            is Incoming.Ack -> {
                bandSettings.onBand(event)
                camera.onBand(event)
                if (event.status != null && event.status != 0) LogBook.w("Band answered ${event.type}/${event.subtype} with status ${event.status}")
            }
            is Incoming.HolidayCalendarRequest -> holidayAsks++ // deliberately unanswered, see the spec
            is Incoming.ScreenOnForNotifications -> LogBook.i("Band setting: $event")
            is Incoming.ActivityFileIds, is Incoming.Realtime, is Incoming.Workout -> health.onBand(event)
            is Incoming.ContactLookup -> contacts.onBand(event)
            is Incoming.CameraRemoteState -> camera.onBand(event)
        }
    }

    private fun report(): List<String> =
        notifications.report() + calls.report() + find.report() + weather.report() + music.report() + alarms.report() + schedule.report() + icons.report() + files.report() + bandApps.report() + navigation.report() + qrCodes.report() + bandSettings.report() + health.report() +
            calendar.report() + contacts.report() + sos.report() + cycle.report() + camera.report() + support.report() +
            listOf(
                "Holiday calendar requests (unanswered on purpose): $holidayAsks",
                "Profile saved: ${state.value.profile != null}; band language last sent: ${state.value.bandLanguage ?: "never"}",
            )

    companion object {
        /** Cycle tracking shows and sends unless the saved profile says male (1). */
        fun cycleAllowed(state: FeatureState): Boolean = state.profile?.sex != MALE

        private const val MALE = 1
        private const val POST_LOGIN_DELAY_MS = 1_500L
        private const val WEATHER_REFRESH_MS = 30 * 60_000L
    }
}
