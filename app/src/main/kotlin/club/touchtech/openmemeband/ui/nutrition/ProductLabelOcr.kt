package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.theme.Omb

@Composable
internal fun ProductLabelOcr(enabled: Boolean, onApply: (LabelValues) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf<LabelOcrResult?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun close() { open = false; raw = null }
    PillButton(stringResource(R.string.nutrition_label_scan), {
        keyboard?.hide()
        raw = null
        open = true
    }, Modifier.fillMaxWidth(), enabled = enabled, icon = R.drawable.ic_image, style = PillStyle.TONAL)
    if (open) OmbSheet(onDismiss = ::close) {
        Text(stringResource(R.string.nutrition_label_scan), style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (raw == null) {
            key(attempt) { LabelOcrCamera { text -> if (open) raw = text } }
            Text(stringResource(R.string.nutrition_label_private), style = Omb.text.meta, color = Omb.colors.textSecondary)
        } else {
            key(raw) {
                LabelOcrReview(requireNotNull(raw), onRetry = { raw = null; attempt++ }) {
                    if (open) onApply(it)
                    close()
                }
            }
        }
        PillButton(stringResource(R.string.nutrition_label_cancel), ::close, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
}

@Composable
private fun LabelOcrReview(result: LabelOcrResult, onRetry: () -> Unit, onApply: (LabelValues) -> Unit) {
    val parsed = result.reading
    var basis by remember { mutableStateOf(parsed.basis) }
    var grams by remember { mutableStateOf(parsed.servingGrams?.let(::input).orEmpty()) }
    var kcal by remember { mutableStateOf(parsed.values.kcal?.let(::input).orEmpty()) }
    var protein by remember { mutableStateOf(parsed.values.protein?.let(::input).orEmpty()) }
    var fat by remember { mutableStateOf(parsed.values.fat?.let(::input).orEmpty()) }
    var carbs by remember { mutableStateOf(parsed.values.carbs?.let(::input).orEmpty()) }
    var fiber by remember { mutableStateOf(parsed.values.fiber?.let(::input).orEmpty()) }
    var sugars by remember { mutableStateOf(parsed.values.sugars?.let(::input).orEmpty()) }
    var salt by remember { mutableStateOf(parsed.values.salt?.let(::input).orEmpty()) }
    var saturatedFat by remember { mutableStateOf(parsed.values.saturatedFat?.let(::input).orEmpty()) }
    var showRaw by remember { mutableStateOf(!parsed.values.hasValue) }
    val invalid = listOf(kcal, protein, fat, carbs, fiber, sugars, salt, saturatedFat).any { it.isNotBlank() && number(it) == null }
    val values = LabelValues(number(kcal), number(protein), number(fat), number(carbs), number(fiber), number(sugars), number(salt), number(saturatedFat))
    val normalized = if (invalid) null else values.per100(basis, number(grams))

    Text(stringResource(R.string.nutrition_label_verify), style = Omb.text.body, color = Omb.colors.textSecondary)
    if (parsed.basis == LabelBasis.MULTIPLE) Text(stringResource(R.string.nutrition_label_multiple), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (parsed.basis == LabelBasis.PER_100_MILLILITERS) Text(stringResource(R.string.nutrition_label_volume), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (result.conflicts > 0) Text(stringResource(R.string.nutrition_label_conflict), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    Segmented(listOf(LabelBasis.PER_100_GRAMS to stringResource(R.string.nutrition_label_per100g),
        LabelBasis.PER_SERVING to stringResource(R.string.nutrition_label_serving)), basis, { basis = it }, Modifier.fillMaxWidth(), equalWidth = true)
    if (basis == LabelBasis.PER_SERVING) {
        NutritionField(stringResource(R.string.nutrition_label_serving_grams), grams, decimal = true, onChange = { grams = it })
    }
    NutritionField(stringResource(R.string.nutrition_energy), kcal, decimal = true, onChange = { kcal = it })
    NutritionField(stringResource(R.string.nutrition_protein), protein, decimal = true, onChange = { protein = it })
    NutritionField(stringResource(R.string.nutrition_fat), fat, decimal = true, onChange = { fat = it })
    NutritionField(stringResource(R.string.nutrition_carbs), carbs, decimal = true, onChange = { carbs = it })
    ExtraNutrientFields(fiber, sugars, salt, saturatedFat, { fiber = it }, { sugars = it }, { salt = it }, { saturatedFat = it })
    if (normalized == null && values.hasValue && basis in setOf(LabelBasis.PER_100_GRAMS, LabelBasis.PER_SERVING)) {
        Text(stringResource(R.string.nutrition_label_invalid), style = Omb.text.rowSub, color = Omb.colors.error)
    }
    Text(stringResource(R.string.nutrition_label_apply_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (basis == LabelBasis.PER_SERVING && normalized != null) {
        Text(stringResource(R.string.nutrition_label_per100g) + ": " + listOfNotNull(
            normalized.kcal?.let { stringResource(R.string.nutrition_label_kcal_value, input(it)) },
            normalized.protein?.let { stringResource(R.string.nutrition_label_protein_value, input(it)) },
            normalized.fat?.let { stringResource(R.string.nutrition_label_fat_value, input(it)) },
            normalized.carbs?.let { stringResource(R.string.nutrition_label_carbs_value, input(it)) },
        ).joinToString(" · "), style = Omb.text.rowSub, color = Omb.colors.text)
    }
    PillButton(stringResource(R.string.nutrition_label_apply), { normalized?.let(onApply) }, Modifier.fillMaxWidth(), enabled = normalized != null)
    PillButton(stringResource(R.string.nutrition_label_raw), { showRaw = !showRaw }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    if (showRaw) Text(result.raw, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    PillButton(stringResource(R.string.nutrition_label_retake), onRetry, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
}
