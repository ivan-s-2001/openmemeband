package club.touchtech.openmemeband.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import club.touchtech.openmemeband.BuildConfig
import java.time.LocalDate

/** What a metric detail screen shows. */
enum class Metric { STEPS, HEART_RATE, STRESS, SPO2, CALORIES }

/** The band-side health settings and other Settings sub-pages. */
enum class SettingsPage {
    FAMILY,
    HEALTH_REMINDERS,
    HEALTH_TRACKING,
    CONNECTION,
    DATA_BACKUPS,
    UPDATES,
    DEVELOPER,
    HEART_RATE,
    SLEEP_TRACKING,
    BLOOD_OXYGEN,
    STRESS,
    PROFILE,
    PROFILE_PERSONAL,
    PROFILE_ASSESSMENT,
    PROFILE_BODY,
    PROFILE_ACTIVITY,
    PROFILE_NUTRITION,
    HEALTH_CONNECT,
    SYNCED_DATA,
    IMPORT_MI_FITNESS,
    INSPECTOR,
}

/** Screens pushed over the tabs (no bottom bar). */
sealed interface Route {
    // Health
    data class Recap(val date: LocalDate = LocalDate.now()) : Route
    data object Sleep : Route
    data object BodyMeasurements : Route
    data object BloodPressure : Route
    data class Nutrition(val date: LocalDate = LocalDate.now()) : Route
    data object NutritionFlow : Route
    data object NutritionImport : Route
    data object ProfileQuestionnaire : Route
    data class MetricDetail(val metric: Metric) : Route
    data class Workout(val start: Long) : Route
    data object ManualWorkout : Route
    data class ManualWorkoutExercise(val blockId: String, val exerciseId: String) : Route
    data class TrainingSession(val sessionId: String) : Route
    data object DeviceWorkouts : Route
    data object TrainingExercises : Route
    data object TrainingPrograms : Route
    data class TrainingProgram(val programId: String?, val planDate: LocalDate? = null) : Route
    data class TrainingSchedule(val date: LocalDate = LocalDate.now()) : Route
    data object TrainingHistory : Route
    data object GymMembership : Route
    data class TrainingExercise(val exerciseId: String) : Route

    // Devices
    data object BandDevice : Route
    data object ScaleDevice : Route
    data object ScaleWeighing : Route
    data object Alarms : Route
    data object Tasks : Route
    data object WorldClocks : Route
    data object FacesApps : Route
    data object Navigation : Route
    data object QrCodes : Route
    data object DisplayLock : Route
    data object BandLayout : Route
    data object WeatherMusic : Route
    data object Cycle : Route

    // Alerts
    data object Alerts : Route
    data object AppPicker : Route
    data object AppRulesList : Route
    data class AppRules(val packageName: String) : Route
    data object QuickReplies : Route
    data object FavouriteContacts : Route
    data object SosContacts : Route

    // Settings and setup
    data object Settings : Route
    data class SettingsSub(val page: SettingsPage) : Route
    data object Setup : Route
}

/**
 * The app's navigation state: the selected tab and a stack of pushed screens. Kept in an
 * activity-scoped ViewModel, so it survives rotation; after process death the app reopens on Today.
 */
class Navigator : ViewModel() {
    var tab by mutableStateOf(if (BuildConfig.NUTRITION_ONLY) Tab.NUTRITION else Tab.TODAY)
        private set
    val stack = mutableStateListOf<Route>()

    /** Setup is the root (no tabs) until a band and key are saved. */
    var setupRoot by mutableStateOf(false)

    val top: Route? get() = stack.lastOrNull()

    private var manualMeasurementEditingState by mutableStateOf(false)
    val manualMeasurementEditing: Boolean get() = manualMeasurementEditingState

    fun setManualMeasurementEditing(editing: Boolean) { manualMeasurementEditingState = editing }

    fun pushAutomaticScale(): Boolean {
        if (manualMeasurementEditingState) return false
        push(Route.ScaleWeighing)
        return true
    }

    fun select(tab: Tab) {
        manualMeasurementEditingState = false
        stack.clear()
        this.tab = editionTab(tab, BuildConfig.NUTRITION_ONLY)
    }

    var nutritionDateRequest by mutableStateOf<LocalDate?>(null)
        private set

    fun openNutrition(date: LocalDate) {
        nutritionDateRequest = date
        select(Tab.NUTRITION)
    }

    fun consumeNutritionDate() {
        nutritionDateRequest = null
    }

    fun push(route: Route) {
        if (BuildConfig.NUTRITION_ONLY && (route == Route.DeviceWorkouts || route is Route.Workout)) return
        if (route == Route.ManualWorkout || route is Route.ManualWorkoutExercise) {
            val previous = stack.indexOfLast { it == Route.ManualWorkout || it is Route.ManualWorkoutExercise }
            if (previous >= 0) {
                while (stack.lastIndex > previous) stack.removeAt(stack.lastIndex)
                if (stack[previous] != route) stack[previous] = route
                return
            }
        }
        if (stack.lastOrNull() != route) stack.add(route)
    }

    /** Returns false when there was nothing to pop (the system should handle Back). */
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        if (stack.removeAt(stack.lastIndex) in setOf(Route.BodyMeasurements, Route.BloodPressure)) manualMeasurementEditingState = false
        return true
    }

    /** Leaves Setup for the tabs, e.g. once the key is saved. */
    fun finishSetup() {
        setupRoot = false
        stack.removeAll { it == Route.Setup }
        tab = if (BuildConfig.NUTRITION_ONLY) Tab.NUTRITION else Tab.TODAY
    }
}

val LocalNav = staticCompositionLocalOf<Navigator> { error("No Navigator") }

/** The app's navigator, for pushing screens from anywhere in the UI. */
val nav: Navigator
    @Composable get() = LocalNav.current
