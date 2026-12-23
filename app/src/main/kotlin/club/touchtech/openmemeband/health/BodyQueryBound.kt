package club.touchtech.openmemeband.health

internal data class BodyQueryBound(val beforeExclusive: Long, val beforeId: Long?)

/** Only the explicit correction list is allowed to query future records. */
internal fun bodyQueryBound(beforeExclusive: Long, beforeId: Long?, now: Long, includeFuture: Boolean): BodyQueryBound {
    if (includeFuture || beforeExclusive <= now) return BodyQueryBound(beforeExclusive, beforeId)
    return BodyQueryBound(now + 1, null)
}
