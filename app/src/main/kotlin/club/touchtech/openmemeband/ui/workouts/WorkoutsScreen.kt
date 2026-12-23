package club.touchtech.openmemeband.ui.workouts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColor
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.bandManager
import club.touchtech.openmemeband.data.LinkState
import club.touchtech.openmemeband.features.FeatureSettings
import club.touchtech.openmemeband.health.ActivitySyncer
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.PhoneGps
import club.touchtech.openmemeband.health.RouteExport
import club.touchtech.openmemeband.health.SportCodes
import club.touchtech.openmemeband.health.Sports
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.components.chartCard
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.LiveWatch
import kotlinx.coroutines.delay

/** No card open (the user closed it). */
private const val NONE = -1L

/** The default: the newest workout in the list is open. */
private const val NEWEST = 0L

/** Main training tab: local training first, imported device workouts remain immediately reachable. */
@Composable
fun WorkoutsTab(
    health: HealthViewModel? = if (BuildConfig.NUTRITION_ONLY) null else viewModel(),
    manual: ManualTrainingViewModel = viewModel(),
) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val store = remember(context) { FeatureSettings(context) }
    val goalSettings by store.state.collectAsStateWithLifecycle(initialValue = null)
    val today = java.time.LocalDate.now()
    val actual = if (BuildConfig.NUTRITION_ONLY) {
        state?.history?.let { sessions ->
            club.touchtech.openmemeband.training.uniqueWorkoutDays(
                sessions.map { club.touchtech.openmemeband.training.TrainingInterval(it.startMillis, it.endMillis, false) },
                java.time.ZoneId.systemDefault(),
            )[today] ?: 0
        }
    } else {
        val todayVm: club.touchtech.openmemeband.ui.today.TodayViewModel = viewModel()
        club.touchtech.openmemeband.ui.today.dayExtrasOf(todayVm, today)?.inputs?.workouts
    }
    val gps = health?.gps?.collectAsStateWithLifecycle()?.value
    val synced = health?.workouts?.collectAsStateWithLifecycle()?.value
    if (health != null && !BuildConfig.NUTRITION_ONLY) {
        val link by context.bandManager.link.collectAsStateWithLifecycle()
        LaunchedEffect(link is LinkState.Connected) { if (link is LinkState.Connected) health.syncIfStale() }
    }
    var selectedDate by rememberSaveable { mutableStateOf(today.toString()) }
    val date = java.time.LocalDate.parse(selectedDate)
    val gym = state
    val draft = gym?.draft
    val weekStart = trainingWeek(date).first()
    val weekWorkouts = if (health != null && !BuildConfig.NUTRITION_ONLY) key(weekStart) {
        val flow = remember(health, weekStart) { health.workoutsForWeek(weekStart) }
        flow.collectAsStateWithLifecycle(initialValue = null).value
    } else emptyList()
    val deviceDays = remember(weekWorkouts) { weekWorkouts.orEmpty().map { trainingDay(it.start * 1000) }.toSet() }
    val marks = remember(gym, deviceDays) { trainingMarks(gym, deviceDays) }
    val history = gym?.history.orEmpty().filter { trainingDay(it.startMillis) == date }.sortedByDescending { it.startMillis }
    val appointments = gym?.appointments.orEmpty().filter { it.date == date && gym?.appointmentComplete(it.id) != true }
    val deviceWorkouts = weekWorkouts.orEmpty().filter { trainingDay(it.start * 1000) == date }.sortedByDescending { it.start }
    val plan = rememberTrainingPlanActions(date) { selectedDate = it.toString() }
    TabScreen {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TabHeader(stringResource(R.string.tab_workouts))
                TrainingCalendar(date, marks) { selectedDate = it.toString() }
            }
        }
        if (failed) item { TrainingReadError(manual::reload, busy) }
        if (draft != null) item(key = "active") {
            club.touchtech.openmemeband.ui.today.DetailCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(R.drawable.ic_fitness_center, Omb.colors.mintContainer, Omb.colors.onMintContainer, size = 48.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(draft.programName ?: stringResource(R.string.gym_active_title), style = Omb.text.cardTitle, color = Omb.colors.text)
                        Text(stringResource(R.string.gym_active_summary, draft.blocks.sumOf { it.exerciseIds.size }, draft.entries.size), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    }
                }
                PillButton(stringResource(R.string.gym_resume_workout), { n.push(Route.ManualWorkout) }, Modifier.fillMaxWidth(), large = true, enabled = !busy)
            }
        }
        if (gym != null) {
            item(key = "start") {
                TrainingStartTiles(
                    allowFree = date == today && draft == null,
                    busy = busy,
                    free = { manual.act(club.touchtech.openmemeband.training.GymAction.Start) { n.push(Route.ManualWorkout) } },
                    programs = { n.push(Route.TrainingPrograms) },
                )
            }
            // The same calendar drives both planned and completed sessions; never the latest unrelated workout.
            item { SectionTitle(club.touchtech.openmemeband.ui.today.dayName(date)) }
            if (appointments.isEmpty() && history.isEmpty() && deviceWorkouts.isEmpty() && weekWorkouts != null) item(key = "empty-day") {
                club.touchtech.openmemeband.ui.today.DetailCard {
                    Text(stringResource(R.string.gym_calendar_empty_day), style = Omb.text.rowTitle, color = Omb.colors.textSecondary)
                    if (date >= today) PillButton(stringResource(R.string.gym_schedule_add), { plan.choose() }, Modifier.fillMaxWidth(),
                        icon = R.drawable.ic_calendar_today, style = PillStyle.TONAL, enabled = !busy)
                }
            }
            appointments.forEach { appointment ->
                item(key = "appointment:${appointment.id}") {
                    AppointmentCard(appointment, gym, busy, start = {
                        if (draft?.appointmentId == appointment.id) n.push(Route.ManualWorkout)
                        else manual.act(club.touchtech.openmemeband.training.GymAction.StartAppointment(appointment.id)) { n.push(Route.ManualWorkout) }
                    }, remove = { plan.remove(appointment) }, move = { plan.move(appointment) })
                }
            }
            history.forEach { session ->
                item(key = "session:${session.id}") { ManualTrainingHistoryCard(session) }
            }
            deviceWorkouts.forEach { workout ->
                item(key = "device:${workout.start}") {
                    RowGroup {
                        row { NavRow(localizedSportName(Sports.of(workout).name), summaryLine(workout), icon = sportIcon(Sports.of(workout))) { n.push(Route.Workout(workout.start)) } }
                    }
                }
            }
            if (date >= today && (appointments.isNotEmpty() || history.isNotEmpty() || deviceWorkouts.isNotEmpty())) item(key = "plan-day") {
                PillButton(stringResource(R.string.gym_schedule_add), { plan.choose() }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, container = Omb.colors.surfaceContainer, icon = R.drawable.ic_add, enabled = !busy)
            }
        }
        item(key = "exercise-library") {
            RowGroup {
                row { NavRow(stringResource(R.string.gym_catalog_title), gym?.let { stringResource(R.string.gym_count, it.exercises.size) }, icon = R.drawable.ic_nav_workouts) { n.push(Route.TrainingExercises) } }
            }
        }
        item(key = "gym_membership") { MembershipSummary() }
        item(key = "secondary") {
            RowGroup {
                row {
                    val target = goalSettings?.activityTargets?.get(club.touchtech.openmemeband.features.GoalKind.WORKOUT)
                        ?: club.touchtech.openmemeband.features.DailyGoal.defaultTarget(club.touchtech.openmemeband.features.GoalKind.WORKOUT)
                    NavRow(stringResource(R.string.goal_workout_today),
                        stringResource(R.string.goal_workout_progress, actual?.toString() ?: "—", target),
                        icon = R.drawable.ic_nav_trends,
                    ) { n.push(Route.SettingsSub(club.touchtech.openmemeband.ui.nav.SettingsPage.PROFILE_ACTIVITY)) }
                }
                if (!BuildConfig.NUTRITION_ONLY) row {
                    NavRow(stringResource(R.string.gym_device_workouts),
                        if (gps?.active == true) stringResource(R.string.gym_device_active)
                        else synced?.let { stringResource(R.string.gym_device_count, it.size) },
                        icon = R.drawable.ic_watch,
                    ) { n.push(Route.DeviceWorkouts) }
                }
            }
        }
    }
    TrainingPlanDialogs(plan, gym, busy, manual)
}

/** Full-page active session uses the same Activity-scoped durable draft as the tab.
 * Leaving the screen does not finish/discard a workout. Finishing returns to its history. */
@Composable
fun ManualWorkoutScreen(health: HealthViewModel? = if (BuildConfig.NUTRITION_ONLY) null else viewModel(), manual: ManualTrainingViewModel = viewModel(),
    exerciseRoute: Route.ManualWorkoutExercise? = null) {
    val n = nav
    val state by manual.state.collectAsStateWithLifecycle()
    val busy by manual.busy.collectAsStateWithLifecycle()
    val failed by manual.failed.collectAsStateWithLifecycle()
    val bpm = if (health != null && !BuildConfig.NUTRITION_ONLY) {
        val live by health.live.collectAsStateWithLifecycle()
        val link by LocalContext.current.bandManager.link.collectAsStateWithLifecycle()
        val connected = link is LinkState.Connected
        LiveWatch(health, connected && state?.draft != null)
        live?.heartRate?.takeIf { connected }
    } else null
    var hadDraft by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state?.draft?.id, busy) {
        if (state?.draft != null) hadDraft = true
        else if (hadDraft && state != null && !busy && (n.top == Route.ManualWorkout || n.top is Route.ManualWorkoutExercise)) n.back()
    }
    var showOverview by rememberSaveable { mutableStateOf(false) }
    val draft = state?.draft
    val current = draft?.let { d ->
        d.selectedBlock?.let { block ->
            d.slot ?: d.entries.lastOrNull { it.slot.blockId == block.id }?.slot
                ?: club.touchtech.openmemeband.training.GymSlot(block.id, block.firstRound(block.exerciseIds.first()), block.exerciseIds.first())
        }
    }
    if (exerciseRoute != null) ActiveExerciseScreen(exerciseRoute, state, busy, failed, bpm, manual, back = { n.back() })
    else if (!showOverview && current != null) ActiveExerciseScreen(Route.ManualWorkoutExercise(current.blockId, current.exerciseId), state, busy, failed, bpm, manual, back = { showOverview = true })
    else ActiveWorkoutOverview(state, busy, failed, bpm, manual, back = { n.back() }, open = { blockId, exerciseId ->
        showOverview = true
        n.push(Route.ManualWorkoutExercise(blockId, exerciseId))
    })
}

/** Secondary device/GPS history: retain filtering, original detail routes, sharing and live card. */
@Composable
fun DeviceWorkoutsScreen(health: HealthViewModel = viewModel(), vm: WorkoutsViewModel = viewModel()) {
    val n = nav
    val all by health.workouts.collectAsStateWithLifecycle()
    val gps by health.gps.collectAsStateWithLifecycle()
    val sync by health.sync.collectAsStateWithLifecycle()
    val link by LocalContext.current.bandManager.link.collectAsStateWithLifecycle()
    LaunchedEffect(link is LinkState.Connected) { if (link is LinkState.Connected) health.syncIfStale() }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var openKey by rememberSaveable { mutableLongStateOf(NEWEST) }
    var picking by remember { mutableStateOf(false) }
    val sports = remember(all) { all.orEmpty().map { Sports.of(it) }.distinctBy { it.name } }
    val active = filter?.takeIf { name -> sports.any { it.name == name } }
    val shown = remember(all, active) { all.orEmpty().filter { active == null || Sports.of(it).name == active } }
    val open = when (openKey) {
        NONE -> null
        NEWEST -> shown.firstOrNull()?.start
        else -> openKey
    }
    PushedScreen(
        stringResource(R.string.gym_device_workouts), onBack = { n.back() }, subtitle = syncedText(sync),
        actions = {
            if (sports.size > 1) IconButton(onClick = { picking = true }) {
                Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.workouts_filter_title), tint = Omb.colors.text)
            }
        },
    ) {
        if (gps.active) item(key = "live") { LiveCard(gps) }
        if (active != null) item { FilterChip(localizedSportName(active)) { picking = true } }
        if (all != null && shown.isEmpty()) item { EmptyCard() }
        shown.forEachIndexed { index, w ->
            item(key = w.start) {
                val isOpen = w.start == open
                val tight = !isOpen && shown.getOrNull(index - 1)?.let { it.start != open } == true
                WorkoutCard(w, isOpen, tight, vm,
                    onExpand = { openKey = w.start }, onCollapse = { openKey = NONE },
                    onOpen = { n.push(Route.Workout(w.start)) }, onShare = health::shareRoute)
            }
        }
    }
    if (picking) OmbSheet(onDismiss = { picking = false }) {
        Text(stringResource(R.string.workouts_filter_title), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            row {
                TypeOption(stringResource(R.string.workouts_filter_all), null, selected = active == null) {
                    filter = null; openKey = NEWEST; picking = false
                }
            }
        }
        val groups = sports.groupBy { it.category }.toSortedMap()
        groups.forEach { (category, members) ->
            if (groups.size > 1) SectionTitle(stringResource(categoryName(category)))
            RowGroup {
                members.forEach { sport ->
                    row {
                        TypeOption(localizedSportName(sport.name), sportIcon(sport), selected = active == sport.name) {
                            filter = sport.name; openKey = NEWEST; picking = false
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Header

@Composable
private fun syncedText(sync: ActivitySyncer.Status): String {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    if (sync.running) return stringResource(R.string.workouts_syncing)
    val last = sync.lastSyncMillis ?: return stringResource(R.string.h_never_synced)
    val minutes = ((now - last) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> stringResource(R.string.workouts_synced_now)
        minutes < 60 -> stringResource(R.string.workouts_synced_min, minutes.toInt())
        minutes < 24 * 60 -> stringResource(R.string.workouts_synced_hours, (minutes / 60).toInt())
        else -> stringResource(R.string.workouts_synced_on, dayName(last / 1000))
    }
}

@Composable
private fun FilterChip(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .widthIn(max = 132.dp)
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(Omb.colors.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(R.drawable.ic_tune), null, Modifier.size(16.dp), tint = Omb.colors.text)
        Text(label, style = Omb.text.chip, color = Omb.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TypeOption(label: String, icon: Int?, selected: Boolean, onClick: () -> Unit) {
    ListRow(
        title = label,
        onClick = onClick,
        leading = icon?.let { { IconTile(it) } },
        trailing = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), null, tint = Omb.colors.primary) }
        } else {
            null
        },
    )
}

// ---------------------------------------------------------------- Live

@Composable
private fun LiveCard(gps: PhoneGps.State) {
    val c = Omb.colors
    val sport = gps.sport?.let { SportCodes.byCode(it)?.name?.let { name -> localizedSportName(name) } } ?: stringResource(R.string.workouts_live_workout)
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primary).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .heightIn(min = 24.dp)
                        .clip(CircleShape)
                        .background(if (c.isDark) c.onPrimary else c.sunContainer)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.workouts_live),
                        style = Omb.text.meta.copy(fontWeight = Omb.text.chip.fontWeight),
                        color = if (c.isDark) c.primary else c.onSunContainer,
                    )
                }
                Text(
                    stringResource(R.string.workouts_live_on_band, sport),
                    style = Omb.text.cardTitle.copy(fontSize = 17.sp),
                    color = c.onPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(painterResource(R.drawable.ic_phone_android), null, Modifier.size(16.dp), tint = c.onPrimary)
                Icon(painterResource(R.drawable.ic_gps_fixed), null, Modifier.size(16.dp), tint = c.onPrimary)
            }
        }
        val none = stringResource(R.string.workouts_none)
        val figures = listOf(
            (gps.heartRate?.toString() ?: none) to stringResource(R.string.workouts_live_bpm),
            (gps.distanceM?.let { km(it, 2) } ?: none) to stringResource(R.string.workouts_unit_km),
            count(gps.fixes) to stringResource(R.string.workouts_live_locations),
        )
        club.touchtech.openmemeband.ui.components.EqualHeightCards(figures, maxColumns = 3, minWidth = 104.dp) { (value, unit), modifier ->
            Figure(value, unit, Omb.text.figureL, c.onPrimary, modifier)
        }
        if (gps.fixes == 0) Text(stringResource(R.string.workouts_live_waiting), style = Omb.text.rowSub, color = c.onPrimary)
    }
}

// ---------------------------------------------------------------- List

/** "45:10 · 412 kcal · avg 132": up to three of time, distance, calories and average heart rate. */
@Composable
private fun summaryLine(w: HealthStore.Workout): String = listOfNotNull(
    clock(w.seconds()),
    w.shownDistance()?.let { stringResource(R.string.workouts_value_km, km(it)) },
    w.kcal?.takeIf { it > 0 }?.let { stringResource(R.string.workouts_value_kcal, count(it)) },
    w.avgHr?.takeIf { it > 0 }?.let { stringResource(R.string.workouts_value_avg, it) },
).take(3).joinToString(" · ")

/**
 * One workout in the list: a row that opens into the full card and folds back, both ways animated.
 * [tight] pulls a row up to the row above it (the designs' 8 dp between rows).
 */
@Composable
private fun WorkoutCard(
    w: HealthStore.Workout,
    open: Boolean,
    tight: Boolean,
    vm: WorkoutsViewModel,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onOpen: () -> Unit,
    onShare: (Long, RouteExport.Format) -> Unit,
) {
    val c = Omb.colors
    val transition = updateTransition(open, label = "workout")
    val corner by transition.animateDp(transitionSpec = { tween(FOLD_MS) }, label = "corner") { if (it) 32.dp else 20.dp }
    val container by transition.animateColor(transitionSpec = { tween(FOLD_MS) }, label = "container") { if (it) c.sunContainer else c.surfaceContainer }
    val pull by animateDpAsState(if (tight) 4.dp else 0.dp, tween(FOLD_MS), label = "pull")
    Box(Modifier.pullUp(pull).fillMaxWidth().clip(RoundedCornerShape(corner)).background(container)) {
        transition.AnimatedContent(
            transitionSpec = {
                // The card grows or shrinks to the new content while the old fades out and the new fades in.
                (fadeIn(tween(FOLD_MS - FADE_OUT_MS, delayMillis = FADE_OUT_MS)) togetherWith fadeOut(tween(FADE_OUT_MS)))
                    .using(SizeTransform(clip = false) { _, _ -> tween(FOLD_MS, easing = FastOutSlowInEasing) })
            },
        ) { isOpen ->
            if (isOpen) {
                ExpandedCard(w, vm, onCollapse, onOpen, onShare)
            } else {
                WorkoutRow(w, onExpand)
            }
        }
    }
}

private const val FOLD_MS = 300
private const val FADE_OUT_MS = 90

@Composable
private fun WorkoutRow(w: HealthStore.Workout, onClick: () -> Unit) {
    val c = Omb.colors
    val sport = Sports.of(w)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(onClickLabel = stringResource(R.string.workouts_expand), onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconTile(sportIcon(sport))
        Column(Modifier.weight(1f)) {
            Text(localizedSportName(sport.name), style = Omb.text.rowTitle, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(whenText(w.start), style = Omb.text.meta.copy(fontWeight = Omb.text.rowSub.fontWeight), color = c.textSecondary)
            Text(summaryLine(w), style = Omb.text.rowSub.copy(fontWeight = Omb.text.meta.fontWeight), color = c.text)
        }
        Icon(painterResource(R.drawable.ic_expand_more), null, Modifier.size(22.dp), tint = c.textSecondary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpandedCard(
    w: HealthStore.Workout,
    vm: WorkoutsViewModel,
    onCollapse: () -> Unit,
    onOpen: () -> Unit,
    onShare: (Long, RouteExport.Format) -> Unit,
) {
    val c = Omb.colors
    val fg = c.onSunContainer
    val wash = c.surface.copy(alpha = if (c.isDark) 0.4f else 0.6f)
    val sport = Sports.of(w)
    val extras by produceState<WorkoutExtras?>(null, w) { value = vm.extras(w) }
    Column(
        Modifier
            .fillMaxWidth()
            .animateContentSize()
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Head: the titles open the full screen, the chevron folds the card.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClickLabel = stringResource(R.string.workouts_details), role = Role.Button, onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(fg), contentAlignment = Alignment.Center) {
                    Icon(painterResource(sportIcon(sport)), null, Modifier.size(24.dp), tint = c.sunContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(localizedSportName(sport.name), style = Omb.text.cardTitle.copy(fontSize = 17.sp), color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(whenText(w.start), style = Omb.text.rowSub, color = fg)
                }
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = stringResource(R.string.workouts_collapse), role = Role.Button, onClick = onCollapse),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_expand_less), stringResource(R.string.workouts_collapse), Modifier.size(24.dp), tint = fg)
            }
        }

        // Headline figures: time, km, kcal, avg bpm, in four equal columns.
        val figures = listOfNotNull(
            clock(w.seconds()) to stringResource(R.string.workouts_unit_time),
            w.shownDistance()?.let { km(it) to stringResource(R.string.workouts_unit_km) },
            w.kcal?.takeIf { it > 0 }?.let { count(it) to stringResource(R.string.workouts_unit_kcal) },
            w.avgHr?.takeIf { it > 0 }?.let { it.toString() to stringResource(R.string.workouts_unit_avg_bpm) },
        )
        club.touchtech.openmemeband.ui.components.EqualHeightCards(figures, maxColumns = 4, minWidth = 76.dp) { (value, unit), modifier ->
            Figure(value, unit, headlineFigure, fg, modifier)
        }

        val hr = extras?.heartRate.orEmpty()
        if (hr.size > 1) {
            val label = stringResource(R.string.h_heart_rate)
            Column(
                // Shaped background rather than a clip, so the chart's bubble can rise past the header.
                Modifier.fillMaxWidth().chartCard(OmbShapes.inner).background(wash, OmbShapes.inner).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_favorite), null, Modifier.size(14.dp), tint = fg)
                    Text(label, style = Omb.text.rowSub.copy(fontWeight = Omb.text.chip.fontWeight), color = fg, modifier = Modifier.padding(start = 4.dp).weight(1f))
                    val max = w.maxHr ?: hr.maxOf { it.second }
                    Text(stringResource(R.string.workouts_hr_max, max), style = Omb.text.meta, color = fg)
                }
                HeartChart(hr, line = fg, fill = fg.copy(alpha = 0.12f), height = 56.dp, description = label, modifier = Modifier.fillMaxWidth(), workoutStart = w.start)
            }
        }

        val stats = workoutStats(w, listOf(Stat.PACE, Stat.CADENCE, Stat.ASCENT, Stat.STEPS, Stat.EFFECT, Stat.LOAD))
        if (stats.isNotEmpty()) StatGrid(stats, columns = 3, labelColor = fg, valueColor = fg, rowGap = 8.dp)

        val route = extras?.route.orEmpty()
        if (route.size > 1) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(width = 112.dp, height = 96.dp).clip(OmbShapes.inner).background(wash), contentAlignment = Alignment.Center) {
                    RouteDrawing(
                        route,
                        line = fg,
                        startDot = c.primary,
                        endDot = fg,
                        stroke = 4.dp,
                        dot = 6.dp,
                        inset = 8.dp,
                        description = stringResource(R.string.h_route),
                        modifier = Modifier.size(width = 92.dp, height = 80.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(if (w.phoneGps) R.string.workouts_route_phone else R.string.workouts_route_band),
                        style = Omb.text.rowSub.copy(fontWeight = Omb.text.meta.fontWeight),
                        color = fg,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ShareButtons(w.start, hasRoute = true, color = fg, onShare = onShare)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PillButton(stringResource(R.string.workouts_details), onOpen, style = PillStyle.TEXT, content = fg)
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    if (extras != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShareButtons(w.start, hasRoute = false, color = fg, onShare = onShare)
                        }
                    }
                }
                PillButton(stringResource(R.string.workouts_details), onOpen, style = PillStyle.TEXT, content = fg)
            }
        }
    }
}

// ---------------------------------------------------------------- Empty

@Composable
private fun EmptyCard() {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.group).background(c.surfaceContainer).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconTile(R.drawable.ic_nav_workouts, size = 48.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.h_no_workouts_title), style = Omb.text.cardTitle, color = c.text)
            Text(stringResource(R.string.h_no_workouts_body), style = Omb.text.body, color = c.textSecondary)
        }
    }
}
