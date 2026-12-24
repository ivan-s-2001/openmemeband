package club.touchtech.openmemeband.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.Shared
import club.touchtech.openmemeband.SharedToApp
import club.touchtech.openmemeband.ui.alerts.AlertsScreen
import club.touchtech.openmemeband.ui.alerts.AppPickerScreen
import club.touchtech.openmemeband.ui.alerts.AppRulesListScreen
import club.touchtech.openmemeband.ui.alerts.AppRulesScreen
import club.touchtech.openmemeband.ui.alerts.FavouriteContactsScreen
import club.touchtech.openmemeband.ui.alerts.QuickRepliesScreen
import club.touchtech.openmemeband.ui.band.AlarmsScreen
import club.touchtech.openmemeband.ui.band.BandTab
import club.touchtech.openmemeband.ui.band.FacesAppsScreen
import club.touchtech.openmemeband.ui.band.QrCodesScreen
import club.touchtech.openmemeband.ui.band.TasksScreen
import club.touchtech.openmemeband.ui.band.WorldClocksScreen
import club.touchtech.openmemeband.ui.bandsettings.BandLayoutScreen
import club.touchtech.openmemeband.ui.bandsettings.DisplayLockScreen
import club.touchtech.openmemeband.ui.bandsettings.NavigationScreen
import club.touchtech.openmemeband.ui.bandsettings.WeatherMusicScreen
import club.touchtech.openmemeband.ui.components.ChartBackdrop
import club.touchtech.openmemeband.ui.components.ChartFocus
import club.touchtech.openmemeband.ui.components.LocalChartFocus
import club.touchtech.openmemeband.ui.components.LocalChartLayer
import club.touchtech.openmemeband.ui.components.OmbSnackbar
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.lists.CycleScreen
import club.touchtech.openmemeband.ui.lists.SosContactsScreen
import club.touchtech.openmemeband.ui.nav.LocalNav
import club.touchtech.openmemeband.ui.nav.Navigator
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.Tab
import club.touchtech.openmemeband.ui.nav.editionTabs
import club.touchtech.openmemeband.ui.settings.SettingsScreen
import club.touchtech.openmemeband.ui.settings.SettingsSubScreen
import club.touchtech.openmemeband.ui.settings.SetupFlowScreen
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.today.MetricDetailScreen
import club.touchtech.openmemeband.ui.today.TodayTab
import club.touchtech.openmemeband.ui.trends.SleepScreen
import club.touchtech.openmemeband.ui.trends.TrendsTab
import club.touchtech.openmemeband.ui.update.UpdateHost
import club.touchtech.openmemeband.ui.workouts.WorkoutDetailScreen
import club.touchtech.openmemeband.ui.workouts.WorkoutsTab
import kotlin.coroutines.cancellation.CancellationException

/** Shows a short message at the bottom of the app (the designs' snackbar). */
val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> { error("No snackbar host") }

/** How many floating action buttons are on screen; while there's one, snackbars sit above it. */
val LocalFabCount = staticCompositionLocalOf<androidx.compose.runtime.MutableIntState> { error("No FAB counter") }

/** A pushed screen and how deep in the stack it is (1 = right on top of a tab). */
private data class PushedEntry(val depth: Int, val route: Route)

private const val PUSH_MS = 400
private const val POP_MS = 350

/** How far the screen underneath shifts aside, as a share of the width. */
private const val UNDER_SHIFT = 0.3f

/** Material's emphasized easing: a quick start and a long, soft landing. */
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Which pushed screens are drawn and how far the move between them has got. One number places
 * everything, so a move cut short by the next one (Back, then straight into another screen) can't
 * leave a screen half way.
 */
@Stable
private class ScreenSlide(start: PushedEntry?) {
    /** The screen on show, or the one being moved to. Null is the tabs. */
    var to by mutableStateOf(start)
        private set

    /** The screen being left, while [moving]. */
    var from by mutableStateOf<PushedEntry?>(null)
        private set

    var moving by mutableStateOf(false)
        private set

    /** 0 with [from] in place, 1 with [to] in place. */
    private val progress = Animatable(1f)

    /** Going deeper (or swapping one screen for another), as against going back. */
    private val forward get() = to.let { it != null && it.depth >= (from?.depth ?: 0) }

    /** Where [entry] sits, in screen widths: 0 in place, 1 fully off at the end side. */
    fun offsetOf(entry: PushedEntry): Float {
        if (!moving) return 0f
        val p = progress.value
        return if (forward) {
            if (entry == to) 1f - p else -UNDER_SHIFT * p
        } else {
            if (entry == from) p else -UNDER_SHIFT * (1f - p)
        }
    }

    /** How covered the tabs are, 0..1. */
    val covered: Float
        get() = when {
            !moving -> if (to != null) 1f else 0f
            from == null -> progress.value
            to == null -> 1f - progress.value
            else -> 1f
        }

    /** Where the screen stood when a back swipe took hold of it: not 0 if it was still coming in. */
    private var swipeFrom = 0f

    /** A back swipe has begun on [top], uncovering [below]. */
    suspend fun startSwipe(top: PushedEntry?, below: PushedEntry?) {
        // Caught while still sliding in over [below]: the swipe carries on from where it is.
        swipeFrom = if (moving && to == top && from == below) 1f - progress.value else 0f
        from = top
        to = below
        moving = true
        progress.snapTo(swipeFrom)
    }

    suspend fun swipeTo(fraction: Float) = progress.snapTo(swipeFrom + (1f - swipeFrom) * fraction.coerceIn(0f, 1f))

    /** Moves to [entry], the screen the navigator now has on top, from wherever things are. */
    suspend fun settle(entry: PushedEntry?) {
        when {
            // Already there, or on the way (a back swipe that went through).
            entry == to -> if (!moving) return
            // Turned around mid-move: a back swipe let go, or Back during a push.
            moving && entry == from -> {
                from = to
                to = entry
                progress.snapTo(1f - progress.value)
            }
            else -> {
                from = to
                to = entry
                moving = true
                progress.snapTo(0f)
            }
        }
        val left = 1f - progress.value
        val spec = when {
            // Picked up part way: finish in the time that part would take, slowing to a stop.
            left < 1f -> tween((POP_MS * left).toInt(), easing = LinearOutSlowInEasing)
            forward -> tween(PUSH_MS, easing = Emphasized)
            else -> tween<Float>(POP_MS, easing = FastOutSlowInEasing)
        }
        progress.animateTo(1f, spec)
        moving = false
        from = null
    }
}

private val tabs = editionTabs(BuildConfig.NUTRITION_ONLY).map { tab ->
    val (label, icon) = when (tab) {
        Tab.TODAY -> R.string.tab_today to R.drawable.ic_nav_today
        Tab.TRENDS -> if (BuildConfig.NUTRITION_ONLY) R.string.nutrition_app_weight to R.drawable.ic_scale else R.string.tab_trends to R.drawable.ic_nav_trends
        Tab.WORKOUTS -> R.string.tab_workouts_short to R.drawable.ic_nav_workouts
        Tab.NUTRITION -> R.string.nutrition_title to R.drawable.ic_restaurant
        Tab.DEVICES -> R.string.tab_devices to R.drawable.ic_nav_devices
        Tab.PROFILE -> R.string.profile_title to R.drawable.ic_nav_profile
    }
    Triple(tab, label, icon)
}

/**
 * Five tabs (Today, Trends, Workouts, Nutrition, Devices); everything else is pushed over them without the
 * bottom bar. Until a band and key are saved, Setup is shown instead of the tabs.
 */
@Composable
fun AppShell(startOnSetup: Boolean) {
    val navigator: Navigator = viewModel()
    val profileQuestionnaire: club.touchtech.openmemeband.ui.settings.ProfileQuestionnaireViewModel = viewModel()
    val questionnairePresent = Route.ProfileQuestionnaire in navigator.stack
    LaunchedEffect(questionnairePresent) {
        if (!questionnairePresent) profileQuestionnaire.discard()
    }
    val initialised = rememberSaveable { booleanArrayOf(false) }
    if (!initialised[0]) {
        navigator.setupRoot = startOnSetup && !BuildConfig.NUTRITION_ONLY
        initialised[0] = true
    }
    val snackbar = remember { SnackbarHostState() }
    val fabs = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val saveable = rememberSaveableStateHolder()
    SnackbarBridge(snackbar)
    UpdateHost()
    club.touchtech.openmemeband.ui.devices.ScaleWatchHost(navigator)
    // Shared from another app: open QR codes, which takes the picture or text.
    val shared by SharedToApp.pending.collectAsState()
    LaunchedEffect(shared, navigator.setupRoot) {
        if (shared != null && !navigator.setupRoot) {
            val nutrition = shared is Shared.Nutrition
            if (BuildConfig.NUTRITION_ONLY && !nutrition) { SharedToApp.consume(); return@LaunchedEffect }
            val destination = if (nutrition) Route.NutritionImport else Route.QrCodes
            if (navigator.top != destination) {
                navigator.select(if (nutrition) Tab.NUTRITION else Tab.DEVICES)
                navigator.push(destination)
            }
        }
    }
    val reminder by club.touchtech.openmemeband.reminders.ReminderLinks.pending.collectAsState()
    LaunchedEffect(reminder, navigator.setupRoot) {
        if (reminder != null && !navigator.setupRoot) {
            when (reminder) {
                club.touchtech.openmemeband.reminders.ReminderDestination.WEIGHT -> {
                    if (BuildConfig.NUTRITION_ONLY) navigator.select(Tab.TRENDS)
                    else {
                        navigator.select(Tab.TODAY)
                        navigator.push(Route.BodyMeasurements)
                    }
                }
                club.touchtech.openmemeband.reminders.ReminderDestination.NUTRITION -> navigator.openNutrition(java.time.LocalDate.now())
                club.touchtech.openmemeband.reminders.ReminderDestination.ACTIVITY -> if (!BuildConfig.NUTRITION_ONLY) navigator.select(Tab.TODAY)
                club.touchtech.openmemeband.reminders.ReminderDestination.TRAINING -> navigator.select(Tab.WORKOUTS)
                club.touchtech.openmemeband.reminders.ReminderDestination.TRAINING_REVIEW -> {
                    navigator.select(Tab.WORKOUTS)
                    navigator.push(Route.TrainingHistory)
                }
                club.touchtech.openmemeband.reminders.ReminderDestination.PRESSURE -> if (!BuildConfig.NUTRITION_ONLY) {
                    navigator.select(Tab.TODAY)
                    navigator.push(Route.BloodPressure)
                }
                club.touchtech.openmemeband.reminders.ReminderDestination.SLEEP -> if (!BuildConfig.NUTRITION_ONLY) {
                    navigator.select(Tab.TODAY)
                    navigator.push(Route.Sleep)
                }
                null -> Unit
            }
            club.touchtech.openmemeband.reminders.ReminderLinks.consume()
        }
    }
    val entry = navigator.top?.let { PushedEntry(navigator.stack.size, it) }
    val slide = remember { ScreenSlide(entry) }
    val chartFocus = remember { ChartFocus() }
    // How far a back swipe has got, 0..1; below zero while there is none.
    var backSwipe by remember { mutableFloatStateOf(-1f) }
    PredictiveBackHandler(enabled = navigator.stack.isNotEmpty() && navigator.top != Route.ProfileQuestionnaire) { swipe ->
        try {
            swipe.collect { backSwipe = it.progress }
            backSwipe = -1f
            navigator.back()
        } catch (e: CancellationException) {
            backSwipe = -1f
            throw e
        }
    }
    // Read through this, so the shell isn't recomposed for every step of the swipe.
    val swiping by remember { derivedStateOf { backSwipe >= 0f } }
    LaunchedEffect(entry, swiping) {
        if (swiping) {
            // The screen follows the swipe, showing what Back would return to.
            val below = navigator.stack.getOrNull(navigator.stack.lastIndex - 1)?.let { PushedEntry(navigator.stack.size - 1, it) }
            slide.startSwipe(entry, below)
            snapshotFlow { backSwipe }.collect { if (it >= 0f) slide.swipeTo(it) }
        } else {
            slide.settle(entry)
        }
    }

    CompositionLocalProvider(
        LocalNav provides navigator,
        LocalSnackbar provides snackbar,
        LocalFabCount provides fabs,
        LocalChartFocus provides chartFocus,
    ) {
        Box(Modifier.fillMaxSize().background(Omb.colors.surface)) {
            val top = navigator.top
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val dir = if (rtl) -1f else 1f
            // The tab stays composed under a pushed screen, so its scroll position survives Back. It
            // shifts aside a little as a screen comes in over it.
            Column(Modifier.fillMaxSize()
                .then(if (entry != null || slide.moving) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier)
                .graphicsLayer { translationX = -dir * size.width * UNDER_SHIFT * slide.covered }) {
                Box(Modifier.weight(1f)) {
                    if (navigator.setupRoot) {
                        SetupFlowScreen(asRoot = true)
                    } else {
                        // Each tab keeps its saveable state (scroll position, expanded rows) when you switch away.
                        val tab = navigator.tab
                        saveable.SaveableStateProvider("tab:${tab.name}") {
                            when (tab) {
                                Tab.TODAY -> TodayTab()
                                Tab.TRENDS -> if (BuildConfig.NUTRITION_ONLY) club.touchtech.openmemeband.ui.measurements.MeasurementsScreen(body = true, asTab = true) else TrendsTab()
                                Tab.WORKOUTS -> WorkoutsTab()
                                Tab.NUTRITION -> club.touchtech.openmemeband.ui.nutrition.NutritionScreen(initialDate = navigator.nutritionDateRequest, asTab = true)
                                Tab.DEVICES -> club.touchtech.openmemeband.ui.devices.DevicesTab()
                                Tab.PROFILE -> club.touchtech.openmemeband.ui.settings.ProfilePage(asTab = true)
                            }
                        }
                    }
                }
                if (!navigator.setupRoot) BottomBar(navigator.tab) { navigator.select(it) }
            }
            // Pushed screens slide in from the end over what they cover, which shifts aside a little;
            // Back slides them out the way they came. The deeper screen is always the one on top.
            val layers = listOfNotNull(slide.from.takeIf { slide.moving }, slide.to).distinct().sortedBy { it.depth }
            val surface = Omb.colors.surface
            layers.forEach { shown ->
                key(shown) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationX = dir * size.width * slide.offsetOf(shown) }
                            .then(if (shown != entry) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier)
                            .background(surface)
                            // Touches on a screen's empty parts stop here, not on what it covers.
                            .pointerInput(Unit) {},
                    ) {
                        // Keyed by stack position, so a screen you come back to keeps its scroll position.
                        saveable.SaveableStateProvider("route:${shown.depth}:${shown.route}") {
                            CompositionLocalProvider(LocalChartLayer provides shown) { RouteScreen(shown.route) }
                        }
                        // A screen on its way out (or being covered) takes no taps: a second Back on one
                        // sliding away would pop the screen under it too. Laid over it, so it gets them first.
                        if (slide.moving && shown != slide.to) {
                            Box(
                                Modifier.matchParentSize().pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                                    }
                                },
                            )
                        }
                    }
                }
            }
            // Forget the saved state of screens that were popped, so reopening one starts fresh. Waits
            // until the slide has caught up with the stack and stopped, so the popped screen is gone
            // (it saves its state once more as it goes) and one pushed again meanwhile is left alone.
            val live = navigator.stack.mapIndexed { i, r -> "route:${i + 1}:$r" }.toSet()
            val seen = remember { mutableSetOf<String>() }
            val settled = !slide.moving && slide.to == entry
            LaunchedEffect(live, settled) {
                seen.addAll(live)
                if (!settled) return@LaunchedEffect
                (seen - live).forEach { saveable.removeState(it) }
                seen.retainAll(live)
            }
            ChartBackdrop(chartFocus)
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(
                    start = 16.dp,
                    end = 16.dp,
                    // Above the bottom bar on a tab, above the add button where there is one.
                    bottom = when {
                        top == null -> 88.dp
                        fabs.intValue > 0 -> 96.dp
                        else -> 16.dp
                    },
                ),
            ) { OmbSnackbar(it) }
        }
    }
}

@Composable
private fun RouteScreen(route: Route) {
    when (route) {
        is Route.Recap -> club.touchtech.openmemeband.ui.recap.RecapScreen(route.date)
        Route.Sleep -> SleepScreen()
        Route.BodyMeasurements -> club.touchtech.openmemeband.ui.measurements.MeasurementsScreen(body = true)
        Route.BloodPressure -> club.touchtech.openmemeband.ui.measurements.MeasurementsScreen(body = false)
        is Route.Nutrition -> club.touchtech.openmemeband.ui.nutrition.NutritionScreen(initialDate = route.date)
        Route.NutritionFlow -> club.touchtech.openmemeband.ui.nutrition.NutritionFlowScreen()
        Route.NutritionImport -> club.touchtech.openmemeband.ui.nutrition.NutritionImportScreen()
        Route.ProfileQuestionnaire -> club.touchtech.openmemeband.ui.settings.ProfileQuestionnaireScreen()
        Route.BandDevice -> BandTab()
        Route.ScaleDevice -> club.touchtech.openmemeband.ui.devices.ScaleDeviceScreen()
        Route.ScaleWeighing -> club.touchtech.openmemeband.ui.devices.ScaleWeighingScreen()
        is Route.MetricDetail -> MetricDetailScreen(route.metric)
        is Route.Workout -> if (!BuildConfig.NUTRITION_ONLY) WorkoutDetailScreen(route.start)
        Route.ManualWorkout -> club.touchtech.openmemeband.ui.workouts.ManualWorkoutScreen()
        is Route.ManualWorkoutExercise -> club.touchtech.openmemeband.ui.workouts.ManualWorkoutScreen(exerciseRoute = route)
        is Route.TrainingSession -> club.touchtech.openmemeband.ui.workouts.TrainingSessionScreen(route.sessionId)
        Route.DeviceWorkouts -> if (!BuildConfig.NUTRITION_ONLY) club.touchtech.openmemeband.ui.workouts.DeviceWorkoutsScreen()
        Route.TrainingExercises -> club.touchtech.openmemeband.ui.workouts.TrainingExercisesScreen()
        Route.TrainingPrograms -> club.touchtech.openmemeband.ui.workouts.TrainingProgramsScreen()
        is Route.TrainingProgram -> club.touchtech.openmemeband.ui.workouts.TrainingProgramScreen(route.programId, route.planDate)
        is Route.TrainingSchedule -> club.touchtech.openmemeband.ui.workouts.TrainingScheduleScreen(route.date)
        Route.TrainingHistory -> club.touchtech.openmemeband.ui.workouts.TrainingHistoryScreen()
        Route.GymMembership -> club.touchtech.openmemeband.ui.workouts.GymMembershipScreen()
        is Route.TrainingExercise -> club.touchtech.openmemeband.ui.workouts.TrainingExerciseScreen(route.exerciseId)
        Route.Alarms -> AlarmsScreen()
        Route.Tasks -> TasksScreen()
        Route.WorldClocks -> WorldClocksScreen()
        Route.FacesApps -> FacesAppsScreen()
        Route.Navigation -> NavigationScreen()
        Route.QrCodes -> QrCodesScreen()
        Route.DisplayLock -> DisplayLockScreen()
        Route.BandLayout -> BandLayoutScreen()
        Route.WeatherMusic -> WeatherMusicScreen()
        Route.Cycle -> CycleScreen()
        Route.Alerts -> AlertsScreen()
        Route.AppPicker -> AppPickerScreen()
        Route.AppRulesList -> AppRulesListScreen()
        is Route.AppRules -> AppRulesScreen(route.packageName)
        Route.QuickReplies -> QuickRepliesScreen()
        Route.FavouriteContacts -> FavouriteContactsScreen()
        Route.SosContacts -> SosContactsScreen()
        Route.Settings -> if (BuildConfig.NUTRITION_ONLY) club.touchtech.openmemeband.ui.settings.NutritionSettingsScreen() else SettingsScreen()
        is Route.SettingsSub -> SettingsSubScreen(route.page)
        Route.Setup -> SetupFlowScreen(asRoot = false)
    }
}

/** The designs' 80 dp navigation bar: pill indicator behind the selected icon. */
@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val measure = rememberTextMeasurer()
        val labelWidth = with(density) { (((maxWidth - 8.dp) / tabs.size) - 8.dp).coerceAtLeast(0.dp).roundToPx() }
        val compactBar = density.fontScale >= 1.3f && maxWidth / tabs.size <= 84.dp
        Row(
            Modifier
                .fillMaxWidth()
                .background(Omb.colors.surfaceContainer)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .heightIn(min = 80.dp)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { (tab, @StringRes label, @DrawableRes icon) ->
                val on = tab == selected
                val fullLabel = stringResource(label)
                val shortLabel = stringResource(when (tab) {
                    Tab.TODAY -> R.string.nav_compact_today
                    Tab.TRENDS -> if (BuildConfig.NUTRITION_ONLY) R.string.nutrition_app_weight else R.string.nav_compact_trends
                    Tab.WORKOUTS -> R.string.nav_compact_sport
                    Tab.NUTRITION -> R.string.nav_compact_food
                    Tab.DEVICES -> R.string.nav_compact_devices
                    Tab.PROFILE -> R.string.nav_compact_profile
                })
                val style = Omb.text.navLabel.copy(fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Bold)
                val abbreviated = compactBar ||
                    measure.measure(AnnotatedString(fullLabel), style = style, softWrap = false, maxLines = 1).size.width > labelWidth
                val shownLabel = if (abbreviated) shortLabel else fullLabel
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Tab) { onSelect(tab) }
                        .semantics {
                            this.selected = on
                            if (abbreviated) contentDescription = fullLabel
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.width(56.dp).height(32.dp).clip(CircleShape).background(if (on) Omb.colors.primaryContainer else Omb.colors.surfaceContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = if (on) Omb.colors.onPrimaryContainer else Omb.colors.textSecondary)
                    }
                    Text(
                        shownLabel,
                        modifier = if (abbreviated) Modifier.clearAndSetSemantics {} else Modifier,
                        style = style,
                        color = if (on) Omb.colors.text else Omb.colors.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Turns the view models' one-off messages into snackbars. */
@Composable
private fun SnackbarBridge(host: SnackbarHostState) {
    val features: FeaturesViewModel = viewModel()
    val a by features.toast.collectAsStateWithLifecycle()
    LaunchedEffect(a) {
        a?.let {
            features.toastShown()
            host.showSnackbar(it)
        }
    }
    if (!BuildConfig.NUTRITION_ONLY) {
        val health: HealthViewModel = viewModel()
        val b by health.toast.collectAsStateWithLifecycle()
        LaunchedEffect(b) {
            b?.let {
                health.toastShown()
                host.showSnackbar(it)
            }
        }
    }
}
