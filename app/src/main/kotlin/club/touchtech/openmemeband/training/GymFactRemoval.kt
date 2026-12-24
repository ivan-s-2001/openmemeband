package club.touchtech.openmemeband.training

/** Never renumber slots: late-joining participants, planned targets, and all other facts
 * retain their identities. Earlier/closed rounds mark removed facts as skipped rather than
 * unexpectedly reopening an already finished round. The current round can be filled again. */
internal fun GymDraft.removeRecordedFacts(blockId: String, round: Int, ids: Set<String>, wholeRound: Boolean): GymDraft {
    if (pausedAt != null || isPerforming || ids.isEmpty()) return this
    val owner = blocks.firstOrNull { it.id == blockId } ?: return this
    val roundFacts = entries.filter { it.slot.blockId == blockId && it.slot.round == round }
    val removed = roundFacts.filter { it.id in ids }
    if (removed.mapTo(mutableSetOf()) { it.id } != ids ||
        (wholeRound && removed.size != roundFacts.size)) return this
    val currentRound = roundBoundary ?: slot?.round ?: owner.plannedRounds
        ?: entries.filter { it.slot.blockId == owner.id }.maxOfOrNull { it.slot.round }
    val reopen = selectedBlockId == owner.id && round == currentRound
    val removedSlots = removed.mapTo(mutableSetOf()) { it.slot }
    return copy(entries = entries.filterNot { it.id in ids },
        skippedSlots = if (reopen) skippedSlots - removedSlots else skippedSlots + removedSlots,
        selectedSlot = if (reopen) null else selectedSlot,
        roundBoundary = if (reopen) null else roundBoundary)
}
