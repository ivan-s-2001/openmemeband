package club.touchtech.openmemeband.training

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymProgramsTest {
    private var serial = 0
    private fun GymState.act(action: GymAction, seconds: Long = 100L) = applyAction(action, seconds * 1000) { "id-${serial++}" }
    private val date = LocalDate.of(2026, 12, 23)
    private fun program(): GymProgram = GymProgram("plan", "Ноги и спина", listOf(
        GymBlock("a", GymGroup.SUPERSET, listOf("leg_extension", "leg_curl"), 2,
            mapOf("leg_extension" to GymValue(20, 10000), "leg_curl" to GymValue(20, 15000)), 0),
        GymBlock("b", GymGroup.SINGLE, listOf("crunch"), 1, mapOf("crunch" to GymValue(15)), 0),
    ))

    @Test fun plannedSetsAdvanceWithoutChangingRealFactsAndFinishIsExplicit() {
        var state = GymState().act(GymAction.SaveProgram(program())).act(GymAction.StartProgram("plan"))
        val blocks = state.draft!!.blocks
        assertNotEquals("a", blocks.first().id)
        assertEquals(5, program().setCount)
        val actual = GymValue(17, 12000)
        repeat(4) { state = state.act(GymAction.Record(state.draft!!.slot!!, actual), 101L + it) }
        assertNull(state.draft!!.slot)
        state = state.act(GymAction.FinishBlock(blocks.first().id), 109)
        assertEquals("crunch", state.draft!!.slot!!.exerciseId)
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(12)), 110)
        assertNull(state.draft!!.slot)
        assertEquals(5, state.draft!!.entries.size)
        assertEquals(actual, state.draft!!.entries.first().value)
        assertEquals(GymValue(20, 10000), blocks.first().targets["leg_extension"])
        assertTrue(state.draft!!.blocks.all { state.draft!!.completed(it) })
        state = state.act(GymAction.Finish, 120)
        assertNull(state.draft)
        assertEquals("Ноги и спина", state.history.single().programName)
    }

    @Test fun appointmentsAreSnapshotsAreIdempotentAndCanBeCompletedOnce() {
        val original = program()
        var state = GymState().act(GymAction.SaveProgram(original)).act(GymAction.Schedule(original.id, date, 3))
        assertEquals(listOf(date, date.plusWeeks(1), date.plusWeeks(2)), state.appointments.map { it.date })
        assertEquals(state, state.act(GymAction.Schedule(original.id, date, 3)))
        state = state.act(GymAction.SaveProgram(original.copy(name = "Новое название"))).act(GymAction.RemoveProgram(original.id))
        assertTrue(state.programs.isEmpty())
        assertEquals(original, state.appointments.first().program)
        val appointment = state.appointments.first()
        state = state.act(GymAction.StartAppointment(appointment.id))
        assertEquals(appointment.id, state.draft!!.appointmentId)
        assertEquals(state, state.act(GymAction.RemoveAppointment(appointment.id)))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 101).act(GymAction.Finish, 102)
        assertTrue(state.appointmentComplete(appointment.id))
        assertEquals(state, state.act(GymAction.StartAppointment(appointment.id)))
        assertEquals(state, state.act(GymAction.RemoveAppointment(appointment.id)))
    }

    @Test fun userDefinedExerciseRetainsImmutableIdentityAfterLibraryRemoval() {
        val exercise = CustomGymExercise.create("Жим лёжа на наклонной", GymMuscle.CHEST, GymMeasure.LOAD, "custom-test")
        var state = GymState().act(GymAction.SaveExercise(exercise))
        assertEquals(exercise, state.exercises.last())
        state = state.act(GymAction.Start).act(GymAction.AddBlock(GymGroup.SINGLE, listOf(exercise.id)))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 30000)), 105).act(GymAction.Finish, 110)
        state = state.act(GymAction.RemoveExercise(exercise.id))
        assertFalse(state.exercises.any { it.id == exercise.id })
        assertEquals(exercise, state.history.single().entries.single().exercise())
        assertTrue(state.exercise(exercise.id).archived)
        assertNull(CustomGymExercise.decode("custom:bogus"))
    }
}
