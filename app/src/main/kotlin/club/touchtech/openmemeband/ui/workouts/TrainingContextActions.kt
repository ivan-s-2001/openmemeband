package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymDraft

/** These are visibility rules, not substitutes for the reducer's validation. */
internal fun gymCanAdd(draft: GymDraft): Boolean = draft.pausedAt == null && !draft.isPerforming
internal fun gymCanFinish(draft: GymDraft): Boolean = draft.entries.isNotEmpty() && !draft.isPerforming

/** The next exercise belongs to the active editor, never to the end of workout history. */
internal enum class WorkoutAddPlacement { ACTIVE_FORM, ROUND_DECISION, AFTER_SUMMARY, HIDDEN }

internal fun GymDraft.workoutAddPlacement(browsed: ExerciseRef?, expanded: Boolean): WorkoutAddPlacement {
    if (!gymCanAdd(this)) return WorkoutAddPlacement.HIDDEN
    val selected = selectedBlock ?: return WorkoutAddPlacement.AFTER_SUMMARY
    if (!expanded || browsed?.blockId != selected.id) return WorkoutAddPlacement.HIDDEN
    if (blockStatus(selected) == WorkoutBlockStatus.ROUND_BOUNDARY) return WorkoutAddPlacement.ROUND_DECISION
    return if (slot?.ref() == browsed) WorkoutAddPlacement.ACTIVE_FORM else WorkoutAddPlacement.HIDDEN
}

/** Group creation and adding a participant belong beside that block's title. */
internal fun GymDraft.canAddMemberTo(blockId: String): Boolean =
    gymCanAdd(this) && selectedBlock?.let { it.id == blockId && it.plannedRounds != null && it.exerciseIds.size < 50 } == true

internal fun gymCanReorderBlocks(draft: GymDraft): Boolean = gymCanAdd(draft) && draft.blocks.size > 1
