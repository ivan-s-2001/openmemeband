package club.touchtech.openmemeband.training

import club.touchtech.openmemeband.health.json
import club.touchtech.openmemeband.health.readDraft
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymRemoveWorkoutOccurrenceTest {
    private val first = GymBlock("first", GymGroup.SINGLE, listOf("squat"), 1)
    private val group = GymBlock("group", GymGroup.SUPERSET, listOf("crunch", "leg_curl"), 2, freeFlow = true)
    private val last = GymBlock("last", GymGroup.SINGLE, listOf("squat"), 2)
    private val firstFact = GymEntry("first-fact", GymSlot(first.id, 1, "squat"), GymValue(10, 5000), 1100)
    private val groupFact = GymEntry("group-fact", GymSlot(group.id, 1, "crunch"), GymValue(15), 1200)
    private val current = GymSlot(group.id, 1, "leg_curl")
    private val draft = GymDraft("draft", 1000, listOf(first, group, last), group.id, listOf(firstFact, groupFact), selectedSlot = current)
    private val state = GymState(draft = draft)
    private fun GymState.act(action: GymAction) = applyAction(action, 3000) { "new" }

    @Test fun removeUnrecordedPartnerEvenWhenAnotherMemberHasFacts() {
        val removed = state.act(GymAction.RemoveOccurrence(GymOccurrence(group.id, "leg_curl"), emptySet())).draft!!
        assertEquals(listOf("crunch"), removed.selectedBlock!!.exerciseIds)
        assertEquals(GymGroup.SINGLE, removed.selectedBlock!!.group)
        assertEquals(draft.entries, removed.entries)
        assertEquals(1, removed.roundBoundary) // explicit end of current free-flow round, not automatic repeat
        assertNull(removed.slot)
        assertEquals(removed, readDraft(JSONObject(removed.json().toString())))
    }

    @Test fun removingRecordedPartnerRequiresMatchingConfirmationAndKeepsCurrentSlot() {
        val occurrence = GymOccurrence(group.id, "crunch")
        val skip = GymSlot(group.id, 2, "crunch")
        val skippedOther = GymSlot(last.id, 1, "squat")
        val withSkips = state.copy(draft = draft.copy(skippedSlots = setOf(skip, skippedOther)))
        assertEquals(withSkips, withSkips.act(GymAction.RemoveOccurrence(occurrence)))
        assertEquals(withSkips, withSkips.act(GymAction.RemoveOccurrence(occurrence, emptySet())))
        assertEquals(withSkips, withSkips.act(GymAction.RemoveOccurrence(occurrence, setOf("stale"))))
        val next = withSkips.act(GymAction.RemoveOccurrence(occurrence, setOf(groupFact.id))).draft!!
        assertEquals(listOf(firstFact), next.entries)
        assertEquals(setOf(skippedOther), next.skippedSlots)
        assertEquals(current, next.slot)
        assertEquals(listOf("leg_curl"), next.selectedBlock!!.exerciseIds)
        assertEquals(next, readDraft(JSONObject(next.json().toString())))
    }

    @Test fun deletingCompletedOccurrenceDoesNotRefocusAnotherExerciseWithSameName() {
        val next = state.act(GymAction.RemoveOccurrence(GymOccurrence(first.id, "squat"), setOf(firstFact.id))).draft!!
        assertEquals(listOf(group, last), next.blocks)
        assertEquals(listOf(groupFact), next.entries)
        assertEquals(current, next.slot)
        assertEquals(group.id, next.selectedBlockId)
        assertEquals(listOf("squat"), next.blocks.last().exerciseIds)
    }

    @Test fun deletingSelectedWholeBlockChoosesNextUnfinishedAndCanDeleteLast() {
        val selected = draft.copy(selectedBlockId = first.id, selectedSlot = null)
        val next = GymState(draft = selected).act(GymAction.RemoveOccurrence(GymOccurrence(first.id, "squat"), setOf(firstFact.id))).draft!!
        assertEquals(group.id, next.selectedBlockId)
        assertEquals(current, next.slot)
        val solo = GymState(draft = GymDraft("empty-after-delete", 1000, listOf(last), last.id))
        val empty = solo.act(GymAction.RemoveOccurrence(GymOccurrence(last.id, "squat"), emptySet())).draft!!
        assertTrue(empty.blocks.isEmpty())
        assertNull(empty.selectedBlockId)
        assertNull(empty.slot)
    }

    @Test fun runningPausedOrStaleNewFactCannotBeDeleted() {
        val action = GymAction.RemoveOccurrence(GymOccurrence(group.id, "crunch"), setOf(groupFact.id))
        for (blocked in listOf(draft.copy(pausedAt = 1300), draft.copy(strengthStartedAt = 1300), draft.copy(cardioStartedAt = 1300))) {
            val value = GymState(draft = blocked)
            assertEquals(value, value.act(action))
        }
        val added = GymEntry("new-fact", GymSlot(group.id, 2, "crunch"), GymValue(20), 1400)
        val changed = GymState(draft = draft.copy(entries = draft.entries + added))
        assertEquals(changed, changed.act(action))
    }
}
