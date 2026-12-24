package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingContextActionsTest {
    @Test fun activeFormKeepsStandaloneActionNearCurrentMemberInLongWorkout() {
        val history = (1..25).map { GymBlock("history-$it", GymGroup.SINGLE, listOf("squat"), 1) }
        val group = GymBlock("group", GymGroup.CIRCUIT, listOf("squat", "crunch", "leg_curl", "biceps_curl"), 2)
        val future = (1..20).map { GymBlock("future-$it", GymGroup.SINGLE, listOf("crunch"), 1) }
        val active = GymSlot(group.id, 1, "leg_curl")
        val facts = history.map { GymEntry("entry-${it.id}", GymSlot(it.id, 1, "squat"), GymValue(10, 5_000), 2000) }
        val draft = GymDraft("draft", 1000, history + group + future, group.id, facts, selectedSlot = active)
        assertEquals(WorkoutAddPlacement.ACTIVE_FORM, draft.workoutAddPlacement(active.ref(), true))
        assertEquals(WorkoutAddPlacement.HIDDEN, draft.workoutAddPlacement(ExerciseRef(group.id, "squat"), true))
        assertEquals(WorkoutAddPlacement.HIDDEN, draft.workoutAddPlacement(ExerciseRef(history.first().id, "squat"), true))
        assertEquals(WorkoutAddPlacement.HIDDEN, draft.workoutAddPlacement(active.ref(), false))
        assertTrue(draft.canAddMemberTo(group.id))
        assertFalse(draft.canAddMemberTo(history.first().id))
        assertEquals(WorkoutAddPlacement.ROUND_DECISION, draft.copy(roundBoundary = 1).workoutAddPlacement(active.ref(), true))
        assertEquals(WorkoutAddPlacement.AFTER_SUMMARY, draft.copy(selectedBlockId = null, selectedSlot = null).workoutAddPlacement(null, false))
        assertEquals(WorkoutAddPlacement.HIDDEN, draft.copy(strengthStartedAt = 3000).workoutAddPlacement(active.ref(), true))
        assertFalse(draft.copy(strengthStartedAt = 3000).canAddMemberTo(group.id))
    }

    @Test fun noInapplicableActionsDuringPauseOrCardio() {
        val empty = GymDraft("draft", 1000)
        assertTrue(gymCanAdd(empty))
        assertFalse(gymCanFinish(empty))
        val paused = empty.copy(pausedAt = 2000)
        assertFalse(gymCanAdd(paused))
        val logged = empty.copy(entries = listOf(GymEntry("set", GymSlot("block", 1, "squat"), GymValue(10, 10_000), 2000)))
        assertTrue(gymCanFinish(logged))
        val cardio = logged.copy(cardioStartedAt = 3000)
        assertFalse(gymCanAdd(cardio))
        assertFalse(gymCanFinish(cardio))
    }
}
