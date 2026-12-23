package club.touchtech.openmemeband.features

import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.acknowledgeHealthPlan
import club.touchtech.openmemeband.health.markHealthPlanConflict
import club.touchtech.openmemeband.health.pendingHealthPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Recovery can be interrupted at either boundary and safely repeated.
 * Returns a conflicting operation id only if newer owned fields must be preserved. */
internal suspend fun recoverHealthPlan(settings: FeatureSettings, store: HealthStore): String? =
    completePendingHealthPlan(
        read = { withContext(Dispatchers.IO) { store.pendingHealthPlan() } },
        apply = settings::applyHealthPlanJournal,
        acknowledge = { id -> withContext(Dispatchers.IO) { store.acknowledgeHealthPlan(id) } },
        markConflict = { id -> withContext(Dispatchers.IO) { store.markHealthPlanConflict(id) } },
    )
