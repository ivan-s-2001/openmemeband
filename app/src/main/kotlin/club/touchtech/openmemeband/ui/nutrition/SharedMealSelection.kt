package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.MealCopyLine
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.validGrams

/** An index identifies each line, even two portions with identical names and original amounts. */
internal data class SharedMealLine(val index: Int, val selected: Boolean, val grams: String)

internal fun initialSharedMealLines(portions: List<FoodEntry>): List<SharedMealLine> =
    portions.mapIndexed { i, item -> SharedMealLine(i, true, java.math.BigDecimal.valueOf(item.grams).stripTrailingZeros().toPlainString()) }

internal fun parseSharedGrams(value: String): Double? = value.trim().replace(',', '.').toDoubleOrNull()?.let {
    runCatching { validGrams(it) }.getOrNull()
}

/** Invalid selected items invalidate the whole confirmation; unselected lines are ignored.
 * Detached diary copies never carry the sender's entry ID, product ID or stock-batch relation.
 */
internal fun selectedSharedMeal(portions: List<FoodEntry>, lines: List<SharedMealLine>): List<FoodEntry>? {
    if (lines.size != portions.size || lines.map { it.index } != portions.indices.toList()) return null
    val selected = lines.filter { it.selected }
    if (selected.isEmpty()) return null
    return selected.map { line ->
        val grams = parseSharedGrams(line.grams) ?: return null
        portions[line.index].copy(id = 0, productId = null, batchId = null, grams = grams, catalogSource = null, catalogSourceId = null)
    }
}

internal fun sharedMealTotal(entries: List<FoodEntry>): Nutrients =
    entries.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients }

internal fun selectedRepeatedEntries(entries: List<FoodEntry>, lines: List<SharedMealLine>): List<FoodEntry>? {
    if (entries.size != lines.size || lines.map { it.index } != entries.indices.toList()) return null
    if (entries.any { it.id <= 0 } || entries.map { it.id }.distinct().size != entries.size) return null
    val selected = lines.filter { it.selected }
    if (selected.isEmpty()) return null
    return selected.map {
        val grams = parseSharedGrams(it.grams) ?: return null
        entries[it.index].copy(grams = grams)
    }
}

/** Preserve the source snapshot for the transaction's stale-source check, not merely its edited copy. */
internal fun selectedMealCopyLines(entries: List<FoodEntry>, lines: List<SharedMealLine>): List<MealCopyLine>? {
    val selected = selectedRepeatedEntries(entries, lines) ?: return null
    val originals = entries.associateBy { it.id }
    return selected.map { MealCopyLine(originals.getValue(it.id), it.grams) }
}
