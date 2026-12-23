package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.components.adaptiveCardColumns
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** The same field order and adaptive geometry in product, label review, quick meal and recipe estimate.
 * Only per-100g inputs use fixed bounds here; portion totals retain their domain-specific validation. */
@Composable
internal fun NutritionCoreFields(kcal: String, protein: String, fat: String, carbs: String,
    onKcal: (String) -> Unit, onProtein: (String) -> Unit, onFat: (String) -> Unit, onCarbs: (String) -> Unit,
    per100: Boolean = false) {
    val fields = listOf(
        CoreField(R.string.nutrition_energy, kcal, 1000.0, onKcal),
        CoreField(R.string.nutrition_protein, protein, 100.0, onProtein),
        CoreField(R.string.nutrition_fat, fat, 100.0, onFat),
        CoreField(R.string.nutrition_carbs, carbs, 100.0, onCarbs),
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = adaptiveCardColumns(maxWidth.value, 132f, LocalDensity.current.fontScale, 8f, 2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fields.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { field ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            NutritionField(stringResource(field.label), field.value, decimal = true, onChange = field.update)
                            if (per100 && field.value.isNotBlank() && number(field.value)?.let { it in 0.0..field.maximum } != true)
                                Text(stringResource(R.string.nutrition_product_range, fmt(field.maximum, 0)),
                                    style = Omb.text.meta, color = Omb.colors.error)
                        }
                    }
                }
            }
        }
    }
}

private data class CoreField(val label: Int, val value: String, val maximum: Double, val update: (String) -> Unit)
