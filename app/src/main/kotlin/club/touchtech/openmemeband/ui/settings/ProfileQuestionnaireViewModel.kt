package club.touchtech.openmemeband.ui.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import club.touchtech.openmemeband.features
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.currentHealthProfile
import club.touchtech.openmemeband.health.nutritionSettings
import club.touchtech.openmemeband.protocol.features.UserProfile
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Activity-scoped so the exact draft survives pushed scale screens and configuration changes. */
internal class ProfileQuestionnaireViewModel(application: Application) : AndroidViewModel(application) {
    private val hub = application.features
    var draft by mutableStateOf<QuestionnaireDraft?>(null)
        private set
    var step by mutableStateOf(ProfileQuestion.GOAL)
        private set
    var scaleRequest by mutableStateOf(WizardScaleRequest.NONE)
        private set
    var loading by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var loadJob: Job? = null

    fun begin() {
        if (draft != null || loading || saving) return
        loading = true
        failed = false
        loadJob = viewModelScope.launch {
            try {
                hub.recoverHealthPlanForUi()
                val state = hub.store.current()
                val observed = hub.health.store.currentHealthProfile(state.profile)
                val nutrition = withContext(Dispatchers.IO) { hub.health.store.nutritionSettings() }
                draft = QuestionnaireDraft.from(state.profile, observed.latestBody?.weightKg, state.lifestyleGoals, nutrition)
                step = ProfileQuestion.GOAL
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true } finally { loading = false }
        }
    }

    fun change(transform: (QuestionnaireDraft) -> QuestionnaireDraft) {
        if (!saving) draft = draft?.let(transform)
    }

    fun next(skip: Boolean = false) {
        val current = draft ?: return
        if (saving || (skip && step !in setOf(ProfileQuestion.TARGET, ProfileQuestion.PACE))) return
        if (!skip && !current.valid(step, LocalDate.now())) return
        val next = current.steps.indexOf(step) + 1
        current.steps.getOrNull(next)?.let { step = it }
    }

    fun back(): Boolean {
        if (saving) return true
        val current = draft ?: return false
        val index = current.steps.indexOf(step)
        if (index <= 0) return false
        step = current.steps[index - 1]
        failed = false
        return true
    }

    fun requestScale(registering: Boolean) {
        if (step == ProfileQuestion.WEIGHT && draft != null && !saving)
            scaleRequest = if (registering) WizardScaleRequest.REGISTERING else WizardScaleRequest.WEIGHING
    }

    /** Called only after the actual ScaleWeighing VM persisted an owner-confirmed measurement. */
    fun acceptMeasurement(value: BodyMeasurement): Boolean {
        if (draft == null || step != ProfileQuestion.WEIGHT || scaleRequest == WizardScaleRequest.NONE ||
            !value.weightKg.isFinite() || value.weightKg !in 20.0..300.0) return false
        change { it.measured(value.weightKg) }
        scaleRequest = WizardScaleRequest.NONE
        return true
    }

    fun cancelScale() { scaleRequest = WizardScaleRequest.NONE }

    fun discard() {
        if (saving) return
        loadJob?.cancel()
        loadJob = null
        draft = null
        step = ProfileQuestion.GOAL
        cancelScale()
        loading = false
        failed = false
    }

    fun save(done: () -> Unit) {
        val current = draft ?: return
        val today = LocalDate.now()
        if (saving || !current.valid(ProfileQuestion.REVIEW, today)) return
        saving = true
        failed = false
        viewModelScope.launch {
            try {
                val existing = hub.store.current()
                val old = existing.profile
                val weight = requireNotNull(current.weightKg)
                val target = UserProfile(requireNotNull(current.heightCm), weight.toFloat(), requireNotNull(current.birth), requireNotNull(current.sex),
                    existing.activityTargets[GoalKind.STEPS] ?: old?.goalSteps ?: DailyGoal.defaultTarget(GoalKind.STEPS),
                    existing.activityTargets[GoalKind.CALORIES] ?: old?.goalCalories ?: DailyGoal.defaultTarget(GoalKind.CALORIES),
                    existing.activityTargets[GoalKind.STANDING] ?: old?.goalStandingHours ?: DailyGoal.defaultTarget(GoalKind.STANDING),
                    old?.goalMovingMinutes ?: 30, old?.maxHeartRateOverride)
                hub.saveHealthPlan(target, weight, current.weightSource == WizardWeightSource.MANUAL,
                    current.goals(), current.config(), current.preview(today))
                saving = false
                discard()
                done()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true } finally { saving = false }
        }
    }
}
