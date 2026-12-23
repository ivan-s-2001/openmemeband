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

    @Test fun openFreeWorkoutContinuesAndOnlyRecordedEntriesBecomeHistory() {
        val first = GymCatalog.get("squat")
        var s = GymState().act(GymAction.Start).act(GymAction.QuickAdd(first, initial = GymValue(10, 10000))).act(GymAction.SetRest(0))
        assertEquals(first.id, s.draft!!.slot!!.exerciseId)
        s = s.log()
        assertEquals(GymSlot(s.draft!!.blocks.single().id, 2, first.id), s.draft!!.slot)
        s = s.act(GymAction.Finish)
        assertEquals(1, s.history.single().entries.size)
        assertEquals(null, s.history.single().blocks.single().plannedRounds)
        val group = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, ids, 1, freeFlow = true)).act(GymAction.SetRest(0))
        var g = group
        repeat(4) { g = g.log(100L + it) }
        assertEquals(ids, g.draft!!.entries.map { it.slot.exerciseId })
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
        val slot = s.draft!!.slot!!
        val event = GymAction.Record(slot, GymValue(12, 10000), allowDuringRest = true)
        s = s.act(event, 101)
        assertEquals(2, s.draft!!.entries.size)
        assertEquals(s, s.act(event, 102))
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
