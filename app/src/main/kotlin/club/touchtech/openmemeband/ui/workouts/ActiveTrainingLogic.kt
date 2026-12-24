package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.completed

internal data class ExerciseRef(val blockId: String, val exerciseId: String)
internal enum class SetRowState { DONE, CURRENT, NEXT, SKIPPED }
internal data class WorkoutSetRow(val slot: GymSlot, val actual: GymEntry?, val target: GymValue?, val kind: GymSetKind, val state: SetRowState)

internal fun GymDraft.exerciseRefs(): List<ExerciseRef> = blocks.flatMap { block ->
    block.exerciseIds.map { ExerciseRef(block.id, it) }
}
internal fun GymSlot.ref() = ExerciseRef(blockId, exerciseId)

/** A member added in round three still performs its first set, not its third. */
internal fun GymBlock.memberSetNumber(slot: GymSlot): Int = (slot.round - firstRound(slot.exerciseId) + 1).coerceAtLeast(1)
internal fun GymDraft.nextFor(block: GymBlock): GymSlot? = nextPending(block)

internal fun GymDraft.rows(ref: ExerciseRef): List<WorkoutSetRow> {
    val block = blocks.firstOrNull { it.id == ref.blockId && ref.exerciseId in it.exerciseIds } ?: return emptyList()
    val actuals = entries.filter { it.slot.ref() == ref }.associateBy { it.slot.round }
    val actualRounds = actuals.keys.maxOrNull() ?: 0
    val rows = maxOf(actualRounds, block.finalRound(ref.exerciseId) ?: (nextPendingFor(block, ref.exerciseId)?.round ?: 1))
    return (block.firstRound(ref.exerciseId)..rows).map { round ->
        val key = GymSlot(block.id, round, ref.exerciseId)
        val actual = actuals[round]
        WorkoutSetRow(key, actual, block.targetFor(round, ref.exerciseId), actual?.kind ?: block.kindFor(round, ref.exerciseId), when {
            actual != null -> SetRowState.DONE
            key in skippedSlots -> SetRowState.SKIPPED
            key == slot && !completed(block) -> SetRowState.CURRENT
            else -> SetRowState.NEXT
        })
    }
}

internal enum class ExerciseMainAction { RESUME, GO_CURRENT, SELECT, START, LOG, CONTINUE, FINISH_BLOCK, BACK }

internal fun exerciseMainAction(draft: GymDraft, browse: ExerciseRef, now: Long): ExerciseMainAction {
    if (draft.pausedAt != null) return ExerciseMainAction.RESUME
    val block = draft.blocks.firstOrNull { it.id == browse.blockId } ?: return ExerciseMainAction.BACK
    val current = draft.slot?.takeIf { draft.selectedBlock?.let { active -> !draft.completed(active) } == true }
    if (draft.isPerforming) return if (current?.ref() == browse) ExerciseMainAction.LOG else ExerciseMainAction.GO_CURRENT
    if (current?.ref() == browse) return ExerciseMainAction.LOG
    if (draft.selectedBlockId == block.id && draft.roundBoundary != null) return if (draft.roundLimit(block) < 30 || draft.nextPending(block) != null)
        ExerciseMainAction.CONTINUE else ExerciseMainAction.FINISH_BLOCK
    if (block.exerciseIds.size > 1 && draft.selectedBlockId == block.id && current != null) return ExerciseMainAction.GO_CURRENT
    if (draft.nextPendingFor(block, browse.exerciseId) != null || (block.exerciseIds.size > 1 && draft.nextPending(block) != null)) return ExerciseMainAction.SELECT
    if (draft.selectedBlockId == block.id && draft.completed(block)) return if (draft.roundLimit(block) < 30) ExerciseMainAction.CONTINUE else ExerciseMainAction.FINISH_BLOCK
    return if (current != null) ExerciseMainAction.GO_CURRENT else ExerciseMainAction.BACK
}

internal fun GymDraft.roundLimit(block: GymBlock): Int =
    block.plannedRounds ?: (entries.filter { it.slot.blockId == block.id }.maxOfOrNull { it.slot.round } ?: 1)

/** Persisted block order is also screen order; only expansion changes. */
internal fun expandedOrder(block: GymBlock, expandedId: String?): List<Pair<String, Boolean>> =
    block.exerciseIds.map { it to (it == expandedId) }

/** The block stays open at the explicit round decision, but all completed members collapse.
 * A participant can be reopened for review without starting another round. */
internal fun GymDraft.expandedGroupMember(block: GymBlock, preferredId: String, reviewId: String?): String? =
    if (block.exerciseIds.size > 1 && blockStatus(block) == WorkoutBlockStatus.ROUND_BOUNDARY) {
        reviewId?.takeIf { it in block.exerciseIds }
    } else if (block.exerciseIds.size > 1 && selectedBlockId == block.id) slot?.exerciseId
    else preferredId.takeIf { it in block.exerciseIds }

/** Previous/next are browse-only; missing neighbors are not actionable controls. */
internal fun exercisePageNavigation(refs: List<ExerciseRef>, ref: ExerciseRef): Pair<ExerciseRef?, ExerciseRef?> {
    val position = refs.indexOf(ref)
    if (position < 0) return null to null
    return refs.getOrNull(position - 1) to refs.getOrNull(position + 1)
}

/** Never display speculative free-flow sets, and keep every recorded set visible below the editor. */
internal fun workoutHistoryRows(rows: List<WorkoutSetRow>, freeFlow: Boolean, all: Boolean): List<WorkoutSetRow> {
    val actuals = rows.filter { it.actual != null || (!freeFlow && it.state == SetRowState.SKIPPED) }
    val future = rows.filter { it.state == SetRowState.NEXT && !freeFlow }
    return if (all) actuals + future else actuals + future.take(1)
}

/** A recorded participant of a free round never means that exercise has finished. */
internal enum class WorkoutMemberStatus { CURRENT, ROUND_RECORDED, ROUND_SKIPPED, CLOSED, WAITING, OUT_OF_ROUND }

internal fun GymDraft.displayRound(block: GymBlock): Int {
    if (selectedBlockId == block.id) {
        roundBoundary?.let { return it }
        slot?.takeIf { it.blockId == block.id }?.let { return it.round }
    }
    return nextPending(block)?.round ?: entries.filter { it.slot.blockId == block.id }.maxOfOrNull { it.slot.round } ?: 1
}

internal fun GymDraft.memberStatus(block: GymBlock, id: String): WorkoutMemberStatus {
    val ref = ExerciseRef(block.id, id)
    if (slot?.ref() == ref) return WorkoutMemberStatus.CURRENT
    if (selectedBlockId != block.id && completed(block)) return WorkoutMemberStatus.CLOSED
    val round = displayRound(block)
    val key = GymSlot(block.id, round, id)
    if (entries.any { it.slot == key }) return WorkoutMemberStatus.ROUND_RECORDED
    if (key in skippedSlots) return WorkoutMemberStatus.ROUND_SKIPPED
    if (!block.contains(key)) return WorkoutMemberStatus.OUT_OF_ROUND
    return WorkoutMemberStatus.WAITING
}

/** The only active focus comes from the persisted draft, including a round boundary. */
internal fun GymDraft.activeExerciseRef(): ExerciseRef? {
    val block = selectedBlock ?: return null
    slot?.takeIf { it.blockId == block.id }?.let { return it.ref() }
    val boundary = roundBoundary
    if (boundary != null) block.exerciseIds.lastOrNull { block.contains(GymSlot(block.id, boundary, it)) }?.let { return ExerciseRef(block.id, it) }
    return entries.lastOrNull { it.slot.blockId == block.id }?.slot?.ref() ?: ExerciseRef(block.id, block.exerciseIds.first())
}

internal enum class WorkoutBlockStatus { ACTIVE, ROUND_BOUNDARY, CLOSED, UPCOMING, PARTIAL }

internal fun GymDraft.blockStatus(block: GymBlock): WorkoutBlockStatus = when {
    selectedBlockId == block.id && (roundBoundary != null || completed(block)) -> WorkoutBlockStatus.ROUND_BOUNDARY
    selectedBlockId == block.id -> WorkoutBlockStatus.ACTIVE
    completed(block) -> WorkoutBlockStatus.CLOSED
    entries.any { it.slot.blockId == block.id } -> WorkoutBlockStatus.PARTIAL
    else -> WorkoutBlockStatus.UPCOMING
}
