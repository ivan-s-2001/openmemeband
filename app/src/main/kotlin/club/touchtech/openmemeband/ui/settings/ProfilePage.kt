package club.touchtech.openmemeband.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.FeatureHub
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.protocol.features.GoalAlertSettings
import club.touchtech.openmemeband.protocol.features.SettingKind
import club.touchtech.openmemeband.protocol.features.UserProfile
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.SwitchListRow
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.nutrition.NutritionTargetsSection
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.today.DailyGoalsSheet
import club.touchtech.openmemeband.ui.today.TodayViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The Settings row's line: "178 cm · 74 kg · stays on phone and band". */
@Composable
internal fun profileSummary(p: UserProfile?): String =
    if (p == null) {
        stringResource(R.string.settings_profile_none)
    } else {
        stringResource(R.string.settings_profile_summary, p.heightCm, formatWeight(p.weightKg))
    }

private fun formatWeight(kg: Float): String =
    if (kg % 1f == 0f) kg.toInt().toString() else String.format(Locale.getDefault(), "%.1f", kg)

/** Profile and goals (sent to the band with the user info) plus the goal-reached vibration. */
@Composable
internal fun ProfilePage(features: FeaturesViewModel = viewModel()) {
    val navigator = nav
    val s by features.settings.collectAsStateWithLifecycle()
    val unsupported by features.unsupportedSettings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var editingGoals by remember { mutableStateOf(false) }
    var editingRings by remember { mutableStateOf(false) }
    val p = s.profile
    val healthProfile by features.healthProfile.collectAsStateWithLifecycle()
    val syncStatus by features.profileSyncStatus.collectAsStateWithLifecycle()
    val observedWeight = healthProfile.latestBody?.weightKg
    val today: TodayViewModel = viewModel()
    PushedScreen(stringResource(R.string.lifestyle_profile_goals), onBack = { navigator.back() }) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_profile_you), style = Omb.text.cardTitle, color = Omb.colors.text, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.lifestyle_profile_local), style = Omb.text.meta, color = Omb.colors.textSecondary)
                }
                if (p == null) {
                    Text(stringResource(R.string.prof_none), style = Omb.text.body, color = Omb.colors.textSecondary)
                    observedWeight?.let { ValueRow(stringResource(R.string.lifestyle_current_weight), stringResource(R.string.lifestyle_weight_value, it)) }
                } else {
                    InnerGroup {
                        ValueRow(stringResource(R.string.settings_profile_height), stringResource(R.string.settings_cm, p.heightCm))
                        InnerDivider()
                        ValueRow(stringResource(if (observedWeight != null) R.string.lifestyle_current_weight else R.string.lifestyle_baseline_weight),
                            stringResource(R.string.lifestyle_weight_value, healthProfile.currentWeightKg ?: p.weightKg.toDouble()))
                        InnerDivider()
                        ValueRow(stringResource(R.string.prof_birthday), p.birthday.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
                        InnerDivider()
                        ValueRow(stringResource(R.string.settings_profile_sex), stringResource(if (p.sex == 2) R.string.prof_female else R.string.prof_male))
                        InnerDivider()
                        ValueRow(stringResource(R.string.lifestyle_max_hr_override), p.maxHeartRate.toString())
                    }
                }
                PillButton(
                    stringResource(if (p == null) R.string.prof_set else R.string.prof_edit),
                    onClick = { editing = true },
                    icon = R.drawable.ic_edit,
                )
            }
        }
        item {
            RowGroup {
                row {
                    SwitchListRow(stringResource(R.string.lifestyle_sync_profile),
                        stringResource(when (syncStatus) {
                            FeatureHub.ProfileSyncStatus.OFF -> R.string.lifestyle_sync_off
                            FeatureHub.ProfileSyncStatus.WAITING -> R.string.lifestyle_sync_waiting
                            FeatureHub.ProfileSyncStatus.REQUESTED -> R.string.lifestyle_sync_requested
                            FeatureHub.ProfileSyncStatus.UNSUPPORTED_WEIGHT -> R.string.lifestyle_sync_weight_unsupported
                        }),
                        checked = s.sendGoalsToBand, onChange = { enabled -> features.update { it.copy(sendGoalsToBand = enabled) } })
                }
            }
        }
        item { SectionTitle(stringResource(R.string.lifestyle_activity_goals)) }
        item {
            RowGroup {
                row { ValueRow(stringResource(R.string.prof_steps), (s.activityTargets[GoalKind.STEPS] ?: p?.goalSteps ?: DailyGoal.defaultTarget(GoalKind.STEPS)).toString()) }
                row { ValueRow(stringResource(R.string.prof_calories), (s.activityTargets[GoalKind.CALORIES] ?: p?.goalCalories ?: DailyGoal.defaultTarget(GoalKind.CALORIES)).toString()) }
                row { ValueRow(stringResource(R.string.prof_standing), (s.activityTargets[GoalKind.STANDING] ?: p?.goalStandingHours ?: DailyGoal.defaultTarget(GoalKind.STANDING)).toString()) }
                row { ValueRow(stringResource(R.string.prof_moving), (p?.goalMovingMinutes ?: 30).toString()) }
                row { ValueRow(stringResource(R.string.lifestyle_sleep_goal), (s.activityTargets[GoalKind.SLEEP] ?: DailyGoal.defaultTarget(GoalKind.SLEEP)).toString()) }
                row { NavRow(stringResource(R.string.lifestyle_activity_rings), onClick = { editingRings = true }) }
            }
        }
        item { SectionTitle(stringResource(R.string.lifestyle_body_and_training_goals)) }
        item {
            RowGroup {
                val g = s.lifestyleGoals
                row { ValueRow(stringResource(R.string.lifestyle_body_direction), directionLabel(g.bodyDirection)) }
                row { ValueRow(stringResource(R.string.lifestyle_target_weight), g.targetWeightKg?.let { stringResource(R.string.lifestyle_weight_value, it) } ?: "—") }
                row { ValueRow(stringResource(R.string.lifestyle_target_fat_mass), g.targetFatMassKg?.let { stringResource(R.string.lifestyle_weight_value, it) } ?: "—") }
                row { ValueRow(stringResource(R.string.lifestyle_target_fat_percent), g.targetFatPercent?.let { "%.1f%%".format(it) } ?: "—") }
                row { ValueRow(stringResource(R.string.lifestyle_pace), g.paceKgPerWeek?.let { stringResource(R.string.lifestyle_weight_value, it) } ?: "—") }
                row { ValueRow(stringResource(R.string.lifestyle_activity_level), activityLabel(g.activityLevel)) }
                row { ValueRow(stringResource(R.string.lifestyle_weekly_workouts), g.workoutsPerWeek?.toString() ?: "—") }
                row { NavRow(stringResource(R.string.lifestyle_goal_details), onClick = { editingGoals = true }) }
            }
        }
        item { SectionTitle(stringResource(R.string.lifestyle_pressure_goals)) }
        item {
            RowGroup {
                val g = s.lifestyleGoals
                row { ValueRow(stringResource(R.string.lifestyle_pressure_frequency), g.bloodPressureEveryDays?.toString() ?: "—") }
                row {
                    ValueRow(stringResource(R.string.lifestyle_pressure_target), if (g.systolicTarget != null && g.diastolicTarget != null)
                        stringResource(R.string.lifestyle_pressure_value, g.systolicTarget, g.diastolicTarget) else "—")
                }
                row { NavRow(stringResource(R.string.lifestyle_goal_details), onClick = { editingGoals = true }) }
            }
        }
        item { NutritionTargetsSection() }
        if (SettingKind.GOAL_ALERT !in unsupported) {
            item {
                BandSettingCard(stringResource(R.string.settings_goal_alert_title), SettingKind.GOAL_ALERT, features) { raw ->
                    val alert = GoalAlertSettings.read(raw)
                    InnerGroup {
                        InnerSwitch(stringResource(R.string.prof_goal_alert), null, checked = alert.enabled) {
                            features.writeSetting(SettingKind.GOAL_ALERT, alert.copy(enabled = it).applyTo(raw))
                        }
                    }
                }
            }
        }
    }
    if (editingRings) DailyGoalsSheet(today, onDismiss = { editingRings = false })
    if (editingGoals) LifestyleGoalEditor(s.lifestyleGoals,
        onSave = { value -> features.update { it.copy(lifestyleGoals = value) }; editingGoals = false },
        onDismiss = { editingGoals = false })
    if (editing) {
        ProfileEditorSheet(p, onSave = { features.saveProfile(it); editing = false }, onDismiss = { editing = false },
            observedWeightKg = observedWeight, activityTargets = s.activityTargets)
    }
}

@Composable
private fun ValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Omb.text.rowTitle, color = Omb.colors.text, modifier = Modifier.weight(1f))
        Text(value, style = Omb.text.figureS, color = Omb.colors.text)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileEditorSheet(current: UserProfile?, onSave: (UserProfile) -> Unit, onDismiss: () -> Unit,
    observedWeightKg: Double? = null, activityTargets: Map<GoalKind, Int> = emptyMap()) {
    var height by remember { mutableStateOf(current?.heightCm?.toString() ?: "") }
    var weight by remember { mutableStateOf((observedWeightKg ?: current?.weightKg?.toDouble())?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "") }
    // No invented adult age or sex for automatic nutrition/body-composition estimates.
    var birthday by remember { mutableStateOf(current?.birthday) }
    var sex by remember { mutableStateOf(current?.sex?.takeIf { it in 1..2 }) }
    var steps by remember { mutableStateOf((activityTargets[GoalKind.STEPS] ?: current?.goalSteps ?: 8_000).toString()) }
    var calories by remember { mutableStateOf((activityTargets[GoalKind.CALORIES] ?: current?.goalCalories ?: 350).toString()) }
    var standing by remember { mutableStateOf((activityTargets[GoalKind.STANDING] ?: current?.goalStandingHours ?: 12).toString()) }
    var moving by remember { mutableStateOf((current?.goalMovingMinutes ?: 30).toString()) }
    var maxHr by remember { mutableStateOf(current?.maxHeartRateOverride?.toString().orEmpty()) }
    var pickingDate by remember { mutableStateOf(false) }

    val parsed = run {
        val h = height.trim().toIntOrNull()?.takeIf { it in 100..250 }
        val w = weight.trim().replace(',', '.').toFloatOrNull()?.takeIf { it in 20f..300f }
        val st = steps.trim().toIntOrNull()?.takeIf { it in 1..100_000 }
        val ca = calories.trim().toIntOrNull()?.takeIf { it in 1..10_000 }
        val sh = standing.trim().toIntOrNull()?.takeIf { it in 1..24 }
        val mm = moving.trim().toIntOrNull()?.takeIf { it in 1..1_440 }
        val hr = maxHr.toIntOrNull()?.takeIf { it in 40..250 }
        val birth = birthday?.takeIf { it.year >= 1900 && !it.isAfter(LocalDate.now()) }
        val selectedSex = sex
        if (h == null || w == null || st == null || ca == null || sh == null || mm == null ||
            birth == null || selectedSex == null || (maxHr.isNotBlank() && hr == null)) {
            null
        } else {
            UserProfile(h, w, birth, selectedSex, st, ca, sh, mm, hr)
        }
    }

    OmbSheet(onDismiss) {
        Text(stringResource(R.string.prof_title), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(stringResource(R.string.prof_height), height, Modifier.weight(1f)) { height = it }
            NumberField(stringResource(R.string.prof_weight), weight, Modifier.weight(1f), decimal = true) { weight = it }
        }
        InnerGroupOnContainer {
            TimeLikeRow(stringResource(R.string.prof_birthday), birthday?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                ?: stringResource(R.string.lifestyle_not_set)) { pickingDate = true }
        }
        ChoiceLabel(stringResource(R.string.prof_sex))
        ChoicePillsOnSheet(listOf(1 to stringResource(R.string.prof_male), 2 to stringResource(R.string.prof_female)), sex) { sex = it }
        NumberField(stringResource(R.string.lifestyle_max_hr_override), maxHr) { maxHr = it }
        SectionTitle(stringResource(R.string.settings_profile_band_goals), Modifier.padding(start = 0.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(stringResource(R.string.prof_steps), steps, Modifier.weight(1f)) { steps = it }
            NumberField(stringResource(R.string.prof_calories), calories, Modifier.weight(1f)) { calories = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(stringResource(R.string.prof_standing), standing, Modifier.weight(1f)) { standing = it }
            NumberField(stringResource(R.string.prof_moving), moving, Modifier.weight(1f)) { moving = it }
        }
        // Only complain once something's been typed; a fresh editor just has Save disabled.
        if (parsed == null && (height.isNotBlank() || weight.isNotBlank())) {
            Text(stringResource(R.string.prof_invalid), style = Omb.text.rowSub, color = Omb.colors.error)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.alarms_save), { parsed?.let(onSave) }, Modifier.fillMaxWidth(), large = true, enabled = parsed != null)
            PillButton(stringResource(R.string.cancel), onDismiss, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }

    if (pickingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = birthday?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
            yearRange = 1900..LocalDate.now().year,
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                PillButton(stringResource(R.string.ok), {
                    state.selectedDateMillis?.let { birthday = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickingDate = false
                }, style = PillStyle.TEXT)
            },
            dismissButton = { PillButton(stringResource(R.string.cancel), { pickingDate = false }, style = PillStyle.TEXT) },
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun InnerGroupOnContainer(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(OmbShapes.inner).background(Omb.colors.surfaceContainer)) { content() }
}

@Composable
private fun TimeLikeRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(OmbShapes.inner).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Omb.text.rowTitle, color = Omb.colors.text, modifier = Modifier.weight(1f))
        Text(value, style = Omb.text.chip, color = Omb.colors.primary)
    }
}

/** Pills on a sheet: unselected ones on the container colour so they show against the surface. */
@Composable
private fun <T> ChoicePillsOnSheet(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            PillButton(
                label,
                { onSelect(value) },
                style = PillStyle.FILLED,
                container = if (on) Omb.colors.primary else Omb.colors.surfaceContainer,
                content = if (on) Omb.colors.onPrimary else Omb.colors.text,
            )
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier = Modifier, decimal: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(7)) },
        singleLine = true,
        label = { Text(label, maxLines = 1) },
        textStyle = Omb.text.rowTitle.copy(color = Omb.colors.text),
        shape = OmbShapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun directionLabel(direction: BodyGoalDirection?): String = stringResource(when (direction) {
    BodyGoalDirection.LOSE -> R.string.lifestyle_lose
    BodyGoalDirection.MAINTAIN -> R.string.lifestyle_maintain
    BodyGoalDirection.GAIN -> R.string.lifestyle_gain
    null -> R.string.lifestyle_not_set
})

@Composable
private fun activityLabel(level: LifestyleActivityLevel?): String = stringResource(when (level) {
    LifestyleActivityLevel.SEDENTARY -> R.string.lifestyle_sedentary
    LifestyleActivityLevel.LIGHT -> R.string.lifestyle_light
    LifestyleActivityLevel.MODERATE -> R.string.lifestyle_moderate
    LifestyleActivityLevel.ACTIVE -> R.string.lifestyle_active
    null -> R.string.lifestyle_not_set
})

@Composable
private fun LifestyleGoalEditor(current: HealthLifestyleGoals,
    onSave: (HealthLifestyleGoals) -> Unit, onDismiss: () -> Unit) {
    var direction by remember { mutableStateOf(current.bodyDirection) }
    var activity by remember { mutableStateOf(current.activityLevel) }
    var target by remember { mutableStateOf(current.targetWeightKg?.toString().orEmpty()) }
    var fatMass by remember { mutableStateOf(current.targetFatMassKg?.toString().orEmpty()) }
    var fatPercent by remember { mutableStateOf(current.targetFatPercent?.toString().orEmpty()) }
    var pace by remember { mutableStateOf(current.paceKgPerWeek?.toString().orEmpty()) }
    var workouts by remember { mutableStateOf(current.workoutsPerWeek?.toString().orEmpty()) }
    var goal by remember { mutableStateOf(current.workoutGoal.orEmpty()) }
    var experience by remember { mutableStateOf(current.experience.orEmpty()) }
    var equipment by remember { mutableStateOf(current.equipment.orEmpty()) }
    var frequency by remember { mutableStateOf(current.bloodPressureEveryDays?.toString().orEmpty()) }
    var systolic by remember { mutableStateOf(current.systolicTarget?.toString().orEmpty()) }
    var diastolic by remember { mutableStateOf(current.diastolicTarget?.toString().orEmpty()) }
    val targetValue = target.replace(',', '.').toDoubleOrNull()?.takeIf { it in 1.0..1000.0 }
    val fatMassValue = fatMass.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.1..1000.0 }
    val fatPercentValue = fatPercent.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.1..100.0 }
    val paceValue = pace.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.01..20.0 }
    val workoutsValue = workouts.toIntOrNull()?.takeIf { it in 1..21 }
    val frequencyValue = frequency.toIntOrNull()?.takeIf { it in 1..365 }
    val sys = systolic.toIntOrNull()?.takeIf { it in 1..1000 }
    val dia = diastolic.toIntOrNull()?.takeIf { it in 1..1000 }
    val valid = (target.isBlank() || targetValue != null) && (pace.isBlank() || paceValue != null) &&
        (fatMass.isBlank() || fatMassValue != null) && (fatPercent.isBlank() || fatPercentValue != null) &&
        (workouts.isBlank() || workoutsValue != null) && (frequency.isBlank() || frequencyValue != null) &&
        ((systolic.isBlank() && diastolic.isBlank()) || (sys != null && dia != null && dia <= sys))
    OmbSheet(onDismiss) {
        Text(stringResource(R.string.lifestyle_profile_goals), style = Omb.text.sheetTitle, color = Omb.colors.text)
        ChoiceLabel(stringResource(R.string.lifestyle_body_direction))
        ChoicePillsOnSheet(listOf<BodyGoalDirection?>(null, BodyGoalDirection.LOSE)
            .map { it to directionLabel(it) }, direction) { direction = it }
        ChoicePillsOnSheet(listOf<BodyGoalDirection?>(BodyGoalDirection.MAINTAIN, BodyGoalDirection.GAIN)
            .map { it to directionLabel(it) }, direction) { direction = it }
        NumberField(stringResource(R.string.lifestyle_target_weight), target, Modifier.fillMaxWidth(), decimal = true) { target = it }
        NumberField(stringResource(R.string.lifestyle_target_fat_mass), fatMass, Modifier.fillMaxWidth(), decimal = true) { fatMass = it }
        NumberField(stringResource(R.string.lifestyle_target_fat_percent), fatPercent, Modifier.fillMaxWidth(), decimal = true) { fatPercent = it }
        NumberField(stringResource(R.string.lifestyle_pace), pace, Modifier.fillMaxWidth(), decimal = true) { pace = it }
        ChoiceLabel(stringResource(R.string.lifestyle_activity_level))
        ChoicePillsOnSheet(listOf<LifestyleActivityLevel?>(null, LifestyleActivityLevel.SEDENTARY, LifestyleActivityLevel.LIGHT)
            .map { it to activityLabel(it) }, activity) { activity = it }
        ChoicePillsOnSheet(listOf<LifestyleActivityLevel?>(LifestyleActivityLevel.MODERATE, LifestyleActivityLevel.ACTIVE)
            .map { it to activityLabel(it) }, activity) { activity = it }
        NumberField(stringResource(R.string.lifestyle_weekly_workouts), workouts, Modifier.fillMaxWidth()) { workouts = it }
        GoalTextField(stringResource(R.string.lifestyle_workout_goal), goal) { goal = it }
        GoalTextField(stringResource(R.string.lifestyle_experience), experience) { experience = it }
        GoalTextField(stringResource(R.string.lifestyle_equipment), equipment) { equipment = it }
        SectionTitle(stringResource(R.string.lifestyle_pressure_goals))
        Text(stringResource(R.string.lifestyle_pressure_personal), style = Omb.text.meta, color = Omb.colors.textSecondary)
        NumberField(stringResource(R.string.lifestyle_pressure_frequency), frequency, Modifier.fillMaxWidth()) { frequency = it }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(stringResource(R.string.lifestyle_systolic), systolic, Modifier.weight(1f)) { systolic = it }
            NumberField(stringResource(R.string.lifestyle_diastolic), diastolic, Modifier.weight(1f)) { diastolic = it }
        }
        PillButton(stringResource(R.string.lifestyle_save), onClick = {
            onSave(HealthLifestyleGoals(direction, targetValue, paceValue, activity, workoutsValue,
                goal.trim().ifBlank { null }, experience.trim().ifBlank { null }, equipment.trim().ifBlank { null },
                frequencyValue, sys, dia, fatMassValue, fatPercentValue))
        }, modifier = Modifier.fillMaxWidth(), large = true, enabled = valid)
    }
}

@Composable
private fun GoalTextField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = { onChange(it.take(100)) },
        label = { Text(label) }, singleLine = true, shape = OmbShapes.small, modifier = Modifier.fillMaxWidth())
}
