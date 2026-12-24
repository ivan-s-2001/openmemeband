package club.touchtech.openmemeband.training

/** Occurrence, not exercise identity: a movement can occur in more than one group. */
data class GymOccurrence(val blockId: String, val exerciseId: String)

internal fun List<GymBlock>.occurrences() = flatMap { block ->
    block.exerciseIds.map { GymOccurrence(block.id, it) }
}

internal fun groupForCount(count: Int): GymGroup = when (count) {
    1 -> GymGroup.SINGLE
    2 -> GymGroup.SUPERSET
    3 -> GymGroup.TRISET
    else -> GymGroup.CIRCUIT
}

/** Equal round counts are necessary for the round-robin model. No implicit dropping or padding sets. */
internal enum class RegroupIssue { SELECTION, DUPLICATE, ROUNDS, LIMIT }

internal fun regroupIssue(blocks: List<GymBlock>, selected: Set<GymOccurrence>, group: GymGroup?): RegroupIssue? {
    val ordered = blocks.occurrences().filter { it in selected }
    if (ordered.size != selected.size || ordered.isEmpty()) return RegroupIssue.SELECTION
    val owners = ordered.map { ref -> blocks.first { it.id == ref.blockId } }
    val complete = blocks.count { block -> block.exerciseIds.all { GymOccurrence(block.id, it) in selected } }
    val base = blocks.size - complete
    if (group == null) {
        if (owners.map { it.id }.distinct().size != 1 || owners.first().group == GymGroup.SINGLE) return RegroupIssue.SELECTION
        return if (base + ordered.size > 50) RegroupIssue.LIMIT else null
    }
    if (group == GymGroup.SINGLE || ordered.size !in group.minimum..group.maximum) return RegroupIssue.SELECTION
    if (ordered.map { it.exerciseId }.distinct().size != ordered.size) return RegroupIssue.DUPLICATE
    if (owners.any { it.plannedRounds == null } && owners.any { it.plannedRounds != null }) return RegroupIssue.ROUNDS
    return if (base + 1 > 50) RegroupIssue.LIMIT else null
}

internal fun canRegroup(blocks: List<GymBlock>, selected: Set<GymOccurrence>, group: GymGroup?) =
    regroupIssue(blocks, selected, group) == null

internal fun regroupBlocks(blocks: List<GymBlock>, selected: Set<GymOccurrence>, group: GymGroup?, nextId: () -> String): List<GymBlock> {
    if (!canRegroup(blocks, selected, group)) return blocks
    val ordered = blocks.occurrences().filter { it in selected }
    val ownerById = blocks.associateBy { it.id }
    fun make(refs: List<GymOccurrence>, kind: GymGroup, id: String): GymBlock {
        val owners = refs.associateWith { ownerById.getValue(it.blockId) }
        val rounds = owners.values.mapNotNull { it.plannedRounds }.maxOrNull()
        val ids = refs.map { it.exerciseId }
        val definitions = refs.associate { it.exerciseId to owners.getValue(it).exercise(it.exerciseId) }
        val freeFlow = owners.values.all { it.freeFlow }
        fun targets(round: Int) = refs.mapNotNull { ref ->
            val value = owners.getValue(ref).targetFor(round, ref.exerciseId)
                ?: GymValue.default(definitions.getValue(ref.exerciseId)).takeUnless { freeFlow }
            value?.let { ref.exerciseId to it }
        }.toMap()
        fun kinds(round: Int) = refs.associate { ref -> ref.exerciseId to owners.getValue(ref).kindFor(round, ref.exerciseId) }
        return GymBlock(id, kind, ids, rounds, if (rounds == null) emptyMap() else targets(1),
            rounds?.let { count -> List(count) { targets(it + 1) } }.orEmpty(),
            rounds?.let { count -> List(count) { kinds(it + 1) } }.orEmpty(), definitions,
            if (rounds == null) emptyMap() else refs.associate { it.exerciseId to checkNotNull(owners.getValue(it).finalRound(it.exerciseId)) },
            if (rounds == null) emptyMap() else refs.associate { it.exerciseId to owners.getValue(it).firstRound(it.exerciseId) }, freeFlow)
    }
    val first = ordered.first().blockId
    val result = mutableListOf<GymBlock>()
    for (block in blocks) {
        val chosen = ordered.filter { it.blockId == block.id }
        if (chosen.isEmpty()) {
            result += block
            continue
        }
        val remaining = block.exerciseIds.map { GymOccurrence(block.id, it) }.filter { it !in selected }
        if (group != null && block.id == first) result += make(ordered, group, nextId())
        if (remaining.isNotEmpty()) result += make(remaining, if (remaining.size == block.exerciseIds.size) block.group else groupForCount(remaining.size), block.id)
        if (group == null) chosen.forEach { result += make(listOf(it), GymGroup.SINGLE, nextId()) }
    }
    return result.takeIf { it.size <= 50 } ?: blocks
}

internal fun removeOccurrence(blocks: List<GymBlock>, ref: GymOccurrence): List<GymBlock> {
    val block = blocks.firstOrNull { it.id == ref.blockId && ref.exerciseId in it.exerciseIds } ?: return blocks
    val ids = block.exerciseIds - ref.exerciseId
    if (ids.isEmpty()) return blocks.filterNot { it.id == ref.blockId }
    val replacement = block.copy(group = groupForCount(ids.size), exerciseIds = ids,
        targets = block.targets - ref.exerciseId, roundTargets = block.roundTargets.map { it - ref.exerciseId },
        roundKinds = block.roundKinds.map { it - ref.exerciseId }, exerciseDefinitions = block.exerciseDefinitions - ref.exerciseId, roundEnds = block.roundEnds - ref.exerciseId, roundStarts = block.roundStarts - ref.exerciseId)
    return blocks.map { if (it.id == block.id) replacement else it }
}

/** A confirmed removal affects only this occurrence in the in-progress workout.
 * Matching the confirmed fact IDs against the current transaction prevents stale dialogs from
 * deleting newly recorded sets. Other members' facts, skips and the current cursor stay intact. */
internal fun GymDraft.removeWorkoutOccurrence(ref: GymOccurrence, confirmedEntryIds: Set<String>?): GymDraft {
    if (pausedAt != null || isPerforming) return this
    val ownerIndex = blocks.indexOfFirst { it.id == ref.blockId && ref.exerciseId in it.exerciseIds }
    if (ownerIndex < 0) return this
    fun GymSlot.matches() = blockId == ref.blockId && exerciseId == ref.exerciseId
    val recordedIds = entries.filter { it.slot.matches() }.mapTo(mutableSetOf()) { it.id }
    if (confirmedEntryIds != null && confirmedEntryIds != recordedIds) return this
    if (recordedIds.isNotEmpty() && confirmedEntryIds == null) return this
    val remaining = removeOccurrence(blocks, ref)
    val next = copy(blocks = remaining, entries = entries.filterNot { it.slot.matches() },
        skippedSlots = skippedSlots.filterNot { it.matches() }.toSet(), selectedSlot = selectedSlot?.takeUnless { it.matches() })
    if (selectedBlockId != ref.blockId) return next

    // If the whole selected entity disappeared, continue from its old place in the feed,
    // skipping completed entities and wrapping once just as FinishBlock does.
    val replacement = next.selectedBlock
    if (replacement == null) {
        val following = (remaining.drop(ownerIndex) + remaining.take(ownerIndex)).firstOrNull { !next.completed(it) }
        return next.copy(selectedBlockId = following?.id, selectedSlot = null, roundBoundary = null,
            activeValue = null, activeKind = null)
    }

    val oldSlot = slot
    val removedActive = oldSlot?.matches() == true
    if (!removedActive) return next
    val round = checkNotNull(oldSlot).round
    val roundDone = replacement.exerciseIds.all { id ->
        val key = GymSlot(replacement.id, round, id)
        !replacement.contains(key) || key in next.skippedSlots || next.entries.any { it.slot == key }
    }
    // Removing the final pending member of a free-flow round is still a round boundary,
    // not an implicit new round or an unexpected jump to another block.
    return next.copy(selectedSlot = null, roundBoundary = round.takeIf { (replacement.freeFlow || replacement.exerciseIds.size > 1) && roundDone },
        activeValue = null, activeKind = null)
}
