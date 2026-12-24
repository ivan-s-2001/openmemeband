package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymDraft

/** These are visibility rules, not substitutes for the reducer's validation. */
internal fun gymCanAdd(draft: GymDraft): Boolean = draft.pausedAt == null && !draft.isPerforming
internal fun gymCanFinish(draft: GymDraft): Boolean = draft.entries.isNotEmpty() && !draft.isPerforming

/** One feed entity is either a whole exercise/superset or the next-exercise action.
 * The insertion anchor is persisted workout selection, not the temporary expanded member. */
internal sealed interface WorkoutFeedItem {
    data class Block(val block: GymBlock) : WorkoutFeedItem
    data object AddNext : WorkoutFeedItem
}

internal fun GymDraft.workoutFeedItems(): List<WorkoutFeedItem> = buildList {
    val canAdd = gymCanAdd(this@workoutFeedItems)
    val anchor = selectedBlock?.id ?: blocks.lastOrNull()?.id
    if (canAdd && anchor == null) add(WorkoutFeedItem.AddNext)
    for (block in blocks) {
        add(WorkoutFeedItem.Block(block))
        if (canAdd && block.id == anchor) add(WorkoutFeedItem.AddNext)
    }
}

/** Group creation and adding a participant belong beside that block's title. */
internal fun GymDraft.canAddMemberTo(blockId: String): Boolean =
    gymCanAdd(this) && selectedBlock?.let { it.id == blockId && it.plannedRounds != null && it.exerciseIds.size < 50 } == true

internal fun gymCanReorderBlocks(draft: GymDraft): Boolean = gymCanAdd(draft) && draft.blocks.size > 1
