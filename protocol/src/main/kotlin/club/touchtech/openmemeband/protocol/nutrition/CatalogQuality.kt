package club.touchtech.openmemeband.protocol.nutrition

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

public enum class FoodPreparation { RAW, COOKED }

public enum class CatalogQualityIssue { MACRO_MASS, ENERGY_MISMATCH, CONFLICTING_RECORDS }

/** Only for plausibility checks on unconfirmed catalogue drafts. Nothing here is fabricated or
 * written to the user's nutrient totals. OFF alcohol may be volume-based, so it is only a hint. */
public data class CatalogEnergyContext(
    public val energyKjKcal: Double? = null,
    public val fiberGrams: Double? = null,
    public val polyolsGrams: Double? = null,
    public val possibleAlcohol: Boolean = false,
)

private val decimalComma = Regex("""(?<=\d),(?=\d)""")
private val labelPeriod = Regex("""(?<!\d)\.|\.(?!\d)""")
private val labelSeparator = Regex("""[^\p{L}\p{N}.%]+""")
private val percentSpacing = Regex("""\s+%""")

internal fun normalizeFoodText(value: String): String = decodeCatalogLabel(value).lowercase(Locale.ROOT).replace('ё', 'е')
    .replace(decimalComma, ".").replace(labelPeriod, " ").replace(labelSeparator, " ").trim()
    .replace(percentSpacing, "%")

private val rawWords = Regex("""(?:^|\s)(?:raw|uncooked|сыр(?:ой|ая|ое|ые|ого|ую|ых|ым|ыми)|неприготовленн\p{L}*)(?=\s|$)""")
private val cookedWords = Regex("""(?:^|\s)(?:cooked|boiled|fried|steamed|baked|roasted|grilled|на гриле|(?:(?:от)?варенн?|отварн|жаренн?|запеченн?|приготовленн)(?:ый|ая|ое|ые|ого|ую|ых|ым|ыми|ой|ом|ому))(?=\s|$)""")
private val dryWords = Regex("""(?:^|\s)(?:dry|сух(?:ой|ая|ое|ие|ого|ую|их|им|ими))(?=\s|$)""")
private val stapleWords = Regex("""(?:^|\s)(?:rice|buckwheat|pasta|oats|lentils|millet|quinoa|рис|гречк\p{L}*|макарон\p{L}*|овсян\p{L}*|чечевиц\p{L}*|пшен\p{L}*|киноа)(?=\s|$)""")
private val alcoholWords = Regex("""(?:^|\s)(?:beer|wine|whisky|whiskey|vodka|spirits|rum|gin|cider|liqueur|пив\p{L}*|вин[оа]|водк\p{L}*|виски|ликер\p{L}*|коньяк\p{L}*|сидр\p{L}*)(?=\s|$)""")

/** Don't guess cooking state from ordinary product names, density, packaging, or words such as
 * "ready": a dry mix, cheese and a prepared dish can all be ready to use. */
public fun foodPreparation(name: String, categories: List<String> = emptyList()): FoodPreparation? {
    val normalized = normalizeFoodText(name)
    // An explicit negation is not positive proof of the opposite preparation.
    if (Regex("""(?:^|\s)(?:не|not)\s+(?:raw|cooked|сыр\p{L}*|(?:от)?варен\p{L}*)(?=\s|$)""").containsMatchIn(normalized)) return null
    val raw = rawWords.containsMatchIn(normalized) || (dryWords.containsMatchIn(normalized) && stapleWords.containsMatchIn(normalized)) ||
        categories.any { it.startsWith("en:raw-") || it.startsWith("en:uncooked-") }
    val cooked = cookedWords.containsMatchIn(normalized) || categories.any { it.startsWith("en:cooked-") || it.startsWith("en:boiled-") }
    return when {
        raw && !cooked -> FoodPreparation.RAW
        cooked && !raw -> FoodPreparation.COOKED
        else -> null
    }
}

internal fun alcoholLabel(name: String, categories: List<String> = emptyList()): Boolean =
    alcoholWords.containsMatchIn(normalizeFoodText(name)) ||
        categories.any { it in setOf("en:alcoholic-beverages", "en:beers", "en:wines", "en:spirits", "en:ciders") }

internal fun effectivePreparation(food: CatalogFoodDraft): FoodPreparation? = food.preparation ?: foodPreparation(food.name)

/** Very conservative sanity range, not a recalculation of label kcal. EU and US carbohydrate
 * definitions differ; fibre and sugar alcohols may supply less energy or be listed separately.
 * The unexplained mass can also include fibre, organic acids and alcohol. Do not flag minor
 * rounding/Atwater-factor differences; only substantial contradictions need review. */
public fun catalogQualityIssue(facts: Nutrients, context: CatalogEnergyContext = CatalogEnergyContext()): CatalogQualityIssue? {
    val mass = facts.protein + facts.fat + facts.carbs
    if (!facts.hasPlausibleNutritionMass()) return CatalogQualityIssue.MACRO_MASS
    if (facts.kcal > 950.0) return CatalogQualityIssue.ENERGY_MISMATCH

    val calculated = 4 * facts.protein + 9 * facts.fat + 4 * facts.carbs
    val lowerCarbs = if (context.fiberGrams != null && context.polyolsGrams != null)
        max(0.0, facts.carbs - context.fiberGrams - context.polyolsGrams) * 4 else 0.0
    val minimum = 4 * facts.protein + 9 * facts.fat + lowerCarbs
    val remaining = max(0.0, 100.0 - mass)
    val maximum = calculated + remaining * (if (context.possibleAlcohol) 7.0 else 3.0)
    val labelKcalFromKj = context.energyKjKcal
    if (labelKcalFromKj != null &&
        abs(labelKcalFromKj - facts.kcal) > max(45.0, max(labelKcalFromKj, facts.kcal) * 0.18)) {
        return CatalogQualityIssue.ENERGY_MISMATCH
    }
    if (facts.kcal < minimum - max(35.0, minimum * 0.15) ||
        facts.kcal > maximum + max(35.0, maximum * 0.15)) return CatalogQualityIssue.ENERGY_MISMATCH
    return null
}

public fun catalogQualityIssue(food: CatalogFoodDraft): CatalogQualityIssue? {
    if (food.conflictingNutrition) return CatalogQualityIssue.CONFLICTING_RECORDS
    if (food.possibleVolume) return null
    if (!plausibleNutritionMass(food.protein, food.fat, food.carbs, food.sugars, food.saturatedFat) ||
        listOfNotNull(food.fiber, food.salt).any { !it.isFinite() || it !in 0.0..100.0 })
        return CatalogQualityIssue.MACRO_MASS
    val kcal = food.kcal ?: return null
    if (!kcal.isFinite() || kcal !in 0.0..1_000.0) return CatalogQualityIssue.ENERGY_MISMATCH
    val protein = food.protein ?: return null
    val fat = food.fat ?: return null
    val carbs = food.carbs ?: return null
    return catalogQualityIssue(Nutrients(kcal, protein, fat, carbs), food.energyContext.copy(
        possibleAlcohol = food.energyContext.possibleAlcohol || alcoholLabel(food.name),
    ))
}

private fun comparableFacts(food: CatalogFoodDraft): List<Double?> = listOf(food.kcal, food.protein, food.fat, food.carbs)
private fun comparableExtras(food: CatalogFoodDraft): List<Double?> = listOf(food.fiber, food.sugars, food.salt, food.saturatedFat)

private fun extrasConflict(a: List<Double?>, b: List<Double?>): Boolean =
    a.zip(b).withIndex().any { (index, pair) ->
        val (left, right) = pair
        left != null && right != null &&
            abs(left - right) > max(if (index == 2) 0.1 else 0.2, max(abs(left), abs(right)) * 0.10)
    }

internal fun catalogFactsAgree(a: CatalogFoodDraft, b: CatalogFoodDraft): Boolean =
    a.possibleVolume == b.possibleVolume && !extrasConflict(comparableExtras(a), comparableExtras(b)) && comparableFacts(a).zip(comparableFacts(b)).withIndex().all { (i, pair) ->
        val (left, right) = pair
        left != null && right != null && abs(left - right) <= if (i == 0) 2.0 else 0.2
    }

/** A repeated barcode may have been relabelled; preserve a visible review cue when records
 * materially disagree. Distinct barcodes never merge merely because the brand/name looks alike. */
internal fun catalogFactsConflict(a: CatalogFoodDraft, b: CatalogFoodDraft): Boolean =
    (a.possibleVolume != b.possibleVolume && (comparableFacts(a).all { it != null } || comparableFacts(b).all { it != null })) ||
        (effectivePreparation(a) != null && effectivePreparation(b) != null && effectivePreparation(a) != effectivePreparation(b)) ||
        extrasConflict(comparableExtras(a), comparableExtras(b)) ||
        comparableFacts(a).zip(comparableFacts(b)).withIndex().any { (i, pair) ->
            val (left, right) = pair
            left != null && right != null &&
                abs(left - right) > max(if (i == 0) 20.0 else 2.0, max(abs(left), abs(right)) * 0.10)
        }

/** The edited local label always takes priority for that exact identity; a weaker name+facts
 * match is allowed only for a single barcode-less equivalent, never distinct packages. */
public fun matchingSavedCatalogProduct(products: List<FoodProduct>, draft: CatalogFoodDraft): FoodProduct? {
    val exactBarcode = draft.barcode?.let(::lookupBarcodeKey)
    val byBarcode = exactBarcode?.let { code -> products.filter { it.barcode?.let(::lookupBarcodeKey) == code } }.orEmpty()
    val bySource = products.filter {
        draft.sourceId != null && it.catalogSource == draft.source.name && it.catalogSourceId == draft.sourceId &&
            (exactBarcode == null || it.barcode == null || lookupBarcodeKey(it.barcode) == exactBarcode)
    }
    if (byBarcode.isNotEmpty()) return byBarcode.firstOrNull { it.id > 0 } ?: byBarcode.first()
    if (bySource.isNotEmpty()) return bySource.firstOrNull { it.id > 0 } ?: bySource.first()
    if (exactBarcode != null || draft.possibleVolume || catalogQualityIssue(draft) != null) return null
    return products.filter { saved ->
        if (saved.barcode != null || saved.recipe != null ||
            normalizeFoodText(saved.name) != normalizeFoodText(draft.name) ||
            normalizeFoodText(saved.brand.orEmpty()) != normalizeFoodText(draft.brand.orEmpty()) ||
            foodPreparation(saved.name) != effectivePreparation(draft)) return@filter false
        val facts = saved.facts.per100
        !extrasConflict(comparableExtras(draft), listOf(facts.fiber, facts.sugars, facts.salt, facts.saturatedFat)) &&
            comparableFacts(draft).zip(listOf(facts.kcal, facts.protein, facts.fat, facts.carbs))
                .withIndex().all { (i, values) ->
                    values.first != null &&
                        abs(requireNotNull(values.first) - values.second) <= if (i == 0) 2.0 else 0.2
                }
    }.singleOrNull()
}
