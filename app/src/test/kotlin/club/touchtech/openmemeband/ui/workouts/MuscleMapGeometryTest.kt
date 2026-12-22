package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.MuscleSetCount
import club.touchtech.openmemeband.training.MuscleSummary
import club.touchtech.openmemeband.training.TrainingMuscle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MuscleMapGeometryTest {
    @Test
    fun allGroupsRepresentedInBoundedSchematic() {
        val regions = MuscleMapSide.entries.flatMap(MuscleMapGeometry::regions)
        assertEquals(TrainingMuscle.entries.toSet(), regions.map { it.muscle }.toSet())
        assertTrue(regions.all { it.points.size >= 3 && it.points.all { p -> p.x in 0f..100f && p.y in 0f..200f } })
    }

    @Test
    fun roleUsesActualCountRatherThanIntensity() {
        val summary = MuscleSummary(4, 0, listOf(MuscleSetCount(TrainingMuscle.CHEST, 1, 2), MuscleSetCount(TrainingMuscle.TRICEPS, 0, 3)))
        assertEquals(MuscleMapRole.PRIMARY, muscleMapRole(summary, TrainingMuscle.CHEST))
        assertEquals(MuscleMapRole.SECONDARY, muscleMapRole(summary, TrainingMuscle.TRICEPS))
        assertEquals(MuscleMapRole.NONE, muscleMapRole(summary, TrainingMuscle.CORE))
    }
}
