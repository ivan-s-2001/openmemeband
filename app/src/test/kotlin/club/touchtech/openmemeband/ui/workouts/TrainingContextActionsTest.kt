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
    @Test fun standaloneActionIsExactlyOneFeedItemAfterActiveWholeEntityEvenInLongWorkout() {
        val history = (1..25).map { GymBlock("history-$it", GymGroup.SINGLE, listOf("squat"), 1) }
        val group = GymBlock("group", GymGroup.CIRCUIT, listOf("squat", "crunch", "leg_curl", "biceps_curl"), 2)
        val future = (1..20).map { GymBlock("future-$it", GymGroup.SINGLE, listOf("crunch"), 1) }
        val active = GymSlot(group.id, 1, "leg_curl")
        val facts = history.map { GymEntry("entry-${it.id}", GymSlot(it.id, 1, "squat"), GymValue(10, 5_000), 2000) }
        val draft = GymDraft("draft", 1000, history + group + future, group.id, facts, selectedSlot = active)
        val expected = history.map { WorkoutFeedItem.Block(it) } + listOf(WorkoutFeedItem.Block(group), WorkoutFeedItem.AddNext) + future.map { WorkoutFeedItem.Block(it) }
        assertEquals(expected, draft.workoutFeedItems())
        assertEquals(expected, draft.copy(roundBoundary = 1).workoutFeedItems())
        assertEquals(expected, draft.copy(selectedSlot = active.copy(exerciseId = "squat")).workoutFeedItems())
        assertEquals(1, draft.workoutFeedItems().count { it == WorkoutFeedItem.AddNext })
        assertTrue(draft.canAddMemberTo(group.id))
        assertFalse(draft.canAddMemberTo(history.first().id))
        assertEquals((history + group + future).map { WorkoutFeedItem.Block(it) } + WorkoutFeedItem.AddNext,
            draft.copy(selectedBlockId = null, selectedSlot = null).workoutFeedItems())
        assertEquals((history + group + future).map { WorkoutFeedItem.Block(it) }, draft.copy(strengthStartedAt = 3000).workoutFeedItems())
        assertFalse(draft.copy(strengthStartedAt = 3000).canAddMemberTo(group.id))
    }

    @Test fun emptyAndSingleEntityUseSameStandaloneActionWithoutDuplicates() {
        val empty = GymDraft("draft", 1000)
        assertEquals(listOf(WorkoutFeedItem.AddNext), empty.workoutFeedItems())
        assertTrue(empty.copy(pausedAt = 2000).workoutFeedItems().isEmpty())
        val block = GymBlock("single", GymGroup.SINGLE, listOf("squat"), 1)
        val active = empty.copy(blocks = listOf(block), selectedBlockId = block.id)
        val expected = listOf(WorkoutFeedItem.Block(block), WorkoutFeedItem.AddNext)
        assertEquals(expected, active.workoutFeedItems())
        assertEquals(expected, active.copy(selectedBlockId = null).workoutFeedItems())
        val repeated = block.copy(id = "repeat")
        assertEquals(listOf(WorkoutFeedItem.Block(block), WorkoutFeedItem.AddNext, WorkoutFeedItem.Block(repeated)),
            active.copy(blocks = listOf(block, repeated)).workoutFeedItems())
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
