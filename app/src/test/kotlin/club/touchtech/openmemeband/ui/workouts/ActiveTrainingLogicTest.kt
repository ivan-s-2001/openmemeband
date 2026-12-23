package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymAction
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
        assertEquals(ExerciseMainAction.START, exerciseMainAction(s.draft!!, refs[0], 100000))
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
        assertEquals(SetRowState.CURRENT, s.draft!!.rows(refs[1]).single().state)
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
}
