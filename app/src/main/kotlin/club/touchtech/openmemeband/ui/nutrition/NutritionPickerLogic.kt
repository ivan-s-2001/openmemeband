package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.isFoodLookupBarcode

/** A typed query opens the full catalog unless the user deliberately chose recent-only. */
internal fun recentScopeAfterQuery(hasRecents: Boolean, currentRecent: Boolean, stickOnRecent: Boolean, query: String): Boolean =
    if (stickOnRecent) currentRecent else hasRecents && query.isBlank()

/** For an explicit search action only; the same term cannot create a retry or transport loop. */
internal fun canSubmitFoodLookup(term: String, hasOnline: Boolean, looking: Boolean, submitted: String?, retrySeconds: Int): Boolean =
    hasOnline && term.count(Char::isLetterOrDigit) >= 3 &&
        (!term.all { it in '0'..'9' } || isFoodLookupBarcode(term)) && !(submitted == term && (looking || retrySeconds > 0))

internal fun foodRetrySeconds(waitMillis: Long?): Int =
    ((waitMillis ?: 0L).coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong() * 1_000L) + 999L).div(1_000L).toInt()
