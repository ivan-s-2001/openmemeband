package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class GymTrainingTest {
    private var serial = 0
    private fun GymState.act(action: GymAction, seconds: Long) = applyAction(action, seconds * 1000) { "id-${serial++}" }
    private fun start() = GymState().act(GymAction.Start, 100)
    private fun GymState.log(value: GymValue, seconds: Long) = act(GymAction.Record(draft!!.slot!!, value), seconds)

    @Test fun freeTrainingRecordsActualValuesAndCorrectsDuringRestWithoutResettingTimer() {
        var state = start().act(GymAction.AddBlock(GymGroup.SINGLE, listOf("leg_extension")), 101)
        val slot = state.draft!!.slot!!
        state = state.log(GymValue(reps = 25, grams = 10000), 120)
        assertEquals(90, state.draft!!.remainingRest(120000))
        state = state.act(GymAction.Correct(state.draft!!.entries.single().id, GymValue(reps = 20, grams = 12500)), 130)
        assertEquals(80, state.draft!!.remainingRest(130000))
        assertEquals(GymValue(reps = 20, grams = 12500), state.draft!!.entries.single().value)
        val repeated = state.act(GymAction.Record(slot, GymValue(reps = 20, grams = 12500)), 220)
        assertEquals(state, repeated) // old button cannot accidentally log the next set
        assertNull(state.draft!!.slot)
        state = state.act(GymAction.ContinueRound(slot.blockId, 1), 220)
        assertEquals(2, state.draft!!.slot!!.round)
        assertEquals("leg_extension", state.recent().first())
    }

    @Test fun supersetWaitsUntilTheRoundIsCompleteAndNeverAutoLogsNextExercise() {
        var state = start().act(GymAction.AddBlock(GymGroup.SUPERSET, listOf("leg_extension", "leg_curl")), 101)
        state = state.log(GymValue(25, 10000), 120)
        assertEquals("leg_curl", state.draft!!.slot!!.exerciseId)
        assertEquals(1, state.draft!!.slot!!.round)
        assertEquals(0, state.draft!!.remainingRest(120000))
        assertEquals(1, state.draft!!.entries.size)
        state = state.log(GymValue(22, 10000), 140)
        assertEquals(90, state.draft!!.remainingRest(140000))
        assertNull(state.draft!!.slot)
        state = state.act(GymAction.ContinueRound(state.draft!!.selectedBlockId!!, 1), 140)
        assertEquals("leg_extension", state.draft!!.slot!!.exerciseId)
        assertEquals(2, state.draft!!.slot!!.round)
        assertEquals(state, state.log(GymValue(25, 10000), 141))
        state = state.act(GymAction.SkipRest, 142).log(GymValue(25, 10000), 143)
        assertEquals(3, state.draft!!.entries.size)
    }

    @Test fun trisetAndCircuitAdvanceInSelectedOrder() {
        for (group in listOf(GymGroup.TRISET, GymGroup.CIRCUIT)) {
            var state = start().act(GymAction.AddBlock(group, listOf("squat", "seated_row", "biceps_curl")), 101)
            state = state.log(GymValue(15, 20000), 110)
            assertEquals("seated_row", state.draft!!.slot!!.exerciseId)
            state = state.log(GymValue(15, 20000), 120)
            assertEquals("biceps_curl", state.draft!!.slot!!.exerciseId)
            state = state.log(GymValue(20, 5000), 130)
            assertNull(state.draft!!.slot)
            state = state.act(GymAction.ContinueRound(state.draft!!.selectedBlockId!!, 1), 130)
            assertEquals(2, state.draft!!.slot!!.round)
            assertEquals(90, state.draft!!.remainingRest(130000))
        }
    }

    @Test fun pausedRestTimerFreezesAndResumesWithoutLosingPosition() {
        var state = start().act(GymAction.AddBlock(GymGroup.SINGLE, listOf("crunch")), 101).log(GymValue(reps = 20), 110)
        state = state.act(GymAction.TogglePause, 120)
        assertEquals(80, state.draft!!.remainingRest(500000))
        assertEquals(20, state.draft!!.elapsedSeconds(500000))
        assertEquals(state, state.act(GymAction.ContinueRound(state.draft!!.selectedBlockId!!, 1), 500))
        state = state.act(GymAction.TogglePause, 500)
        assertEquals(80, state.draft!!.remainingRest(500000))
        state = state.act(GymAction.AdjustRest(-15), 501)
        assertEquals(64, state.draft!!.remainingRest(501000))
        assertEquals(21, state.draft!!.elapsedSeconds(501000))
    }

    @Test fun cardioIsExplicitlyStartedAndActualDurationCanBeChanged() {
        var state = start().act(GymAction.AddBlock(GymGroup.SINGLE, listOf("treadmill")), 101)
        state = state.act(GymAction.StartCardio(state.draft!!.slot!!), 110)
        state = state.act(GymAction.TogglePause, 170)
        assertEquals(60, state.draft!!.cardioSeconds(250000))
        state = state.act(GymAction.TogglePause, 250)
        assertEquals(120, state.draft!!.cardioSeconds(310000))
        assertEquals(state, state.act(GymAction.Finish, 310))
        state = state.log(GymValue(seconds = 125), 310)
        assertNull(state.draft!!.cardioStartedAt)
        assertEquals(0, state.draft!!.remainingRest(310000))
        state = state.act(GymAction.Finish, 320)
        assertNull(state.draft)
        assertEquals(125, state.history.single().entries.single().value.seconds)
        assertEquals(140, state.history.single().durationSeconds)
        assertEquals(state, state.act(GymAction.Finish, 321))
    }

    @Test fun historyPrefillsLastActualAndUsesFixedUnitsOnly() {
        var state = start().act(GymAction.AddBlock(GymGroup.SINGLE, listOf("assisted_squat")), 101)
        state = state.log(GymValue(reps = 20, grams = 30000), 120).act(GymAction.Finish, 130)
        assertEquals(GymValue(reps = 20, grams = 30000), state.previous("assisted_squat"))
        assertEquals(listOf("assisted_squat"), state.recent())
        assertFalse(GymValue(reps = 0, grams = 30000).validFor(GymCatalog.get("assisted_squat")))
        assertFalse(GymValue(seconds = 30).validFor(GymCatalog.get("assisted_squat")))
        assertFalse(GymValue(reps = 10, grams = 1000).validFor(GymCatalog.get("crunch")))
        assertFalse(GymValue(seconds = 0).validFor(GymCatalog.get("treadmill")))
    }

    @Test fun switchBlocksDoesNotDeleteEarlierRoundOrRestartAnExercise() {
        var state = start().act(GymAction.AddBlock(GymGroup.SUPERSET, listOf("squat", "leg_curl")), 101)
        val firstBlock = state.draft!!.selectedBlockId!!
        state = state.log(GymValue(25, 10000), 110).act(GymAction.AddBlock(GymGroup.SINGLE, listOf("crunch")), 111)
        state = state.log(GymValue(reps = 20), 112).act(GymAction.SkipRest, 113)
        state = state.act(GymAction.SelectBlock(firstBlock), 114)
        assertEquals("leg_curl", state.draft!!.slot!!.exerciseId)
        assertEquals(1, state.draft!!.slot!!.round)
        state = state.log(GymValue(25, 10000), 115)
        assertEquals(3, state.draft!!.entries.size)
        assertNull(state.draft!!.slot)
        state = state.act(GymAction.ContinueRound(firstBlock, 1), 116)
        assertEquals(2, state.draft!!.slot!!.round)
    }
}
