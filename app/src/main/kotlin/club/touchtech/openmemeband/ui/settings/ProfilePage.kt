package club.touchtech.openmemeband.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.features.nutritionActivity
import club.touchtech.openmemeband.protocol.features.UserProfile
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionWeightGoal
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.nutrition.NutritionTargetsSection
import club.touchtech.openmemeband.ui.nutrition.NutritionViewModel
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DailyGoalsSheet
import club.touchtech.openmemeband.ui.today.TodayViewModel
import club.touchtech.openmemeband.ui.today.dayDataOf
import club.touchtech.openmemeband.ui.today.unitLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The Settings row uses the current observed weight when one exists. */
@Composable
internal fun profileSummary(p: UserProfile?, observedWeightKg: Double? = null): String =
    if (p == null) stringResource(R.string.profile_fill)
    else stringResource(R.string.profile_summary_value, p.heightCm, formatWeight((observedWeightKg ?: p.weightKg.toDouble()).toFloat()))

private fun fmtProfileNumber(value: Double): String = java.text.NumberFormat.getIntegerInstance().format(value)

private fun formatWeight(kg: Float): String =
    if (kg % 1f == 0f) kg.toInt().toString() else String.format(Locale.getDefault(), "%.1f", kg)

@Composable
private fun weightLabel(weight: Double?) = weight?.let { stringResource(R.string.lifestyle_weight_value, it) } ?: "—"

@Composable
internal fun ProfilePage(features: FeaturesViewModel = viewModel(), nutrition: NutritionViewModel = viewModel(), asTab: Boolean = false) {
    val navigator = nav
    val s by features.settings.collectAsStateWithLifecycle()
    val health by features.healthProfile.collectAsStateWithLifecycle()
    val nutritionTargets by nutrition.effectiveTargets.collectAsStateWithLifecycle()
    val p = s.profile
    val goals = s.lifestyleGoals
    val c = Omb.colors
    val bodyWeight = health.currentWeightKg ?: p?.weightKg?.toDouble()
    val reference = adultWeightReference(p?.heightCm, bodyWeight, ageYears(p?.birthday, LocalDate.now()), goals.bodyDirection)
    val open: (SettingsPage) -> Unit = { navigator.push(Route.SettingsSub(it)) }
    val content: LazyListScope.() -> Unit = {
        if (asTab) item(key = "profile_header") { TabHeader(stringResource(R.string.profile_title)) }
        item(key = "profile_summary") {
            Column(
                Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primaryContainer).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(44.dp).clip(OmbShapes.small).background(c.primary), contentAlignment = Alignment.Center) {
                        Icon(painterResource(if (asTab) R.drawable.ic_nav_profile else R.drawable.ic_accessibility), null, Modifier.size(24.dp), tint = c.onPrimary)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.settings_profile_you), style = Omb.text.hero, color = c.onPrimaryContainer)
                        Text(stringResource(R.string.profile_shared_local), style = Omb.text.meta, color = c.onPrimaryContainer)
                    }
                }
                if (p == null) {
                    Text(stringResource(R.string.profile_setup_hint), style = Omb.text.body, color = c.onPrimaryContainer)
                    if (bodyWeight != null) ProfileHeroMeasure(stringResource(R.string.lifestyle_current_weight), weightLabel(bodyWeight), c.onPrimaryContainer, Modifier.fillMaxWidth())
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ProfileHeroMeasure(stringResource(if (health.latestBody != null) R.string.lifestyle_current_weight else R.string.lifestyle_baseline_weight),
                            weightLabel(bodyWeight), c.onPrimaryContainer, Modifier.weight(1f))
                        ProfileHeroMeasure(stringResource(R.string.settings_profile_height),
                            stringResource(R.string.settings_cm, p.heightCm), c.onPrimaryContainer, Modifier.weight(1f))
                    }
                }
                PillButton(stringResource(if (p == null || (asTab && (goals.bodyDirection == null || goals.activityLevel == null)))
                    R.string.profile_wizard_start else R.string.profile_wizard_edit),
                    { navigator.push(Route.ProfileQuestionnaire) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_edit, large = true)
            }
        }
        if (!asTab) item {
            ProfileAssessmentLink(reference) { open(SettingsPage.PROFILE_ASSESSMENT) }
        }
        item { SectionTitle(stringResource(R.string.profile_plan)) }
        item {
            val label = listOfNotNull(
                goals.targetWeightKg?.takeIf { goals.bodyDirection == BodyGoalDirection.LOSE || goals.bodyDirection == BodyGoalDirection.GAIN }
                    ?.let { stringResource(R.string.profile_weight_goal_value, weightLabel(it)) },
                nutritionTargets.kcal?.let { stringResource(R.string.nutrition_kcal_value, fmtProfileNumber(it)) },
            ).joinToString(" · ").ifBlank { stringResource(R.string.profile_weight_nutrition_hint) }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                ProfileTile(R.drawable.ic_restaurant, stringResource(R.string.profile_weight_nutrition),
                    directionLabel(goals.bodyDirection), label, c.mintContainer, c.onMintContainer, Modifier.fillMaxWidth()) { open(SettingsPage.PROFILE_BODY) }
            }
        }
        if (!BuildConfig.NUTRITION_ONLY) item {
            RowGroup {
                row {
                    val steps = s.activityTargets[GoalKind.STEPS] ?: p?.goalSteps ?: DailyGoal.defaultTarget(GoalKind.STEPS)
                    SettingsNavRow(stringResource(R.string.profile_activity), stringResource(R.string.profile_steps_value, steps),
                        R.drawable.ic_directions_walk, c.sunContainer, c.onSunContainer) { open(SettingsPage.PROFILE_ACTIVITY) }
                }
            }
        }
        item(key = "health_reminder_settings") { HealthReminderLink() }
        if (asTab) {
            item(key = "profile_assessment") { ProfileAssessmentLink(reference) { open(SettingsPage.PROFILE_ASSESSMENT) } }
            item(key = "profile_connections_title") { SectionTitle(stringResource(R.string.nutrition_profile_connections)) }
            item(key = "profile_connections") { NutritionProfileConnections() }
            item(key = "profile_app_title") { SectionTitle(stringResource(R.string.nutrition_profile_app)) }
            item(key = "profile_app_settings") { NutritionAppSettingsRow() }
        }
    }
    if (asTab) TabScreen(content = content)
    else PushedScreen(stringResource(R.string.profile_title), onBack = { navigator.back() }, content = content)
}

@Composable
private fun ProfileAssessmentLink(reference: AdultWeightReference?, open: () -> Unit) {
    val c = Omb.colors
    RowGroup {
        row {
            SettingsNavRow(stringResource(R.string.assessment_title),
                reference?.let { stringResource(R.string.assessment_bmi_value, assessmentNumber(it.bmi)) }
                    ?: stringResource(if (BuildConfig.NUTRITION_ONLY) R.string.nutrition_app_weight else R.string.assessment_intro_short),
                R.drawable.ic_monitor_heart, c.primaryContainer, c.onPrimaryContainer, onClick = open)
        }
    }
}

@Composable
private fun ProfileHeroMeasure(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Omb.text.meta, color = color)
        Text(value, style = Omb.text.figureM, color = color)
    }
}

@Composable
private fun ProfileTile(@DrawableRes icon: Int, label: String, value: String, detail: String?,
    container: Color, foreground: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxHeight().clip(OmbShapes.tile).background(container)
            .clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = foreground)
            Text(label, style = Omb.text.tileLabel, color = foreground, modifier = Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp), tint = foreground)
        }
        Text(value, style = Omb.text.cardTitle, color = foreground)
        if (detail != null) Text(detail, style = Omb.text.meta, color = foreground)
    }
}

@Composable
internal fun ProfilePersonalPage(features: FeaturesViewModel = viewModel()) {
    val navigator = nav
    val s by features.settings.collectAsStateWithLifecycle()
    val health by features.healthProfile.collectAsStateWithLifecycle()
    val p = s.profile
    PushedScreen(stringResource(R.string.profile_personal), onBack = { navigator.back() }) {
        item { Text(stringResource(R.string.profile_personal_hint), style = Omb.text.body, color = Omb.colors.textSecondary) }
        if (p != null) item {
            RowGroup {
                row { ValueRow(stringResource(R.string.settings_profile_height), stringResource(R.string.settings_cm, p.heightCm)) }
                row {
                    ValueRow(stringResource(if (health.latestBody != null) R.string.lifestyle_current_weight else R.string.lifestyle_baseline_weight),
                        weightLabel(health.currentWeightKg ?: p.weightKg.toDouble()))
                }
                row { ValueRow(stringResource(R.string.prof_birthday), p.birthday.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) }
                row { ValueRow(stringResource(R.string.settings_profile_sex), stringResource(if (p.sex == 2) R.string.prof_female else R.string.prof_male)) }
            }
        }
        item {
            PillButton(stringResource(if (p == null) R.string.profile_wizard_start else R.string.profile_wizard_edit),
                { navigator.push(Route.ProfileQuestionnaire) }, Modifier.fillMaxWidth(), large = true, icon = R.drawable.ic_edit)
        }
        item {
            if (health.latestBody != null) Text(stringResource(R.string.profile_weight_from_history), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
    }
}

@Composable
internal fun ProfileBodyPage(features: FeaturesViewModel = viewModel(), nutrition: NutritionViewModel = viewModel()) {
    val navigator = nav
    val s by features.settings.collectAsStateWithLifecycle()
    val health by features.healthProfile.collectAsStateWithLifecycle()
    val g = s.lifestyleGoals
    val context by nutrition.profile.collectAsStateWithLifecycle()
    val config by nutrition.settings.collectAsStateWithLifecycle()
    PushedScreen(stringResource(R.string.profile_weight_nutrition), onBack = { navigator.back() }) {
        item {
            Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(Omb.colors.mintContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(directionLabel(g.bodyDirection), style = Omb.text.hero, color = Omb.colors.onMintContainer)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProfileHeroMeasure(stringResource(R.string.lifestyle_current_weight), weightLabel(health.currentWeightKg),
                        Omb.colors.onMintContainer, Modifier.weight(1f))
                    if (g.bodyDirection == BodyGoalDirection.LOSE || g.bodyDirection == BodyGoalDirection.GAIN) {
                        ProfileHeroMeasure(stringResource(R.string.lifestyle_target_weight), weightLabel(g.targetWeightKg),
                            Omb.colors.onMintContainer, Modifier.weight(1f))
                    }
                }
            }
        }
        item { Text(stringResource(R.string.profile_body_hint), style = Omb.text.body, color = Omb.colors.textSecondary) }
        item {
            RowGroup {
                if (g.bodyDirection == BodyGoalDirection.LOSE || g.bodyDirection == BodyGoalDirection.GAIN) {
                    row { ValueRow(stringResource(R.string.lifestyle_pace), weightLabel(g.paceKgPerWeek)) }
                }
                row { ValueRow(stringResource(R.string.lifestyle_activity_level), activityLabel(g.activityLevel)) }
            }
        }
        item { PillButton(stringResource(R.string.profile_wizard_edit), { navigator.push(Route.ProfileQuestionnaire) }, Modifier.fillMaxWidth(), large = true, icon = R.drawable.ic_edit) }
        item { NutritionTargetsSection(nutrition) }
        if (config.mode == NutritionGoalMode.ESTIMATED && context.estimate(config) == null && s.profile == null) item {
            RowGroup {
                row { SettingsNavRow(stringResource(R.string.profile_personal), null, R.drawable.ic_accessibility) { navigator.push(Route.ProfileQuestionnaire) } }
            }
        }
    }
}

private fun activityTitle(kind: GoalKind): Int = when (kind) {
    GoalKind.STEPS -> R.string.prof_steps
    GoalKind.CALORIES -> R.string.profile_active_calories
    GoalKind.STANDING -> R.string.prof_standing
    GoalKind.SLEEP -> R.string.lifestyle_sleep_goal
    GoalKind.DISTANCE -> R.string.profile_distance
    GoalKind.WORKOUT -> R.string.profile_daily_workouts
}

@Composable
internal fun ProfileActivityPage(features: FeaturesViewModel = viewModel(), today: TodayViewModel = viewModel(), health: HealthViewModel = viewModel()) {
    val navigator = nav
    val s by features.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<GoalKind?>(null) }
    var editingMoving by remember { mutableStateOf(false) }
    var rings by remember { mutableStateOf(false) }
    fun target(kind: GoalKind) = s.activityTargets[kind] ?: DailyGoal.defaultTarget(kind)
    val age = ageYears(s.profile?.birthday, LocalDate.now())
    val reference = adultActivityReference(age)
    val stepHistory = if (reference != null) dayDataOf(health, LocalDate.now().minusDays(1)) else null
    val baseline = stepHistory?.week?.let(::recentStepBaseline)
    val stepTarget = target(GoalKind.STEPS)
    PushedScreen(stringResource(R.string.profile_activity), onBack = { navigator.back() }) {
        item { Text(stringResource(R.string.profile_activity_hint), style = Omb.text.body, color = Omb.colors.textSecondary) }
        if (reference != null) item {
            StepReferenceCard(baseline, stepTarget) { value ->
                // The card is read-only until this explicit user action; only steps change.
                if (suggestedStepTarget(baseline, stepTarget) == value) {
                    features.update { state -> state.copy(activityTargets = state.activityTargets + (GoalKind.STEPS to value)) }
                }
            }
        }
        item { ActivityReferenceCard(reference, age) }
        item { Text(stringResource(R.string.assessment_intensity_limit), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
        item { SectionTitle(stringResource(R.string.profile_custom_goals)) }
        item { Text(stringResource(R.string.profile_custom_goals_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
        item {
            RowGroup {
                for (kind in listOf(GoalKind.STEPS, GoalKind.CALORIES, GoalKind.STANDING, GoalKind.SLEEP, GoalKind.DISTANCE, GoalKind.WORKOUT)) {
                    row {
                        SettingsNavRow(stringResource(activityTitle(kind)),
                            stringResource(R.string.profile_target_with_unit, target(kind), stringResource(kind.unitLabel))) { editing = kind }
                    }
                }
                s.profile?.let { profile ->
                    row {
                        SettingsNavRow(stringResource(R.string.prof_moving),
                            stringResource(R.string.profile_target_with_unit, profile.goalMovingMinutes, stringResource(R.string.profile_minutes_per_day))) { editingMoving = true }
                    }
                }
            }
        }
        item {
            RowGroup {
                row {
                    SettingsNavRow(stringResource(R.string.lifestyle_activity_rings), stringResource(R.string.profile_rings_hint),
                        R.drawable.ic_target) { rings = true }
                }
                row {
                    SettingsNavRow(stringResource(R.string.profile_nutrition_activity), activityLabel(s.lifestyleGoals.activityLevel),
                        R.drawable.ic_restaurant) { navigator.push(Route.SettingsSub(SettingsPage.PROFILE_BODY)) }
                }
            }
        }
        item { Text(stringResource(R.string.profile_nutrition_activity_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
    }
    if (rings) DailyGoalsSheet(today, onDismiss = { rings = false })
    editing?.let { kind ->
        SingleTargetEditor(stringResource(activityTitle(kind)), target(kind), kind.min..kind.max, { value ->
            features.update { state -> state.copy(activityTargets = state.activityTargets + (kind to value)) }
            editing = null
        }, { editing = null })
    }
    val moving = s.profile?.goalMovingMinutes
    if (editingMoving && moving != null) SingleTargetEditor(stringResource(R.string.prof_moving), moving, 1..1440, { value ->
        features.update { it.copy(profile = it.profile?.copy(goalMovingMinutes = value)) }
        editingMoving = false
    }, { editingMoving = false })
}

/** Legacy nutrition-goal entry opens the same plan, not a separate profile. */
@Composable
internal fun ProfileNutritionPage() = ProfileBodyPage()

@Composable
private fun ValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = Omb.text.rowTitle, color = Omb.colors.text, modifier = Modifier.weight(1f))
        Text(value, style = Omb.text.rowSub, color = Omb.colors.textSecondary, modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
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
    val steps = activityTargets[GoalKind.STEPS] ?: current?.goalSteps ?: DailyGoal.defaultTarget(GoalKind.STEPS)
    val calories = activityTargets[GoalKind.CALORIES] ?: current?.goalCalories ?: DailyGoal.defaultTarget(GoalKind.CALORIES)
    val standing = activityTargets[GoalKind.STANDING] ?: current?.goalStandingHours ?: DailyGoal.defaultTarget(GoalKind.STANDING)
    val moving = current?.goalMovingMinutes ?: 30
    var pickingDate by remember { mutableStateOf(false) }

    val parsed = run {
        val h = height.trim().toIntOrNull()?.takeIf { it in 100..250 }
        val w = weight.trim().replace(',', '.').toFloatOrNull()?.takeIf { it in 20f..300f }
        val birth = birthday?.takeIf { it.year >= 1900 && !it.isAfter(LocalDate.now()) }
        val selectedSex = sex
        if (h == null || w == null || birth == null || selectedSex == null) {
            null
        } else {
            UserProfile(h, w, birth, selectedSex, steps, calories, standing, moving, current?.maxHeartRateOverride)
        }
    }

    OmbSheet(onDismiss) {
        Text(stringResource(R.string.profile_personal), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.profile_personal_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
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
        if (parsed == null && (height.isNotBlank() || weight.isNotBlank())) {
            Text(stringResource(R.string.profile_personal_invalid), style = Omb.text.rowSub, color = Omb.colors.error)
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoicePillsOnSheet(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

private fun fmtPace(value: Double): String = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value)

@Composable
private fun BodyGoalEditor(current: HealthLifestyleGoals, profile: club.touchtech.openmemeband.protocol.nutrition.NutritionProfileInput?,
    nutrition: NutritionSettings, onSave: (HealthLifestyleGoals) -> Unit, onDismiss: () -> Unit) {
    var direction by remember { mutableStateOf(current.bodyDirection) }
    var activity by remember { mutableStateOf(current.activityLevel) }
    var target by remember { mutableStateOf(current.targetWeightKg?.toString().orEmpty()) }
    var pace by remember { mutableStateOf(current.paceKgPerWeek?.toString().orEmpty()) }
    val changesWeight = direction == BodyGoalDirection.LOSE || direction == BodyGoalDirection.GAIN
    val parsed = parseBodyGoals(current, direction, activity, target, pace)
    val weightReference = profile?.let { adultWeightReference(it.heightCm, it.weightKg, it.ageYears, direction) }
    val firstTarget = if (direction == BodyGoalDirection.LOSE) firstLossTarget(profile) else null
    val chosenTarget = target.trim().replace(',', '.').toDoubleOrNull()
    val chosenPace = pace.trim().replace(',', '.').toDoubleOrNull()
    val firstPlanRate = firstTarget?.let { suggestedLossPace(profile, activity, it) }
    val rate = if (direction == BodyGoalDirection.LOSE) suggestedLossPace(profile, activity, chosenTarget) else null
    val planAlreadyChosen = firstTarget == chosenTarget && firstPlanRate == chosenPace
    val preview = parsed?.let { goal ->
        nutrition.estimate(profile, goal.activityLevel.nutritionActivity(),
            NutritionWeightGoal.entries.firstOrNull { it.name == goal.bodyDirection?.name }, goal.paceKgPerWeek, goal.targetWeightKg)
    }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    OmbSheet(onDismiss) {
        Text(stringResource(R.string.profile_body), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.profile_body_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
        ChoiceLabel(stringResource(R.string.lifestyle_body_direction))
        ChoicePillsOnSheet(listOf<BodyGoalDirection?>(null, BodyGoalDirection.LOSE, BodyGoalDirection.MAINTAIN, BodyGoalDirection.GAIN)
            .map { it to directionLabel(it) }, direction) { direction = it }
        ChoiceLabel(stringResource(R.string.lifestyle_activity_level))
        ChoicePillsOnSheet((listOf<LifestyleActivityLevel?>(null) + LifestyleActivityLevel.entries)
            .map { it to activityLabel(it) }, activity) { activity = it }
        Text(stringResource(R.string.profile_activity_level_hint), style = Omb.text.meta, color = Omb.colors.textSecondary)
        if (changesWeight) {
            weightReference?.let { ref ->
                Text(stringResource(R.string.assessment_weight_range, assessmentNumber(ref.minKg), assessmentNumber(ref.upperExclusiveKg)),
                    style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            if (firstTarget != null) {
                Text(stringResource(R.string.profile_loss_milestone_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                if (firstPlanRate != null) {
                    PillButton(stringResource(R.string.profile_apply_suggested_plan),
                        { target = firstTarget.toString(); pace = firstPlanRate.toString() },
                        Modifier.fillMaxWidth(), enabled = !planAlreadyChosen, style = PillStyle.TONAL)
                    Text(stringResource(R.string.profile_suggested_plan_values, assessmentNumber(firstTarget), fmtPace(firstPlanRate)),
                        style = Omb.text.meta, color = Omb.colors.textSecondary)
                    Text(stringResource(R.string.profile_pace_suggested_explain), style = Omb.text.meta, color = Omb.colors.textSecondary)
                } else PillButton(stringResource(R.string.profile_apply_weight_milestone, assessmentNumber(firstTarget)),
                    { target = firstTarget.toString() }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            }
            NumberField(stringResource(R.string.lifestyle_target_weight), target, Modifier.fillMaxWidth(), decimal = true) { target = it }
            NumberField(stringResource(R.string.lifestyle_pace), pace, Modifier.fillMaxWidth(), decimal = true) { pace = it }
            if (direction == BodyGoalDirection.LOSE) {
                Text(stringResource(R.string.profile_cdc_pace), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                PillButton(stringResource(R.string.profile_cdc_source), { uriHandler.openUri("https://www.cdc.gov/healthy-weight-growth/losing-weight/") },
                    Modifier.fillMaxWidth(), style = PillStyle.TEXT)
                if (rate != null && rate != chosenPace && (firstPlanRate == null || chosenTarget != firstTarget)) {
                    PillButton(stringResource(R.string.profile_apply_pace, fmtPace(rate)),
                        { pace = rate.toString() }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                    Text(stringResource(R.string.profile_pace_suggested_explain), style = Omb.text.meta, color = Omb.colors.textSecondary)
                } else if (rate == null && firstPlanRate == null) {
                    Text(stringResource(R.string.profile_pace_no_suggestion), style = Omb.text.meta, color = Omb.colors.textSecondary)
                }
            } else Text(stringResource(R.string.profile_gain_pace_hint), style = Omb.text.meta, color = Omb.colors.textSecondary)
        }
        preview?.let { targets ->
            val c = Omb.colors
            Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.profile_plan_preview), style = Omb.text.cardTitle, color = c.onMintContainer)
                Text(stringResource(R.string.nutrition_kcal_value, fmtProfileNumber(requireNotNull(targets.kcal))), style = Omb.text.figureM,
                    color = c.onMintContainer)
                Text(stringResource(R.string.nutrition_estimate_macros, fmtProfileNumber(requireNotNull(targets.protein)),
                    fmtProfileNumber(requireNotNull(targets.fat)), fmtProfileNumber(requireNotNull(targets.carbs))),
                    style = Omb.text.rowSub, color = c.onMintContainer)
                if (nutrition.mode == NutritionGoalMode.MANUAL) Text(stringResource(R.string.profile_preview_manual),
                    style = Omb.text.meta, color = c.onMintContainer)
            }
        }
        ProfileEditorControls(parsed != null, onDismiss) { parsed?.let(onSave) }
    }
}

@Composable
private fun SingleTargetEditor(label: String, current: Int, range: IntRange, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var input by remember { mutableStateOf(current.toString()) }
    val parsed = parseActivityTarget(input, current, range)
    OmbSheet(onDismiss) {
        Text(label, style = Omb.text.sheetTitle, color = Omb.colors.text)
        NumberField(label, input, Modifier.fillMaxWidth()) { input = it }
        Text(stringResource(R.string.profile_range, range.first, range.last), style = Omb.text.meta, color = Omb.colors.textSecondary)
        ProfileEditorControls(parsed != null, onDismiss) { parsed?.let(onSave) }
    }
}

@Composable
private fun ProfileEditorControls(valid: Boolean, dismiss: () -> Unit, save: () -> Unit) {
    if (!valid) Text(stringResource(R.string.profile_check_values), style = Omb.text.rowSub, color = Omb.colors.error)
    PillButton(stringResource(R.string.lifestyle_save), save, Modifier.fillMaxWidth(), large = true, enabled = valid)
    PillButton(stringResource(R.string.cancel), dismiss, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
}
