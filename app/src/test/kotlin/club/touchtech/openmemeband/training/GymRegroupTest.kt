package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GymRegroupTest {
    private var serial = 0
    private fun GymState.act(action: GymAction, t: Long = 100) = applyAction(action, t * 1000) { "new-${serial++}" }
    private fun block(id: String, exercise: String, rounds: Int = 2) = GymBlock(id, GymGroup.SINGLE, listOf(exercise), rounds,
        mapOf(exercise to GymValue.default(GymCatalog.get(exercise))))

    @Test fun mergeAndSplitPreserveOrderTargetsAndKinds() {
        val a = block("a", "squat").copy(roundTargets = listOf(mapOf("squat" to GymValue(10, 10000)), mapOf("squat" to GymValue(8, 20000))),
            roundKinds = listOf(mapOf("squat" to GymSetKind.WARMUP), mapOf("squat" to GymSetKind.WORKING)))
        val b = block("b", "crunch")
        val c = block("c", "leg_curl")
        val items = listOf(a, b, c)
        val selected = items.occurrences().toSet()
        val grouped = regroupBlocks(items, selected, GymGroup.TRISET) { "new-${serial++}" }
        val triple = grouped.single()
        assertEquals(listOf("squat", "crunch", "leg_curl"), triple.exerciseIds)
        assertEquals(GymValue(8, 20000), triple.targetFor(2, "squat"))
        assertEquals(GymSetKind.WARMUP, triple.kindFor(1, "squat"))
        val split = regroupBlocks(grouped, setOf(GymOccurrence(triple.id, "crunch")), null) { "new-${serial++}" }
        assertEquals(GymGroup.SUPERSET, split.first().group)
        assertEquals(listOf("squat", "leg_curl"), split.first().exerciseIds)
        assertEquals(GymGroup.SINGLE, split.last().group)
        assertEquals(GymValue(8, 20000), split.first().targetFor(2, "squat"))
    }

    @Test fun duplicatesAndUnequalRoundsRejected() {
        val same = listOf(block("a", "squat"), block("b", "squat"))
        assertFalse(canRegroup(same, same.occurrences().toSet(), GymGroup.SUPERSET))
        val uneven = listOf(block("a", "squat"), block("b", "crunch", 3))
        val group = regroupBlocks(uneven, uneven.occurrences().toSet(), GymGroup.SUPERSET) { "combined" }.single()
        assertEquals(2, group.finalRound("squat"))
        assertEquals(3, group.finalRound("crunch"))
    }

    @Test fun circuitAllowsMoreThanSixAndReportsExactRejectedReason() {
        val moves = GymCatalog.exercises.take(12)
        val items = moves.mapIndexed { i, ex -> block("b$i", ex.id) }
        val grouped = regroupBlocks(items, items.occurrences().toSet(), GymGroup.CIRCUIT) { "c" }
        assertEquals(12, grouped.single().exerciseIds.size)
        assertEquals(moves.map { it.id }, grouped.single().exerciseIds)
        val duplicates = listOf(block("a", "squat"), block("b", "squat"))
        assertEquals(RegroupIssue.DUPLICATE, regroupIssue(duplicates, duplicates.occurrences().toSet(), GymGroup.CIRCUIT))
        val uneven = listOf(block("a", "squat"), block("b", "crunch", 3))
        assertEquals(null, regroupIssue(uneven, uneven.occurrences().toSet(), GymGroup.CIRCUIT))
    }

    @Test fun reorderingPreservesFactsAndContinuesInTheNewOrder() {
        var state = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, listOf("squat", "crunch", "leg_curl"), 1, freeFlow = true))
        val block = state.draft!!.blocks.single()
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 101)
        val facts = state.draft!!.entries
        val order = listOf("leg_curl", "squat", "crunch")
        assertEquals(state, state.act(GymAction.ReorderExercises(block.id, listOf("squat", "squat", "leg_curl")), 102))
        state = state.act(GymAction.ReorderExercises(block.id, order), 103)
        assertEquals(facts, state.draft!!.entries)
        assertEquals(order, state.draft!!.blocks.single().exerciseIds)
        assertEquals("leg_curl", state.draft!!.slot!!.exerciseId)
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 104)
        assertEquals("crunch", state.draft!!.slot!!.exerciseId)
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10)), 105)
        assertEquals(1, state.draft!!.roundBoundary)
        state = state.act(GymAction.ReorderExercises(block.id, listOf("crunch", "leg_curl", "squat")), 106)
        assertEquals(1, state.draft!!.roundBoundary)
        state = state.act(GymAction.ContinueRound(block.id, 1), 107)
        assertEquals("crunch", state.draft!!.slot!!.exerciseId)
        state = state.act(GymAction.StartSet(state.draft!!.slot!!), 108)
        assertEquals(state, state.act(GymAction.ReorderExercises(block.id, order), 109))
    }

    @Test fun liveGroupingNeverChangesRecordedFactsAndTypedRoundAdds() {
        var s = GymState().act(GymAction.Start).act(GymAction.AddSingles(listOf("squat", "crunch", "leg_curl"), 1))
        val first = s.draft!!.slot!!
        s = s.act(GymAction.Record(first, GymValue(9, 10000)), 101)
        val original = s.draft!!.entries.single()
        assertEquals(s, s.act(GymAction.Regroup(s.draft!!.blocks.occurrences().toSet(), GymGroup.TRISET), 103))
        val pending = s.draft!!.blocks.drop(1).occurrences().toSet()
        s = s.act(GymAction.Regroup(pending, GymGroup.SUPERSET), 103)
        assertEquals(original, s.draft!!.entries.single())
        val pair = s.draft!!.blocks.last()
        s = s.act(GymAction.AddRound(pair.id, "crunch", GymSetKind.FAILURE), 104)
        assertEquals(GymSetKind.FAILURE, s.draft!!.blocks.last().kindFor(2, "crunch"))
        assertEquals(GymSetKind.WORKING, s.draft!!.blocks.last().kindFor(2, "leg_curl"))
        assertEquals(s, s.act(GymAction.RemoveOccurrence(GymOccurrence(first.blockId, first.exerciseId)), 105))
        s = s.act(GymAction.RemoveOccurrence(GymOccurrence(pair.id, "leg_curl")), 105)
        assertEquals(GymGroup.SINGLE, s.draft!!.blocks.last().group)
        assertEquals(original, s.draft!!.entries.single())
        assertTrue(s.draft!!.blocks.last().exerciseIds.single() == "crunch")
    }
}
