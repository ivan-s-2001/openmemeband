package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymSlot

/** Planned numbers are never rendered as accomplishments. */
internal fun plannedVisualRows(block: GymBlock, id: String): List<WorkoutSetRow> =
    (block.firstRound(id)..(block.finalRound(id) ?: 0)).map { round ->
        WorkoutSetRow(GymSlot(block.id, round, id), null, block.targetFor(round, id), block.kindFor(round, id), SetRowState.NEXT)
    }

/** History displays only logged sets, in round order, even after incomplete circuits. */
internal fun actualVisualRows(block: GymBlock, id: String, entries: List<GymEntry>): List<WorkoutSetRow> =
    entries.filter { it.slot.blockId == block.id && it.slot.exerciseId == id }.sortedBy { it.slot.round }
        .map { WorkoutSetRow(it.slot, it, block.targetFor(it.slot.round, id), it.kind, SetRowState.DONE) }

internal fun plannedMuscleSummary(blocks: List<GymBlock>): club.touchtech.openmemeband.training.MuscleSummary {
    val attributions = blocks.flatMap { block ->
        block.exerciseIds.flatMap { id ->
            val attribution = club.touchtech.openmemeband.training.attribution(block.exercise(id))
            (block.firstRound(id)..(block.finalRound(id) ?: 0)).filter { round ->
                block.kindFor(round, id) != club.touchtech.openmemeband.training.GymSetKind.WARMUP &&
                    (block.exercise(id).measure != club.touchtech.openmemeband.training.GymMeasure.DURATION || attribution != null)
            }.map { attribution }
        }
    }
    val groups = club.touchtech.openmemeband.training.TrainingMuscle.entries.map { muscle ->
        club.touchtech.openmemeband.training.MuscleSetCount(muscle, attributions.count { it?.primary?.contains(muscle) == true },
            attributions.count { it?.secondary?.contains(muscle) == true })
    }.filter { it.primary + it.secondary > 0 }.sortedByDescending { it.primary + it.secondary }
    return club.touchtech.openmemeband.training.MuscleSummary(attributions.size, attributions.count { it == null }, groups)
}
