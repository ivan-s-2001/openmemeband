package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.training.muscleHistory
import club.touchtech.openmemeband.training.muscleSummary
import club.touchtech.openmemeband.ui.components.ChartScrub
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.Track

/** Feed only the entries belonging to the displayed session or date range. */
@Composable
internal fun MuscleSummaryCard(entries: List<GymEntry>, modifier: Modifier = Modifier, periodLabel: String? = null,
    selected: TrainingMuscle? = null, select: ((TrainingMuscle?) -> Unit)? = null, sessions: List<GymSession> = emptyList()) {
    val summary = remember(entries) { muscleSummary(entries) }
    val c = Omb.colors
    val primary = musclePrimaryColor()
    val secondary = muscleSecondaryColor()
    DetailCard(modifier) {
        CardHeader(stringResource(R.string.muscle_summary_title), periodLabel)
        if (summary.totalStrengthSets == 0) {
            Text(stringResource(R.string.muscle_summary_empty), style = Omb.text.rowSub, color = c.textSecondary)
        } else {
            Text(stringResource(R.string.muscle_summary_total, summary.totalStrengthSets), style = Omb.text.rowSub, color = c.textSecondary)
            if (summary.groups.isNotEmpty()) MuscleMap(summary, selected, select?.let { action -> { group -> action(if (group == selected) null else group) } })
            if (selected != null && select != null) {
                MuscleHistoryChart(sessions, selected)
                PillButton(stringResource(R.string.muscle_history_all_groups), { select(null) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            }
            summary.groups.forEach { group ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth().then(if (select != null) Modifier.heightIn(min = 44.dp).clickable { select(if (selected == group.muscle) null else group.muscle) } else Modifier), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(muscleLabel(group.muscle)), style = Omb.text.rowTitle, color = if (selected == group.muscle) c.primary else c.text, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.muscle_summary_counts, group.primary, group.secondary), style = Omb.text.meta, color = c.textSecondary)
                    }
                    val total = summary.totalStrengthSets.toFloat()
                    Box(Modifier.fillMaxWidth()) {
                        Track((group.primary + group.secondary) / total, c.surface, secondary, 6.dp)
                        if (group.primary > 0) Track(group.primary / total, androidx.compose.ui.graphics.Color.Transparent, primary, 6.dp)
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

@Composable
private fun MuscleHistoryChart(sessions: List<GymSession>, muscle: TrainingMuscle) {
    val points = remember(sessions, muscle) { muscleHistory(sessions, muscle, java.time.ZoneId.systemDefault()).takeLast(30) }
    if (points.isEmpty()) return
    val c = Omb.colors
    val top = points.maxOf { it.primary + it.secondary }.coerceAtLeast(1).toFloat()
    val title = stringResource(muscleLabel(muscle))
    val dateFormat = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy")
    CardHeader(title, stringResource(R.string.muscle_history_chart))
    val primary = musclePrimaryColor()
    val secondary = muscleSecondaryColor()
    ChartScrub(slots = points.size, modifier = Modifier.fillMaxWidth(), tip = { i ->
        val point = points[i]
        point.date.format(dateFormat) + " · " + stringResource(R.string.muscle_summary_counts, point.primary, point.secondary)
    }) { picked ->
        Canvas(Modifier.fillMaxWidth().height(105.dp)) {
            val cell = size.width / points.size
            val width = (cell * .72f).coerceAtLeast(.5f)
            points.forEachIndexed { index, point ->
                val x = cell * index + (cell - width) / 2f
                val mainHeight = size.height * point.primary / top
                val extraHeight = size.height * point.secondary / top
                val total = mainHeight + extraHeight
                val alpha = if (picked == null || picked == index) 1f else .5f
                if (total > 0) drawRoundRect(secondary.copy(alpha = secondary.alpha * alpha),
                    Offset(x, size.height - total), Size(width, total), CornerRadius(minOf(width / 2f, 3.dp.toPx())))
                if (mainHeight > 0) drawRoundRect(primary.copy(alpha = alpha),
                    Offset(x, size.height - mainHeight), Size(width, mainHeight), CornerRadius(minOf(width / 2f, 3.dp.toPx())))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(points.first().date.format(dateFormat), style = Omb.text.meta, color = c.textSecondary)
        if (points.size > 1) Text(points.last().date.format(dateFormat), style = Omb.text.meta, color = c.textSecondary)
    }
}
