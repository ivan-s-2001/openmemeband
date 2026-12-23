package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import java.time.LocalDate
import java.util.Locale

internal data class MealCopySlot(val day: LocalDate, val meal: Meal)

/** A source snapshot and its independently edited copy quantity. Never mutate the source. */
internal data class MealCopyLine(val original: FoodEntry, val grams: Double) {
    init { require(original.id > 0); validGrams(grams) }
}

internal fun canCopyMeal(source: MealCopySlot, destination: MealCopySlot, today: LocalDate): Boolean =
    source != destination && !source.day.isAfter(today) && !destination.day.isAfter(today)

/** Equality means the same displayed food and exact recorded nutrient/weight facts, independent of
 * catalogue identity or batch receipt. Match multiplicity so two original portions are not collapsed,
 * but a retried copy and a matching pre-existing portion do not create an accidental duplicate. */
private data class CopyFingerprint(
    val name: String, val brand: String, val facts: FoodFacts, val grams: Double,
)

private fun FoodEntry.copyFingerprint(grams: Double = this.grams) =
    CopyFingerprint(name.trim().lowercase(Locale.ROOT), brand.orEmpty().trim().lowercase(Locale.ROOT), facts, grams)

internal fun uncopiedMealLines(lines: List<MealCopyLine>, destination: List<FoodEntry>): List<MealCopyLine> {
    val existing = destination.groupingBy { it.copyFingerprint() }.eachCount().toMutableMap()
    return lines.filter { line ->
        val key = line.original.copyFingerprint(line.grams)
        val count = existing[key] ?: 0
        if (count > 0) existing[key] = count - 1
        count == 0
    }
}

internal fun validateMealCopy(source: MealCopySlot, destination: MealCopySlot, today: LocalDate, lines: List<MealCopyLine>) {
    require(canCopyMeal(source, destination, today))
    require(lines.isNotEmpty() && lines.map { it.original.id }.distinct().size == lines.size)
    require(lines.all { it.original.day == source.day && it.original.meal == source.meal })
}

/** Prevent a deleted, moved or edited source row from silently becoming a stale diary copy. */
internal fun validateMealCopySource(lines: List<MealCopyLine>, current: List<FoodEntry>) {
    val originals = current.associateBy { it.id }
    require(lines.all { originals[it.original.id] == it.original }) { "Source meal changed" }
}
