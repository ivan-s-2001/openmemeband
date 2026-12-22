package club.touchtech.openmemeband.features

import org.junit.Assert.assertEquals
import org.junit.Test

class DailyGoalsDraftTest {
    private val draft = DailyGoalsDraft(listOf(GoalKind.STEPS, GoalKind.SLEEP, GoalKind.CALORIES))

    @Test
    fun fullSelectionNeverSilentlyReplacesARing() {
        assertEquals(draft, draft.toggle(GoalKind.WORKOUT))
        assertEquals(listOf(GoalKind.STEPS, GoalKind.CALORIES, GoalKind.WORKOUT),
            draft.toggle(GoalKind.SLEEP).toggle(GoalKind.WORKOUT).selected)
    }

    @Test
    fun cannotRemoveLastRing() {
        val one = DailyGoalsDraft(listOf(GoalKind.STEPS))
        assertEquals(one, one.toggle(GoalKind.STEPS))
    }

    @Test
    fun changeOrderWithoutChangingTargets() {
        assertEquals(listOf(GoalKind.STEPS, GoalKind.CALORIES, GoalKind.SLEEP),
            draft.moveEarlier(GoalKind.CALORIES).selected)
        assertEquals(draft, draft.moveEarlier(GoalKind.STEPS))
        assertEquals(draft, draft.moveEarlier(GoalKind.WORKOUT))
    }

    @Test
    fun hiddenGoalEditsAreRetainedAndUnrelatedValuesStayLatest() {
        val latest = mapOf(GoalKind.STEPS to 7345, GoalKind.SLEEP to 7, GoalKind.WORKOUT to 4)
        val edited = draft.edit(GoalKind.DISTANCE, 3).edit(GoalKind.SLEEP, 9).toggle(GoalKind.SLEEP)
        val merged = edited.targets(latest)
        assertEquals(mapOf(GoalKind.STEPS to 7345, GoalKind.SLEEP to 9, GoalKind.WORKOUT to 4, GoalKind.DISTANCE to 3), merged)
        assertEquals(7345, selectedGoalRings(edited.selected, merged).first().target)
    }

    @Test
    fun invalidTargetDoesNotOverwrite() {
        assertEquals(draft, draft.edit(GoalKind.SLEEP, 0).edit(GoalKind.STEPS, 51_000))
    }
}
