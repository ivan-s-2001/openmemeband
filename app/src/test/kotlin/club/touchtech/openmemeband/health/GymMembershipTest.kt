package club.touchtech.openmemeband.health

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymMembershipTest {
    private val tariff = GymTariff(1, "Gym", "12 classes", 12, 250000, 30)
    private val start = LocalDate.of(2026, 12, 22)

    @Test fun exactPricesAndValidation() {
        assertEquals(250050L, gymPriceKopecks("2500,50"))
        assertNull(gymPriceKopecks("2.001"))
        assertNull(gymPriceKopecks("-1"))
        assertTrue(runCatching { tariff.copy(visits = 0) }.isFailure)
    }

    @Test fun inclusiveValidityAndRenewal() {
        val term = GymTerm(1, tariff, start, start.plusDays(29), 11)
        assertTrue(term.canVisit(term.end))
        assertFalse(term.canVisit(term.end.plusDays(1)))
        assertEquals(GymTermStatus.UPCOMING, term.status(start.minusDays(1)))
        assertEquals(GymTermStatus.EXPIRED, term.status(term.end.plusDays(1)))
        assertEquals(term.end.plusDays(1), term.renewalStart(start))
        val spent = term.copy(used = 12)
        assertEquals(GymTermStatus.EXHAUSTED, spent.status(start))
        assertFalse(spent.canVisit(start))
        assertEquals(start, spent.renewalStart(start))
    }

    @Test fun unlimitedVisitsStillExpire() {
        val term = GymTerm(1, tariff.copy(visits = null), start, start.plusDays(29), 40)
        assertNull(term.remaining)
        assertTrue(term.canVisit(start))
        assertFalse(term.canVisit(term.end.plusDays(1)))
    }

    @Test fun directPurchaseSupportsVisitOnlyDateOnlyAndBoth() {
        val visits = MembershipPurchase("Gym", 8, null, null, start)
        assertEquals(OPEN_MEMBERSHIP_END, visits.end)
        assertEquals(start.plusDays(29), MembershipPurchase("Gym", null, 30, null, start).end)
        assertEquals(start.plusDays(9), MembershipPurchase("Gym", 4, 10, 1000, start).end)
        assertTrue(runCatching { MembershipPurchase("Gym", null, null, null, start) }.isFailure)
        assertTrue(runCatching { MembershipPurchase("Gym", 0, null, null, start) }.isFailure)
        assertTrue(runCatching { MembershipPurchase("Gym", null, 0, null, start) }.isFailure)
        val term = GymTerm(1, tariff, start, visits.end, 1)
        assertFalse(term.hasEnd)
        assertTrue(term.canVisit(start.plusYears(20)))
    }
}
