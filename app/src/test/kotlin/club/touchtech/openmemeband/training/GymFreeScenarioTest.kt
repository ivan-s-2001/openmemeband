package club.touchtech.openmemeband.training

import club.touchtech.openmemeband.health.json
import club.touchtech.openmemeband.health.readDraft
import club.touchtech.openmemeband.health.readSession
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymFreeScenarioTest {
    private var serial = 0
    private fun GymState.act(action: GymAction) = applyAction(action, 100000L + serial * 1000) { "item-${serial++}" }
    private fun GymState.log(value: GymValue): GymState {
        val record = GymAction.Record(draft!!.slot!!, value)
        val next = act(record)
        assertEquals(next, next.act(record))
        return next
    }

    @Test fun freeGymVisitCanGrowFromSingleToSupersetAndSurviveRestart() {
        var state = GymState().act(GymAction.Start)
        val unknown = CustomGymExercise.create("Моё новое упражнение", GymMuscle.UNKNOWN, GymMeasure.REPS, "custom")
        state = state.act(GymAction.QuickAdd(unknown))
        val blockId = state.draft!!.selectedBlockId!!
        assertNull(state.draft!!.selectedBlock!!.targetFor(1, unknown.id))
        state = state.log(GymValue(18))
        val firstFact = state.draft!!.entries.single()
        state = state.act(GymAction.QuickAdd(GymCatalog.get("squat"), blockId, GymValue(25, 10000)))
        assertEquals("squat", state.draft!!.slot!!.exerciseId)
        assertEquals(firstFact, state.draft!!.entries.single())
        assertNull(state.draft!!.selectedBlock!!.targetFor(1, unknown.id))
        state = state.log(GymValue(25, 10000))
        assertEquals(1, state.draft!!.roundBoundary)
        state = state.act(GymAction.ContinueRound(blockId, 1))
        state = state.act(GymAction.QuickAdd(GymCatalog.get("leg_curl"), blockId))
        val draft = state.draft!!
        assertEquals(2, draft.selectedBlock!!.firstRound("leg_curl"))
        assertNull(draft.selectedBlock!!.targetFor(2, "leg_curl"))
        assertEquals(unknown.id, draft.slot!!.exerciseId)
        state = state.copy(draft = readDraft(JSONObject(draft.json().toString())))
        assertEquals(draft, state.draft)
        state = state.log(GymValue(20)).log(GymValue(25, 10000)).log(GymValue(25, 15000))
        val total = state.draft!!.entries
        assertEquals(2, state.draft!!.roundBoundary)
        state = state.act(GymAction.FinishBlock(blockId))
        assertEquals(total, state.draft!!.entries)
        state = state.act(GymAction.Finish)
        assertNull(state.draft)
        assertEquals(total, state.history.single().entries)
        assertEquals(state.history.single(), readSession(JSONObject(state.history.single().json().toString())))
    }

    @Test fun noDefaultsInNewFreeGroupIncludingSkippedUnknownAndRegroupedSingles() {
        val unknown = CustomGymExercise.create("Моё движение", GymMuscle.UNKNOWN, GymMeasure.REPS, "custom")
        var state = GymState().act(GymAction.Start).act(GymAction.QuickAdd(unknown))
        val blockId = state.draft!!.selectedBlockId!!
        state = state.act(GymAction.QuickAdd(GymCatalog.get("squat"), blockId))
        assertNull(state.draft!!.selectedBlock!!.targetFor(1, "squat"))
        state = state.act(GymAction.SkipSlot(state.draft!!.slot!!)).log(GymValue(25, 10000))
        state = state.act(GymAction.ContinueRound(blockId, 1))
        assertNull(state.draft!!.selectedBlock!!.targetFor(2, unknown.id))
        val initial = GymState().act(GymAction.Start).act(GymAction.AddSingles(listOf("squat", "crunch"), 1, true))
        val refs = initial.draft!!.blocks.occurrences().toSet()
        val merged = initial.act(GymAction.Regroup(refs, GymGroup.SUPERSET))
        assertTrue(merged.draft!!.selectedBlock!!.targets.isEmpty())
        assertNull(merged.draft!!.selectedBlock!!.targetFor(1, "squat"))
    }

    @Test fun newExerciseAppearsAfterCurrentBlockAndTimerDoesNotJumpToLegacySelection() {
        var state = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.SUPERSET, listOf("squat", "crunch"), 1, true))
        val first = state.draft!!.selectedBlock!!
        state = state.act(GymAction.QuickAdd(GymCatalog.get("leg_curl")))
        val last = state.draft!!.selectedBlock!!
        state = state.act(GymAction.SelectBlock(first.id))
        state = state.copy(draft = state.draft!!.copy(selectedSlot = GymSlot(first.id, 1, "crunch")))
        val slot = state.draft!!.slot!!
        state = state.act(GymAction.StartSet(slot))
        assertEquals(slot, state.draft!!.slot)
        assertEquals(state, state.act(GymAction.AddSingles(listOf("biceps_curl"), 1, true)))
        state = state.act(GymAction.CancelSet(slot))
        assertEquals(slot, state.draft!!.slot)
        state = state.act(GymAction.QuickAdd(GymCatalog.get("biceps_curl")))
        assertEquals(listOf(first.id, state.draft!!.selectedBlockId, last.id), state.draft!!.blocks.map { it.id })
    }
}
