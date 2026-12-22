package club.touchtech.openmemeband.ui.nutrition

/** A typed query opens the full catalog unless the user deliberately chose recent-only. */
internal fun recentScopeAfterQuery(hasRecents: Boolean, currentRecent: Boolean, stickOnRecent: Boolean, query: String): Boolean =
    if (stickOnRecent) currentRecent else hasRecents && query.isBlank()

/** Numerical codes are handled explicitly by the camera or submit action, never a partial auto search. */
internal fun shouldAutoFoodLookup(term: String, recentOnly: Boolean, submitted: String?, cached: Boolean): Boolean =
    !recentOnly && term.length >= 3 && !term.all(Char::isDigit) && submitted != term && !cached
