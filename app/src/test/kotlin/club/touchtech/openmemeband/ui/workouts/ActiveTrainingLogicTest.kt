package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.applyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveTrainingLogicTest {
    private var serial = 0
    private fun GymState.act(action: GymAction, t: Long = 100) = applyAction(action, t * 1000) { "new-${serial++}" }

    @Test fun explicitStartPauseRecordAndNextExercise() {
        var s = GymState().act(GymAction.Start).act(GymAction.AddSingles(listOf("squat", "crunch"), 1))
        val first = s.draft!!.slot!!
        val refs = s.draft!!.exerciseRefs()
        assertEquals(ExerciseMainAction.LOG, exerciseMainAction(s.draft!!, refs[0], 100000))
        assertEquals(SetRowState.CURRENT, s.draft!!.rows(refs[0]).single().state)
        assertEquals(SetRowState.NEXT, s.draft!!.rows(refs[1]).single().state)
        s = s.act(GymAction.StartSet(first, GymValue(12, 10000), GymSetKind.WORKING), 101)
        assertTrue(s.draft!!.isPerforming)
        assertEquals(ExerciseMainAction.GO_CURRENT, exerciseMainAction(s.draft!!, refs[1], 102000))
        s = s.act(GymAction.TogglePause, 106)
        assertEquals(5, s.draft!!.workSeconds(120000))
        s = s.act(GymAction.TogglePause, 121)
        s = s.act(GymAction.Record(first, GymValue(11, 10000)), 126)
        assertEquals(10, s.draft!!.entries.single().workSeconds)
        assertFalse(s.draft!!.isPerforming)
        assertEquals(SetRowState.DONE, s.draft!!.rows(refs[0]).single().state)
        assertEquals(null, s.draft!!.slot)
        assertEquals(ExerciseMainAction.CONTINUE, exerciseMainAction(s.draft!!, refs[0], 126000))
        s = s.act(GymAction.FinishBlock(first.blockId), 127)
        assertEquals(SetRowState.CURRENT, s.draft!!.rows(refs[1]).single().state)
    }

    @Test fun expandedCardKeepsOriginalOrderAndOnlyOneExpanded() {
        val ids = listOf("squat", "crunch", "leg_curl", "biceps_curl")
        val block = GymBlock("b", GymGroup.CIRCUIT, ids, 1)
        assertEquals(listOf(false, false, true, false), expandedOrder(block, ids[2]).map { it.second })
        ids.forEach { id ->
            val rows = expandedOrder(block, id)
            assertEquals(ids, rows.map { it.first })
            assertEquals(listOf(id), rows.filter { it.second }.map { it.first })
        }
    }

    @Test fun browsingWaitingPartnerCannotReplaceTheFirstPendingForm() {
        var state = GymState().act(GymAction.Start)
            .act(GymAction.AddBlock(GymGroup.SUPERSET, listOf("squat", "crunch"), 1, freeFlow = true))
        val block = state.draft!!.selectedBlock!!
        val later = ExerciseRef(block.id, "crunch")
        assertEquals(ExerciseMainAction.GO_CURRENT, exerciseMainAction(state.draft!!, later, 100000))
        assertEquals("squat", state.draft!!.expandedGroupMember(block, "crunch", null))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)))
        assertEquals("crunch", state.draft!!.expandedGroupMember(block, "squat", null))
        assertEquals(ExerciseMainAction.GO_CURRENT, exerciseMainAction(state.draft!!, ExerciseRef(block.id, "squat"), 100000))
    }

    @Test fun finishedLimitShowsFinishInsteadOfDeadContinueAction() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("squat"), 30, freeFlow = true)
        val facts = (1..30).map { r -> club.touchtech.openmemeband.training.GymEntry("e$r", club.touchtech.openmemeband.training.GymSlot("b", r, "squat"), GymValue(10, 5000), r.toLong()) }
        val draft = club.touchtech.openmemeband.training.GymDraft("draft", 100, listOf(block), "b", facts, roundBoundary = 30)
        assertEquals(ExerciseMainAction.FINISH_BLOCK, exerciseMainAction(draft, ExerciseRef("b", "squat"), 100000))
    }

    @Test fun editPlanNeverModifiesActualAndAdditionalRoundIsExplicit() {
        var s = GymState().act(GymAction.Start).act(GymAction.AddSingles(listOf("squat"), 1))
        val slot = s.draft!!.slot!!
        s = s.act(GymAction.SetPendingTarget(slot, GymValue(20, 20000), GymSetKind.WARMUP))
        assertEquals(GymValue(20, 20000), s.draft!!.rows(slot.ref()).single().target)
        s = s.act(GymAction.Record(slot, GymValue(15, 15000)), 110)
        val actual = s.draft!!.entries.single()
        assertEquals(s, s.act(GymAction.SetPendingTarget(slot, GymValue(10, 10000), GymSetKind.WORKING)))
        s = s.act(GymAction.AddRound(slot.blockId))
        assertEquals(actual, s.draft!!.entries.single())
        assertEquals(2, s.draft!!.rows(slot.ref()).size)
    }

    @Test fun noUnavailableNavigationControlsAtEitherEnd() {
        val first = ExerciseRef("b", "squat")
        val second = ExerciseRef("b", "crunch")
        val third = ExerciseRef("c", "leg_curl")
        assertEquals(null to null, exercisePageNavigation(listOf(first), first))
        assertEquals(null to second, exercisePageNavigation(listOf(first, second, third), first))
        assertEquals(first to third, exercisePageNavigation(listOf(first, second, third), second))
        assertEquals(second to null, exercisePageNavigation(listOf(first, second, third), third))
    }

    @Test fun historyKeepsActualsAndNoSpeculativeFreeFlowSets() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("squat"), 6, freeFlow = true)
        val facts = (1..3).map { r -> club.touchtech.openmemeband.training.GymEntry("e$r", club.touchtech.openmemeband.training.GymSlot("b", r, "squat"), GymValue(10, 5000), r.toLong()) }
        val draft = club.touchtech.openmemeband.training.GymDraft("d", 100, listOf(block), "b", facts)
        val rows = draft.rows(ExerciseRef("b", "squat"))
        assertEquals(listOf(1, 2, 3), workoutHistoryRows(rows, true, false).map { it.slot.round })
        assertEquals(listOf(1, 2, 3), workoutHistoryRows(rows, true, true).map { it.slot.round })
        assertEquals(listOf(1, 2, 3, 5), workoutHistoryRows(rows, false, false).map { it.slot.round })
        assertTrue(workoutHistoryRows(rows, true, true).all { it.actual != null })
    }

    @Test fun deletedEarlierFactsDoNotAppearAsSkippedHistoryInFreeFlow() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("squat"), 3, freeFlow = true)
        val deleted = club.touchtech.openmemeband.training.GymSlot("b", 1, "squat")
        val kept = club.touchtech.openmemeband.training.GymEntry("kept", deleted.copy(round = 2), GymValue(10, 5000), 102)
        val draft = club.touchtech.openmemeband.training.GymDraft("d", 100, listOf(block), "b", listOf(kept), skippedSlots = setOf(deleted))
        val rows = draft.rows(ExerciseRef("b", "squat"))
        assertEquals(listOf(2), workoutHistoryRows(rows, true, true).map { it.slot.round })
        assertEquals(listOf(1, 2), workoutHistoryRows(rows, false, true).map { it.slot.round })
        assertEquals(3, draft.slot!!.round)
    }

    @Test fun freeSupersetParticipantIsRecordedNotFinishedUntilGroupCloses() {
        var state = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, listOf("squat", "leg_curl"), 1, freeFlow = true))
        val first = state.draft!!.slot!!
        fun status(id: String) = state.draft!!.memberStatus(state.draft!!.blocks.single(), id)
        assertEquals(WorkoutMemberStatus.CURRENT, status("squat"))
        assertEquals(WorkoutMemberStatus.WAITING, status("leg_curl"))
        state = state.act(GymAction.Record(first, GymValue(10, 5000)), 101)
        assertEquals(WorkoutMemberStatus.ROUND_RECORDED, status("squat"))
        assertEquals(WorkoutMemberStatus.CURRENT, status("leg_curl"))
        val second = state.draft!!.slot!!
        state = state.act(GymAction.Record(second, GymValue(10, 5000)), 102)
        assertEquals(1, state.draft!!.roundBoundary)
        assertEquals(WorkoutMemberStatus.ROUND_RECORDED, status("leg_curl"))
        state = state.act(GymAction.ContinueRound(first.blockId, 1), 103)
        assertEquals(2, state.draft!!.displayRound(state.draft!!.selectedBlock!!))
        assertEquals(WorkoutMemberStatus.CURRENT, status("squat"))
        assertEquals(WorkoutMemberStatus.WAITING, status("leg_curl"))
        state = state.act(GymAction.FinishBlock(first.blockId), 104)
        assertEquals(WorkoutMemberStatus.CLOSED, status("squat"))
        assertEquals(2, state.draft!!.entries.size)
    }

    @Test fun lastSupersetMemberCollapsesAtDecisionAndNewRoundOpensFirst() {
        var state = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, listOf("squat", "leg_curl", "biceps_curl"), 1, freeFlow = true))
        val blockId = state.draft!!.selectedBlock!!.id
        repeat(3) { index ->
            val current = state.draft!!.slot!!
            state = state.act(GymAction.Record(current, GymValue(10, 5000)), 101L + index)
        }
        val boundary = state.draft!!
        val block = boundary.selectedBlock!!
        val last = boundary.activeExerciseRef()!!
        assertEquals(1, boundary.roundBoundary)
        assertEquals("biceps_curl", last.exerciseId)
        assertEquals(ExerciseMainAction.CONTINUE, exerciseMainAction(boundary, last, 103000))
        assertEquals(block.exerciseIds.map { it to false }, expandedOrder(block, boundary.expandedGroupMember(block, last.exerciseId, null)))
        assertEquals(listOf("leg_curl"), expandedOrder(block, boundary.expandedGroupMember(block, last.exerciseId, "leg_curl")).filter { it.second }.map { it.first })
        assertEquals(3, boundary.entries.size)
        assertEquals(null, boundary.slot)
        state = state.act(GymAction.ContinueRound(blockId, 1), 104)
        val next = state.draft!!
        assertEquals(2, next.slot!!.round)
        assertEquals("squat", next.slot!!.exerciseId)
        assertEquals(listOf("squat"), expandedOrder(next.selectedBlock!!, next.expandedGroupMember(next.selectedBlock!!, "squat", null)).filter { it.second }.map { it.first })
        assertEquals(3, next.entries.size)
    }

    @Test fun finalPlannedGroupAndSkippedFinalMemberUseTheSameCollapsedDecision() {
        for (free in listOf(false, true)) {
            var state = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.SUPERSET, listOf("squat", "leg_curl"), 1, freeFlow = free))
            state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 101)
            state = state.act(GymAction.SkipSlot(state.draft!!.slot!!), 102)
            val draft = state.draft!!
            val block = draft.selectedBlock!!
            assertEquals(WorkoutBlockStatus.ROUND_BOUNDARY, draft.blockStatus(block))
            assertTrue(expandedOrder(block, draft.expandedGroupMember(block, "leg_curl", null)).none { it.second })
            assertEquals(1, draft.entries.size)
            assertEquals(1, draft.skippedSlots.size)
            assertEquals(ExerciseMainAction.CONTINUE, exerciseMainAction(draft, ExerciseRef(block.id, "leg_curl"), 102000))
        }
    }

    @Test fun memberAddedInLaterRoundNumbersItsOwnSetsFromOne() {
        val block = GymBlock("b", GymGroup.CIRCUIT, listOf("squat", "leg_curl"), 4, roundStarts = mapOf("leg_curl" to 3))
        assertEquals(1, block.memberSetNumber(club.touchtech.openmemeband.training.GymSlot("b", 3, "leg_curl")))
        assertEquals(2, block.memberSetNumber(club.touchtech.openmemeband.training.GymSlot("b", 4, "leg_curl")))
        assertEquals(3, block.memberSetNumber(club.touchtech.openmemeband.training.GymSlot("b", 3, "squat")))
    }

    @Test fun unequalPlanDoesNotMakeAnUnscheduledMemberCurrent() {
        val block = GymBlock("b", GymGroup.CIRCUIT, listOf("squat", "leg_curl"), 2, roundEnds = mapOf("squat" to 1))
        val a = club.touchtech.openmemeband.training.GymSlot("b", 1, "squat")
        val b = club.touchtech.openmemeband.training.GymSlot("b", 1, "leg_curl")
        val next = club.touchtech.openmemeband.training.GymSlot("b", 2, "leg_curl")
        val facts = listOf(a, b).mapIndexed { i, slot -> club.touchtech.openmemeband.training.GymEntry("e$i", slot, GymValue(10, 5000), i.toLong()) }
        val draft = club.touchtech.openmemeband.training.GymDraft("d", 100, listOf(block), "b", facts, selectedSlot = next)
        assertEquals(2, draft.displayRound(block))
        assertEquals(WorkoutMemberStatus.OUT_OF_ROUND, draft.memberStatus(block, "squat"))
        assertEquals(WorkoutMemberStatus.CURRENT, draft.memberStatus(block, "leg_curl"))
    }

    @Test fun unifiedFocusUsesThePersistedSlotAndClosesGroupsWithoutEndingWorkout() {
        var state = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, listOf("squat", "leg_curl"), 1, freeFlow = true))
        val firstBlock = state.draft!!.selectedBlock!!
        state = state.act(GymAction.AddSingles(listOf("crunch"), 1))
        val nextBlock = state.draft!!.selectedBlock!!
        state = state.act(GymAction.SelectBlock(firstBlock.id))
        assertEquals(ExerciseRef(firstBlock.id, "squat"), state.draft!!.activeExerciseRef())
        assertEquals(listOf(WorkoutBlockStatus.ACTIVE, WorkoutBlockStatus.UPCOMING), state.draft!!.blocks.map { state.draft!!.blockStatus(it) })
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 101)
        assertEquals(ExerciseRef(firstBlock.id, "leg_curl"), state.draft!!.activeExerciseRef())
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 102)
        assertEquals(WorkoutBlockStatus.ROUND_BOUNDARY, state.draft!!.blockStatus(firstBlock))
        assertEquals(ExerciseRef(firstBlock.id, "leg_curl"), state.draft!!.activeExerciseRef())
        assertEquals(null, state.draft!!.slot)
        state = state.act(GymAction.FinishBlock(firstBlock.id), 103)
        assertEquals(WorkoutBlockStatus.CLOSED, state.draft!!.blockStatus(firstBlock))
        assertEquals(ExerciseRef(nextBlock.id, "crunch"), state.draft!!.activeExerciseRef())
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(12)), 104)
        state = state.act(GymAction.FinishBlock(nextBlock.id), 105)
        assertEquals(null, state.draft!!.activeExerciseRef())
        assertEquals(listOf(WorkoutBlockStatus.CLOSED, WorkoutBlockStatus.CLOSED), state.draft!!.blocks.map { state.draft!!.blockStatus(it) })
        assertEquals(3, state.draft!!.entries.size)
        assertEquals(0, state.history.size)
        state = state.act(GymAction.Finish, 106)
        assertEquals(null, state.draft)
        assertEquals(3, state.history.single().entries.size)
    }

    @Test fun boundaryFocusDoesNotPretendSkippedLastParticipantWasRecorded() {
        var state = GymState().act(GymAction.Start).act(GymAction.AddBlock(GymGroup.CIRCUIT, listOf("squat", "leg_curl"), 1, freeFlow = true))
        val block = state.draft!!.selectedBlock!!
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 101)
        state = state.act(GymAction.SkipSlot(state.draft!!.slot!!), 102)
        assertEquals(ExerciseRef(block.id, "leg_curl"), state.draft!!.activeExerciseRef())
        assertEquals(WorkoutMemberStatus.ROUND_SKIPPED, state.draft!!.memberStatus(block, "leg_curl"))
        assertEquals(WorkoutBlockStatus.ROUND_BOUNDARY, state.draft!!.blockStatus(block))
        assertEquals(1, state.draft!!.entries.size)
        state = state.act(GymAction.ContinueRound(block.id, 1), 103)
        assertEquals(ExerciseRef(block.id, "squat"), state.draft!!.activeExerciseRef())
        assertEquals(2, state.draft!!.slot!!.round)
    }
}
