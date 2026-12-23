package club.touchtech.openmemeband.reminders

import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymValue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingReviewTest {
    private val custom = GymExercise("custom:a", GymMuscle.UNKNOWN, GymMeasure.REPS, "Exercise")
    private val entry = GymEntry("set", GymSlot("block", 1, custom.id), GymValue.default(custom), 2000, exerciseDefinition = custom)
    private val completed = GymSession("session", 1000, 3000, 2, emptyList(), listOf(entry))

    @Test fun exactCompletedSessionAndCurrentCatalogueRequired() {
        fun due(session: GymSession = completed, definitions: Map<String, GymExercise> = mapOf(custom.id to custom)) =
            needsTrainingReview(session, definitions, 2000, 4000)
        assertTrue(due())
        assertFalse(due(completed.copy(entries = emptyList())))
        assertFalse(due(completed.copy(endMillis = 1999)))
        assertFalse(due(completed.copy(endMillis = 4000)))
        assertFalse(due(definitions = emptyMap()))
        assertFalse(due(definitions = mapOf(custom.id to custom.copy(reviewed = true))))
        assertFalse(due(definitions = mapOf(custom.id to custom.copy(muscle = GymMuscle.BACK))))
        assertFalse(due(definitions = mapOf(custom.id to custom.copy(archived = true))))
    }
}
