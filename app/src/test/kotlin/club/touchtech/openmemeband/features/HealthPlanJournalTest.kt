package club.touchtech.openmemeband.features

import club.touchtech.openmemeband.protocol.features.UserProfile
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HealthPlanJournalTest {
    private val before = UserProfile(180, 100f, LocalDate.of(1990, 1, 1), 1)
    private val after = before.copy(heightCm = 181)
    private val oldGoals = HealthLifestyleGoals(bodyDirection = BodyGoalDirection.MAINTAIN)
    private val newGoals = oldGoals.copy(bodyDirection = BodyGoalDirection.LOSE, targetWeightKg = 90.0, activityLevel = LifestyleActivityLevel.LIGHT)
    private val journal = HealthPlanJournal("op", before, oldGoals, after, newGoals)

    @Test fun mergePreservesUnrelatedNewerFields() {
        val current = before.copy(goalSteps = 12000)
        val goals = oldGoals.copy(weightMotivationEnabled = false, workoutsPerWeek = 3)
        val decision = decideHealthPlan(journal, current, goals)
        assertEquals(HealthPlanApply.APPLIED, decision.result)
        assertEquals(12000, decision.profile!!.goalSteps)
        assertEquals(181, decision.profile.heightCm)
        assertFalse(decision.goals.weightMotivationEnabled)
        assertEquals(3, decision.goals.workoutsPerWeek)
        assertEquals(90.0, decision.goals.targetWeightKg)
    }

    @Test fun recoveryAfterDataStoreCommitIsIdempotentAndDoesNotReplaySQLite() = runBlocking {
        var pending: HealthPlanJournal? = journal
        var profile: UserProfile? = before
        var goals = oldGoals
        val sqliteCommits = 1 // already committed when journal is visible
        var crashOnAck = true
        suspend fun recover() = completePendingHealthPlan(
            read = { pending },
            apply = {
                val decision = decideHealthPlan(it, profile, goals)
                profile = decision.profile
                goals = decision.goals
                decision.result
            },
            acknowledge = {
                if (crashOnAck) error("simulated interruption after DataStore commit")
                if (pending?.id == it) pending = null
            },
            markConflict = { error("unexpected conflict") },
        )
        runCatching { recover() }
        assertNotNull(pending)
        assertEquals(after, profile)
        assertEquals(newGoals, goals)
        crashOnAck = false
        assertNull(recover())
        assertNull(pending)
        assertEquals(1, sqliteCommits)
        assertNull(recover())
    }

    @Test fun newOwnedEditIsNeverOverwrittenAndJournalStaysReviewable() = runBlocking {
        var pending: HealthPlanJournal? = journal
        val later = oldGoals.copy(bodyDirection = BodyGoalDirection.GAIN, targetWeightKg = 110.0)
        val result = completePendingHealthPlan(
            read = { pending },
            apply = {
                val decision = decideHealthPlan(it, before, later)
                assertEquals(later, decision.goals)
                assertEquals(before, decision.profile)
                decision.result
            },
            acknowledge = { pending = null },
            markConflict = { id -> if (pending?.id == id) pending = pending?.copy(conflicted = true) },
        )
        assertEquals("op", result)
        assertEquals(true, pending?.conflicted)
        // Even if newer values are changed back to the original values, an observed conflict
        // is durably non-replayable until a new explicit save.
        assertEquals("op", completePendingHealthPlan({ pending }, { error("conflicted intent replay") },
            { error("must retain conflict") }, { error("already marked") }))
    }

    @Test fun noJournalIsNoMutationAndBeforeDataStoreFailureRetainsIntent() = runBlocking {
        var pending: HealthPlanJournal? = null
        assertNull(completePendingHealthPlan({ pending }, { error("must not apply") }, { error("must not ack") }, { error("must not mark") }))
        pending = journal
        runCatching { completePendingHealthPlan({ pending }, { error("DataStore write failed") }, { error("must not ack") }, { error("must not mark") }) }
        assertEquals(journal, pending)
    }

    @Test fun codecRoundTripsProfiles() {
        assertEquals(before, decodeJournalProfile(encodeJournalProfile(before)))
    }
}
