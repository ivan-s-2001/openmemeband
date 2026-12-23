package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import java.math.BigDecimal
import java.time.LocalDate

/** Local, user-confirmed measures only. A null conversion is never guessed from a product name. */
internal enum class PortionMeasure { GRAMS, SERVING, PIECE, PACKAGE, ML }

internal data class ProductPreferences(
    val favorite: Boolean = false,
    val servingGrams: Double? = null,
    val pieceGrams: Double? = null,
    val packageGrams: Double? = null,
    val gramsPerMl: Double? = null,
) {
    init { listOfNotNull(servingGrams, pieceGrams, packageGrams, gramsPerMl).forEach(::validGrams) }

    fun gramsPerUnit(measure: PortionMeasure): Double? = when (measure) {
        PortionMeasure.GRAMS -> 1.0
        PortionMeasure.SERVING -> servingGrams
        PortionMeasure.PIECE -> pieceGrams
        PortionMeasure.PACKAGE -> packageGrams
        PortionMeasure.ML -> gramsPerMl
    }

    fun withMeasure(measure: PortionMeasure, grams: Double?): ProductPreferences = when (measure) {
        PortionMeasure.GRAMS -> this
        PortionMeasure.SERVING -> copy(servingGrams = grams)
        PortionMeasure.PIECE -> copy(pieceGrams = grams)
        PortionMeasure.PACKAGE -> copy(packageGrams = grams)
        PortionMeasure.ML -> copy(gramsPerMl = grams)
    }

    val measures: List<PortionMeasure> get() = PortionMeasure.entries.filter { gramsPerUnit(it) != null }
}

internal fun measureGrams(amount: Double?, measure: PortionMeasure, preferences: ProductPreferences): Double? =
    amount?.let { value ->
        preferences.gramsPerUnit(measure)?.let { factor ->
            // Decimal multiplication avoids a binary floating artefact such as 0.3 × 0.1
            // making a valid milligram-precision ingredient fail the stock validator.
            runCatching { validGrams(BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(factor)).toDouble()) }.getOrNull()
        }
    }

/** A repeated meal is a fresh diary record, not another withdrawal from yesterday's batch.
 * Preserve the local product ID for recents; historical label/KБЖУ are the selected snapshot.
 * Clear family withdrawal identity to avoid confusing an old receipt with a new meal. */
internal fun detachedDiaryCopy(entry: FoodEntry, day: LocalDate, meal: Meal, grams: Double = entry.grams): FoodEntry =
    entry.copy(id = 0, day = day, meal = meal, grams = validGrams(grams), batchId = null,
        productId = entry.productId.takeIf { entry.batchId == null },
        catalogSource = entry.catalogSource.takeUnless { it == "family_local" },
        catalogSourceId = entry.catalogSourceId.takeUnless { entry.catalogSource == "family_local" })

internal fun canTransferDiaryEntry(entry: FoodEntry, day: LocalDate, meal: Meal, today: LocalDate): Boolean =
    entry.id > 0 && !day.isAfter(today) && (entry.day != day || entry.meal != meal)
