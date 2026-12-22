package club.touchtech.openmemeband.ui.features

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.bandManager
import club.touchtech.openmemeband.features
import club.touchtech.openmemeband.features.FeatureState
import club.touchtech.openmemeband.features.WeatherFeed
import club.touchtech.openmemeband.features.WeatherPlace
import club.touchtech.openmemeband.health.HealthProfile
import club.touchtech.openmemeband.health.currentHealthProfile
import club.touchtech.openmemeband.protocol.features.SettingKind
import club.touchtech.openmemeband.protocol.features.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppEntry(val packageName: String, val label: String)

sealed interface PlaceSearch {
    data object Idle : PlaceSearch
    data object Searching : PlaceSearch
    data class Results(val places: List<WeatherPlace>) : PlaceSearch
    data class Error(val message: String) : PlaceSearch
}

class FeaturesViewModel(application: Application) : AndroidViewModel(application) {
    private val hub = application.features
    private val connection = application.bandManager.connection

    val settings: StateFlow<FeatureState> = hub.state
    val profileSyncStatus = hub.profileSyncStatus
    val healthProfile: StateFlow<HealthProfile> = combine(
        hub.state.map { it.profile }.distinctUntilChanged(), hub.health.store.bodyChanges,
    ) { profile, _ ->
        try { hub.health.store.currentHealthProfile(profile) } catch (e: CancellationException) { throw e } catch (_: Exception) { HealthProfile(profile, null) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HealthProfile(null, null))
    private fun <T> feature(factory: () -> T): Lazy<T> = lazy(factory).also { if (!BuildConfig.NUTRITION_ONLY) it.value }
    val recentApps by feature { hub.notifications.recentApps }
    val wearingMode by feature { hub.find.wearingMode }
    val weather by feature { hub.weather.snapshot }
    val weatherError by feature { hub.weather.lastError }
    val bandApps by feature { hub.files.apps }
    val navigation by feature { hub.navigation.status }
    val quickReplies by feature { hub.calls.quickReplies }
    val bandSettings by feature { hub.bandSettings.values }
    val unsupportedSettings by feature { hub.bandSettings.unsupported }
    val noAnswerSettings by feature { hub.bandSettings.noAnswer }

    private val _apps = MutableStateFlow<List<AppEntry>?>(null)

    /** Launchable apps, loaded on first use of the picker. */
    val apps: StateFlow<List<AppEntry>?> = _apps.asStateFlow()

    private val _search = MutableStateFlow<PlaceSearch>(PlaceSearch.Idle)
    val search: StateFlow<PlaceSearch> = _search.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)

    /** One-shot result messages. */
    val toast: StateFlow<String?> = _toast.asStateFlow()

    fun update(change: (FeatureState) -> FeatureState) = hub.update(change)

    internal suspend fun saveWeightGoal(direction: club.touchtech.openmemeband.features.BodyGoalDirection?, targetKg: Double?,
        paceKgPerWeek: Double?, motivation: Boolean) = hub.saveWeightGoal(direction, targetKg, paceKgPerWeek, motivation)

    /** Starred contacts with a number: what "favourite contacts" would send. */
    suspend fun starredCount(): Int = withContext(Dispatchers.IO) { hub.contacts.starredCount() }

    fun loadApps() {
        if (_apps.value != null) return
        viewModelScope.launch {
            _apps.value = withContext(Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION") // the flags overload is API 33+
                pm.queryIntentActivities(launcher, 0)
                    .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                    .filter { it.packageName != getApplication<Application>().packageName }
                    .distinctBy { it.packageName }
                    .sortedBy { it.label.lowercase() }
            }
        }
    }

    fun setAppAllowed(packageName: String, allowed: Boolean) =
        update { it.copy(allowedApps = if (allowed) it.allowedApps + packageName else it.allowedApps - packageName) }

    fun searchPlaces(query: String) {
        if (query.isBlank()) return
        _search.value = PlaceSearch.Searching
        viewModelScope.launch {
            _search.value = runCatching { WeatherFeed.search(query) }
                .fold({ PlaceSearch.Results(it) }, { PlaceSearch.Error(it.message ?: it.javaClass.simpleName) })
        }
    }

    fun clearSearch() {
        _search.value = PlaceSearch.Idle
    }

    fun sendWeatherNow() {
        viewModelScope.launch {
            hub.weather.pushFresh(force = true)
            _toast.value = when {
                hub.weather.lastError.value != null -> getApplication<Application>().getString(R.string.legacy_weather_error, hub.weather.lastError.value.orEmpty())
                !connection.isReady -> getApplication<Application>().getString(R.string.legacy_feature_toast_1)
                else -> getApplication<Application>().getString(R.string.legacy_feature_toast_2)
            }
        }
    }

    fun probeDisplay() = hub.probeDisplay()

    init {
        if (!BuildConfig.NUTRITION_ONLY) viewModelScope.launch { hub.schedule.messages.collect { _toast.value = it } }
    }

    /** The switch, and "Answer call" added to or removed from the band's quick replies to match. */
    fun setAnswerFromBand(on: Boolean) {
        update { it.copy(answerFromBand = on) }
        hub.calls.syncAnswerEntry(on, force = true)
    }

    fun setQuickReplies(replies: List<String>) {
        _toast.value = if (hub.calls.setQuickReplies(replies)) getApplication<Application>().getString(R.string.legacy_feature_toast_3) else getApplication<Application>().getString(R.string.legacy_feature_toast_4)
    }

    /** [raw] is the band's setting with the user's change patched in. */
    fun writeSetting(kind: SettingKind, raw: ByteArray) {
        if (!hub.bandSettings.write(kind, raw)) _toast.value = getApplication<Application>().getString(R.string.legacy_feature_toast_4)
    }

    fun retrySetting(kind: SettingKind) = hub.bandSettings.retry(kind)

    fun matchPhoneLanguage() {
        val code = hub.bandSettings.matchPhoneLanguage()
        if (code != null) update { it.copy(bandLanguage = code) }
        _toast.value = if (code != null) getApplication<Application>().getString(R.string.legacy_feature_toast_5) else getApplication<Application>().getString(R.string.legacy_feature_toast_4)
    }

    fun saveProfile(profile: UserProfile) {
        viewModelScope.launch {
            try {
                hub.saveHealthProfile(profile)
                _toast.value = getApplication<Application>().getString(R.string.lifestyle_profile_saved)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _toast.value = getApplication<Application>().getString(R.string.lifestyle_error)
            }
        }
    }

    fun toastShown() {
        _toast.value = null
    }
}
