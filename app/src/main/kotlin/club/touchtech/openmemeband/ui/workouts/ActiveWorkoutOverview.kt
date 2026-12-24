package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.gymTotals
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.text.NumberFormat
import kotlinx.coroutines.delay

@Composable
internal fun workoutNow(draft: GymDraft?): Long {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now by produceState(System.currentTimeMillis(), draft?.id, lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
        if (draft != null && lifecycle.isAtLeast(Lifecycle.State.STARTED)) while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    return now
}

private fun number(value: Double) = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

@Composable
internal fun WorkoutMetrics(entries: List<GymEntry>, extra: List<Pair<String, String>> = emptyList()) {
    val totals = remember(entries) { gymTotals(entries) }
    val metrics = extra + listOf(stringResource(R.string.gym_metric_working_sets) to totals.sets.toString()) +
        listOfNotNull((stringResource(R.string.gym_reps) to totals.reps.toString()).takeIf { totals.reps > 0 },
            (stringResource(R.string.gym_metric_volume) to stringResource(R.string.gym_metric_kg, number(totals.externalKg))).takeIf { totals.externalKg > 0 },
            (stringResource(R.string.gym_measure_time) to gymClock(totals.durationSeconds)).takeIf { totals.durationSeconds > 0 })
    EqualHeightCards(metrics, maxColumns = 2, minWidth = 128.dp) { (label, value), modifier ->
        Column(modifier.ombSurface(Omb.colors.surface, OmbShapes.inner).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = Omb.text.figureM, color = Omb.colors.text)
            Text(label, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
    }
}

@Composable
internal fun RestSummary(seconds: Int, edit: () -> Unit) {
    RowGroup {
        row { NavRow(stringResource(R.string.gym_rest_title), gymClock(seconds.toLong()), icon = R.drawable.ic_schedule, onClick = edit) }
    }
}

@Composable
internal fun RestEditor(draft: GymDraft, now: Long, manual: ManualTrainingViewModel, busy: Boolean, close: () -> Unit) {
    val remaining = draft.remainingRest(now)
    var input by rememberSaveable(draft.selectedBlockId) { mutableStateOf(draft.restSeconds.toString()) }
    OmbSheet(onDismiss = close) {
        Text(stringResource(R.string.gym_rest_title), style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (remaining > 0) {
            Text(gymClock(remaining.toLong()), style = Omb.text.figureL, color = Omb.colors.primary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(R.string.gym_minus_seconds), { manual.act(GymAction.AdjustRest(-15)) }, Modifier.weight(1f), style = PillStyle.TONAL, enabled = !busy)
                PillButton(stringResource(R.string.gym_plus_seconds), { manual.act(GymAction.AdjustRest(15)) }, Modifier.weight(1f), style = PillStyle.TONAL, enabled = !busy)
            }
            PillButton(stringResource(R.string.gym_skip_rest), { manual.act(GymAction.SkipRest, close) }, Modifier.fillMaxWidth(), enabled = !busy)
        } else {
            NumberField(stringResource(R.string.gym_rest_seconds), input, { input = it }, Modifier.fillMaxWidth(), !busy)
            PillButton(stringResource(R.string.gym_save), {
                input.toIntOrNull()?.let { manual.act(GymAction.SetRest(it), close) }
            }, Modifier.fillMaxWidth(), enabled = !busy && input.toIntOrNull()?.let { it in 0..1200 } == true)
        }
    }
}

/** Persistent concise controls, omitted while the keyboard occupies the lower screen. */
@Composable
internal fun ActiveWorkoutControls(draft: GymDraft, now: Long, busy: Boolean, onPause: () -> Unit, onRest: () -> Unit) {
    val c = Omb.colors
    val paused = draft.pausedAt != null
    val resting = draft.remainingRest(now)
    val work = draft.workSeconds(now)
    val seconds = if (resting > 0) resting.toLong() else work?.toLong() ?: draft.elapsedSeconds(now)
    val timerLabel = stringResource(when {
        paused -> R.string.gym_pause
        resting > 0 -> R.string.gym_rest_title
        work != null -> R.string.gym_set_duration
        else -> R.string.gym_workout_elapsed
    })
    val timer: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(timerLabel, style = Omb.text.meta, color = c.textSecondary)
            Text(gymClock(seconds), style = Omb.text.figureM, color = if (resting > 0) c.primary else c.text)
        }
    }
    val pause: @Composable (Modifier, Boolean) -> Unit = { modifier, withIcon ->
        PillButton(stringResource(if (paused) R.string.gym_resume else R.string.gym_pause), onPause, modifier,
            style = PillStyle.TONAL, container = c.surface, icon = if (!withIcon) null else if (paused) R.drawable.ic_play_arrow else R.drawable.ic_pause, enabled = !busy)
    }
    val rest: @Composable (Modifier, Boolean) -> Unit = { modifier, withIcon ->
        PillButton(stringResource(R.string.gym_rest_title), onRest, modifier, style = PillStyle.TONAL,
            container = if (resting > 0) c.primaryContainer else c.surface, content = if (resting > 0) c.onPrimaryContainer else c.text,
            icon = if (withIcon) R.drawable.ic_schedule else null, enabled = !busy)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().ombSurface(c.surfaceContainer, OmbShapes.inner).padding(horizontal = 10.dp, vertical = 7.dp)) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < 296.dp * fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                timer(Modifier.fillMaxWidth())
                EqualHeightCards(if (paused) listOf(true) else listOf(true, false), maxColumns = 2, minWidth = 128.dp, gap = 8.dp) { isPause, modifier ->
                    if (isPause) pause(modifier, true) else rest(modifier, true)
                }
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val withIcons = maxWidth >= 430.dp * fontScale
            timer(Modifier.weight(1.25f))
            pause(Modifier.weight(1f), withIcons)
            if (!paused) rest(Modifier.weight(1f), withIcons)
        }
    }
}
