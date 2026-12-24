package club.touchtech.openmemeband.training

import club.touchtech.openmemeband.health.json
import club.touchtech.openmemeband.health.readDraft
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GymBlockOrderTest {
    private val first = GymBlock("first", GymGroup.SINGLE, listOf("squat"), 1)
    private val group = GymBlock("group", GymGroup.SUPERSET, listOf("crunch", "leg_curl"), 2,
        targets = mapOf("leg_curl" to GymValue(10, 5000)))
    private val last = GymBlock("last", GymGroup.SINGLE, listOf("biceps_curl"), 2)
    private val done = GymEntry("done", GymSlot(first.id, 1, "squat"), GymValue(12, 10000), 1200)
    private val recorded = GymEntry("group-set", GymSlot(group.id, 1, "crunch"), GymValue(15), 1300)
    private val active = GymSlot(group.id, 2, "leg_curl")
    private val skipped = GymSlot(group.id, 1, "leg_curl")
    private val draft = GymDraft("draft", 1000, listOf(first, group, last), group.id, listOf(done, recorded),
        selectedSlot = active, skippedSlots = setOf(skipped))
    private val state = GymState(draft = draft)
    private val ids = draft.blocks.map { it.id }
    private fun GymState.act(action: GymAction) = applyAction(action, 2000) { "new" }

    @Test fun reorderWholeBlocksPreservesFactsCursorTargetsAndSkippedSets() {
        val reordered = state.act(GymAction.ReorderBlocks(ids, listOf(last.id, first.id, group.id)))
        val next = checkNotNull(reordered.draft)
        assertEquals(draft.copy(blocks = listOf(last, first, group)), next)
        assertEquals(GymSlot(group.id, 2, "crunch"), next.slot)
        assertEquals(group.id, next.selectedBlockId)
        assertEquals(draft.entries, next.entries)
        assertEquals(draft.skippedSlots, next.skippedSlots)
        assertEquals(draft.selectedBlock, next.selectedBlock)
        assertEquals(next, readDraft(JSONObject(next.json().toString())))
    }

    @Test fun invalidDuplicateMissingAndStaleOrderCannotModifyWorkout() {
        assertEquals(state, state.act(GymAction.ReorderBlocks(ids, ids)))
        assertEquals(state, state.act(GymAction.ReorderBlocks(ids, listOf("first", "first", "last"))))
        assertEquals(state, state.act(GymAction.ReorderBlocks(ids, listOf("first", "last"))))
        assertEquals(state, state.act(GymAction.ReorderBlocks(ids, listOf("foreign", "last", "group"))))
        assertEquals(state, state.act(GymAction.ReorderBlocks(ids.reversed(), ids)))
        val once = state.act(GymAction.ReorderBlocks(ids, ids.reversed()))
        assertEquals(once, once.act(GymAction.ReorderBlocks(ids, listOf("last", "first", "group"))))
    }

    @Test fun blockedDuringRunningSetAndPause() {
        val action = GymAction.ReorderBlocks(ids, ids.reversed())
        val running = state.copy(draft = draft.copy(strengthStartedAt = 1400))
        val cardio = state.copy(draft = draft.copy(cardioStartedAt = 1400))
        val paused = state.copy(draft = draft.copy(pausedAt = 1500))
        assertEquals(running, running.act(action))
        assertEquals(cardio, cardio.act(action))
        assertEquals(paused, paused.act(action))
    }

    @Test fun roundDecisionSurvivesReorderAndNextBlockFollowsNewOrder() {
        val boundary = draft.copy(selectedSlot = null, roundBoundary = 1)
        val reordered = GymState(draft = boundary).act(GymAction.ReorderBlocks(ids, listOf(last.id, group.id, first.id)))
        val next = checkNotNull(reordered.draft)
        assertEquals(1, next.roundBoundary)
        assertNull(next.slot)
        val finished = reordered.act(GymAction.FinishBlock(group.id))
        assertEquals(last.id, finished.draft?.selectedBlockId)
        assertEquals(draft.entries, finished.draft?.entries)
    }
}
