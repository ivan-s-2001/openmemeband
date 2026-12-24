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
            mapOf("leg_extension" to GymValue(20, 10000), "leg_curl" to GymValue(20, 15000))),
        GymBlock("b", GymGroup.SINGLE, listOf("crunch"), 1, mapOf("crunch" to GymValue(15))),
    ))

    @Test fun plannedSetsAdvanceWithoutChangingRealFactsAndFinishIsExplicit() {
        var state = GymState().act(GymAction.SaveProgram(program())).act(GymAction.StartProgram("plan"))
        val blocks = state.draft!!.blocks
        assertNotEquals("a", blocks.first().id)
        assertEquals(5, program().setCount)
        val actual = GymValue(17, 12000)
        repeat(4) {
            state.draft!!.roundBoundary?.let { round ->
                assertNull(state.draft!!.slot)
                state = state.act(GymAction.ContinueRound(blocks.first().id, round), 101L + it)
            }
            state = state.act(GymAction.Record(state.draft!!.slot!!, actual), 101L + it)
        }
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

    @Test fun removeCompletedManualSessionPreservesPlanAppointmentAndUnrelatedHistoryAndDraft() {
        val plan = program()
        var state = GymState().act(GymAction.SaveProgram(plan)).act(GymAction.Schedule(plan.id, date, 2))
        val appointment = state.appointments.first()
        state = state.act(GymAction.StartAppointment(appointment.id))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 101).act(GymAction.Finish, 102)
        val removed = state.history.single()
        state = state.act(GymAction.Start).act(GymAction.AddSingles(listOf("crunch"), 1))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(12)), 103).act(GymAction.Finish, 104).act(GymAction.Start, 105)
        val preserved = state.history.first { it.id != removed.id }
        val before = state
        assertTrue(before.reopensAppointmentOnRemove(removed.id))
        assertFalse(before.reopensAppointmentOnRemove(preserved.id))
        val action = GymAction.RemoveSession(removed.id)
        state = state.act(action, 106)
        assertEquals(listOf(preserved), state.history)
        assertEquals(before.draft, state.draft)
        assertEquals(before.programs, state.programs)
        assertEquals(before.appointments, state.appointments)
        assertFalse(state.appointmentComplete(appointment.id))
        assertEquals(state, state.act(action))
        assertEquals(state.history, reconcileTrainingHistory(before, state, action).history)
        assertEquals(state.history, reconcileTrainingHistory(state, state.copy(history = emptyList()), GymAction.TogglePause).history)
        val reopened = state.act(GymAction.Discard).act(GymAction.StartAppointment(appointment.id))
        assertEquals(appointment.id, reopened.draft?.appointmentId)
    }

    @Test fun deletingOneLinkedRecordDoesNotReopenAppointmentWhileAnotherRemains() {
        val original = program()
        var state = GymState().act(GymAction.SaveProgram(original)).act(GymAction.Schedule(original.id, date))
        val appt = state.appointments.single()
        state = state.act(GymAction.StartAppointment(appt.id))
        state = state.act(GymAction.Record(state.draft!!.slot!!, GymValue(10, 5000)), 101).act(GymAction.Finish, 102)
        val first = state.history.single()
        val second = first.copy(id = "other-linked-session")
        state = state.copy(history = listOf(first, second))
        assertFalse(state.reopensAppointmentOnRemove(first.id))
        val next = state.act(GymAction.RemoveSession(first.id))
        assertTrue(next.appointmentComplete(appt.id))
        assertTrue(next.reopensAppointmentOnRemove(second.id))
        assertEquals(listOf(second), next.history)
    }
}
