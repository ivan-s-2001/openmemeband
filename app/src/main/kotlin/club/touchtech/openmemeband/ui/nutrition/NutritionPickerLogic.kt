package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.catalogMatchPriority
import club.touchtech.openmemeband.protocol.nutrition.isFoodLookupBarcode
import club.touchtech.openmemeband.protocol.nutrition.matchingSavedCatalogProduct

/** A typed query opens the full catalog unless the user deliberately chose recent-only. */
internal fun recentScopeAfterQuery(hasRecents: Boolean, currentRecent: Boolean, stickOnRecent: Boolean, query: String): Boolean =
    if (stickOnRecent) currentRecent else hasRecents && query.isBlank()

/** For an explicit search action only; the same term cannot create a retry or transport loop. */
internal fun canSubmitFoodLookup(term: String, hasOnline: Boolean, looking: Boolean, submitted: String?, retrySeconds: Int): Boolean =
    hasOnline && term.count(Char::isLetterOrDigit) >= 3 &&
        (!term.all { it in '0'..'9' } || isFoodLookupBarcode(term)) && !(submitted == term && (looking || retrySeconds > 0))

internal fun foodRetrySeconds(waitMillis: Long?): Int =
    ((waitMillis ?: 0L).coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong() * 1_000L) + 999L).div(1_000L).toInt()

internal data class FoodPickerRow(val draft: CatalogFoodDraft?, val saved: FoodProduct?) {
    val key: Any get() = saved?.let(::savedPickerKey) ?: requireNotNull(draft)
}

private fun savedPickerKey(product: FoodProduct) =
    if (product.id > 0) "local:${product.id}" else "family:${product.catalogSourceId}"

/** CPU-only common list assembly. Check cancellation between each expensive identity match.
 * Stable ties retain the original recent/provider ordering. No request or UI state mutation. */
internal fun foodPickerRows(term: String, matches: List<FoodProduct>, products: List<FoodProduct>,
    catalog: List<CatalogFoodDraft>, restricted: Boolean, checkActive: () -> Unit = {}): List<FoodPickerRow> {
    val savedRows = matches.take(50)
    val shownSaved = savedRows.mapTo(mutableSetOf(), ::savedPickerKey)
    val remote = catalog.map { draft ->
        checkActive()
        FoodPickerRow(draft, matchingSavedCatalogProduct(products, draft))
    }
    val remoteBySaved = remote.filter { it.saved != null }.groupBy { savedPickerKey(requireNotNull(it.saved)) }
    val local = savedRows.map { FoodPickerRow(remoteBySaved[savedPickerKey(it)]?.firstOrNull()?.draft, it) }
    val rows = local + remote.filter { it.saved == null || shownSaved.add(savedPickerKey(it.saved)) }
    if (term.isBlank() || restricted) return rows
    return rows.map { row ->
        checkActive()
        row to maxOf(row.saved?.let { catalogMatchPriority(term, it.name, it.brand, it.barcode) } ?: 0,
            row.draft?.let { catalogMatchPriority(term, it.name, it.brand, it.barcode) } ?: 0)
    }.sortedByDescending { it.second }.map { it.first }
}
