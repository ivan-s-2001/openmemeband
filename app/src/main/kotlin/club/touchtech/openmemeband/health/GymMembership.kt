package club.touchtech.openmemeband.health

import java.math.BigDecimal
import java.time.LocalDate

internal data class GymTariff(val id: Long, val gym: String, val name: String, val visits: Int?, val priceKopecks: Long, val days: Int) {
    init {
        require(id >= 0 && gym.isNotBlank() && gym.length <= 100 && name.isNotBlank() && name.length <= 100)
        require(visits == null || visits in 1..10000)
        require(priceKopecks in 0..100_000_000_00L && days in 1..3650)
    }
}
internal val OPEN_MEMBERSHIP_END: LocalDate = LocalDate.of(9999, 12, 31)

internal data class GymTerm(val id: Long, val tariff: GymTariff, val start: LocalDate, val end: LocalDate, val used: Int) {
    val hasEnd: Boolean get() = end != OPEN_MEMBERSHIP_END
    val remaining: Int? get() = tariff.visits?.minus(used)
    fun canVisit(day: LocalDate) = day in start..end && (remaining == null || requireNotNull(remaining) > 0)
    fun status(day: LocalDate): GymTermStatus = when {
        day < start -> GymTermStatus.UPCOMING
        day > end -> GymTermStatus.EXPIRED
        remaining == 0 -> GymTermStatus.EXHAUSTED
        else -> GymTermStatus.ACTIVE
    }
    fun renewalStart(today: LocalDate) = if (hasEnd && today <= end && remaining != 0) end.plusDays(1) else today
}
internal enum class GymTermStatus { ACTIVE, UPCOMING, EXPIRED, EXHAUSTED }
internal data class GymVisit(val id: Long, val termId: Long, val day: LocalDate, val voided: Boolean)
internal data class GymMembershipData(val tariffs: List<GymTariff>, val terms: List<GymTerm>, val visits: List<GymVisit>)
internal fun gymPriceKopecks(value: String): Long? = runCatching {
    BigDecimal(value.trim().replace(',', '.')).movePointRight(2).longValueExact().also { require(it in 0..100_000_000_00L) }
}.getOrNull()

/** A purchase is a snapshot, never a reusable tariff. Empty fields mean no limit / no recorded price. */
internal data class MembershipPurchase(val name: String, val visits: Int?, val days: Int?, val priceKopecks: Long?, val start: LocalDate) {
    init {
        require(name.isNotBlank() && name.length <= 100)
        require(visits == null || visits in 1..10000)
        require(days == null || days in 1..3650)
        require(visits != null || days != null)
        require(priceKopecks == null || priceKopecks in 0..100_000_000_00L)
    }
    val end: LocalDate get() = days?.let { start.plusDays(it.toLong() - 1) } ?: OPEN_MEMBERSHIP_END
}
