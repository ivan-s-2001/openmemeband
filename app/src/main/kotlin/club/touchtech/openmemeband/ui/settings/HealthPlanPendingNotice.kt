package club.touchtech.openmemeband.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.pendingHealthPlan
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

@Composable
internal fun HealthPlanPendingNotice() {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val updates = remember(store) {
        store.changes.map { runCatching { store.pendingHealthPlan() != null }.getOrDefault(true) }
            .flowOn(Dispatchers.IO)
    }
    val pending by updates.collectAsStateWithLifecycle(initialValue = false)
    if (pending) DetailCard {
        Text(stringResource(R.string.profile_plan_recovery_notice), color = Omb.colors.text, style = Omb.text.body)
    }
}
