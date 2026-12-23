package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.ExtraNutrientCoverage
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.extraNutrientCoverage
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

@Composable
internal fun ExtraNutrientFields(fiber: String, sugars: String, salt: String, saturatedFat: String,
    onFiber: (String) -> Unit, onSugars: (String) -> Unit, onSalt: (String) -> Unit, onSaturatedFat: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(listOf(fiber, sugars, salt, saturatedFat).any(String::isNotBlank)) }
    RowGroup {
        row {
            ListRow(stringResource(R.string.nutrition_extras), subtitle = stringResource(R.string.nutrition_extras_optional),
                onClick = { expanded = !expanded }, trailing = {
                    Icon(painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more), null, tint = Omb.colors.textSecondary)
                })
        }
    }
    if (expanded) {
        NutritionField(stringResource(R.string.nutrition_extra_fiber), fiber, decimal = true, onChange = onFiber)
        NutritionField(stringResource(R.string.nutrition_extra_sugars), sugars, decimal = true, onChange = onSugars)
        NutritionField(stringResource(R.string.nutrition_extra_salt), salt, decimal = true, onChange = onSalt)
        NutritionField(stringResource(R.string.nutrition_extra_saturated), saturatedFat, decimal = true, onChange = onSaturatedFat)
    }
}

@Composable
internal fun ExtraNutrientReadout(amount: Nutrients) {
    val items = listOf(R.string.nutrition_extra_fiber to amount.fiber, R.string.nutrition_extra_sugars to amount.sugars,
        R.string.nutrition_extra_salt to amount.salt, R.string.nutrition_extra_saturated to amount.saturatedFat)
    val known = items.filter { it.second != null }
    if (known.isNotEmpty()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        known.forEach { (label, value) ->
            Text(stringResource(label) + ": " + fmt(requireNotNull(value), 2), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        if (known.size < items.size) Text(stringResource(R.string.nutrition_extra_partial), style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
}

@Composable
internal fun ExtraNutrientCoverageCard(entries: List<FoodEntry>) {
    if (entries.isNotEmpty()) ExtraNutrientCoverageCard(extraNutrientCoverage(entries))
}

@Composable
internal fun ExtraNutrientCoverageCard(coverage: ExtraNutrientCoverage, period: Boolean = false) {
    if (coverage.fiber.totalEntries == 0) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    RowGroup {
        row {
            ListRow(stringResource(if (period) R.string.nutrition_extras_period else R.string.nutrition_extras),
                subtitle = if (period) stringResource(R.string.nutrition_extras_recorded) else null, onClick = { expanded = !expanded }, trailing = {
                    Icon(painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more), null, tint = Omb.colors.textSecondary)
                })
        }
        if (expanded) {
            for ((label, value) in listOf(R.string.nutrition_extra_fiber to coverage.fiber, R.string.nutrition_extra_sugars to coverage.sugars,
                R.string.nutrition_extra_salt to coverage.salt, R.string.nutrition_extra_saturated to coverage.saturatedFat)) row {
                ListRow(stringResource(label),
                    subtitle = value.knownGrams?.let { grams ->
                        if (value.knownEntries == value.totalEntries) fmt(grams, 2)
                        else stringResource(R.string.nutrition_extra_coverage, fmt(grams, 2), value.knownEntries, value.totalEntries)
                    } ?: stringResource(R.string.nutrition_extra_unknown))
            }
        }
    }
}
