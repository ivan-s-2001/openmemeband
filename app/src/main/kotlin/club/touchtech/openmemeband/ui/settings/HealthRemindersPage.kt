package club.touchtech.openmemeband.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.currentMealPlan
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.reminders.HealthReminders
import club.touchtech.openmemeband.reminders.ReminderKind
import club.touchtech.openmemeband.reminders.ReminderSettings
import club.touchtech.openmemeband.reminders.ReminderStore
import club.touchtech.openmemeband.reminders.defaultMealTimes
import club.touchtech.openmemeband.reminders.mealLabelId
import club.touchtech.openmemeband.reminders.quietAt
import club.touchtech.openmemeband.ui.components.OmbTimePickerDialog
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HealthReminderLink() {
    val navigation = nav
    RowGroup {
        row {
            SettingsNavRow(stringResource(R.string.reminder_title),
                stringResource(R.string.reminder_link_hint),
                icon = R.drawable.ic_notifications) { navigation.push(Route.SettingsSub(SettingsPage.HEALTH_REMINDERS)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HealthRemindersPage() {
    val navigation = nav
    val context = LocalContext.current
    val store = remember { ReminderStore(context) }
    var value by remember { mutableStateOf(store.settings()) }
    var allowed by remember { mutableStateOf(HealthReminders.canNotify(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allowed = HealthReminders.canNotify(context)
                if (allowed && store.settings().enabled) HealthReminders.configure(context, store.settings())
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = HealthReminders.canNotify(context)
        if (allowed) HealthReminders.configure(context, value, immediate = true)
    }
    val meals by produceState<List<Meal>?>(null) {
        this.value = withContext(Dispatchers.IO) { runCatching { HealthStore.get(context).currentMealPlan().enabled }.getOrNull() }
    }

    fun save(next: ReminderSettings) {
        value = next
        store.save(next)
        HealthReminders.configure(context, next)
    }

    PushedScreen(stringResource(R.string.reminder_title), onBack = { navigation.back() }) {
        item {
            Text(stringResource(R.string.reminder_explanation), style = Omb.text.body, color = Omb.colors.textSecondary)
        }
        if (value.enabled && !allowed) item {
            RowGroup {
                row {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.reminder_permission_title), style = Omb.text.cardTitle, color = Omb.colors.text)
                        Text(stringResource(R.string.reminder_permission_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            PillButton(stringResource(R.string.reminder_permission_allow), { request.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.fillMaxWidth())
                        }
                        PillButton(stringResource(R.string.reminder_permission_settings), {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.reminder_nutrition_section)) }
        item {
            RowGroup {
                row {
                    SettingsSwitchRow(stringResource(R.string.reminder_meals), stringResource(R.string.reminder_meals_hint), value.meals,
                        icon = R.drawable.ic_restaurant) { save(value.copy(meals = it)) }
                }
                if (value.meals) {
                    if (meals == null) row {
                        Text(stringResource(R.string.reminder_meals_unavailable), style = Omb.text.rowSub, color = Omb.colors.textSecondary,
                            modifier = Modifier.padding(16.dp))
                    }
                    meals.orEmpty().forEach { meal ->
                        row {
                            ReminderTimeRow(stringResource(mealLabelId(ReminderKind.valueOf(meal.name))),
                                value.mealTimes[meal] ?: defaultMealTimes.getValue(meal), value) { minute ->
                                save(value.copy(mealTimes = value.mealTimes + (meal to minute)))
                            }
                        }
                    }
                }
                row {
                    SettingsSwitchRow(stringResource(R.string.reminder_diary), stringResource(R.string.reminder_diary_hint), value.diary,
                        icon = R.drawable.ic_event_note) { save(value.copy(diary = it)) }
                }
                if (value.diary) row {
                    ReminderTimeRow(stringResource(R.string.reminder_time), value.diaryTime, value) { save(value.copy(diaryTime = it)) }
                }
                row {
                    SettingsSwitchRow(stringResource(R.string.reminder_dish_expiry), stringResource(R.string.reminder_dish_expiry_hint), value.dishExpiry,
                        icon = R.drawable.ic_calendar_today) { save(value.copy(dishExpiry = it)) }
                }
                if (value.dishExpiry) row {
                    ReminderTimeRow(stringResource(R.string.reminder_time), value.dishExpiryTime, value) { save(value.copy(dishExpiryTime = it)) }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.reminder_water)) }
        item {
            RowGroup {
                row { SettingsSwitchRow(stringResource(R.string.reminder_repeat), stringResource(R.string.reminder_water_hint), value.water) { save(value.copy(water = it)) } }
                if (value.water) {
                    row { ReminderTimeRow(stringResource(R.string.reminder_first_time), value.waterStart, value) { save(value.copy(waterStart = it)) } }
                    row {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.reminder_frequency), style = Omb.text.rowTitle, color = Omb.colors.text)
                            Segmented(listOf(2, 3, 4).map { hours -> hours to stringResource(R.string.reminder_hours, hours) },
                                value.waterHours, { save(value.copy(waterHours = it)) }, Modifier.fillMaxWidth(), equalWidth = true)
                        }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.reminder_weight)) }
        item {
            RowGroup {
                row { SettingsSwitchRow(stringResource(R.string.reminder_weigh), stringResource(R.string.reminder_weight_hint), value.weight) { save(value.copy(weight = it)) } }
                if (value.weight) {
                    row { ReminderTimeRow(stringResource(R.string.reminder_time), value.weightTime, value) { save(value.copy(weightTime = it)) } }
                    row {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.reminder_frequency), style = Omb.text.rowTitle, color = Omb.colors.text)
                            Segmented(listOf(1, 3, 7).map { days -> days to stringResource(R.string.reminder_days, days) },
                                value.weightDays, { save(value.copy(weightDays = it)) }, Modifier.fillMaxWidth(), equalWidth = true)
                        }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.reminder_activity_section)) }
        item {
            RowGroup {
                if (!BuildConfig.NUTRITION_ONLY) row { SettingsSwitchRow(stringResource(R.string.reminder_steps), stringResource(R.string.reminder_steps_hint), value.steps) { save(value.copy(steps = it)) } }
                if (!BuildConfig.NUTRITION_ONLY && value.steps) row {
                    ReminderTimeRow(stringResource(R.string.reminder_time), value.stepsTime, value) { save(value.copy(stepsTime = it)) }
                }
                row { SettingsSwitchRow(stringResource(R.string.reminder_training), stringResource(R.string.reminder_training_hint), value.training) { save(value.copy(training = it)) } }
                if (value.training) {
                    row {
                        ReminderTimeRow(stringResource(R.string.reminder_time), value.trainingTime, value) { save(value.copy(trainingTime = it)) }
                    }
                    row {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.reminder_weekdays), style = Omb.text.rowTitle, color = Omb.colors.text)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                DayOfWeek.entries.forEach { weekday ->
                                    val checked = weekday in value.trainingWeekdays
                                    PillButton(weekday.getDisplayName(TextStyle.SHORT, LocalConfiguration.current.locales[0]), {
                                        val next = if (checked) value.trainingWeekdays - weekday else value.trainingWeekdays + weekday
                                        save(value.copy(trainingWeekdays = next))
                                    }, style = if (checked) PillStyle.FILLED else PillStyle.TONAL)
                                }
                            }
                            if (value.trainingWeekdays.isEmpty()) Text(stringResource(R.string.reminder_no_weekdays),
                                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                        }
                    }
                }
                row { SettingsSwitchRow(stringResource(R.string.reminder_training_review), stringResource(R.string.reminder_training_review_hint), value.trainingReview) { save(value.copy(trainingReview = it)) } }
                if (value.trainingReview) row {
                    ReminderTimeRow(stringResource(R.string.reminder_time), value.trainingReviewTime, value) { save(value.copy(trainingReviewTime = it)) }
                }
            }
        }
        if (!BuildConfig.NUTRITION_ONLY) {
            item { SectionTitle(stringResource(R.string.reminder_health_section)) }
            item {
                RowGroup {
                    row { SettingsSwitchRow(stringResource(R.string.reminder_pressure), stringResource(R.string.reminder_pressure_hint), value.pressure) { save(value.copy(pressure = it)) } }
                    if (value.pressure) {
                        row { ReminderTimeRow(stringResource(R.string.reminder_time), value.pressureTime, value) { save(value.copy(pressureTime = it)) } }
                        row {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.reminder_frequency), style = Omb.text.rowTitle, color = Omb.colors.text)
                                Segmented(listOf(1, 3, 7).map { days -> days to stringResource(R.string.reminder_days, days) },
                                    value.pressureDays, { save(value.copy(pressureDays = it)) }, Modifier.fillMaxWidth(), equalWidth = true)
                            }
                        }
                    }
                    row { SettingsSwitchRow(stringResource(R.string.reminder_bedtime), stringResource(R.string.reminder_bedtime_hint), value.bedtime) { save(value.copy(bedtime = it)) } }
                    if (value.bedtime) row {
                        ReminderTimeRow(stringResource(R.string.reminder_time), value.bedtimeTime, value) { save(value.copy(bedtimeTime = it)) }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.reminder_motivation)) }
        item {
            RowGroup {
                row { SettingsSwitchRow(stringResource(R.string.reminder_motivation_switch), stringResource(R.string.reminder_motivation_hint), value.motivation) { save(value.copy(motivation = it)) } }
                if (value.motivation) row {
                    ReminderTimeRow(stringResource(R.string.reminder_time), value.motivationTime, value) { save(value.copy(motivationTime = it)) }
                }
            }
        }
        if (value.enabled) {
            item { SectionTitle(stringResource(R.string.reminder_quiet)) }
            item {
                RowGroup {
                    row { ReminderTimeRow(stringResource(R.string.reminder_quiet_from), value.quietStart, value, showQuiet = false) { save(value.copy(quietStart = it)) } }
                    row { ReminderTimeRow(stringResource(R.string.reminder_quiet_to), value.quietEnd, value, showQuiet = false) { save(value.copy(quietEnd = it)) } }
                }
            }
            item { Text(stringResource(R.string.reminder_quiet_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
        }
    }
}

@Composable
private fun ReminderTimeRow(title: String, minute: Int, settings: ReminderSettings, showQuiet: Boolean = true, onPick: (Int) -> Unit) {
    val context = LocalContext.current
    var picker by remember { mutableStateOf(false) }
    val time = remember(minute, context) {
        DateFormat.getTimeFormat(context).format(Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
        }.time)
    }
    val detail = if (showQuiet && quietAt(minute, settings.quietStart, settings.quietEnd)) {
        stringResource(R.string.reminder_time_quiet, time)
    } else time
    SettingsNavRow(title, detail, onClick = { picker = true })
    if (picker) OmbTimePickerDialog(minute / 60, minute % 60, onPick = { hour, mins ->
        picker = false
        onPick(hour * 60 + mins)
    }, onDismiss = { picker = false })
}
