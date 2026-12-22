package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.CatalogEnergyContext
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.CatalogQualityIssue
import club.touchtech.openmemeband.protocol.nutrition.FoodPreparation
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.catalogQualityIssue
import club.touchtech.openmemeband.protocol.nutrition.foodPreparation
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** The existing product result subtitle receives a compact factual cue, not another badge or
 * provider logo. An unlabelled or ambiguous cooking state is left unspecified. */
@Composable
internal fun catalogFoodQualityDetail(draft: CatalogFoodDraft): String? {
    val preparation = when (draft.preparation ?: foodPreparation(draft.name)) {
        FoodPreparation.RAW -> stringResource(R.string.nutrition_catalog_raw)
        FoodPreparation.COOKED -> stringResource(R.string.nutrition_catalog_cooked)
        null -> null
    }
    val status = when {
        catalogQualityIssue(draft) != null -> stringResource(R.string.nutrition_catalog_label_review)
        draft.possibleVolume -> null // Existing row already explains the 100 ml concern.
        draft.barcode == null && draft.brand == null -> stringResource(R.string.nutrition_catalog_average)
        listOf(draft.kcal, draft.protein, draft.fat, draft.carbs).any { it == null } ->
            stringResource(R.string.nutrition_catalog_missing)
        else -> null
    }
    return listOfNotNull(preparation, status).joinToString(" · ").ifBlank { null }
}

/** Warning is advisory. Save remains available after explicit editing/confirmation;
 * provider kcal is never "fixed" by a formula or auto-converted. */
@Composable
internal fun CatalogQualityNotice(draft: CatalogFoodDraft?, edited: Nutrients?) {
    val importedIssue = draft?.let(::catalogQualityIssue)
    val context = draft?.energyContext?.copy(energyKjKcal = null) ?: CatalogEnergyContext()
    val issue = importedIssue ?: edited?.let { catalogQualityIssue(it, context) } ?: return
    val resource = when (issue) {
        CatalogQualityIssue.MACRO_MASS -> R.string.nutrition_catalog_mass_warning
        CatalogQualityIssue.ENERGY_MISMATCH -> R.string.nutrition_catalog_energy_warning
        CatalogQualityIssue.CONFLICTING_RECORDS -> R.string.nutrition_catalog_conflict_warning
    }
    Text(stringResource(resource), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
}
