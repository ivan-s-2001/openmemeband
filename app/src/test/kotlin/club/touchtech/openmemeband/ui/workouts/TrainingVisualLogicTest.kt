package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingVisualLogicTest {
    private val targets = mapOf("squat" to GymValue(12, 15000), "leg_curl" to GymValue(12, 10000))
    private val block = GymBlock("c", GymGroup.SUPERSET, listOf("squat", "leg_curl"), 3, targets)

    @Test fun plannedTilesNeverImplyCompletion() {
        val rows = plannedVisualRows(block, "squat")
        assertEquals(listOf(1, 2, 3), rows.map { it.slot.round })
        assertTrue(rows.all { it.actual == null && it.state == SetRowState.NEXT })
        assertEquals(targets["squat"], rows.first().target)
    }

    @Test fun completedTilesNeverFillAnIncompleteCircuitWithPlannedSets() {
        val logged = GymEntry("one", GymSlot(block.id, 1, "squat"), GymValue(8, 12000), 100, GymSetKind.WARMUP)
        val rows = actualVisualRows(block, "squat", listOf(logged))
        assertEquals(1, rows.size)
        assertEquals(logged, rows.single().actual)
        assertEquals(SetRowState.DONE, rows.single().state)
        assertEquals(GymSetKind.WARMUP, rows.single().kind)
        assertEquals(targets["squat"], rows.single().target)
        assertTrue(actualVisualRows(block, "leg_curl", listOf(logged)).isEmpty())
    }

    @Test fun unplannedHistoryDoesNotInventTargets() {
        val free = GymBlock("free", GymGroup.SINGLE, listOf("squat"))
        val actual = GymEntry("two", GymSlot(free.id, 1, "squat"), GymValue(7, 10000), 100)
        assertNull(actualVisualRows(free, "squat", listOf(actual)).single().target)
    }

    @Test fun plannedMusclesAreBasedOnDefinedExercisesExcludingWarmups() {
        val warmup = mapOf("squat" to GymSetKind.WARMUP, "leg_curl" to GymSetKind.WARMUP)
        val working = mapOf("squat" to GymSetKind.WORKING, "leg_curl" to GymSetKind.WORKING)
        val planned = plannedMuscleSummary(listOf(block.copy(roundKinds = listOf(warmup, working, working))))
        assertEquals(4, planned.totalStrengthSets)
        assertEquals(2, planned.groups.first { it.muscle == club.touchtech.openmemeband.training.TrainingMuscle.QUADS }.primary)
        assertEquals(2, planned.groups.first { it.muscle == club.touchtech.openmemeband.training.TrainingMuscle.HAMSTRINGS }.primary)
        assertEquals(0, planned.unknownSets)
    }
}
