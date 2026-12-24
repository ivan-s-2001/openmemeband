package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.training.CustomGymExercise
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymEquipment
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymProgram
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.training.applyAction
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GymTrainingCodecTest {
    @Test fun previousVersionSessionAndDraftStayReadable() {
        val oldBlocks = """[{"id":"a","group":"SINGLE","exercises":["squat"]}]"""
        val entries = """[{"id":"set","block":"a","round":1,"exercise":"squat","at":1200,"reps":20,"grams":10000,"seconds":null}]"""
        val old = readSession(JSONObject("""{"version":1,"id":"s","start":1000,"end":1500,"duration":0,"blocks":$oldBlocks,"entries":$entries}"""))
        assertEquals(GymValue(20, 10000), old.entries.single().value)
        assertNull(old.programName)
        assertEquals(GymSetKind.WORKING, old.entries.single().kind)
        assertNull(old.blocks.first().plannedRounds)
        val oldDraft = readDraft(JSONObject("""{"version":1,"id":"s","start":1000,"blocks":$oldBlocks,"entries":$entries,
            "selected":"a","paused":null,"paused_ms":0,"rest_until":999999999,"rest_s":90,"cardio_start":null}"""))
        assertNull(oldDraft.slot) // Legacy completed round waits for explicit continuation.
        assertNull(oldDraft.appointmentId)
        assertEquals(0, oldDraft.json().getInt("rest_s"))
        assertEquals(true, oldDraft.json().isNull("rest_until"))
        assertEquals(oldDraft, readDraft(JSONObject(oldDraft.json().toString())))
    }

    @Test fun legacyRunningRestCannotBlockTheNextRecordedSet() {
        val block = GymBlock("b", GymGroup.SINGLE, listOf("squat"), 2, mapOf("squat" to GymValue(10, 5000)))
        val first = GymEntry("first", GymSlot("b", 1, "squat"), GymValue(10, 5000), 1100)
        val saved = GymDraft("draft", 1000, listOf(block), "b", listOf(first)).json()
            .put("rest_until", 999999999L).put("rest_s", 1200)
        val recovered = readDraft(saved)
        val state = GymState(draft = recovered).applyAction(GymAction.Record(checkNotNull(recovered.slot), GymValue(12, 5000)), 1200) { "second" }
        assertEquals(2, state.draft!!.entries.size)
        assertEquals(0, state.draft!!.json().getInt("rest_s"))
    }

    @Test fun programAndSavedSessionPreserveCustomExerciseTargetsAndActuals() {
        val exercise = CustomGymExercise.create("Моя тяга", GymMuscle.BACK, GymMeasure.LOAD, "custom")
        val block = GymBlock("b", GymGroup.SINGLE, listOf(exercise.id), 3, mapOf(exercise.id to GymValue(20, 5000)),
            listOf(mapOf(exercise.id to GymValue(20, 5000)), mapOf(exercise.id to GymValue(12, 10000)), mapOf(exercise.id to GymValue(8, 15000))),
            listOf(mapOf(exercise.id to GymSetKind.WARMUP), mapOf(exercise.id to GymSetKind.WORKING), mapOf(exercise.id to GymSetKind.DROP)), mapOf(exercise.id to exercise))
        val program = GymProgram("p", "Спина", listOf(block))
        assertEquals(program, readProgram(JSONObject(program.json().toString())))
        val entry = GymEntry("e", GymSlot(block.id, 1, exercise.id), GymValue(12, 10000), 1000, GymSetKind.FAILURE, exercise)
        val draft = GymDraft("d", 100, listOf(block), block.id, listOf(entry), programName = program.name, appointmentId = "day1")
        assertEquals(draft, readDraft(JSONObject(draft.json().toString())))
        val session = GymSession("d", 100, 2000, 1, listOf(block), listOf(entry), program.name, "day1")
        assertEquals(session, readSession(JSONObject(session.json().toString())))
    }

    @Test fun flexibleGroupCursorAndSkippedSlotPersistOnProcessDeath() {
        val block = GymBlock("b", GymGroup.CIRCUIT, listOf("squat", "crunch"), 3,
            mapOf("squat" to GymValue(10, 5000), "crunch" to GymValue(12)), roundEnds = mapOf("crunch" to 2),
            roundStarts = mapOf("crunch" to 2), freeFlow = true)
        val first = GymSlot("b", 1, "squat")
        val selected = GymSlot("b", 2, "crunch")
        val draft = GymDraft("d", 100, listOf(block), "b", selectedSlot = selected, skippedSlots = setOf(first))
        val recovered = readDraft(JSONObject(draft.json().toString()))
        assertEquals(draft, recovered)
        assertEquals(GymSlot("b", 2, "squat"), recovered.slot)
        assertEquals(setOf(first), recovered.skippedSlots)
    }

    @Test fun completedFreeRoundBoundarySurvivesProcessRestart() {
        val block = GymBlock("b", GymGroup.CIRCUIT, listOf("squat", "crunch"), 2,
            mapOf("squat" to GymValue(10, 5000), "crunch" to GymValue(12)), freeFlow = true)
        val entries = listOf(
            GymEntry("a", GymSlot("b", 1, "squat"), GymValue(10, 5000), 101),
            GymEntry("b", GymSlot("b", 1, "crunch"), GymValue(12), 102))
        val draft = GymDraft("d", 100, listOf(block), "b", entries, roundBoundary = 1)
        val restored = readDraft(JSONObject(draft.json().toString()))
        assertEquals(draft, restored)
        assertNull(restored.slot)
        assertEquals(1, restored.roundBoundary)
    }

    @Test fun combinedDistanceDurationAndLoadSurviveStorage() {
        val exercise = CustomGymExercise.create("Переноска", GymMuscle.UNKNOWN, GymMeasure.LOAD_TIME_DISTANCE, "carry")
        val value = GymValue(4, 20000, 60, 100)
        val block = GymBlock("b", GymGroup.SINGLE, listOf(exercise.id), 1, mapOf(exercise.id to value), exerciseDefinitions = mapOf(exercise.id to exercise))
        val entry = GymEntry("e", GymSlot(block.id, 1, exercise.id), value, 1000, exerciseDefinition = exercise)
        val draft = GymDraft("d", 100, listOf(block), block.id, listOf(entry))
        assertEquals(draft, readDraft(JSONObject(draft.json().toString())))
        val session = GymSession("d", 100, 2000, 1, listOf(block), listOf(entry))
        assertEquals(session, readSession(JSONObject(session.json().toString())))
    }

    @Test fun definitionRoundTripAndLegacyIdOnlyRow() {
        val legacy = "custom:legacy-1:CHEST:LOAD:VGVzdA"
        val decoded = readExercise(JSONObject().put("id", legacy))
        assertEquals("Test", decoded.customName)
        val changed = decoded.copy(customName = "Новый жим", equipment = setOf(GymEquipment.DUMBBELL, GymEquipment.BENCH),
            primaryMuscles = setOf(TrainingMuscle.CHEST), secondaryMuscles = setOf(TrainingMuscle.TRICEPS), notes = "Проверка", archived = true)
        assertEquals(changed, readExercise(JSONObject(changed.json().toString())))
        assertEquals(legacy, changed.id)
    }
}
