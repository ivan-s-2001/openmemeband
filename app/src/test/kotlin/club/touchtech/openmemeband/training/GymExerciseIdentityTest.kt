package club.touchtech.openmemeband.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymExerciseIdentityTest {
    private var serial = 0
    private fun GymState.act(action: GymAction) = applyAction(action, 1000) { "new-${serial++}" }

    @Test fun renameAndArchivePreserveDefinitionsAndFacts() {
        val base = CustomGymExercise.create("Моя тяга", GymMuscle.BACK, GymMeasure.LOAD, "user-001")
            .copy(equipment = setOf(GymEquipment.CABLE), primaryMuscles = setOf(TrainingMuscle.LATS))
        assertEquals("exercise:user-001", base.id)
        var state = GymState().act(GymAction.SaveExercise(base)).act(GymAction.Start)
            .act(GymAction.AddSingles(listOf(base.id)))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(12, 30000))).act(GymAction.Finish)
        val old = state.history.single()
        val renamed = base.copy(customName = "Тяга сидя", primaryMuscles = setOf(TrainingMuscle.UPPER_BACK), notes = "Удобная рукоять")
        state = state.act(GymAction.SaveExercise(renamed))
        assertEquals(base.id, state.exercise(base.id).id)
        assertEquals("Тяга сидя", state.exercise(base.id).customName)
        assertEquals("Моя тяга", old.entries.single().exercise().customName)
        assertEquals(setOf(TrainingMuscle.LATS), old.entries.single().exercise().primaryMuscles)
        assertEquals(GymValue(12, 30000), state.previous(base.id))
        assertEquals(360.0, exerciseMetric(renamed, state.history, GymMetric.VOLUME).single().value, 1e-6)
        assertEquals(TrainingMuscle.LATS, muscleSummary(old.entries).groups.single().muscle)
        state = state.act(GymAction.RemoveExercise(base.id))
        assertFalse(state.exercises.any { it.id == base.id })
        assertTrue(state.exercise(base.id).archived)
        assertEquals(old, state.history.single())
        assertTrue(runCatching { state.act(GymAction.SaveExercise(renamed.copy(measure = GymMeasure.DURATION))) }.isFailure)
    }

    @Test fun oldEncodedKeyIsPreservedAsOpaqueRecord() {
        val legacy = "custom:legacy-1:CHEST:LOAD:VGVzdA" // "Test"
        val exercise = checkNotNull(CustomGymExercise.decode(legacy))
        val entry = GymEntry("old", GymSlot("old-block", 1, legacy), GymValue(10, 5000), 0)
        val edited = exercise.copy(customName = "Мой жим")
        val state = GymState().act(GymAction.SaveExercise(edited))
        assertEquals(legacy, state.exercise(legacy).id)
        assertEquals("Test", entry.exercise().customName)
        assertEquals("Мой жим", state.exercise(legacy).customName)
        assertNotNull(CustomGymExercise.decode(legacy))
    }

    @Test fun confirmedAliasAggregatesHistoryButNeverMixesDifferentUnits() {
        val original = CustomGymExercise.create("Дим гантелей", GymMuscle.UNKNOWN, GymMeasure.LOAD, "press")
        val unrelated = CustomGymExercise.create("Отдимания", GymMuscle.UNKNOWN, GymMeasure.LOAD, "push")
        val base = GymCatalog.get("dumbbell_bench_press")
        val block = GymBlock("b", GymGroup.SINGLE, listOf(original.id), exerciseDefinitions = mapOf(original.id to original))
        val first = GymEntry("one", GymSlot(block.id, 1, original.id), GymValue(10, 5000), 100, exerciseDefinition = original)
        val session = GymSession("s", 0, 1000, 1, listOf(block), listOf(first))
        val state = GymState(history = listOf(session), customExercises = listOf(original, unrelated))
        val reviewed = original.copy(reviewed = true, originId = base.id, canonicalName = "Жим гантелей лёжа", muscle = base.muscle)
        val differentUnits = unrelated.copy(reviewed = true, originId = "push_up", canonicalName = "Отжимания")
        val result = state.act(GymAction.NormalizeExercises(listOf(reviewed, differentUnits)))
        val fact = result.history.single().entries.single()
        assertEquals(first.id, fact.id)
        assertEquals(first.slot, fact.slot)
        assertEquals(first.value, fact.value)
        assertEquals(first.atMillis, fact.atMillis)
        assertEquals(original.customName, fact.exercise().customName)
        assertEquals(50.0, exerciseMetric(base, result.history, GymMetric.VOLUME).single().value, 1e-6)
        assertEquals(first.value, result.previousActual(base.id))
        assertEquals(listOf("Дим гантелей"), result.exerciseAliases[base.id])
        assertFalse(differentUnits.progressIdentity() == GymCatalog.get("push_up").progressIdentity())
    }

    @Test fun recoveredHistoricalSnapshotPreventsChangingTrackingOfMissingDefinition() {
        val exercise = CustomGymExercise.create("Old", GymMuscle.ARMS, GymMeasure.LOAD, "lost-definition")
        val block = GymBlock("block", GymGroup.SINGLE, listOf(exercise.id), exerciseDefinitions = mapOf(exercise.id to exercise))
        val entry = GymEntry("entry", GymSlot(block.id, 1, exercise.id), GymValue(10, 5000), 0, exerciseDefinition = exercise)
        val session = GymSession("old", 0, 1000, 1, listOf(block), listOf(entry))
        val state = GymState(history = listOf(session))
        assertTrue(runCatching { state.act(GymAction.SaveExercise(exercise.copy(measure = GymMeasure.DURATION))) }.isFailure)
        assertEquals(exercise.id, state.act(GymAction.SaveExercise(exercise.copy(customName = "Restored"))).exercise(exercise.id).id)
    }
}
