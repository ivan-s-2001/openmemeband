package club.touchtech.openmemeband.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.ui.LocalSnackbar
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.theme.OmbType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pick up to three goal rings and drag to reorder. Targets themselves are edited
 * only in Profile → Daily activity; this sheet does not modify them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DailyGoalsSheet(vm: TodayViewModel, onDismiss: () -> Unit) {
    val c = Omb.colors
    val settings by vm.settings.collectAsStateWithLifecycle()
    val goals = remember { mutableStateListOf<DailyGoal>().apply { addAll(settings.dailyGoals) } }
    val snackbar = LocalSnackbar.current
    val savedMessage = stringResource(R.string.today_goals_saved)

    OmbSheet(onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.profile_ring_selection), style = Omb.text.sheetTitle, color = c.text)
            Text(stringResource(R.string.profile_ring_selection_hint), style = Omb.text.chip.copy(fontWeight = Omb.text.body.fontWeight, lineHeight = 20.sp), color = c.textSecondary)
        }
        GoalRows(goals, settings.activityTargets, Modifier.bleed(8.dp))
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(if (goals.size < DailyGoal.MAX) R.string.today_goals_add else R.string.today_goals_swap).uppercase(),
                style = Omb.text.eyebrow.copy(letterSpacing = 1.3.sp),
                color = c.textSecondary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalKind.entries.filter { k -> goals.none { it.kind == k } }.forEach { kind ->
                    GoalChip(kind) {
                        val goal = DailyGoal(kind, settings.activityTargets[kind] ?: DailyGoal.defaultTarget(kind))
                        if (goals.size < DailyGoal.MAX) goals += goal else goals[goals.lastIndex] = goal
                    }
                }
            }
        }
        Column(Modifier.bleed(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(
                stringResource(R.string.today_goals_save),
                onClick = {
                    vm.saveRingSelection(goals.map { it.kind })
                    vm.viewModelScope.launch { snackbar.showSnackbar(savedMessage) }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(56.dp),
                large = true,
                enabled = goals.isNotEmpty(),
            )
        }
    }
}

/** Lets a child run wider than the sheet's 24 dp side padding (the designs' 16 dp rows). */
private fun Modifier.bleed(each: Dp) = layout { measurable, constraints ->
    val extra = (each * 2).roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

@Composable
private fun GoalRows(goals: MutableList<DailyGoal>, targets: Map<GoalKind, Int>, modifier: Modifier) {
    val density = LocalDensity.current
    val slot = with(density) { (76.dp + 8.dp).toPx() }
    var dragging by remember { mutableStateOf<GoalKind?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        goals.forEach { goal ->
            key(goal.kind) {
                val isDragging = dragging == goal.kind
                GoalRow(
                    goal = goal.copy(target = targets[goal.kind] ?: goal.target),
                    canRemove = goals.size > 1,
                    modifier = Modifier.zIndex(if (isDragging) 1f else 0f).graphicsLayer { translationY = if (isDragging) offset else 0f },
                    grip = Modifier.pointerInput(goal.kind) {
                        detectDragGestures(
                            onDragStart = {
                                dragging = goal.kind
                                offset = 0f
                            },
                            onDragEnd = {
                                dragging = null
                                offset = 0f
                            },
                            onDragCancel = {
                                dragging = null
                                offset = 0f
                            },
                        ) { change, amount ->
                            change.consume()
                            offset += amount.y
                            val i = goals.indexOfFirst { it.kind == goal.kind }
                            if (offset > slot / 2 && i in 0 until goals.lastIndex) {
                                goals.add(i + 1, goals.removeAt(i))
                                offset -= slot
                            } else if (offset < -slot / 2 && i > 0) {
                                goals.add(i - 1, goals.removeAt(i))
                                offset += slot
                            }
                        }
                    },
                    onRemove = { goals.removeAll { it.kind == goal.kind } },
                )
            }
        }
    }
}

@Composable
private fun GoalRow(goal: DailyGoal, canRemove: Boolean, modifier: Modifier, grip: Modifier, onRemove: () -> Unit) {
    val c = Omb.colors
    val kind = goal.kind
    val (disc, onDisc) = kind.discColors()
    val reorder = stringResource(R.string.today_goals_reorder)
    Row(
        modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(24.dp)).background(c.surfaceContainer).padding(start = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(grip.size(width = 24.dp, height = 48.dp).semantics { contentDescription = reorder }, contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_drag_indicator), null, Modifier.size(20.dp), tint = c.textSecondary)
        }
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(disc), contentAlignment = Alignment.Center) {
            Icon(painterResource(kind.icon), null, Modifier.size(22.dp), tint = onDisc)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(kind.label), style = Omb.text.cardTitle, color = c.text, maxLines = 1)
            Text(stringResource(kind.unitLabel), style = Omb.text.rowSub, color = c.textSecondary, maxLines = 1)
        }
        Text(
            if (kind == GoalKind.STEPS) formatInt(goal.target) else goal.target.toString(),
            style = OmbType.figureM.copy(letterSpacing = 0.sp),
            color = c.text,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        androidx.compose.material3.IconButton(onClick = onRemove, enabled = canRemove, modifier = Modifier.size(44.dp)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.today_goals_remove, stringResource(kind.label)),
                Modifier.size(20.dp), tint = c.primary.copy(alpha = if (canRemove) 1f else .35f))
        }
    }
}

@Composable
private fun GoalChip(kind: GoalKind, onClick: () -> Unit) {
    val c = Omb.colors
    Row(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, c.textSecondary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(kind.icon), null, Modifier.size(16.dp), tint = c.primary)
        Text(stringResource(kind.label), style = Omb.text.chip.copy(fontWeight = Omb.text.meta.fontWeight), color = c.text)
    }
}
