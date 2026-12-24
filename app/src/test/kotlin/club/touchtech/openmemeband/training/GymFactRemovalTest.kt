package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymFactRemovalTest {
    private var serial = 0
    private fun GymState.act(action: GymAction) = applyAction(action, 100000L) { "e${serial++}" }
    private fun start(free: Boolean = true) = GymState().act(GymAction.Start)
        .act(GymAction.AddBlock(GymGroup.SUPERSET, listOf("squat", "crunch"), if (free) 1 else 3, free))
    private fun GymState.log() = draft!!.slot!!.let { act(GymAction.Record(it, previous(it.exerciseId))) }

    @Test fun activeGroupIgnoresManualSelectionAndLegacyPointer() {
        val state = start()
        val block = state.draft!!.selectedBlock!!
        val second = GymSlot(block.id, 1, "crunch")
        assertEquals(state, state.act(GymAction.SelectSlot(second)))
        assertEquals("squat", state.draft!!.copy(selectedSlot = second).slot!!.exerciseId)
        assertEquals(state, state.act(GymAction.Record(second, GymValue(10))))
        assertEquals("crunch", state.log().draft!!.slot!!.exerciseId)
    }

    @Test fun completedPlannedRoundRequiresExplicitContinuation() {
        val state = start(false).log().log()
        val block = state.draft!!.selectedBlock!!
        assertEquals(1, state.draft!!.roundBoundary)
        assertNull(state.draft!!.slot)
        assertEquals(3, block.plannedRounds)
        val next = state.act(GymAction.ContinueRound(block.id, 1))
        assertEquals(GymSlot(block.id, 2, "squat"), next.draft!!.slot)
        assertEquals(next, next.act(GymAction.ContinueRound(block.id, 1)))
    }

    @Test fun deleteSingleFactInOpenRoundReopensFirstPending() {
        val state = start().log()
        val fact = state.draft!!.entries.single()
        val removed = state.act(GymAction.RemoveSet(fact.id))
        assertEquals(emptyList<GymEntry>(), removed.draft!!.entries)
        assertEquals(fact.slot, removed.draft!!.slot)
        assertEquals(removed, removed.act(GymAction.RemoveSet(fact.id)))
        val replaced = removed.log()
        assertEquals(replaced, replaced.act(GymAction.RemoveSet(fact.id)))
    }

    @Test fun deleteRoundRequiresExactCurrentFactsAndLeavesOtherRoundsUnchanged() {
        var state = start().log().log()
        val block = state.draft!!.selectedBlock!!
        val firstFacts = state.draft!!.entries
        state = state.act(GymAction.ContinueRound(block.id, 1)).log()
        val partial = state.draft!!.entries.last()
        val stale = GymAction.RemoveRound(block.id, 2, setOf(partial.id))
        state = state.log()
        assertEquals(state, state.act(stale))
        val exact = GymAction.RemoveRound(block.id, 2, state.draft!!.entries.drop(2).map { it.id }.toSet())
        state = state.act(exact)
        assertEquals(firstFacts, state.draft!!.entries)
        assertEquals(GymSlot(block.id, 2, "squat"), state.draft!!.slot)
        assertEquals(state, state.act(exact))
    }

    @Test fun oldRoundAndClosedBlockRemainClosedAndOtherFactsRemainUnchanged() {
        var state = start().log().log()
        val block = state.draft!!.selectedBlock!!
        val first = state.draft!!.entries.first()
        state = state.act(GymAction.ContinueRound(block.id, 1)).log()
        val current = state.draft!!.slot
        val facts = state.draft!!.entries.drop(1)
        state = state.act(GymAction.RemoveSet(first.id))
        assertEquals(facts, state.draft!!.entries)
        assertEquals(current, state.draft!!.slot)
        assertTrue(first.slot in state.draft!!.skippedSlots)
        state = state.act(GymAction.FinishBlock(block.id))
            .act(GymAction.AddSingles(listOf("leg_curl"), 1))
        val other = state.draft!!.slot
        state = state.act(GymAction.RemoveSet(facts.first().id))
        assertEquals(other, state.draft!!.slot)
        assertTrue(state.draft!!.completed(block.copy(plannedRounds = 2)))
    }

    @Test fun lateMemberPreservesStartsAndActiveTimerRejectsRemoval() {
        var state = start().log().log()
        val block = state.draft!!.selectedBlock!!
        state = state.act(GymAction.ContinueRound(block.id, 1))
            .act(GymAction.AddToBlock(block.id, listOf("leg_curl")))
        val updated = state.draft!!.selectedBlock!!
        assertEquals(2, updated.firstRound("leg_curl"))
        assertEquals("squat", state.draft!!.slot!!.exerciseId)
        val facts = state.draft!!.entries
        state = state.act(GymAction.StartSet(state.draft!!.slot!!))
        assertEquals(state, state.act(GymAction.RemoveSet(facts.first().id)))
        assertEquals(state, state.act(GymAction.RemoveRound(block.id, 1, facts.map { it.id }.toSet())))
        state = state.act(GymAction.CancelSet(state.draft!!.slot!!))
        state = state.act(GymAction.RemoveRound(block.id, 1, facts.map { it.id }.toSet()))
        assertEquals(updated, state.draft!!.selectedBlock)
        assertEquals("squat", state.draft!!.slot!!.exerciseId)
        assertEquals(2, state.draft!!.slot!!.round)
    }
}
