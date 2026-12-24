package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymDimensionTest {
    @Test fun allNonemptyValidCombinationsAndExclusiveMassTypes() {
        val fields = GymDimension.entries
        val possible = (1 until (1 shl fields.size)).map { mask -> fields.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.toSet() }
            .filterNot { GymDimension.WEIGHT in it && GymDimension.ASSISTANCE in it }.toSet()
        assertEquals(23, possible.size)
        assertEquals(possible, GymMeasure.entries.map { it.fields }.toSet())
        GymMeasure.entries.forEach { measure ->
            val exercise = CustomGymExercise.create("Test", GymMuscle.UNKNOWN, measure)
            val actual = GymValue.forMeasure(measure, 25, 10000, 50, 120)
            assertTrue(measure.name, actual.validFor(exercise))
            assertTrue(GymValue.default(exercise).validFor(exercise))
            assertFalse(GymValue().validFor(exercise))
            if (measure.hasDistance) assertFalse(actual.copy(distanceMeters = 0).validFor(exercise))
        }
        assertEquals(GymMeasure.ASSISTANCE, GymMeasure.toggle(GymMeasure.LOAD, GymDimension.ASSISTANCE))
        assertEquals(GymMeasure.TIME_DISTANCE, GymMeasure.toggle(GymMeasure.DURATION, GymDimension.DISTANCE))
        assertNull(GymMeasure.toggle(GymMeasure.REPS, GymDimension.REPS))
    }

    @Test fun combinedValuesAndMetricsAreNotDiscarded() {
        val source = GymCatalog.get("treadmill")
        val variant = GymState().measurementVariant(source, GymMeasure.TIME_DISTANCE, "Беговая дорожка")
        val actual = GymValue(seconds = 600, distanceMeters = 1500)
        var state = GymState().applyAction(GymAction.Start, 1000)
            .applyAction(GymAction.QuickAdd(variant), 2000)
        state = state.applyAction(GymAction.StartSet(state.draft!!.slot!!, GymValue(distanceMeters = 1500)), 3000)
        assertEquals(1500, state.draft!!.activeValue?.distanceMeters)
        state = state.applyAction(GymAction.Record(state.draft!!.slot!!, actual), 603000)
            .applyAction(GymAction.Finish, 604000)
        assertEquals(actual, state.history.single().entries.single().value)
        assertEquals(1500L, gymTotals(state.history.single().entries).distanceMeters)
        assertEquals(400.0, exerciseMetric(variant, state.history, GymMetric.AVERAGE_PACE).single().value, 1e-6)
        assertEquals(variant.id, state.measurementVariant(source, GymMeasure.TIME_DISTANCE, "Беговая дорожка").id)
        assertEquals(GymMeasure.DURATION, source.measure)
    }
}
