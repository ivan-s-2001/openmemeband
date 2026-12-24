package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.Track

/**
 * One visual vocabulary for program preview, active workout and completed workout.
 * A group has one outer surface; exercises have ordered markers and real set tiles.
 */
@Composable
internal fun TrainingGroupVisual(block: GymBlock, firstNumber: Int, rowsFor: (String) -> List<WorkoutSetRow>,
    showProgress: Boolean = false, hideEmpty: Boolean = false, open: ((String) -> Unit)? = null, groupOptions: (() -> Unit)? = null, memberStatus: ((String) -> WorkoutMemberStatus)? = null) {
    val c = Omb.colors
    val entries = block.exerciseIds.mapIndexed { index, id ->
        val rows = rowsFor(id).filterNot { showProgress && block.freeFlow && it.state == SetRowState.NEXT }
        Triple(firstNumber + index, id, rows)
    }
        .filter { !hideEmpty || it.third.isNotEmpty() }
    if (entries.isEmpty()) return
    DetailCard {
        if (block.group != GymGroup.SINGLE) {
            val label = groupLabel(block.group)
            val note = block.plannedRounds?.takeUnless { showProgress && block.freeFlow }?.let { stringResource(R.string.gym_rounds_short, it) }
            CardHeader(label, trailing = groupOptions?.let { action ->
                { IconButton(onClick = action) { Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.gym_group_options), tint = c.textSecondary) } }
            })
            if (note != null) Text(note, style = Omb.text.rowSub, color = c.textSecondary)
        }
        val count = block.plannedRounds?.takeUnless { showProgress && block.freeFlow }?.let { block.exerciseIds.sumOf { id -> (block.finalRound(id) ?: it) - block.firstRound(id) + 1 } }
        if (showProgress && count != null && count > 0) {
            val done = entries.sumOf { entry -> entry.third.count { it.actual != null } }.coerceAtMost(count)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Track(done.toFloat() / count, c.surface, c.primary, 6.dp, Modifier.weight(1f))
                Text("$done/$count", style = Omb.text.meta, color = c.textSecondary)
            }
        }
        entries.forEach { (number, id, rows) ->
            TrainingExerciseVisual(number, block, id, rows, open?.let { action -> { action(id) } }, groupOptions.takeIf { block.group == GymGroup.SINGLE }, memberStatus?.invoke(id))
        }
    }
}

@Composable
private fun TrainingExerciseVisual(number: Int, block: GymBlock, id: String, rows: List<WorkoutSetRow>, open: (() -> Unit)?, options: (() -> Unit)?, status: WorkoutMemberStatus?) {
    val c = Omb.colors
    val active = if (status != null) status == WorkoutMemberStatus.CURRENT else rows.any { it.state == SetRowState.CURRENT }
    val complete = if (status != null) status == WorkoutMemberStatus.CLOSED && rows.any { it.actual != null } else rows.isNotEmpty() && rows.all { it.actual != null }
    val recordedRound = status == WorkoutMemberStatus.ROUND_RECORDED
    val exercise = rows.firstNotNullOfOrNull { it.actual?.exercise() } ?: block.exercise(id)
    Row(Modifier.fillMaxWidth().clip(OmbShapes.inner)
        .then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open)),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(if (active) c.primary else if (complete || recordedRound) c.mintContainer else c.surface),
            contentAlignment = Alignment.Center) {
            Text(number.toString(), style = Omb.text.rowTitle, color = if (active) c.onPrimary else if (complete || recordedRound) c.onMintContainer else c.textSecondary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(gymName(exercise), style = Omb.text.rowTitle, color = if (active) c.primary else if (complete || recordedRound) c.textSecondary else c.text)
                    Text(muscleSubtitle(exercise) + " · " + gymMeasureLabel(exercise.measure), style = Omb.text.rowSub, color = c.textSecondary)
                    if (status != null && status != WorkoutMemberStatus.WAITING) Text(stringResource(memberStatusLabel(status)), style = Omb.text.meta, color = c.textSecondary)
                }
                if (options != null) IconButton(onClick = options) {
                    Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.gym_group_options), tint = c.textSecondary)
                } else if (open != null) Icon(painterResource(if (complete || recordedRound) R.drawable.ic_check_circle else R.drawable.ic_chevron_right), null,
                    Modifier.size(22.dp), tint = if (active || complete) c.primary else c.textSecondary)
            }
            EqualHeightCards(rows, maxColumns = 3, minWidth = 84.dp, gap = 6.dp) { row, modifier ->
                TrainingSetTile(row, modifier)
            }
        }
    }
}

@Composable
internal fun TrainingSetTile(row: WorkoutSetRow, modifier: Modifier = Modifier) {
    val c = Omb.colors
    val container = when (row.state) {
        SetRowState.DONE -> c.mintContainer
        SetRowState.CURRENT -> c.primaryContainer
        SetRowState.NEXT, SetRowState.SKIPPED -> c.surface
    }
    val fg = when (row.state) {
        SetRowState.DONE -> c.onMintContainer
        SetRowState.CURRENT -> c.onPrimaryContainer
        SetRowState.NEXT, SetRowState.SKIPPED -> c.textSecondary
    }
    Column(modifier.ombSurface(container, OmbShapes.inner).padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(row.slot.round.toString(), style = Omb.text.meta, color = fg)
            if (row.actual != null) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.gym_plan_complete), Modifier.size(12.dp), tint = fg)
        }
        Text(if (row.state == SetRowState.SKIPPED) stringResource(R.string.gym_set_skipped) else (row.actual?.value ?: row.target)?.let { valueLabel(it) } ?: stringResource(R.string.gym_set_next),
            style = Omb.text.rowTitle, color = fg)
        if (row.kind != GymSetKind.WORKING) Text(setKindLabel(row.kind), style = Omb.text.meta, color = fg)
    }
}

/** These are intended muscle groups, not measured activation or completed sets. */
@Composable
internal fun PlannedMuscleCard(blocks: List<GymBlock>) {
    val summary = androidx.compose.runtime.remember(blocks) { plannedMuscleSummary(blocks) }
    if (summary.groups.isEmpty()) return
    DetailCard {
        CardHeader(stringResource(R.string.muscle_summary_title), stringResource(R.string.gym_plan_progress_label))
        MuscleMap(summary)
        Text(summary.groups.filter { it.primary > 0 }.map { stringResource(muscleLabel(it.muscle)) }.joinToString(" · "), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    }
}
