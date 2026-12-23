package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.measureGrams
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import java.math.BigDecimal
import java.math.RoundingMode

/** Quantities are a convenient display/input, never a restriction on the mass stored in the diary.
 * A quick unit choice explicitly picks one piece/pack/serving. Grams and ml are continuous. */
internal data class PortionAmount(
    val text: String,
    val measure: PortionMeasure = PortionMeasure.GRAMS,
    private val preservedGrams: Double? = null,
) {
    fun grams(preferences: ProductPreferences): Double? = preservedGrams ?: measureGrams(
        text.replace(',', '.').toDoubleOrNull(),
        measure,
        preferences,
    )

    fun edit(text: String): PortionAmount = copy(text = text, preservedGrams = null)

    fun choose(unit: PortionMeasure, preferences: ProductPreferences): PortionAmount {
        if (unit == measure || preferences.gramsPerUnit(unit) == null) return this
        if (unit != PortionMeasure.GRAMS && unit != PortionMeasure.ML) return PortionAmount("1", unit)
        val mass = grams(preferences)
        val converted = mass?.div(requireNotNull(preferences.gramsPerUnit(unit)))
        // Rounding is display-only, so switching units never changes an exact measured mass.
        return PortionAmount(converted?.takeIf(Double::isFinite)?.let {
            BigDecimal.valueOf(it).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        }.orEmpty(), unit, mass)
    }

    fun applyUnit(unit: PortionMeasure): PortionAmount = PortionAmount(if (unit == PortionMeasure.ML) "100" else "1", unit)
}

internal fun portionPreferences(saved: ProductPreferences, draft: CatalogFoodDraft?, temporary: Map<PortionMeasure, Double>): ProductPreferences =
    temporary.entries.fold(saved.copy(servingGrams = saved.servingGrams ?: draft?.servingGrams?.takeIf { runCatching { validGrams(it) }.isSuccess },
        packageGrams = saved.packageGrams ?: draft?.packageGrams?.takeIf { runCatching { validGrams(it) }.isSuccess })) { pref, (unit, factor) -> pref.withMeasure(unit, factor) }

internal fun isCatalogSuggestion(unit: PortionMeasure, saved: ProductPreferences, draft: CatalogFoodDraft?, temporary: Map<PortionMeasure, Double>): Boolean {
    if (unit in temporary || saved.gramsPerUnit(unit) != null) return false
    return when (unit) {
        PortionMeasure.SERVING -> draft?.servingGrams != null
        PortionMeasure.PACKAGE -> draft?.packageGrams != null
        else -> false
    }
}
