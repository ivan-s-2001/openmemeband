package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymValue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingContextActionsTest {
    @Test fun noInapplicableActionsDuringPauseOrCardio() {
        val empty = GymDraft("draft", 1000)
        assertTrue(gymCanAdd(empty))
        assertTrue(gymShowDefaultRest(empty, 0))
        assertFalse(gymCanFinish(empty))
        assertFalse(gymShowDefaultRest(empty, 30))
        val paused = empty.copy(pausedAt = 2000)
        assertFalse(gymCanAdd(paused))
        assertFalse(gymShowDefaultRest(paused, 0))
        val logged = empty.copy(entries = listOf(GymEntry("set", GymSlot("block", 1, "squat"), GymValue(10, 10_000), 2000)))
        assertTrue(gymCanFinish(logged))
        val cardio = logged.copy(cardioStartedAt = 3000)
        assertFalse(gymCanAdd(cardio))
        assertFalse(gymCanFinish(cardio))
        assertFalse(gymShowDefaultRest(cardio, 0))
    }
}
