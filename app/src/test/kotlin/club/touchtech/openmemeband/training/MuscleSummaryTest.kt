package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MuscleSummaryTest {
    private fun entry(id: String, exercise: String) = GymEntry(id, GymSlot("block", 1, exercise), GymValue.default(GymCatalog.get(exercise)), 1L)

    @Test
    fun builtInMappingCoversStrengthOnly() {
        GymCatalog.exercises.forEach {
            if (it.measure == GymMeasure.DURATION) assertNull(exerciseMuscles(it.id))
            else assertTrue(exerciseMuscles(it.id)?.primary?.isNotEmpty() == true)
        }
        assertNull(exerciseMuscles("custom_bench"))
    }

    @Test
    fun actualSetAttributionDoesNotCountCardioOrDuplicateEntries() {
        val chest = entry("1", "chest_press")
        val summary = muscleSummary(listOf(chest, chest, entry("2", "treadmill"), entry("3", "triceps_pushdown")))
        assertEquals(2, summary.totalStrengthSets)
        assertEquals(0, summary.unknownSets)
        assertEquals(MuscleSetCount(TrainingMuscle.CHEST, 1, 0), summary.groups.first { it.muscle == TrainingMuscle.CHEST })
        assertEquals(MuscleSetCount(TrainingMuscle.TRICEPS, 1, 1), summary.groups.first { it.muscle == TrainingMuscle.TRICEPS })
    }
}
