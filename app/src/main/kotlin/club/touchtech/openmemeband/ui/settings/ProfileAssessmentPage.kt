package club.touchtech.openmemeband.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.health.HealthProfile
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.features.FeaturesViewModel
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.measurements.BmiReadout
import club.touchtech.openmemeband.ui.measurements.ReferenceInfoButton
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.dayDataOf
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@StringRes
internal fun positionLabel(position: BmiRangePosition): Int = when (position) {
    BmiRangePosition.BELOW -> R.string.assessment_bmi_below
    BmiRangePosition.WITHIN -> R.string.assessment_bmi_within
    BmiRangePosition.ABOVE -> R.string.assessment_bmi_above
}

internal fun assessmentNumber(value: Double): String = NumberFormat.getNumberInstance().apply {
    maximumFractionDigits = 1
    minimumFractionDigits = 1
}.format(value)

@Composable
internal fun ProfileAssessmentPage(features: FeaturesViewModel = viewModel(), healthVm: HealthViewModel = viewModel()) {
    val navigator = nav
    val uriHandler = LocalUriHandler.current
    val s by features.settings.collectAsStateWithLifecycle()
    val health by features.healthProfile.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val yesterday = today.minusDays(1)
    val profile = s.profile
    val age = ageYears(profile?.birthday, today)
    val weight = health.currentWeightKg ?: profile?.weightKg?.toDouble()
    val reference = adultWeightReference(profile?.heightCm, weight, age, s.lifestyleGoals.bodyDirection)
    val activity = adultActivityReference(age)
    // The existing seven-day series contains only observed counters; exclude today's partial day.
    val previousDay = if (!BuildConfig.NUTRITION_ONLY && activity != null) dayDataOf(healthVm, yesterday) else null
    val baseline = previousDay?.week?.let(::recentStepBaseline)
    val appSteps = s.activityTargets[GoalKind.STEPS]

    var sourcesOpen by rememberSaveable { mutableStateOf(false) }
    PushedScreen(stringResource(R.string.assessment_title), onBack = { navigator.back() }) {
        item {
            if (reference != null) {
                WeightReferenceCard(reference, health)
            } else {
                Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(Omb.colors.surfaceContainer).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(if (age != null && age < 20) R.string.assessment_bmi_age else R.string.assessment_bmi_missing),
                        style = Omb.text.cardTitle, color = Omb.colors.text)
                }
            }
        }
        if (!BuildConfig.NUTRITION_ONLY) {
            item { SectionTitle(stringResource(R.string.assessment_activity)) }
            item { ActivityReferenceCard(activity, age) }
            if (activity != null) item { StepReferenceCard(baseline, appSteps) }
        }
        item {
            RowGroup {
                row { SettingsNavRow(stringResource(R.string.profile_edit_personal), null, R.drawable.ic_accessibility) { navigator.push(Route.SettingsSub(SettingsPage.PROFILE_PERSONAL)) } }
                if (!BuildConfig.NUTRITION_ONLY) row { SettingsNavRow(stringResource(R.string.profile_activity), stringResource(R.string.assessment_no_auto_changes), R.drawable.ic_directions_walk) { navigator.push(Route.SettingsSub(SettingsPage.PROFILE_ACTIVITY)) } }
            }
        }
        item {
            RowGroup {
                row { SettingsNavRow(stringResource(R.string.assessment_sources), null, R.drawable.ic_help_outline) { sourcesOpen = !sourcesOpen } }
            }
        }
        if (sourcesOpen) item {
            RowGroup {
                row { SettingsNavRow(stringResource(R.string.assessment_source_cdc), null) { uriHandler.openUri("https://www.cdc.gov/bmi/adult-calculator/bmi-categories.html") } }
                row { SettingsNavRow(stringResource(R.string.assessment_source_bmi_about), null) { uriHandler.openUri("https://www.cdc.gov/bmi/about/") } }
                row { SettingsNavRow(stringResource(R.string.assessment_source_weight), null) { uriHandler.openUri("https://www.cdc.gov/healthy-weight-growth/losing-weight/") } }
                if (!BuildConfig.NUTRITION_ONLY) row { SettingsNavRow(stringResource(R.string.assessment_source_who), null) { uriHandler.openUri("https://www.who.int/initiatives/behealthy/physical-activity") } }
                if (!BuildConfig.NUTRITION_ONLY) row { SettingsNavRow(stringResource(R.string.assessment_source_steps), null) { uriHandler.openUri("https://pubmed.ncbi.nlm.nih.gov/40713949/") } }
            }
        }
    }
}

/** Shared reference cards: assessment explains, activity goal screen can explicitly apply. */
@Composable
internal fun ActivityReferenceCard(activity: AdultActivityReference?, age: Int?) {
    val c = Omb.colors
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (activity != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.assessment_who_adult), style = Omb.text.cardTitle, color = c.onMintContainer, modifier = Modifier.weight(1f))
                ReferenceInfoButton(R.string.assessment_activity, intArrayOf(R.string.assessment_intensity_limit, R.string.assessment_personal_limitations), c.onMintContainer)
            }
            Text(stringResource(R.string.assessment_who_moderate), style = Omb.text.figureM, color = c.onMintContainer)
            Text(stringResource(R.string.assessment_who_or_vigorous), style = Omb.text.body, color = c.onMintContainer)
            Text(stringResource(R.string.assessment_who_strength), style = Omb.text.body, color = c.onMintContainer)
            if (activity == AdultActivityReference.OLDER_ADULT) {
                Text(stringResource(R.string.assessment_who_balance), style = Omb.text.body, color = c.onMintContainer)
            }
        } else {
            Text(stringResource(if (age != null) R.string.assessment_activity_age else R.string.assessment_bmi_missing),
                style = Omb.text.cardTitle, color = c.onMintContainer)
        }
    }
}

@Composable
internal fun StepReferenceCard(baseline: StepBaseline?, appSteps: Int?, onApply: ((Int) -> Unit)? = null) {
    val c = Omb.colors
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.assessment_step_title), style = Omb.text.cardTitle, color = c.text, modifier = Modifier.weight(1f))
            ReferenceInfoButton(R.string.assessment_step_title, intArrayOf(R.string.assessment_steps_research, R.string.reference_steps_coverage_note, R.string.reference_steps_goal_note, R.string.assessment_personal_limitations))
        }
        if (baseline == null) {
            Text(stringResource(R.string.assessment_steps_loading), style = Omb.text.rowSub, color = c.textSecondary)
        } else {
            baseline.mean?.let { mean ->
                Text(stringResource(R.string.assessment_step_value, mean), style = Omb.text.figureL, color = c.text)
            } ?: Text(stringResource(R.string.assessment_steps_sparse), style = Omb.text.body, color = c.text)
            Text(stringResource(R.string.assessment_steps_coverage, baseline.recordedDays), style = Omb.text.rowSub, color = c.textSecondary)
        }
        appSteps?.let { Text(stringResource(R.string.assessment_steps_app_goal, it), style = Omb.text.body, color = c.text) }
        Text(stringResource(R.string.reference_steps_short), style = Omb.text.meta, color = c.textSecondary)
        baseline?.gradualGoal?.let { next ->
            Text(stringResource(R.string.assessment_steps_optional_goal, next), style = Omb.text.body, color = c.text)
            if (onApply != null) {
                if (suggestedStepTarget(baseline, appSteps) != null) {
                    club.touchtech.openmemeband.ui.components.PillButton(
                        stringResource(R.string.profile_accept_step_goal, next), { onApply(next) }, Modifier.fillMaxWidth(), large = true,
                    )
                } else if (appSteps == next) {
                    Text(stringResource(R.string.profile_step_goal_matches), style = Omb.text.meta, color = c.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun WeightReferenceCard(reference: AdultWeightReference, profile: HealthProfile) {
    val c = Omb.colors
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.primaryContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.assessment_weight), style = Omb.text.cardTitle, color = c.onPrimaryContainer, modifier = Modifier.weight(1f))
            ReferenceInfoButton(R.string.body_analysis_bmi, intArrayOf(R.string.assessment_bmi_limitations, R.string.reference_bmi_context, R.string.assessment_intro), c.onPrimaryContainer)
        }
        BmiReadout(reference.bmi, c.onPrimaryContainer, c.onPrimaryContainer)
        Text(stringResource(R.string.body_analysis_bmi_note), style = Omb.text.meta, color = c.onPrimaryContainer)
        Text(stringResource(R.string.assessment_weight_range, assessmentNumber(reference.minKg), assessmentNumber(reference.upperExclusiveKg)),
            style = Omb.text.body, color = c.onPrimaryContainer)
        val deviation = assessmentNumber(reference.distanceKg)
        if (reference.position != BmiRangePosition.WITHIN) {
            val label = when {
                reference.distanceKg < 0.05 -> stringResource(R.string.assessment_near_boundary)
                reference.position == BmiRangePosition.BELOW -> stringResource(R.string.assessment_under_range, deviation)
                else -> stringResource(R.string.assessment_over_range, deviation)
            }
            Text(label, style = Omb.text.body, color = c.onPrimaryContainer)
        }
        val latest = profile.latestBody
        val source = if (latest != null) {
            val date = runCatching { Instant.ofEpochSecond(latest.timestamp).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
            if (date != null) stringResource(R.string.assessment_weight_date, date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
            else stringResource(R.string.assessment_weight_unknown_date)
        } else stringResource(R.string.assessment_weight_baseline)
        Text(source, style = Omb.text.meta, color = c.onPrimaryContainer)
        val percent = latest?.bodyFatPercent
        val mass = latest?.fatMassKg
        if (percent != null && mass != null) {
            Text(stringResource(if (latest?.fatEstimate != null) R.string.assessment_fat_estimated else R.string.assessment_fat_reported,
                assessmentNumber(percent), assessmentNumber(mass)), style = Omb.text.body, color = c.onPrimaryContainer)
        }
        reference.firstMilestoneKg?.let { milestone ->
            Text(stringResource(R.string.assessment_optional_milestone, assessmentNumber(milestone)),
                style = Omb.text.body, color = c.onPrimaryContainer)
        }
    }
}
