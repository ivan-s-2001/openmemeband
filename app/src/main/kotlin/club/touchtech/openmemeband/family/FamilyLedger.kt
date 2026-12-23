package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import java.util.UUID

/** Owner-issued monotonic changes. No diary IDs, dates, calories or device identities are transmitted. */
internal enum class FamilyEventKind { SHARE_RECIPE, EDIT_RECIPE, UNSHARE_RECIPE, SHARE_BATCH, STOCK, UNSHARE_BATCH, YIELD, SHARE_PRODUCT, EDIT_PRODUCT, UNSHARE_PRODUCT }
internal data class FamilyEvent(val revision: Long, val objectId: UUID, val kind: FamilyEventKind, val before: Long? = null, val after: Long? = null) {
    init {
        require(revision > 0)
        require(listOfNotNull(before, after).all { it in 0..BatchMass.MAX_UNITS })
        when (kind) {
            FamilyEventKind.SHARE_BATCH -> require(before == null && after != null)
            FamilyEventKind.STOCK, FamilyEventKind.YIELD -> require(before != null && after != null && before != after)
            else -> require(before == null && after == null)
        }
    }
}

internal data class FamilyRevision(val revision: Long, val unchanged: Boolean, val events: List<FamilyEvent>) {
    init {
        require(revision >= 0 && events.size <= MAX_EVENTS)
        require(events.zipWithNext().all { (a, b) -> b.revision == a.revision + 1 })
        require(if (revision == 0L) events.isEmpty() else events.lastOrNull()?.revision == revision)
    }

    companion object { const val MAX_EVENTS = 128 }
}

internal data class FamilyCached(val snapshot: FamilySnapshot, val revision: Long, val lastSync: Long = 0)

/** Wire/UI order is not state: SQLite reloads products in UUID order, while the owner may
 * enumerate them by label. Compare stable identities without weakening content validation. */
private fun FamilySnapshot.canonicalOrder() = copy(
    recipes = recipes.sortedBy { it.id.toString() },
    batches = batches.sortedBy { it.id.toString() },
    products = products.sortedBy { it.id.toString() },
)

/** A complete owner snapshot repairs gaps; ordered events must reconcile exactly when their prefix is known.
 * Old/replayed snapshots cannot roll stock backward in time. A legacy peer cannot overwrite v2 state. */
internal fun reconcileFamily(previous: FamilyCached?, response: FamilyResponse, revision: FamilyRevision?): FamilyCached? {
    if (!response.snapshotValid) return null
    if (revision == null) {
        if (previous != null && previous.revision >= 0) return null
        return FamilyCached(response.snapshot, -1)
    }
    val oldRevision = previous?.revision ?: -1
    if (revision.revision < oldRevision) return null
    if (revision.unchanged) {
        if (previous == null || revision.revision != oldRevision ||
            response.snapshot.recipes.isNotEmpty() || response.snapshot.batches.isNotEmpty() || response.snapshot.products.isNotEmpty()) return null
        return previous
    }
    if (previous != null && oldRevision == revision.revision) {
        return previous.takeIf { previous.snapshot.canonicalOrder() == response.snapshot.canonicalOrder() }
    }
    // If every change since our cached state is available, audit the stock reconciliation.
    // The full authenticated snapshot is still required to replace names, facts and composition.
    val changes = revision.events.filter { it.revision > oldRevision }
    if (previous != null && oldRevision >= 0 && changes.firstOrNull()?.revision == oldRevision + 1) {
        val stock = previous.snapshot.batches.associate { it.id to it.remaining }.toMutableMap()
        val productIds = previous.snapshot.products.map { it.id }.toMutableSet()
        for (e in changes) when (e.kind) {
            FamilyEventKind.SHARE_BATCH -> {
                if (e.objectId in stock) return null
                stock[e.objectId] = requireNotNull(e.after)
            }
            FamilyEventKind.STOCK, FamilyEventKind.YIELD -> {
                if (stock[e.objectId] != e.before) return null
                stock[e.objectId] = requireNotNull(e.after)
            }
            FamilyEventKind.UNSHARE_BATCH -> {
                if (stock.remove(e.objectId) == null) return null
            }
            FamilyEventKind.SHARE_PRODUCT -> if (!productIds.add(e.objectId)) return null
            FamilyEventKind.EDIT_PRODUCT -> if (e.objectId !in productIds) return null
            FamilyEventKind.UNSHARE_PRODUCT -> if (!productIds.remove(e.objectId)) return null
            else -> Unit
        }
        if (stock != response.snapshot.batches.associate { it.id to it.remaining }) return null
        if (productIds != response.snapshot.products.map { it.id }.toSet()) return null
    }
    // A long offline gap may exceed retained events; only the authoritative full snapshot is used.
    return FamilyCached(response.snapshot, revision.revision)
}

/** A v4 snapshot may add recipe instructions at the same revision, but cannot change any old fields.
 * Older peers omit instructions: keep a cached note only if the underlying recipe is identical. */
internal fun reconcileRecipeNotes(
    previous: FamilyCached?,
    response: FamilyResponse,
    revision: FamilyRevision?,
    notes: Boolean,
): FamilyCached? {
    fun FamilyRecipe.withoutNotes() = copy(recipe = recipe.copy(notes = ""))
    fun FamilySnapshot.withoutNotes() = copy(recipes = recipes.map { it.withoutNotes() })
    val normalized = if (!notes && previous != null && revision?.unchanged != true) {
        response.copy(snapshot = response.snapshot.copy(recipes = response.snapshot.recipes.map { incoming ->
            previous.snapshot.recipes.firstOrNull { it.withoutNotes() == incoming.withoutNotes() } ?: incoming
        }))
    } else response
    val accepted = reconcileFamily(previous, normalized, revision)
    if (accepted != null) return accepted
    if (notes && previous != null && response.snapshotValid && revision != null && !revision.unchanged &&
        previous.revision == revision.revision && previous.snapshot.withoutNotes().canonicalOrder() == response.snapshot.withoutNotes().canonicalOrder()) {
        return previous.copy(snapshot = response.snapshot)
    }
    return null
}
