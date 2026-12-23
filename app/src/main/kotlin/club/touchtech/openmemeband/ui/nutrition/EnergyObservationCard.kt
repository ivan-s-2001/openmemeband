package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.nutritionInsights
import club.touchtech.openmemeband.protocol.nutrition.energyObservation
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.Track
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Optional read-only evidence in the shared profile, no goal or history writes. */
@Composable
internal fun EnergyObservationCard(age: Int?) {
    if (age == null || age !in 20..120) return
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val today = LocalDate.now()
    val updates = remember(store, today) {
        store.changes.map {
            runCatching {
                val data = store.nutritionInsights(today.minusDays(1), 30)
                energyObservation(today, data.summary.days, data.weight)
            }
        }.flowOn(Dispatchers.IO)
    }
    val result by updates.collectAsStateWithLifecycle(initialValue = null)
    val data = result?.getOrNull()
    val c = Omb.colors
    DetailCard {
        CardHeader(stringResource(R.string.energy_observation_title), stringResource(R.string.energy_observation_period))
        if (data == null) {
            Text(stringResource(if (result?.isFailure == true) R.string.nutrition_insight_load_failed else R.string.nutrition_loading),
                style = Omb.text.rowSub, color = c.textSecondary)
        } else {
            Text(stringResource(R.string.energy_observation_coverage, data.confirmedDays), style = Omb.text.cardTitle, color = c.text)
            Track(data.confirmedDays / 30f, c.primary.copy(alpha = .15f), c.primary, 6.dp)
            data.recordedMeanKcal?.let { mean ->
                Text(stringResource(R.string.energy_observation_intake, mean), style = Omb.text.figureM, color = c.text)
                Text(stringResource(R.string.energy_observation_complete_only), style = Omb.text.meta, color = c.textSecondary)
            }
            data.weightTrend?.let { trend ->
                Text(stringResource(R.string.energy_observation_weight, trend.changeKg), style = Omb.text.rowTitle, color = c.text)
                Text(stringResource(R.string.energy_observation_weight_days, trend.earlierDays, trend.recentDays),
                    style = Omb.text.meta, color = c.textSecondary)
            }
            Text(stringResource(when {
                data.fullWindow -> R.string.energy_observation_full
                data.weightTrend == null -> R.string.energy_observation_need_weight
                else -> R.string.energy_observation_need_days
            }), style = Omb.text.rowSub, color = c.textSecondary)
            Text(stringResource(R.string.energy_observation_limit), style = Omb.text.meta, color = c.textSecondary)
        }
    }
}
