package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymSkulptUxTest {
    private var serial = 0
    private fun GymState.act(action: GymAction, seconds: Long = 100L) = applyAction(action, seconds * 1000) { "new-${serial++}" }

    @Test fun selectMultipleIndependentExercisesAndUndoOnlyLastEntry() {
        var state = GymState().act(GymAction.Start).act(GymAction.AddSingles(listOf("squat", "crunch", "leg_curl")))
        assertEquals(3, state.draft!!.blocks.size)
        assertTrue(state.draft!!.blocks.all { it.group == GymGroup.SINGLE })
        assertEquals("squat", state.draft!!.slot!!.exerciseId)
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 10000), GymSetKind.WARMUP), 101)
        val first = state.draft!!.entries.first()
        state = state.act(GymAction.ContinueRound(first.slot.blockId, 1), 102)
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(8, 20000), GymSetKind.FAILURE), 103)
        val last = state.draft!!.entries.last()
        assertEquals(state, state.act(GymAction.UndoLast(first.id)))
        state = state.act(GymAction.UndoLast(last.id))
        assertEquals(listOf(first), state.draft!!.entries)
        assertEquals(2, state.draft!!.slot!!.round)
    }

    @Test fun repetitionBasesTargetsOnActualSetsIncludingIncompleteCircuitAndTypes() {
        val block = GymBlock("c", GymGroup.SUPERSET, listOf("squat", "leg_curl"))
        val entries = listOf(
            GymEntry("1", GymSlot(block.id, 1, "squat"), GymValue(15, 10000), 100, GymSetKind.WARMUP),
            GymEntry("2", GymSlot(block.id, 1, "leg_curl"), GymValue(10, 20000), 200),
            GymEntry("3", GymSlot(block.id, 2, "squat"), GymValue(9, 15000), 300, GymSetKind.DROP),
        )
        val session = GymSession("old", 0, 1000, 1, listOf(block), entries)
        val state = GymState(history = listOf(session)).act(GymAction.RepeatSession(session.id))
        val fresh = state.draft!!
        assertEquals(emptyList<GymEntry>(), fresh.entries)
        assertEquals(GymGroup.SUPERSET, fresh.blocks[0].group)
        assertEquals(GymValue(15, 10000), fresh.blocks[0].targetFor(1, "squat"))
        assertEquals(GymSetKind.WARMUP, fresh.blocks[0].kindFor(1, "squat"))
        assertEquals(GymGroup.SINGLE, fresh.blocks[1].group)
        assertEquals(GymValue(9, 15000), fresh.blocks[1].targetFor(1, "squat"))
        assertEquals(GymSetKind.DROP, fresh.blocks[1].kindFor(1, "squat"))
        assertNull(fresh.appointmentId)
        assertEquals(listOf(session), state.history)
        assertEquals(state, state.act(GymAction.RepeatSession(session.id)))
    }

    @Test fun progressionUsesOnlyWorkingActualsAndNoAssistedVolume() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("squat"))
        val entries = listOf(
            GymEntry("a", GymSlot(block.id, 1, "squat"), GymValue(10, 10000), 100, GymSetKind.WARMUP),
            GymEntry("b", GymSlot(block.id, 2, "squat"), GymValue(8, 20000), 200),
            GymEntry("c", GymSlot(block.id, 3, "squat"), GymValue(20, 25000), 300),
            GymEntry("d", GymSlot("assist", 1, "assisted_squat"), GymValue(5, 40000), 400),
        )
        val session = GymSession("first", 0, 1000, 1, listOf(block), entries)
        val exercise = GymCatalog.get("squat")
        assertEquals(25.0, exerciseMetric(exercise, listOf(session), GymMetric.MAX_LOAD).single().value, 1e-6)
        assertEquals(660.0, exerciseMetric(exercise, listOf(session), GymMetric.VOLUME).single().value, 1e-6)
        assertEquals(20 * (1.0 + 8.0 / 30), exerciseMetric(exercise, listOf(session), GymMetric.ESTIMATED_ONE_RM).single().value, 1e-6)
        assertFalse(GymMetric.VOLUME in metricsFor(GymCatalog.get("assisted_squat")))
        assertEquals(660.0, gymTotals(entries).externalKg, 1e-6)
        assertEquals(33L, gymTotals(entries).reps)
        assertEquals(3, gymTotals(entries).sets)
    }

    @Test fun cardioAndTimedStrengthAreSeparateFromWorkingSetCount() {
        val entries = listOf(
            GymEntry("walk", GymSlot("a", 1, "treadmill"), GymValue(seconds = 600), 100, GymSetKind.WARMUP),
            GymEntry("plank", GymSlot("b", 1, "plank"), GymValue(seconds = 45), 200),
            GymEntry("squat", GymSlot("c", 1, "squat"), GymValue(10, 5000), 300))
        val totals = gymTotals(entries)
        assertEquals(2, totals.sets)
        assertEquals(3, totals.exercises)
        assertEquals(600L, totals.cardioSeconds)
        assertEquals(45L, totals.otherTimedSeconds)
        assertEquals(50.0, totals.externalKg, 1e-6)
    }

    @Test fun plannedRoundExtensionRepeatsLastTargetAndCorrectionKeepsType() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("squat"), 2, mapOf("squat" to GymValue(15, 5000)),
            listOf(mapOf("squat" to GymValue(15, 5000)), mapOf("squat" to GymValue(8, 15000))),
            listOf(mapOf("squat" to GymSetKind.WARMUP), mapOf("squat" to GymSetKind.WORKING)))
        val program = GymProgram("program", "Тест", listOf(block))
        var state = GymState(programs = listOf(program)).act(GymAction.StartProgram(program.id))
        val blockId = state.draft!!.blocks.single().id
        state = state.act(GymAction.AddRound(blockId))
        assertEquals(3, state.draft!!.blocks.single().plannedRounds)
        assertEquals(GymValue(8, 15000), state.draft!!.blocks.single().targetFor(3, "squat"))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(12, 5000), GymSetKind.WARMUP))
        val entry = state.draft!!.entries.single()
        state = state.act(GymAction.Correct(entry.id, GymValue(10, 5000)))
        assertEquals(GymSetKind.WARMUP, state.draft!!.entries.single().kind)
    }

    @Test fun plannedWorkoutRequiresExplicitRoundExtensionBeforeRecordingExtraSet() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("crunch"), 1, mapOf("crunch" to GymValue(10)))
        val plan = GymProgram("program", "Тест", listOf(block))
        var state = GymState(programs = listOf(plan)).act(GymAction.StartProgram(plan.id))
        val id = state.draft!!.blocks.single().id
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10)))
        state = state.act(GymAction.SelectBlock(id))
        assertNull(state.draft!!.slot)
        val extra = GymSlot(id, 2, "crunch")
        assertEquals(state, state.act(GymAction.Record(extra, GymValue(8))))
        state = state.act(GymAction.AddRound(id)).act(GymAction.Record(extra, GymValue(8)))
        assertEquals(2, state.draft!!.entries.size)
    }
}
