package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.training.muscleSummary
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.Track

/** Feed only the entries belonging to the displayed session or date range. */
@Composable
internal fun MuscleSummaryCard(entries: List<GymEntry>, modifier: Modifier = Modifier, periodLabel: String? = null) {
    val summary = remember(entries) { muscleSummary(entries) }
    val c = Omb.colors
    DetailCard(modifier) {
        CardHeader(stringResource(R.string.muscle_summary_title), periodLabel)
        if (summary.totalStrengthSets == 0) {
            Text(stringResource(R.string.muscle_summary_empty), style = Omb.text.rowSub, color = c.textSecondary)
        } else {
            Text(stringResource(R.string.muscle_summary_total, summary.totalStrengthSets), style = Omb.text.rowSub, color = c.textSecondary)
            MuscleMap(summary)
            summary.groups.forEach { group ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(muscleLabel(group.muscle)), style = Omb.text.rowTitle, color = c.text, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.muscle_summary_counts, group.primary, group.secondary), style = Omb.text.meta, color = c.textSecondary)
                    }
                    val total = summary.totalStrengthSets.toFloat()
                    Box(Modifier.fillMaxWidth()) {
                        Track((group.primary + group.secondary) / total, c.surface, c.primary.copy(alpha = .35f), 6.dp)
                        if (group.primary > 0) Track(group.primary / total, androidx.compose.ui.graphics.Color.Transparent, c.primary, 6.dp)
                    }
                }
            }
            if (summary.unknownSets > 0) Text(stringResource(R.string.muscle_summary_unknown, summary.unknownSets), style = Omb.text.meta, color = c.textSecondary)
            Text(stringResource(R.string.muscle_summary_note), style = Omb.text.meta, color = c.textSecondary)
        }
    }
}

internal fun muscleLabel(group: TrainingMuscle): Int = when (group) {
    TrainingMuscle.QUADS -> R.string.muscle_quads
    TrainingMuscle.HAMSTRINGS -> R.string.muscle_hamstrings
    TrainingMuscle.GLUTES -> R.string.muscle_glutes
    TrainingMuscle.ABDUCTORS -> R.string.muscle_abductors
    TrainingMuscle.ADDUCTORS -> R.string.muscle_adductors
    TrainingMuscle.LATS -> R.string.muscle_lats
    TrainingMuscle.UPPER_BACK -> R.string.muscle_upper_back
    TrainingMuscle.CHEST -> R.string.muscle_chest
    TrainingMuscle.SHOULDERS -> R.string.muscle_shoulders
    TrainingMuscle.BICEPS -> R.string.muscle_biceps
    TrainingMuscle.TRICEPS -> R.string.muscle_triceps
    TrainingMuscle.CORE -> R.string.muscle_core
    TrainingMuscle.CALVES -> R.string.muscle_calves
    TrainingMuscle.FOREARMS -> R.string.muscle_forearms
}
