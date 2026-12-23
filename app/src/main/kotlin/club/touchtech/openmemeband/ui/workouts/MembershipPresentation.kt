package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.health.GymTerm
import club.touchtech.openmemeband.health.GymTermStatus
import club.touchtech.openmemeband.health.GymVisit
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class MembershipSections(
    val active: List<GymTerm>,
    val upcoming: List<GymTerm>,
    val readyToRenew: List<GymTerm>,
    val past: List<GymTerm>,
) {
    val primary: GymTerm? get() = active.firstOrNull() ?: upcoming.firstOrNull() ?: readyToRenew.firstOrNull()
}

/** One current-card presentation, independent of the selected training calendar day. */
internal data class MembershipTeaser(
    val term: GymTerm,
    val status: GymTermStatus,
    val remainingVisits: Int?,
    val activeCount: Int,
    val renewSoon: Boolean,
    val renewalRecorded: Boolean,
)

internal fun membershipTeaser(terms: List<GymTerm>, today: LocalDate): MembershipTeaser? {
    val sections = membershipSections(terms, today)
    val term = sections.primary ?: return null
    val status = term.status(today)
    val renewed = membershipHasRenewal(term, terms, today)
    return MembershipTeaser(term, status, term.remaining.takeIf { status == GymTermStatus.ACTIVE },
        sections.active.size, membershipRenewSoon(term, today) && !renewed, renewed)
}

internal fun gymKey(name: String): String = name.trim().lowercase(Locale.ROOT)

/** Active terms first, then future terms. Only the latest ended term per otherwise inactive
 * gym deserves a renewal card on the overview; every ended term remains in history. */
internal fun membershipSections(terms: List<GymTerm>, today: LocalDate): MembershipSections {
    val active = terms.filter { it.status(today) == GymTermStatus.ACTIVE }
        .sortedWith(compareBy<GymTerm> { it.end }.thenBy { it.id })
    val upcoming = terms.filter { it.status(today) == GymTermStatus.UPCOMING }
        .sortedWith(compareBy<GymTerm> { it.start }.thenBy { it.id })
    val past = terms.filter { it.status(today) in setOf(GymTermStatus.EXPIRED, GymTermStatus.EXHAUSTED) }
        .sortedWith(compareByDescending<GymTerm> { it.start }.thenByDescending { it.id })
    val coveredGyms = (active + upcoming).map { gymKey(it.tariff.gym) }.toSet()
    val readyToRenew = past.filter { gymKey(it.tariff.gym) !in coveredGyms }.distinctBy { gymKey(it.tariff.gym) }
    return MembershipSections(active, upcoming, readyToRenew, past)
}

internal fun remainingMembershipDays(term: GymTerm, today: LocalDate): Long =
    (ChronoUnit.DAYS.between(maxOf(today, term.start), term.end) + 1).coerceAtLeast(0)

internal fun membershipRemainingFraction(term: GymTerm, today: LocalDate): Float {
    val limit = term.tariff.visits
    return if (limit != null) ((term.remaining ?: 0) / limit.toFloat()).coerceIn(0f, 1f)
    else (remainingMembershipDays(term, today) / (ChronoUnit.DAYS.between(term.start, term.end) + 1).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
}

internal fun membershipRenewSoon(term: GymTerm, today: LocalDate): Boolean =
    term.status(today) == GymTermStatus.ACTIVE && ((term.remaining ?: Int.MAX_VALUE) <= 2 || remainingMembershipDays(term, today) <= 7)

/** A later already-recorded term of this tariff means another renewal is not the useful action. */
internal fun membershipHasRenewal(term: GymTerm, terms: List<GymTerm>, today: LocalDate): Boolean =
    terms.any {
        it.id != term.id && it.tariff.id == term.tariff.id && gymKey(it.tariff.gym) == gymKey(term.tariff.gym) &&
            it.start > term.start && it.status(today) in setOf(GymTermStatus.ACTIVE, GymTermStatus.UPCOMING)
    }

internal fun membershipVisited(term: GymTerm, logs: List<GymVisit>, day: LocalDate): Boolean =
    logs.any { it.termId == term.id && it.day == day && !it.voided }

/** Find a valid selectable past date, including corrected/voided visits, without changing
 * the database's one-visit-per-term-per-day or remaining-credit guards. */
internal fun latestUnloggedMembershipDay(term: GymTerm, logs: List<GymVisit>, latest: LocalDate): LocalDate? {
    if (term.remaining != null && requireNotNull(term.remaining) <= 0) return null
    var day = minOf(latest, term.end)
    val occupied = logs.filter { it.termId == term.id && !it.voided }.map { it.day }.toSet()
    while (day >= term.start && day in occupied) day = day.minusDays(1)
    return day.takeIf { it >= term.start }
}
