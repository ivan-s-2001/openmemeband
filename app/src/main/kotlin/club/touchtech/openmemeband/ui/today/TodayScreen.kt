package club.touchtech.openmemeband.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.data.LinkState
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.health.ActivitySyncer
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.components.TileCard
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.Tab
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.nutrition.NutritionViewModel
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.theme.OmbType
import club.touchtech.openmemeband.ui.update.UpdateCard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The Today tab: the day's goals, then a tile per health metric. Swipe the goals and tiles
 * sideways to step through days (never past today); the week strip follows.
 */
@Composable
fun TodayTab(health: HealthViewModel = viewModel(), vm: TodayViewModel = viewModel()) {
    val navigator = nav
    val link by vm.link.collectAsStateWithLifecycle()
    val connected = link is LinkState.Connected
    val day by health.day.collectAsStateWithLifecycle()
    val live by health.live.collectAsStateWithLifecycle()
    val strip by vm.strip.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Reuse the nutrition module's shared-profile calculation; do not estimate a second goal.
    val nutrition: NutritionViewModel = viewModel()
    val currentNutritionTargets by nutrition.effectiveTargets.collectAsStateWithLifecycle()
    val showStarNudge by vm.showStarNudge.collectAsStateWithLifecycle()
    LaunchedEffect(day) { vm.setDay(day) }
    WarmNeighbourDays(health, vm, day)
    LaunchedEffect(connected) { if (connected) health.syncIfStale() }
    val today = LocalDate.now()
    LiveWatch(health, connected && day == today)

    TabScreen {
        item(key = "header") { HealthTabHeader(stringResource(R.string.tab_today), health, vm) }
        item(key = "calendar") {
            Column {
                WeekStrip(strip, day, settings.dailyGoals, live) { health.shiftDay(ChronoUnit.DAYS.between(day, it)) }
                UpdateCard(Modifier.padding(top = 12.dp))
                if (showStarNudge) StarNudgeCard(onDone = vm::starNudgeDone, modifier = Modifier.padding(top = 12.dp))
            }
        }
        item(key = "days") {
            // A fresh pager should the tab stay open past midnight, so its last page is always today.
            key(today) {
                val pager = rememberPagerState(initialPage = Period.DAY.pageOf(day, today)) { Period.DAY.pages }
                SyncDayPager(pager, day, today) { d -> health.shiftDay(ChronoUnit.DAYS.between(health.day.value, d)) }
                HorizontalPager(pager, Modifier.fillMaxWidth().fullBleed(16.dp), key = { it }, verticalAlignment = Alignment.Top) { page ->
                    val date = Period.DAY.startAt(page, today)
                    val isToday = date == today
                    val d = dayDataOf(health, date)
                    val dayExtras = dayExtrasOf(vm, date)
                    val dayLive = live.takeIf { isToday }
                    // Until the day's extras load, the strip already knows its goal inputs.
                    val stored = dayExtras?.inputs ?: strip?.firstOrNull { it.date == date }?.inputs ?: GoalInputs.EMPTY
                    val inputs = if (isToday) stored.withLive(dayLive) else stored
                    val progress = inputs.progress(settings.dailyGoals)
                    val lifestyle = rememberLifestyleData(date)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val nutritionTargets = targetForDay(isToday, currentNutritionTargets, lifestyle.historicalTargets)
                        GoalCard(
                            progress, inputs, workoutsLoaded = dayExtras != null,
                            onEdit = { navigator.push(Route.SettingsSub(SettingsPage.PROFILE_ACTIVITY)) },
                        )
                        when {
                            d == null -> Unit
                            else -> HealthTiles(d, dayExtras, dayLive, isToday, connected, vm)
                        }
                        dayExtras?.readiness?.takeIf { it.hasHrv }?.let { ReadinessCard(it) }
                        HouseholdTiles(lifestyle)
                        NutritionOverviewTile(lifestyle, nutritionTargets) { navigator.openNutrition(date) }
                        club.touchtech.openmemeband.ui.recap.RecapEntry(date)
                        if (isToday && club.touchtech.openmemeband.features.FeatureHub.cycleAllowed(settings)) CycleTodayTile()
                    }
                }
            }
        }
    }
}

/** Lets the pager run to the screen edges past the list's [gutter], so pages slide in from the edge. */
private fun Modifier.fullBleed(gutter: Dp) = layout { measurable, constraints ->
    val extra = gutter.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(placeable.width - extra, placeable.height) { placeable.place(-gutter.roundToPx(), 0) }
}

/** Asks the band for live steps and heart rate while [on] and the app is in front. */
@Composable
fun LiveWatch(health: HealthViewModel, on: Boolean) {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = on && state.isAtLeast(Lifecycle.State.STARTED)
    DisposableEffect(active) {
        if (active) health.watchLive(true)
        onDispose { if (active) health.watchLive(false) }
    }
}

/** The shared health tab heading: same stable section title, optional wearable status and actions.
 * Lite has no connected-watch status. The calendar is a separate TabScreen item, so it always uses
 * the ordinary 12dp list rhythm rather than a screen-specific spacer. */
@Composable
internal fun HealthTabHeader(title: String, health: HealthViewModel?, today: TodayViewModel? = null) {
    if (health == null || club.touchtech.openmemeband.BuildConfig.NUTRITION_ONLY) {
        TabHeader(title)
        return
    }
    val vm = today ?: viewModel<TodayViewModel>()
    val navigator = nav
    val link by vm.link.collectAsStateWithLifecycle()
    val battery by vm.battery.collectAsStateWithLifecycle()
    val sync by health.sync.collectAsStateWithLifecycle()
    val connected = link is LinkState.Connected
    TabHeader(
        title = title,
        subtitle = syncLine(sync, connected),
        trailing = {
            androidx.compose.material3.IconButton(onClick = { navigator.push(Route.Settings) }) {
                Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings_title), tint = Omb.colors.text)
            }
            BandButton(battery, connected) { navigator.select(Tab.DEVICES) }
        },
    )
}

/** "Synced 4 min ago" while connected; "Last synced 13:58" while not. */
@Composable
private fun syncLine(sync: ActivitySyncer.Status, connected: Boolean): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val clock = rememberClock()
    val last = sync.lastSyncMillis
    return when {
        sync.running -> stringResource(R.string.today_syncing)
        last == null -> stringResource(R.string.h_never_synced)
        !connected -> {
            val date = Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()).toLocalDate()
            val time = clock.at(last / 1000)
            if (date == LocalDate.now()) stringResource(R.string.today_last_synced, time) else stringResource(R.string.today_last_synced_on, dayName(date), time)
        }
        else -> {
            val minutes = ((now - last) / 60_000).toInt().coerceAtLeast(0)
            when {
                minutes < 1 -> stringResource(R.string.today_synced_now)
                minutes < 60 -> pluralStringResource(R.plurals.today_synced_min_ago, minutes, minutes)
                else -> stringResource(R.string.today_synced_at, clock.at(last / 1000))
            }
        }
    }
}

/** Quick access to all devices, retaining the original band's battery badge. */
@Composable
private fun BandButton(battery: Int?, connected: Boolean, onClick: () -> Unit) {
    val c = Omb.colors
    val description = if (battery != null) stringResource(R.string.devices_button_battery, battery) else stringResource(R.string.tab_devices)
    Box(Modifier.size(48.dp)) {
        Box(
            Modifier
                .size(48.dp)
                .ombSurface(c.primaryContainer, OmbShapes.small)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_nav_devices), null, Modifier.size(24.dp), tint = c.onPrimaryContainer)
        }
        if (battery != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 6.dp, y = 6.dp)
                    .height(20.dp)
                    .clip(CircleShape)
                    .background(if (connected) c.primary else c.textSecondary)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(battery.toString(), style = Omb.text.meta, color = if (connected) c.onPrimary else c.surface)
            }
        }
    }
}

/** The last seven days; the selected one is a primary pill. Dots: one per goal, filled when met. */
@Composable
private fun WeekStrip(
    strip: List<StripDay>?,
    selected: LocalDate,
    goals: List<club.touchtech.openmemeband.features.DailyGoal>,
    live: club.touchtech.openmemeband.protocol.activity.RealtimeStats?,
    onSelect: (LocalDate) -> Unit,
) {
    val c = Omb.colors
    val today = LocalDate.now()
    val dates = rollingWeekDates(selected, today)
    val inputsByDate = strip?.takeIf { it.map { day -> day.date } == dates }?.associate { it.date to it.inputs }.orEmpty()
    RollingWeekStrip(selected, onSelect, earliest = today.minusDays(Period.DAY.pages - 1L), dots = { date, on ->
        val inputs = inputsByDate[date] ?: GoalInputs.EMPTY
        val met = (if (date == today) inputs.withLive(live) else inputs).progress(goals).map { it.met }
        met.map { done ->
            when {
                on && done -> if (c.isDark) c.onPrimary else c.sunContainer
                on -> c.onPrimary.copy(alpha = 0.3f)
                done -> c.primary
                else -> c.primary.copy(alpha = if (c.isDark) 0.25f else 0.2f)
            }
        }
    })
}

/** The shared seven-day row: identical size, type, pill shapes and spacing in both tabs. */
@Composable
internal fun DayStripRow(
    days: List<LocalDate>,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    description: @Composable (LocalDate) -> String? = { null },
    dots: @Composable (LocalDate, Boolean) -> List<androidx.compose.ui.graphics.Color>,
) {
    val c = Omb.colors
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val density = LocalDensity.current
        // Single/two-digit dates already fit a 48dp target at ordinary enlarged text.
        // Scale further only when needed rather than hiding most of the week.
        val minimum = maxOf(48.dp, (36 * density.fontScale).dp)
        val cell = maxOf(minimum, minOf(56.dp, maxWidth / days.size.coerceAtLeast(1)))
        val width = maxOf(maxWidth, cell * days.size)
        val scroll = rememberScrollState()
        LaunchedEffect(days, selected, width) {
            val index = days.indexOf(selected)
            if (index >= 0 && width > maxWidth) {
                val left = with(density) { (cell * index).roundToPx() }
                val right = with(density) { (cell * (index + 1)).roundToPx() }
                val viewport = with(density) { maxWidth.roundToPx() }
                if (right > scroll.value + viewport) scroll.scrollTo((right - viewport).coerceAtMost(scroll.maxValue))
                else if (left < scroll.value) scroll.scrollTo(left)
            }
        }
        Row(Modifier.horizontalScroll(scroll).width(width), horizontalArrangement = Arrangement.SpaceBetween) {
            days.forEach { date ->
                val on = date == selected
                val label = description(date)
                val isToday = date == LocalDate.now()
                val todayLabel = stringResource(R.string.nutrition_today)
                Column(
                    Modifier.width(cell)
                        .clip(CircleShape)
                        .background(when {
                            on -> c.primary
                            isToday -> c.surfaceContainer
                            else -> androidx.compose.ui.graphics.Color.Transparent
                        })
                        .clickable(role = Role.Tab) { onSelect(date) }
                        .semantics { this.selected = on; if (label != null) contentDescription = label; if (isToday && !on) stateDescription = todayLabel }
                        .padding(top = 6.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(weekdayLetter(date), style = Omb.text.meta, color = if (on) c.onPrimary else c.textSecondary)
                    Text(
                        date.dayOfMonth.toString(),
                        style = OmbType.chip.copy(fontSize = 17.sp, lineHeight = 20.sp),
                        color = if (on) c.onPrimary else c.text,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        dots(date, on).forEach { dot ->
                            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                        }
                    }
                }
            }
        }
    }
}

/** One clean card for the selected activity goals: no nested food panel and no duplicate rings. */
@Composable
private fun GoalCard(progress: List<GoalProgress>, inputs: GoalInputs, workoutsLoaded: Boolean, onEdit: () -> Unit) {
    val c = Omb.colors
    val known = progress.map { p -> p to inputs.observedGoal(p.goal.kind, workoutsLoaded) }
    val observed = known.count { it.second != null }
    val met = known.count { (p, value) -> value != null && p.met }
    TileCard(color = c.surfaceContainer, modifier = Modifier.fillMaxWidth(), padding = 16.dp,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.today_goals_title), style = Omb.text.cardTitle, color = c.text)
                if (known.isNotEmpty()) Text(
                    if (observed == 0) stringResource(R.string.today_no_readings)
                    else stringResource(R.string.home_goals_complete, met, known.size),
                    style = Omb.text.rowSub, color = c.textSecondary,
                )
            }
            val profileLabel = stringResource(R.string.profile_activity)
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onEdit)
                .semantics { contentDescription = profileLabel }, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(22.dp), tint = c.textSecondary)
            }
        }
        if (known.isEmpty()) Text(stringResource(R.string.today_headline_no_goals), style = Omb.text.rowSub, color = c.textSecondary)
        else BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = shouldStackHomeGoals(known.size, maxWidth.value, LocalDensity.current.fontScale)
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                known.forEach { (p, reading) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        GoalRingGraphic(p, reading != null)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(p.goal.kind.label), style = Omb.text.rowTitle, color = c.text)
                            Text(if (reading == null) "—" else p.figure(), style = Omb.text.figureM, color = c.text)
                            Text(goalOf(p.goal), style = Omb.text.meta, color = c.textSecondary)
                        }
                    }
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                known.forEach { (p, reading) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        GoalRingGraphic(p, reading != null)
                        Box(Modifier.heightIn(min = 32.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(p.goal.kind.label), style = Omb.text.meta, color = c.textSecondary,
                                textAlign = TextAlign.Center)
                        }
                        Text(if (reading == null) "—" else p.figure(), style = Omb.text.figureM, color = c.text, textAlign = TextAlign.Center)
                        Text(goalOf(p.goal), style = Omb.text.meta, color = c.textSecondary, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalRingGraphic(p: GoalProgress, observed: Boolean) {
    val (container, foreground) = p.goal.kind.discColors()
    val c = Omb.colors
    Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
        GoalRing(if (observed) p.fraction else 0f, container, foreground, diameter = 60.dp)
        Icon(painterResource(if (observed && p.met) R.drawable.ic_check else p.goal.kind.icon), null,
            Modifier.size(23.dp), tint = if (observed) foreground else c.textSecondary)
    }
}
