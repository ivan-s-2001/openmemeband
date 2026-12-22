package club.touchtech.openmemeband.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.FeatureSettings
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Standalone edition edits the canonical workout target directly, with no wearable VM or ring editor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualWorkoutGoalPage() {
    val n = nav
    val context = LocalContext.current
    val store = remember(context) { FeatureSettings(context) }
    val settings by store.state.collectAsStateWithLifecycle(initialValue = null)
    val kind = GoalKind.WORKOUT
    val existing = settings?.activityTargets?.get(kind) ?: DailyGoal.defaultTarget(kind)
    var pending by remember { mutableStateOf<Int?>(null) }
    var writing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val target = pending ?: existing
    val scope = rememberCoroutineScope()
    PushedScreen(stringResource(R.string.goal_workout_today), onBack = { n.back() }) {
        item { Text(stringResource(R.string.gym_manual_goal_hint), style = Omb.text.body, color = Omb.colors.textSecondary) }
        item { Text(stringResource(R.string.gym_daily_target, target), style = Omb.text.figureM, color = Omb.colors.text) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (kind.min..kind.max step kind.step).forEach { value ->
                    PillButton(value.toString(), { pending = value }, style = if (target == value) PillStyle.FILLED else PillStyle.TONAL,
                        enabled = settings != null && !writing)
                }
            }
        }
        if (failed) item { Text(stringResource(R.string.lifestyle_error), style = Omb.text.rowSub, color = Omb.colors.error) }
        item {
            PillButton(stringResource(R.string.gym_save), {
                writing = true
                failed = false
                scope.launch {
                    try {
                        store.update { current -> current.copy(activityTargets = current.activityTargets + (kind to target)) }
                        n.back()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        writing = false
                    }
                }
            }, Modifier.fillMaxWidth(), large = true, enabled = settings != null && target != existing && !writing)
        }
    }
}
