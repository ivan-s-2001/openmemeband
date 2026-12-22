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

internal fun normalizeFoodText(value: String): String = decodeCatalogLabel(value).lowercase(Locale.ROOT).replace('ё', 'е')
    .replace(Regex("""(?<=\d),(?=\d)"""), ".")
    .replace(Regex("""(?<!\d)\.|\.(?!\d)"""), " ")
    .replace(Regex("""[^\p{L}\p{N}.%]+"""), " ").trim()
    .replace(Regex("""\s+%"""), "%")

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
    if (mass > 105.0) return CatalogQualityIssue.MACRO_MASS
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
    val gramValues = listOfNotNull(food.protein, food.fat, food.carbs)
    if (gramValues.any { !it.isFinite() || it !in 0.0..100.0 } || gramValues.sum() > 105.0)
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

private fun tokens(value: String): List<String> = value.split(' ').filter(String::isNotBlank)

// Conservative Russian inflection and a few ingredient synonyms. Do not stem numeric
// tokens, percentages, brands or arbitrary short words. No edit-distance guessing.
private fun ingredientToken(word: String): String = when {
    word.matches(Regex("кур(?:ица|ицы|ице|ицу|ицей|иный|иная|иное|иные|иного|иной|иную|иных|иным|иными)")) -> "курица"
    word.matches(Regex("грудк(?:а|и|е|у|ой|ам|ами|ах)")) -> "грудка"
    word.matches(Regex("говядин(?:а|ы|е|у|ой)")) -> "говядина"
    word.matches(Regex("свинин(?:а|ы|е|у|ой)")) -> "свинина"
    word.matches(Regex("картофел(?:ь|я|ю|ем|е)")) -> "картофель"
    word.matches(Regex("яблок(?:о|а|у|ом|е|и|ам|ами|ах)")) -> "яблоко"
    else -> word
}

private fun ingredientTokens(text: String): List<String> = tokens(text).map(::ingredientToken)

private fun ingredientMatches(query: List<String>, label: List<String>, maker: List<String>): Boolean {
    val words = label + maker
    val chickenBreast = ("курица" in query || "грудка" in query) && "курица" in label && "грудка" in label
    return query.all { q ->
        q in words || (q == "филе" && chickenBreast) ||
            (q == "грудка" && "курица" in query && "курица" in label && "филе" in label && label.none { it.startsWith("бедр") })
    }
}

/** Exact product names sort ahead of a brand-only match and prefix search. Word-prefix matching
 * supports partial typing without considering “ирис” to be a match for the ingredient “рис”. */
internal fun gradeFoodMatch(name: String, brand: String?, query: String): Int {
    val label = normalizeFoodText(name)
    val maker = normalizeFoodText(brand.orEmpty())
    val joined = "$label $maker".trim()
    if (query.isBlank()) return 0
    val words = tokens(joined)
    return when {
        label == query -> 8
        joined == query -> 7
        label.startsWith("$query ") -> 6
        maker == query -> 5
        label.startsWith(query) && ('%' !in query || label == query || label.startsWith("$query ")) -> 4
        tokens(query).all { q -> words.any { it == q } } -> 3
        // Numeric units and fat percentages must be exact, not prefixes (5 != 50%).
        tokens(query).all { q -> words.any { it == q || ('%' !in q && it.startsWith(q)) } } -> 2
        ingredientMatches(ingredientTokens(query), ingredientTokens(label), tokens(maker)) -> 2
        else -> 0
    }
}

/** Shared display rank for putting exact remote results ahead of unrelated local suggestions.
 * Keep equal ranks stable so confirmed local labels and recents retain precedence. */
public fun catalogMatchPriority(term: String, name: String, brand: String?, barcode: String?): Int {
    val trimmed = term.trim()
    if (isFoodLookupBarcode(trimmed)) return if (barcode?.let(::lookupBarcodeKey) == lookupBarcodeKey(trimmed)) 10 else 0
    return gradeFoodMatch(name, brand, normalizeFoodText(trimmed))
}

public fun rankSavedCatalogMatches(products: List<FoodProduct>, term: String): List<FoodProduct> {
    val trimmed = term.trim()
    if (trimmed.isEmpty()) return products
    val query = normalizeFoodText(trimmed)
    if (trimmed.all { it in '0'..'9' }) {
        val barcode = trimmed.takeIf(::isFoodLookupBarcode)?.let(::lookupBarcodeKey)
        fun barcodeMatches(product: FoodProduct): Boolean =
            product.barcode?.let { code -> barcode?.let { lookupBarcodeKey(code) == it } ?: code.startsWith(trimmed) } == true
        if (barcode != null || trimmed.length >= 8) return products.filter(::barcodeMatches)
        return products.filter { barcodeMatches(it) || gradeFoodMatch(it.name, it.brand, query) > 0 }
            .sortedByDescending(::barcodeMatches)
    }
    val desiredPreparation = foodPreparation(trimmed)
    return products.filter { gradeFoodMatch(it.name, it.brand, query) > 0 }
        .sortedWith(compareByDescending<FoodProduct> { gradeFoodMatch(it.name, it.brand, query) }
            .thenByDescending { desiredPreparation != null && foodPreparation(it.name) == desiredPreparation })
}

private fun comparableFacts(food: CatalogFoodDraft): List<Double?> = listOf(food.kcal, food.protein, food.fat, food.carbs)

internal fun catalogFactsAgree(a: CatalogFoodDraft, b: CatalogFoodDraft): Boolean =
    a.possibleVolume == b.possibleVolume && comparableFacts(a).zip(comparableFacts(b)).withIndex().all { (i, pair) ->
        val (left, right) = pair
        left != null && right != null && abs(left - right) <= if (i == 0) 2.0 else 0.2
    }

/** A repeated barcode may have been relabelled; preserve a visible review cue when records
 * materially disagree. Distinct barcodes never merge merely because the brand/name looks alike. */
internal fun catalogFactsConflict(a: CatalogFoodDraft, b: CatalogFoodDraft): Boolean =
    (a.possibleVolume != b.possibleVolume && (comparableFacts(a).all { it != null } || comparableFacts(b).all { it != null })) ||
        (effectivePreparation(a) != null && effectivePreparation(b) != null && effectivePreparation(a) != effectivePreparation(b)) ||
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
        comparableFacts(draft).zip(listOf(facts.kcal, facts.protein, facts.fat, facts.carbs))
            .withIndex().all { (i, values) ->
                values.first != null &&
                    abs(requireNotNull(values.first) - values.second) <= if (i == 0) 2.0 else 0.2
            }
    }.singleOrNull()
}
