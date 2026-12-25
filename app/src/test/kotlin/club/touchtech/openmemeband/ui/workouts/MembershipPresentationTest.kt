package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.health.GymTariff
import club.touchtech.openmemeband.health.GymTerm
import club.touchtech.openmemeband.health.GymVisit
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MembershipPresentationTest {
    private val today = LocalDate.of(2026, 12, 23)
    private fun term(id: Long, gym: String, start: Long, end: Long, used: Int = 0, limit: Int? = 12, tariffId: Long = id) =
        GymTerm(id, GymTariff(tariffId, gym, "Абонемент", limit, 100000L, (end - start + 1).toInt()),
            today.plusDays(start), today.plusDays(end), used)

    @Test fun activeFirstOrderedByClosestEndEvenWhenNewerPurchaseIsUpcoming() {
        val activeA = term(1, "A", -10, 4)
        val activeB = term(2, "B", -8, 2)
        val next = term(3, "A", 5, 35)
        val old = term(4, "A", -50, -20)
        val result = membershipSections(listOf(next, activeA, old, activeB), today)
        assertEquals(listOf(activeB, activeA), result.active)
        assertEquals(activeB, result.primary)
        assertEquals(listOf(next), result.upcoming)
        assertEquals(listOf(old), result.past)
        assertTrue(result.readyToRenew.isEmpty())
    }

    @Test fun endedAndExhaustedGroupedPerInactiveGymWithoutHidingHistory() {
        val older = term(1, "Club A", -70, -40)
        val expired = term(2, " club a ", -35, -7)
        val used = term(3, "Club B", -5, 30, used = 12)
        val active = term(4, "Club C", -6, 2)
        val oldAtActive = term(5, "CLUB C", -60, -35)
        val result = membershipSections(listOf(older, expired, used, active, oldAtActive), today)
        assertEquals(listOf(used, expired), result.readyToRenew)
        assertEquals(listOf(used, expired, oldAtActive, older), result.past)
        assertEquals(active, result.primary)
    }

    @Test fun noActiveShowsUpcomingBeforeEndedAndNoEmptyFakeTerm() {
        val next = term(1, "A", 2, 30)
        val ended = term(2, "B", -35, -5)
        assertEquals(next, membershipSections(listOf(ended, next), today).primary)
        assertEquals(ended, membershipSections(listOf(ended), today).primary)
        assertNull(membershipSections(emptyList(), today).primary)
    }

    @Test fun finiteProgressAndInclusiveDaysLastDayCountsOne() {
        val t = term(1, "A", -10, 0, used = 9)
        assertEquals(1L, remainingMembershipDays(t, today))
        assertEquals(0.25f, membershipRemainingFraction(t, today), 0.0001f)
        assertTrue(membershipRenewSoon(t, today))
        assertEquals(0L, remainingMembershipDays(t, today.plusDays(1)))
        assertFalse(membershipRenewSoon(t, today.plusDays(1)))
    }

    @Test fun unlimitedProgressUsesRealRemainingValidityRatherThanUnboundedVisitCount() {
        val t = term(1, "A", -4, 5, used = 100, limit = null)
        assertNull(t.remaining)
        assertEquals(6L, remainingMembershipDays(t, today))
        assertEquals(0.6f, membershipRemainingFraction(t, today), 0.0001f)
        assertEquals(0f, membershipRemainingFraction(t, today.plusDays(6)), 0.0001f)
    }

    @Test fun preexistingRenewalSuppressesMatchingGymEvenWithNewTerms() {
        val t = term(1, "A", -4, 5, tariffId = 8)
        val upcoming = term(2, "a", 6, 35, tariffId = 8)
        val unrelated = term(3, "B", 6, 35, tariffId = 8)
        assertTrue(membershipHasRenewal(t, listOf(t, upcoming), today))
        assertFalse(membershipHasRenewal(t, listOf(t, unrelated), today))
        assertTrue(membershipHasRenewal(t, listOf(t, upcoming.copy(tariff = upcoming.tariff.copy(id = 9))), today))
    }

    @Test fun backdateSkipsRealVisitsAcceptsCorrectionsAndNeverOffersInvalidTerm() {
        val t = term(5, "A", -3, 10, limit = null)
        val logs = listOf(
            GymVisit(1, t.id, today, false),
            GymVisit(2, t.id, today.minusDays(1), false),
            GymVisit(3, t.id, today.minusDays(2), true),
            GymVisit(4, 999, today.minusDays(2), false),
        )
        assertTrue(membershipVisited(t, logs, today))
        assertFalse(membershipVisited(t, logs, today.minusDays(2)))
        assertEquals(today.minusDays(2), latestUnloggedMembershipDay(t, logs, today))
        assertNull(latestUnloggedMembershipDay(t.copy(tariff = t.tariff.copy(visits = 1), used = 1), logs, today))
        val next = term(8, "B", 1, 4)
        assertNull(latestUnloggedMembershipDay(next, emptyList(), today))
        val short = term(9, "C", -1, 0, limit = null)
        assertNull(latestUnloggedMembershipDay(short, listOf(GymVisit(5, short.id, today, false),
            GymVisit(6, short.id, today.minusDays(1), false)), today))
    }

    @Test fun compactTeaserUsesActiveCreditsAndDoesNotAdvertiseExpiredCredits() {
        val active = term(1, "A", -9, 2, used = 10, limit = 12)
        val upcoming = term(2, "B", 3, 32, used = 0)
        val ended = term(3, "C", -30, -5, used = 1)
        val summary = requireNotNull(membershipTeaser(listOf(ended, upcoming, active), today))
        assertEquals(active, summary.term)
        assertEquals(2, summary.remainingVisits)
        assertEquals(1, summary.activeCount)
        assertTrue(summary.renewSoon)
        val expired = requireNotNull(membershipTeaser(listOf(ended), today))
        assertEquals(club.touchtech.openmemeband.health.GymTermStatus.EXPIRED, expired.status)
        assertNull(expired.remainingVisits)
        assertFalse(expired.renewSoon)
        val next = requireNotNull(membershipTeaser(listOf(upcoming, ended), today))
        assertEquals(club.touchtech.openmemeband.health.GymTermStatus.UPCOMING, next.status)
        assertNull(next.remainingVisits)
        assertNull(membershipTeaser(emptyList(), today))
    }

    @Test fun teaserShowsUnlimitedAndSuppressesRenewWarningIfAlreadyBought() {
        val unlimited = term(1, "A", -9, 2, used = 16, limit = null, tariffId = 1)
        val next = term(2, "A", 3, 30, limit = null, tariffId = 1)
        val summary = requireNotNull(membershipTeaser(listOf(unlimited, next), today))
        assertNull(summary.remainingVisits)
        assertTrue(summary.renewalRecorded)
        assertFalse(summary.renewSoon)
        val exhausted = term(3, "B", -8, 20, used = 12)
        val used = requireNotNull(membershipTeaser(listOf(exhausted), today))
        assertEquals(club.touchtech.openmemeband.health.GymTermStatus.EXHAUSTED, used.status)
        assertNull(used.remainingVisits)
    }

    @Test fun homeLikeEntryTilesStackWhenRussianLabelsCannotFit() {
        assertEquals(1, trainingTileColumns(288f, 1f))
        assertEquals(1, trainingTileColumns(328f, 1f))
        assertEquals(2, trainingTileColumns(361f, 1f))
        assertEquals(1, trainingTileColumns(361f, 1.3f))
        assertEquals(2, trainingTileColumns(480f, 1.2f))
    }
}
