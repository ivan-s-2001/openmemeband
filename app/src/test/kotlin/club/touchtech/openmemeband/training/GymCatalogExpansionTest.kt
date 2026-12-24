package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymCatalogExpansionTest {
    @Test
    fun stableIdentityAndMeasurementAcrossCatalogue() {
        val all = GymCatalog.exercises
        assertTrue(all.size >= 280)
        assertEquals(all.size, all.map { it.id }.distinct().size)
        all.forEach { exercise ->
            assertEquals(exercise, GymCatalog.get(exercise.id))
            assertTrue(exercise.primaryMuscles.intersect(exercise.secondaryMuscles).isEmpty())
            assertTrue(GymValue.default(exercise).validFor(exercise))
            val value = GymValue.default(exercise)
            when (exercise.measure) {
                GymMeasure.LOAD, GymMeasure.ASSISTANCE -> assertTrue(value.grams != null && value.reps != null && value.seconds == null)
                GymMeasure.REPS -> assertTrue(value.grams == null && value.reps != null && value.seconds == null)
                GymMeasure.DURATION -> assertTrue(value.grams == null && value.reps == null && value.seconds != null)
            }
        }
        expandedGymExercises.forEach { exercise ->
            assertTrue(exercise.equipment.isNotEmpty())
            assertTrue(exercise.customName == null && exercise.source == GymSource.BUILTIN)
            assertNotNull(gymExpansionAliases[exercise.id])
            if (exercise.category == GymCategory.STRENGTH) assertTrue(exercise.primaryMuscles.isNotEmpty())
        }
        assertEquals(24, gymVariants.size)
        gymVariants.forEach { exercise ->
            assertNotNull(gymVariantAliases[exercise.id])
            assertTrue(exercise.primaryMuscles.isNotEmpty() && exercise.equipment.isNotEmpty())
        }
        assertEquals(GymMeasure.ASSISTANCE, GymCatalog.get("assisted_squat").measure)
        assertEquals(GymMeasure.LOAD, GymCatalog.get("russian_twist").measure)
        assertEquals(GymMeasure.REPS, GymCatalog.get("bodyweight_russian_twist").measure)
    }

    @Test
    fun exactBilingualNamesAndUserWorkoutEntryFlow() {
        val exercise = GymCatalog.get("arnold_press")
        assertTrue(gymSearchScore("жим арнольда", exercise.id, "Arnold Press")!! >= 95)
        assertTrue(gymSearchScore("Arnold Press", exercise.id, "Жим Арнольда")!! >= 95)
        assertTrue(gymSearchScore("арнолда", exercise.id, "Arnold Press") != null)
        assertTrue(gymSearchScore("становая тяга", "deadlift", "Deadlift") != null)
        val state = GymState().applyAction(GymAction.Start, 1000).applyAction(GymAction.QuickAdd(exercise), 2000)
        assertTrue(state.draft!!.blocks.any { exercise.id in it.exerciseIds })
        assertEquals(exercise, state.draft!!.blocks.single().exercise(exercise.id))
    }
}
