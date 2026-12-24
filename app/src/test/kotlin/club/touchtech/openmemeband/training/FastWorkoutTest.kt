package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastWorkoutTest {
    private var serial = 0
    private fun GymState.act(action: GymAction, t: Long = 100) = applyAction(action, t * 1000) { "n-${serial++}" }
    private val ids = listOf("squat", "crunch", "leg_curl", "biceps_curl")
    private fun GymState.log(t: Long = 100): GymState {
        val slot = draft!!.slot!!
        return act(GymAction.Record(slot, previous(slot.exerciseId)), t)
    }

    @Test fun unequalCircuitAndExplicitOutOfOrderNeverRewritesFacts() {
        var s = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, ids, 2)).act(GymAction.SetRest(0))
        val b = s.draft!!.blocks.single().id
        s = s.act(GymAction.ResizeExercise(b, "crunch", 1))
        val order = mutableListOf<String>()
        repeat(7) { order += s.draft!!.slot!!.exerciseId; s = s.log(100L + it) }
        assertEquals(ids + listOf("squat", "leg_curl", "biceps_curl"), order)
        assertEquals(7, s.draft!!.entries.size)
        assertTrue(s.draft!!.completed(s.draft!!.blocks.single()))
        assertEquals(null, s.draft!!.slot)
    }

    @Test fun quickAddToPreviouslyRecordedGroupAndSkipRemainDistinctFromActuals() {
        var s = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, ids.take(2), 3)).act(GymAction.SetRest(0))
        val b = s.draft!!.blocks.single().id
        s = s.log().log()
        val facts = s.draft!!.entries
        val unknown = CustomGymExercise.create("Моё новое упражнение", GymMuscle.UNKNOWN, GymMeasure.REPS, "new-ex")
        s = s.act(GymAction.QuickAdd(unknown, b))
        val block = s.draft!!.blocks.single()
        assertEquals(2, block.firstRound(unknown.id))
        assertEquals(facts, s.draft!!.entries)
        val choice = GymSlot(b, 2, unknown.id)
        s = s.act(GymAction.SelectSlot(choice)).log()
        assertEquals(choice, s.draft!!.entries.last().slot)
        assertEquals("squat", s.draft!!.slot!!.exerciseId)
        val skip = s.draft!!.slot!!
        s = s.act(GymAction.SkipSlot(skip))
        assertTrue(skip in s.draft!!.skippedSlots)
        assertFalse(s.draft!!.entries.any { it.slot == skip })
        assertEquals(facts, s.draft!!.entries.take(2))
    }

    @Test fun freeEntryCanBeAddedWithoutInventingAnInitialSetAndCatalogUsesFreeRounds() {
        val exercise = CustomGymExercise.create("Новое движение", GymMuscle.UNKNOWN, GymMeasure.REPS, "blank")
        var state = GymState().act(GymAction.Start).act(GymAction.QuickAdd(exercise))
        val block = state.draft!!.selectedBlock!!
        assertTrue(block.freeFlow)
        assertEquals(null, block.targetFor(1, exercise.id))
        assertTrue(state.draft!!.entries.isEmpty())
        assertEquals(exercise.id, state.draft!!.slot!!.exerciseId)
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(17)), 101)
        assertEquals(GymValue(17), state.draft!!.entries.single().value)
        val catalog = GymState().act(GymAction.Start).act(GymAction.AddSingles(listOf("squat", "crunch"), 1, freeFlow = true))
        assertTrue(catalog.draft!!.blocks.all { it.freeFlow })
        assertTrue(catalog.draft!!.blocks.all { it.targets.isEmpty() })
        val recorded = catalog.act(GymAction.Record(catalog.draft!!.slot!!, GymValue(12, 10000)), 101)
        assertEquals(1, recorded.draft!!.roundBoundary)
        assertEquals(null, recorded.draft!!.slot)
    }

    @Test fun cardioTimerCanStartWithoutAPlannedDuration() {
        var state = GymState().act(GymAction.Start).act(GymAction.QuickAdd(GymCatalog.get("treadmill")))
        val slot = state.draft!!.slot!!
        assertEquals(null, state.draft!!.selectedBlock!!.targetFor(1, slot.exerciseId))
        state = state.act(GymAction.StartSet(slot, null, GymSetKind.WORKING), 101)
        assertTrue(state.draft!!.isPerforming)
        assertEquals(20, state.draft!!.cardioSeconds(121000))
        state = state.act(GymAction.Record(slot, GymValue(seconds = 20)), 121)
        assertEquals(20, state.draft!!.entries.single().value.seconds)
        assertEquals(1, state.draft!!.roundBoundary)
    }

    @Test fun freeWorkoutWaitsForExplicitRoundAndOnlyRecordedEntriesBecomeHistory() {
        val first = GymCatalog.get("squat")
        var s = GymState().act(GymAction.Start).act(GymAction.QuickAdd(first, initial = GymValue(10, 10000))).act(GymAction.SetRest(0))
        assertEquals(first.id, s.draft!!.slot!!.exerciseId)
        s = s.log()
        assertEquals(null, s.draft!!.slot)
        val blockId = s.draft!!.blocks.single().id
        assertEquals(1, s.draft!!.roundBoundary)
        assertEquals(1, s.draft!!.blocks.single().plannedRounds)
        s = s.act(GymAction.ContinueRound(blockId, 1))
        assertEquals(GymSlot(blockId, 2, first.id), s.draft!!.slot)
        assertEquals(s, s.act(GymAction.ContinueRound(blockId, 1)))
        s = s.act(GymAction.Finish)
        assertEquals(1, s.history.single().entries.size)
        assertEquals(null, s.history.single().blocks.single().plannedRounds)
        val group = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, ids, 1, freeFlow = true)).act(GymAction.SetRest(0))
        var g = group
        repeat(4) { g = g.log(100L + it) }
        assertEquals(ids, g.draft!!.entries.map { it.slot.exerciseId })
        assertEquals(null, g.draft!!.slot)
        assertEquals(1, g.draft!!.roundBoundary)
        assertEquals(1, g.draft!!.blocks.single().plannedRounds)
        val bid = g.draft!!.blocks.single().id
        val stopped = g.act(GymAction.FinishBlock(bid))
        assertEquals(null, stopped.draft!!.slot)
        assertEquals(ids.size, stopped.draft!!.entries.size)
        g = g.act(GymAction.ContinueRound(bid, 1))
        assertEquals(ids[0], g.draft!!.slot!!.exerciseId)
        assertEquals(2, g.draft!!.slot!!.round)
    }

    @Test fun normalizePreservesOriginalNameAndPhysicalFacts() {
        val ex = CustomGymExercise.create("тяга блока верх", GymMuscle.UNKNOWN, GymMeasure.LOAD, "n")
        var s = GymState().act(GymAction.Start).act(GymAction.QuickAdd(ex, initial = GymValue(12, 15000))).act(GymAction.SetRest(0)).log().act(GymAction.Finish)
        val old = s.history.single().entries.single()
        s = s.act(GymAction.NormalizeExercise(ex.copy(muscle = GymMuscle.BACK, reviewed = true, originId = "lat_pulldown", canonicalName = "Тяга верхнего блока")))
        val actual = s.history.single().entries.single()
        assertEquals(old.id, actual.id); assertEquals(old.value, actual.value); assertEquals(old.slot, actual.slot)
        assertEquals(ex.customName, actual.exercise().customName)
        assertEquals("Тяга верхнего блока", actual.exercise().canonicalName)
        assertTrue(s.customExercises.single().reviewed)
    }

    @Test fun russianAliasesAndFuzzyMatch() {
        assertTrue(gymSearchScore("присяд", "squat", "Приседания со штангой") != null)
        assertTrue(gymSearchScore("тяга верхнего", "lat_pulldown", "Вертикальная тяга") != null)
        assertTrue(gymSearchScore("велотренажр", "bike", "Велотренажер") != null)
        assertEquals(null, gymSearchScore("абракадабра", "bike", "Велотренажер"))
    }

    @Test fun explicitLogDuringRestKeepsFactAndDoesNotDoubleLog() {
        var s = GymState().act(GymAction.Start).act(GymAction.QuickAdd(GymCatalog.get("squat")))
        s = s.log(100)
        assertTrue(s.draft!!.remainingRest(101000) > 0)
        s = s.act(GymAction.ContinueRound(s.draft!!.selectedBlockId!!, 1), 101)
        val slot = s.draft!!.slot!!
        val event = GymAction.Record(slot, GymValue(12, 10000), allowDuringRest = true)
        s = s.act(event, 101)
        assertEquals(2, s.draft!!.entries.size)
        assertEquals(s, s.act(event, 102))
    }

    @Test fun eachFreeRoundWaitsEvenIfUnequalFutureRoundsAlreadyExist() {
        var s = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, ids, 4, freeFlow = true)).act(GymAction.SetRest(0))
        val b = s.draft!!.blocks.single().id
        s = s.act(GymAction.ResizeExercise(b, ids.first(), 3))
        repeat(4) { s = s.log(100L + it) }
        assertEquals(1, s.draft!!.roundBoundary)
        assertEquals(null, s.draft!!.slot)
        assertEquals(4, s.draft!!.blocks.single().plannedRounds)
        assertEquals(s, s.act(GymAction.SelectSlot(GymSlot(b, 2, ids[1]))))
        s = s.act(GymAction.ContinueRound(b, 1))
        assertEquals(GymSlot(b, 2, ids[0]), s.draft!!.slot)
        repeat(4) { s = s.log(110L + it) }
        assertEquals(2, s.draft!!.roundBoundary)
        assertEquals(s, s.act(GymAction.ContinueRound(b, 1)))
        s = s.act(GymAction.ContinueRound(b, 2))
        repeat(4) { s = s.log(120L + it) }
        assertEquals(3, s.draft!!.roundBoundary)
        s = s.act(GymAction.ContinueRound(b, 3))
        assertEquals(GymSlot(b, 4, ids[1]), s.draft!!.slot)
        repeat(3) { s = s.log(130L + it) }
        assertEquals(4, s.draft!!.roundBoundary)
        assertEquals(null, s.draft!!.slot)
        assertEquals(15, s.draft!!.entries.size)
        s = s.act(GymAction.FinishBlock(b))
        assertEquals(15, s.draft!!.entries.size)
        assertEquals(null, s.draft!!.selectedBlockId)
    }

    @Test fun explicitRoundSupportsOneToFiveMembersAndEarlyStop() {
        val all = ids + "lat_pulldown"
        (1..5).forEach { count ->
            val ids = all.take(count)
            val group = if (count == 1) GymGroup.SINGLE else GymGroup.CIRCUIT
            var s = GymState().act(GymAction.Start).act(GymAction.AddBlock(group, ids, 1, freeFlow = true)).act(GymAction.SetRest(0))
            val block = s.draft!!.blocks.single().id
            s = s.log()
            val old = s.draft!!.entries
            val stopped = s.act(GymAction.FinishBlock(block))
            assertEquals(old, stopped.draft!!.entries)
            assertEquals(count - 1, stopped.draft!!.skippedSlots.size)
            assertEquals(null, stopped.draft!!.slot)
            repeat(count - 1) { s = s.log() }
            assertEquals(ids, s.draft!!.entries.map { it.slot.exerciseId })
            assertEquals(null, s.draft!!.slot)
            assertEquals(1, s.draft!!.blocks.single().plannedRounds)
            s = s.act(GymAction.ContinueRound(block, 1))
            assertEquals(GymSlot(block, 2, ids.first()), s.draft!!.slot)
            assertEquals(s, s.act(GymAction.ContinueRound(block, 1)))
        }
    }

    @Test fun previousActualNeverInventsDefaultsAndMatchesStandardMeasure() {
        val s = GymState()
        assertEquals(null, s.previousActual("treadmill"))
        assertEquals(null, s.previousActual("crunch"))
        assertEquals(GymMeasure.DURATION, s.exercise("treadmill").measure)
        assertEquals(GymMeasure.REPS, s.exercise("crunch").measure)
        assertEquals(GymMeasure.ASSISTANCE, s.exercise("assisted_squat").measure)
        assertEquals(GymMeasure.LOAD, s.exercise("squat").measure)
    }

    @Test fun confirmedStopDuringTimerNeverMakesUpAnActual() {
        var s = GymState().act(GymAction.Start).act(GymAction.QuickAdd(GymCatalog.get("treadmill"), initial = GymValue(seconds = 300)))
        val slot = s.draft!!.slot!!
        s = s.act(GymAction.StartSet(slot, GymValue(seconds = 300)), 101)
        assertTrue(s.draft!!.isPerforming)
        s = s.act(GymAction.FinishBlock(slot.blockId), 110)
        assertFalse(s.draft!!.isPerforming)
        assertEquals(emptyList<GymEntry>(), s.draft!!.entries)
        assertEquals(setOf(slot), s.draft!!.skippedSlots)
        assertEquals(null, s.draft!!.selectedBlockId)
    }

    @Test fun historyEditLeavesProgramAndOtherFactsUntouched() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("squat"), 1, mapOf("squat" to GymValue(10, 10000)))
        val p = GymProgram("plan", "Ноги", listOf(block))
        var s = GymState(programs = listOf(p)).act(GymAction.StartProgram(p.id)).log().act(GymAction.Finish)
        val original = s.history.single()
        val replacement = original.copy(entries = original.entries.map { it.copy(value = GymValue(8, 20000)) })
        s = s.act(GymAction.SaveSession(replacement))
        assertEquals(p, s.programs.single())
        assertEquals(p.id, s.history.single().programId)
        assertEquals(GymValue(8, 20000), s.history.single().entries.single().value)
        assertEquals(original.entries.single().id, s.history.single().entries.single().id)
    }
}
