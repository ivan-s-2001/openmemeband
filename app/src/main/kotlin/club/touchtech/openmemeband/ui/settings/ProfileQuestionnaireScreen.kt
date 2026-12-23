package club.touchtech.openmemeband.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionMacroStrategy
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.devices.ScaleRegistration
import club.touchtech.openmemeband.ui.devices.ScaleWeighingViewModel
import club.touchtech.openmemeband.ui.health.scaleHasPermissions
import club.touchtech.openmemeband.ui.health.scalePermissions
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.nutrition.NutritionField
import club.touchtech.openmemeband.ui.nutrition.NutritionPage
import club.touchtech.openmemeband.ui.nutrition.fmt
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.Track
import java.time.LocalDate

/** One question and one primary action at a time; ordinary profile data and goals are saved together. */
@Composable
internal fun ProfileQuestionnaireScreen(vm: ProfileQuestionnaireViewModel = viewModel(), scale: ScaleWeighingViewModel = viewModel()) {
    val navigation = nav
    val context = LocalContext.current
    val registration = remember(context) { ScaleRegistration(context) }
    var permissionDenied by remember { mutableStateOf(false) }
    fun launchMeasurement() {
        val device = registration.current() ?: return
        vm.requestScale(registering = false)
        scale.startManual(device)
        navigation.push(Route.ScaleWeighing)
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (scaleHasPermissions(context) && navigation.top == Route.ProfileQuestionnaire) launchMeasurement()
        else permissionDenied = true
    }
    fun weigh() {
        permissionDenied = false
        if (registration.current() == null) {
            vm.requestScale(registering = true)
            navigation.push(Route.ScaleDevice)
        } else if (scaleHasPermissions(context)) launchMeasurement()
        else permissions.launch(scalePermissions())
    }
    LaunchedEffect(navigation.top) {
        if (navigation.top == Route.ProfileQuestionnaire) {
            vm.begin()
            when (vm.scaleRequest) {
                WizardScaleRequest.REGISTERING -> {
                    vm.cancelScale()
                    if (registration.current() != null) {
                        if (scaleHasPermissions(context)) launchMeasurement()
                        else permissions.launch(scalePermissions())
                    }
                }
                WizardScaleRequest.WEIGHING -> vm.cancelScale() // Returned without an accepted reading.
                WizardScaleRequest.NONE -> Unit
            }
        }
    }
    fun back() {
        if (!vm.back()) { vm.discard(); navigation.back() }
    }

    val d = vm.draft
    val today = LocalDate.now()
    val c = Omb.colors
    if (d == null) {
        NutritionPage(stringResource(R.string.profile_wizard_title), ::back) {
            if (vm.failed) {
                Text(stringResource(R.string.lifestyle_error), color = c.error, style = Omb.text.rowSub)
                PillButton(stringResource(R.string.household_retry), vm::begin, Modifier.fillMaxWidth())
            } else Text(stringResource(R.string.nutrition_loading), color = c.textSecondary)
        }
        return
    }
    val step = vm.step
    val steps = d.steps
    val count = steps.indexOf(step) + 1
    val question = stringResource(when (step) {
        ProfileQuestion.GOAL -> R.string.profile_wizard_goal
        ProfileQuestion.SEX -> R.string.profile_wizard_sex
        ProfileQuestion.BIRTHDAY -> R.string.profile_wizard_birth
        ProfileQuestion.HEIGHT -> R.string.profile_wizard_height
        ProfileQuestion.WEIGHT -> R.string.profile_wizard_weight
        ProfileQuestion.ACTIVITY -> R.string.profile_wizard_activity
        ProfileQuestion.TARGET -> R.string.profile_wizard_target
        ProfileQuestion.PACE -> R.string.profile_wizard_pace
        ProfileQuestion.STRATEGY -> R.string.profile_wizard_strategy
        ProfileQuestion.REVIEW -> R.string.profile_wizard_review
    })
    NutritionPage(stringResource(R.string.profile_wizard_title), ::back, subtitle = stringResource(R.string.profile_wizard_step, count, steps.size), footer = {
        if (vm.failed) Text(stringResource(R.string.profile_wizard_save_failed), color = c.error, style = Omb.text.rowSub)
        PillButton(stringResource(if (step == ProfileQuestion.REVIEW) R.string.profile_wizard_save else R.string.profile_wizard_next), {
            if (step == ProfileQuestion.REVIEW) vm.save {
                if (navigation.top == Route.ProfileQuestionnaire) navigation.back()
            } else vm.next()
        }, Modifier.fillMaxWidth(), enabled = !vm.saving && d.valid(step, today), large = true)
        if (step == ProfileQuestion.TARGET || step == ProfileQuestion.PACE) {
            PillButton(stringResource(R.string.profile_wizard_skip), {
                vm.change { if (step == ProfileQuestion.TARGET) it.copy(target = "") else it.copy(pace = "") }
                vm.next(skip = true)
            }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }) {
        Track(count.toFloat() / steps.size, c.surfaceContainer, c.primary, height = 6.dp)
        Text(question, color = c.text, style = Omb.text.screenTitle, modifier = Modifier.padding(vertical = 8.dp))
        when (step) {
            ProfileQuestion.GOAL -> {
                WizardChoice(stringResource(R.string.profile_wizard_lose), selected = d.direction == BodyGoalDirection.LOSE) {
                    vm.change { it.changing(BodyGoalDirection.LOSE) }
                }
                WizardChoice(stringResource(R.string.profile_wizard_maintain), selected = d.direction == BodyGoalDirection.MAINTAIN) {
                    vm.change { it.changing(BodyGoalDirection.MAINTAIN) }
                }
                WizardChoice(stringResource(R.string.profile_wizard_gain), selected = d.direction == BodyGoalDirection.GAIN) {
                    vm.change { it.changing(BodyGoalDirection.GAIN) }
                }
            }
            ProfileQuestion.SEX -> {
                Text(stringResource(R.string.profile_wizard_sex_hint), style = Omb.text.rowSub, color = c.textSecondary)
                WizardChoice(stringResource(R.string.prof_female), selected = d.sex == 2) { vm.change { it.copy(sex = 2) } }
                WizardChoice(stringResource(R.string.prof_male), selected = d.sex == 1) { vm.change { it.copy(sex = 1) } }
            }
            ProfileQuestion.BIRTHDAY -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NutritionField(stringResource(R.string.profile_wizard_day), d.birthDay, Modifier.weight(1f), keyboard = KeyboardType.Number) { value ->
                        vm.change { it.copy(birthDay = value.take(2)) }
                    }
                    NutritionField(stringResource(R.string.profile_wizard_month), d.birthMonth, Modifier.weight(1f), keyboard = KeyboardType.Number) { value ->
                        vm.change { it.copy(birthMonth = value.take(2)) }
                    }
                    NutritionField(stringResource(R.string.profile_wizard_year), d.birthYear, Modifier.weight(1.3f), keyboard = KeyboardType.Number) { value ->
                        vm.change { it.copy(birthYear = value.take(4)) }
                    }
                }
                d.birth?.let { ageYears(it, today) }?.let {
                    Text(stringResource(R.string.profile_wizard_age, it), style = Omb.text.figureM, color = c.primary)
                    if (it < 20 && d.direction != BodyGoalDirection.MAINTAIN) Text(stringResource(R.string.profile_wizard_minor_goal),
                        style = Omb.text.rowSub, color = c.error)
                }
            }
            ProfileQuestion.HEIGHT -> NutritionField(stringResource(R.string.prof_height), d.height, keyboard = KeyboardType.Number) { value ->
                vm.change { it.copy(height = value.take(3)) }
            }
            ProfileQuestion.WEIGHT -> {
                NutritionField(stringResource(R.string.prof_weight), d.weight, decimal = true) { value ->
                    vm.change { it.copy(weight = value.take(7), weightSource = WizardWeightSource.MANUAL) }
                }
                if (d.weightSource != WizardWeightSource.MANUAL && d.weightKg != null) Text(
                    stringResource(if (d.weightSource == WizardWeightSource.SCALE) R.string.profile_wizard_scale_confirmed else R.string.profile_wizard_weight_existing),
                    style = Omb.text.rowSub, color = c.primary)
                PillButton(stringResource(R.string.profile_wizard_weigh), ::weigh, Modifier.fillMaxWidth(), icon = R.drawable.ic_scale, style = PillStyle.TONAL)
                Text(stringResource(R.string.profile_wizard_scale_privacy), style = Omb.text.rowSub, color = c.textSecondary)
                if (permissionDenied) Text(stringResource(R.string.household_permission_error), style = Omb.text.rowSub, color = c.error)
            }
            ProfileQuestion.ACTIVITY -> {
                for (choice in LifestyleActivityLevel.entries) {
                    val (title, description) = when (choice) {
                        LifestyleActivityLevel.SEDENTARY -> R.string.lifestyle_sedentary to R.string.profile_wizard_sedentary
                        LifestyleActivityLevel.LIGHT -> R.string.lifestyle_light to R.string.profile_wizard_light
                        LifestyleActivityLevel.MODERATE -> R.string.lifestyle_moderate to R.string.profile_wizard_moderate
                        LifestyleActivityLevel.ACTIVE -> R.string.lifestyle_active to R.string.profile_wizard_active
                    }
                    WizardChoice(stringResource(title), stringResource(description), d.activity == choice) { vm.change { it.copy(activity = choice) } }
                }
            }
            ProfileQuestion.TARGET -> {
                NutritionField(stringResource(R.string.lifestyle_target_weight), d.target, decimal = true) { value -> vm.change { it.copy(target = value.take(7)) } }
                if (d.target.isNotBlank() && !d.validTarget(today)) Text(stringResource(R.string.profile_wizard_target_invalid), style = Omb.text.rowSub, color = c.error)
                if (d.direction == BodyGoalDirection.LOSE) firstLossTarget(d.profileInput(today))?.let { proposed ->
                    WizardChoice(stringResource(R.string.profile_apply_weight_milestone, fmt(proposed)), stringResource(R.string.profile_wizard_milestone),
                        d.targetKg == proposed) { vm.change { it.copy(target = decimalString(proposed)) } }
                }
            }
            ProfileQuestion.PACE -> {
                NutritionField(stringResource(R.string.lifestyle_pace), d.pace, decimal = true) { value -> vm.change { it.copy(pace = value.take(6)) } }
                if (d.direction == BodyGoalDirection.LOSE) suggestedLossPace(d.profileInput(today), d.activity, d.targetKg)?.let { proposed ->
                    WizardChoice(stringResource(R.string.profile_apply_pace, fmt(proposed, 2)), stringResource(R.string.profile_wizard_pace_hint),
                        d.paceKg == proposed) { vm.change { it.copy(pace = decimalString(proposed)) } }
                } else Text(stringResource(R.string.profile_wizard_gain_hint), style = Omb.text.rowSub, color = c.textSecondary)
            }
            ProfileQuestion.STRATEGY -> {
                for (strategy in NutritionMacroStrategy.entries) {
                    val title = when (strategy) {
                        NutritionMacroStrategy.BALANCED -> R.string.nutrition_strategy_balanced
                        NutritionMacroStrategy.PROTEIN_EMPHASIS -> R.string.nutrition_strategy_protein
                        NutritionMacroStrategy.LOWER_FAT -> R.string.nutrition_strategy_lower_fat
                    }
                    WizardChoice(stringResource(title), stringResource(R.string.nutrition_strategy_split, strategy.proteinPercent,
                        strategy.fatPercent, strategy.carbsPercent), d.mode == NutritionGoalMode.ESTIMATED && d.strategy == strategy) {
                        vm.change { it.copy(mode = NutritionGoalMode.ESTIMATED, strategy = strategy) }
                    }
                }
                WizardChoice(stringResource(R.string.nutrition_mode_manual), stringResource(R.string.profile_wizard_manual_hint), d.mode == NutritionGoalMode.MANUAL) {
                    vm.change { it.copy(mode = NutritionGoalMode.MANUAL) }
                }
            }
            ProfileQuestion.REVIEW -> {
                QuestionnaireReview(d, today)
                if (d.direction != BodyGoalDirection.MAINTAIN && ageYears(d.birth, today)?.let { it !in 20..120 } == true)
                    Text(stringResource(R.string.profile_wizard_minor_goal), style = Omb.text.rowSub, color = c.error)
                else if (d.direction != BodyGoalDirection.MAINTAIN && d.target.isNotBlank() && !d.validTarget(today))
                    Text(stringResource(R.string.profile_wizard_target_invalid), style = Omb.text.rowSub, color = c.error)
            }
        }
    }
}

@Composable
private fun WizardChoice(title: String, subtitle: String? = null, selected: Boolean, onClick: () -> Unit) {
    val c = Omb.colors
    val fg = if (selected) c.onPrimaryContainer else c.text
    Row(Modifier.fillMaxWidth().heightIn(min = 78.dp).clip(OmbShapes.tile)
        .background(if (selected) c.primaryContainer else c.surfaceContainer)
        .semantics { this.selected = selected }
        .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = Omb.text.cardTitle, color = fg)
            if (subtitle != null) Text(subtitle, style = Omb.text.rowSub, color = if (selected) fg else c.textSecondary)
        }
        if (selected) Icon(painterResource(R.drawable.ic_check_circle), null, tint = c.primary)
    }
}

@Composable
private fun QuestionnaireReview(d: QuestionnaireDraft, today: LocalDate) {
    val c = Omb.colors
    val goal = d.preview(today)
    Column(Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primaryContainer).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.profile_plan_preview), style = Omb.text.cardTitle, color = c.onPrimaryContainer)
        if (goal.kcal != null) Text(stringResource(R.string.nutrition_kcal_value, fmt(requireNotNull(goal.kcal), 0)),
            style = Omb.text.figureL, color = c.onPrimaryContainer)
        else Text(stringResource(R.string.profile_wizard_no_estimate), style = Omb.text.body, color = c.onPrimaryContainer)
        if (goal.protein != null && goal.fat != null && goal.carbs != null) Text(stringResource(R.string.nutrition_estimate_macros,
            fmt(requireNotNull(goal.protein), 0), fmt(requireNotNull(goal.fat), 0), fmt(requireNotNull(goal.carbs), 0)),
            style = Omb.text.rowSub, color = c.onPrimaryContainer)
        else if (d.mode == NutritionGoalMode.MANUAL) Text(stringResource(R.string.profile_wizard_manual_hint), style = Omb.text.rowSub, color = c.onPrimaryContainer)
    }
    RowGroup {
        row {
            val direction = when (d.direction) {
                BodyGoalDirection.LOSE -> R.string.profile_wizard_lose
                BodyGoalDirection.MAINTAIN -> R.string.profile_wizard_maintain
                BodyGoalDirection.GAIN -> R.string.profile_wizard_gain
                null -> R.string.lifestyle_not_set
            }
            ListRow(stringResource(R.string.lifestyle_body_direction), stringResource(direction))
        }
        row { ListRow(stringResource(R.string.lifestyle_current_weight), stringResource(R.string.lifestyle_weight_value, requireNotNull(d.weightKg))) }
        d.targetKg?.takeIf { d.direction != BodyGoalDirection.MAINTAIN }?.let { target ->
            row { ListRow(stringResource(R.string.lifestyle_target_weight), stringResource(R.string.lifestyle_weight_value, target)) }
        }
        d.paceKg?.takeIf { d.direction != BodyGoalDirection.MAINTAIN }?.let { pace ->
            row { ListRow(stringResource(R.string.lifestyle_pace), fmt(pace, 2)) }
        }
    }
    Text(stringResource(R.string.profile_wizard_estimate_note), style = Omb.text.rowSub, color = c.textSecondary)
}
