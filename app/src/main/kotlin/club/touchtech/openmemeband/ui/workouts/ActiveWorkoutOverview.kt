package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.gymTotals
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.OmbShapes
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
    val metrics = extra + listOfNotNull((stringResource(R.string.gym_metric_working_sets) to totals.sets.toString()).takeIf { totals.sets > 0 }) +
        listOfNotNull((stringResource(R.string.gym_reps) to totals.reps.toString()).takeIf { totals.reps > 0 },
            (stringResource(R.string.gym_metric_volume) to stringResource(R.string.gym_metric_kg, number(totals.externalKg))).takeIf { totals.externalKg > 0 },
            (stringResource(R.string.gym_muscle_cardio) to gymClock(totals.cardioSeconds)).takeIf { totals.cardioSeconds > 0 },
            (stringResource(R.string.gym_metric_timed_exercises) to gymClock(totals.otherTimedSeconds)).takeIf { totals.otherTimedSeconds > 0 },
            (stringResource(R.string.gym_measure_distance) to stringResource(R.string.gym_distance_value, totals.distanceMeters)).takeIf { totals.distanceMeters > 0 })
    EqualHeightCards(metrics, maxColumns = 2, minWidth = 128.dp) { (label, value), modifier ->
        Column(modifier.ombSurface(Omb.colors.surface, OmbShapes.inner).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = Omb.text.figureM, color = Omb.colors.text)
            Text(label, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
    }
}
