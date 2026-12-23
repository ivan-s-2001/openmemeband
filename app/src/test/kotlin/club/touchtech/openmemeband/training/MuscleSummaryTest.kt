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
            if (it.category == GymCategory.STRENGTH) assertTrue(attribution(it)?.primary?.isNotEmpty() == true)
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

    @Test
    fun timelineCountsRecordedSessionsOnlyAndIgnoresCardioMobilityWarmups() {
        val chest = entry("first", "chest_press")
        val calf = entry("second", "standing_calf_raise")
        val warmup = chest.copy(id = "warmup", kind = GymSetKind.WARMUP)
        val mobility = chest.copy(id = "mobility", exerciseDefinition = chest.exercise().copy(category = GymCategory.MOBILITY))
        val cardio = entry("cardio", "treadmill").copy(exerciseDefinition = GymCatalog.get("treadmill").copy(primaryMuscles = setOf(TrainingMuscle.CHEST)))
        val start = java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli()
        fun session(id: String, day: Int, entries: List<GymEntry>) = GymSession(id, start + day * 86400000L, start + day * 86400000L + 1000, 1, emptyList(), entries)
        val sessions = listOf(session("a", 0, listOf(chest, warmup, mobility, cardio)), session("b", 1, listOf(calf)), session("c", 3, listOf(chest.copy(id = "third"), chest.copy(id = "fourth"))))
        val points = muscleHistory(sessions, TrainingMuscle.CHEST, java.time.ZoneOffset.UTC)
        assertEquals(listOf(1, 2), points.map { it.primary })
        assertEquals(listOf(1, 4), points.map { it.date.dayOfMonth })
    }
}
