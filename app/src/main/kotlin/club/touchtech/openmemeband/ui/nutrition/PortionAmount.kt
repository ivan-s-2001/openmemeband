package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.measureGrams
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import java.math.BigDecimal
import java.math.RoundingMode

/** Quantities are a convenient display/input, never a restriction on the mass stored in the diary.
 * Typed quantity remains when choosing a unit. The initial untouched gram default never turns into 100 packs. */
internal data class PortionAmount(
    val text: String,
    val measure: PortionMeasure = PortionMeasure.GRAMS,
    private val preservedGrams: Double? = null,
    private val enteredQuantity: Boolean = false,
) {
    fun grams(preferences: ProductPreferences): Double? = preservedGrams ?: measureGrams(
        text.replace(',', '.').toDoubleOrNull(),
        measure,
        preferences,
    )

    fun edit(text: String): PortionAmount = copy(text = text, preservedGrams = null, enteredQuantity = true)

    fun choose(unit: PortionMeasure, preferences: ProductPreferences): PortionAmount {
        if (unit == measure || preferences.gramsPerUnit(unit) == null) return this
        // Explicitly typed quantities are intentionally interpreted in the selected unit.
        // Suggestions (100 g/recent mass) are not counts and must not become 100 packages.
        if (enteredQuantity) return PortionAmount(text, unit, enteredQuantity = true)
        if (unit != PortionMeasure.GRAMS && unit != PortionMeasure.ML) return PortionAmount("1", unit)
        val mass = grams(preferences)
        val converted = mass?.div(requireNotNull(preferences.gramsPerUnit(unit)))
        // Rounding is display-only, so switching units never changes an exact measured mass.
        return PortionAmount(converted?.takeIf(Double::isFinite)?.let {
            BigDecimal.valueOf(it).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        }.orEmpty(), unit, mass)
    }

    fun applyUnit(unit: PortionMeasure): PortionAmount =
        if (enteredQuantity) PortionAmount(text, unit, enteredQuantity = true)
        else PortionAmount(if (unit == PortionMeasure.ML) "100" else "1", unit)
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

/** Primitive saved state holds only staged editor preferences. */
internal fun encodeProductPreferences(value: ProductPreferences): List<String> = listOf(value.favorite.toString(), value.customName.orEmpty()) +
    PortionMeasure.entries.filter { it != PortionMeasure.GRAMS }.map { value.gramsPerUnit(it)?.toString().orEmpty() }

internal fun decodeProductPreferences(values: List<String>): ProductPreferences? = runCatching {
    val units = PortionMeasure.entries.filter { it != PortionMeasure.GRAMS }
    require(values.size == units.size + 2)
    var result = ProductPreferences(favorite = values[0].toBooleanStrict())
    for ((index, unit) in units.withIndex()) {
        val grams = values[index + 2].takeIf(String::isNotBlank)?.toDouble()
        result = if (unit == PortionMeasure.CUSTOM) result.withCustom(values[1].ifBlank { null }, grams)
        else result.withMeasure(unit, grams)
    }
    result
}.getOrNull()
