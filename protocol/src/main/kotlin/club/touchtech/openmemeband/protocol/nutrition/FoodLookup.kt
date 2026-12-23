package club.touchtech.openmemeband.protocol.nutrition

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** Public OFF API only. The URL contains a product query/identifier and display language, never diary/profile data. */
public data class FoodLookupQuery(public val url: String, public val barcode: Boolean, public val modernSearch: Boolean = false)

private const val HOST = "https://world.openfoodfacts.org"
private const val FIELDS = "code,product_name,product_name_ru,product_name_en,brands,nutriments,quantity,product_quantity,product_quantity_unit,serving_size,serving_quantity,serving_quantity_unit,categories_tags,countries_tags,obsolete,no_nutrition_data"

public fun foodLookupQuery(query: String, language: String, russianMarket: Boolean = false): FoodLookupQuery? {
    val term = query.trim()
    if (term.length !in 2..120 || term.any(Char::isISOControl)) return null
    val lc = if (isRussianFoodQuery(term, language)) "ru" else "en"
    fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    val fields = encode(FIELDS)
    // OFF's v2 structured search does not implement full text. Its documented v1
    // search handles names, including Cyrillic; the barcode endpoint is v2.
    if (term.all { it in '0'..'9' }) {
        if (!isFoodLookupBarcode(term)) return null
        return FoodLookupQuery("$HOST/api/v2/product/$term.json?fields=$fields&lc=$lc", true)
    }
    // Very short input is useful for filtering on the phone, not for querying the internet.
    if (normalizeFoodText(term).count(Char::isLetterOrDigit) < 3) return null
    val market = if (russianMarket) "&tagtype_0=countries&tag_contains_0=contains&tag_0=Russia" else ""
    return FoodLookupQuery("$HOST/cgi/search.pl?search_terms=${encode(term)}&search_simple=1&action=process&json=1&page=1&page_size=20&fields=$fields&lc=$lc$market", false)
}

/** OFF's documented Search-a-licious full-text API. Normalize into literal words rather than
 * interpreting user-supplied Lucene syntax. Only the optional bounded fallback adds operators. */
private fun modernFoodText(term: String, language: String): String {
    val normalized = normalizeFoodText(term)
    val words = normalized.split(" ")
    val queryText = if (words.size == 2 && "курица" in words && "филе" in words) "куриное филе" else normalized
    // Russian labels normally use a decimal comma.
    return if (isRussianFoodQuery(term, language)) queryText.replace('.', ',') else queryText
}

private fun modernFoodQuery(text: String, term: String, language: String): FoodLookupQuery {
    val fields = "$FIELDS,categories,countries"
    val langs = if (isRussianFoodQuery(term, language)) "ru,en" else "en,ru"
    fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    return FoodLookupQuery("https://search.openfoodfacts.org/search?q=${encode(text)}&langs=${encode(langs)}&page_size=30&fields=${encode(fields)}&boost_phrase=true",
        false, modernSearch = true)
}

public fun foodFullTextQuery(query: String, language: String): FoodLookupQuery? {
    val term = query.trim()
    val legacy = foodLookupQuery(term, language) ?: return null
    if (legacy.barcode) return legacy
    val text = modernFoodText(term, language)
    return text.takeIf(String::isNotBlank)?.let { modernFoodQuery(it, term, language) }
}

/** At most one fallback after an authoritative exact search with no relevant rows.
 * The Lucene query is generated, not passed through: all terms stay required, numeric labels
 * stay literal, and only meaningful alphabetic words use trailing wildcard or edit fuzziness. */
public fun foodFuzzyTextQuery(query: String, language: String): FoodLookupQuery? {
    val term = query.trim()
    val primary = foodFullTextQuery(term, language) ?: return null
    if (primary.barcode) return null
    val words = modernFoodText(term, language).split(' ').filter(String::isNotBlank)
    if (words.size !in 1..6 || words.any { it.length > 40 }) return null
    val alternatives = words.map { word ->
        if (word.length >= 3 && word.all(Char::isLetter)) {
            val edits = if (word.length >= 7) 2 else 1
            "($word OR $word* OR $word~$edits)"
        } else word
    }
    if (alternatives == words) return null
    return modernFoodQuery(alternatives.joinToString(" AND "), term, language)
}

public enum class FoodCatalogSource { OPEN_FOOD_FACTS, STEBI }

/** Optional fields preserve uncertainty. A draft is never a logged/saved product until confirmed. */
public data class CatalogFoodDraft(
    public val name: String,
    public val barcode: String?,
    public val brand: String?,
    public val kcal: Double?,
    public val protein: Double?,
    public val fat: Double?,
    public val carbs: Double?,
    /** The database may use per 100 ml; our gram-only diary must not import these silently. */
    public val possibleVolume: Boolean,
    public val source: FoodCatalogSource = FoodCatalogSource.OPEN_FOOD_FACTS,
    public val sourceId: String? = barcode,
    /** Market is explicitly reported by a provider, not inferred from a Cyrillic label. */
    public val marketRussia: Boolean = false,
    /** Explicit label/taxonomy evidence only; never inferred from kcal or a food category such as rice. */
    public val preparation: FoodPreparation? = null,
    public val energyContext: CatalogEnergyContext = CatalogEnergyContext(),
    public val conflictingNutrition: Boolean = false,
    /** Explicit label mass only, never inferred from volume, count or food name. */
    public val packageGrams: Double? = null,
    public val servingGrams: Double? = null,
    public val sugars: Double? = null,
    public val salt: Double? = null,
    public val saturatedFat: Double? = null,
) {
    public val fiber: Double? get() = energyContext.fiberGrams
}

/** Provider labels are plain text, not HTML. Decode only character entities (not markup).
 * A bounded second pass fixes common double-escaped API labels without repeatedly interpreting text. */
public fun decodeCatalogLabel(value: String): String {
    if ('&' !in value) return value
    var result = value
    repeat(2) {
        val next = catalogEntity.replace(result) { match ->
            val entity = match.groupValues[1]
            val numeric = when {
                entity.startsWith("#x", ignoreCase = true) -> entity.drop(2).toIntOrNull(16)
                entity.startsWith("#") -> entity.drop(1).toIntOrNull()
                else -> null
            }
            if (entity.startsWith("#")) {
                if (numeric == null || !Character.isValidCodePoint(numeric) || numeric in 0xD800..0xDFFF ||
                    Character.isISOControl(numeric)) match.value
                else if (numeric == 160 || numeric == 8239) " " else String(Character.toChars(numeric))
            } else catalogNamedEntities[entity.lowercase(Locale.ROOT)] ?: match.value
        }
        if (next == result) return result
        result = next
    }
    return result
}

private val catalogEntity = Regex("&(#(?:[xX][0-9a-fA-F]{1,6}|[0-9]{1,7})|[A-Za-z][A-Za-z0-9]{1,12});")
private val catalogNamedEntities = mapOf(
    "quot" to '"'.toString(), "apos" to "'", "amp" to "&", "lt" to "<", "gt" to ">", "nbsp" to " ",
    "laquo" to "«", "raquo" to "»", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’",
    "ndash" to "–", "mdash" to "—", "hellip" to "…", "middot" to "·", "times" to "×",
    "reg" to "®", "trade" to "™", "copy" to "©", "deg" to "°",
)

/** Use standard per-100 units for unprepared product; no fallback to arbitrary serving values. */
public fun foodLookupDraft(product: Map<String, Any?>, nutriments: Map<String, Any?>,
    categories: List<String>, language: String, countries: List<String> = emptyList()): CatalogFoodDraft? {
    fun clean(value: Any?): String? = (value as? String)?.trim()?.takeIf {
        it.isNotBlank() && !it.equals("null", true)
    }?.filterNot(Char::isISOControl)?.trim()?.takeIf(String::isNotEmpty)
    fun flag(value: Any?): Boolean = value == true || (value as? Number)?.toInt() == 1 ||
        clean(value)?.lowercase(Locale.ROOT) in setOf("1", "on", "true", "yes")
    if (flag(product["obsolete"])) return null
    val preferred = if (language.lowercase(Locale.ROOT).startsWith("ru")) "product_name_ru" else "product_name_en"
    fun label(value: Any?): String? = clean(value)?.let(::decodeCatalogLabel)?.trim()?.takeIf(String::isNotEmpty)
    val rawName = label(product[preferred]) ?: label(product["product_name"]) ?: label(product["product_name_en"]) ?: return null
    val brand = label(product["brands"])?.take(100)
    val barcode = clean(product["code"])?.takeIf { it.matches(Regex("[0-9]{8,14}")) }
    val units = listOf(product["product_quantity_unit"], product["serving_quantity_unit"]).mapNotNull(::clean)
        .map { it.lowercase(Locale.ROOT) }
    val volume = units.any { it in setOf("ml", "cl", "dl", "l", "fl oz", "мл", "л") } ||
        categories.any { it == "en:beverages" || it == "en:liquid-foods" } ||
        clean(product["quantity"])?.let { Regex("(?iu)[0-9]\\s*(?:ml|cl|dl|l|мл|л)(?:$|[^\\p{L}])").containsMatchIn(it) } == true
    val packageMass = labelMass(product["product_quantity"], product["product_quantity_unit"], product["quantity"])
    val servingMass = labelMass(product["serving_quantity"], product["serving_quantity_unit"], product["serving_size"])
    val usable = !volume && !flag(product["no_nutrition_data"])
    fun nutrient(field: String, max: Double): Double? {
        if (!usable) return null
        val raw = nutriments[field]
        val numeric = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            else -> null
        }
        return numeric?.takeIf { it.isFinite() && it in 0.0..max }
    }
    val kcal = nutrient("energy-kcal_100g", 1_000.0)
        ?: (nutrient("energy-kj_100g", 4_184.0) ?: nutrient("energy_100g", 4_184.0))?.div(4.184)
    return CatalogFoodDraft(rawName.take(120), barcode, brand, kcal, nutrient("proteins_100g", 100.0),
        nutrient("fat_100g", 100.0), nutrient("carbohydrates_100g", 100.0), volume,
        packageGrams = packageMass, servingGrams = servingMass,
        sugars = nutrient("sugars_100g", 100.0), salt = nutrient("salt_100g", 100.0), saturatedFat = nutrient("saturated-fat_100g", 100.0),
        marketRussia = countries.any { it == "en:russia" },
        preparation = foodPreparation(rawName, categories),
        energyContext = CatalogEnergyContext(
            energyKjKcal = nutrient("energy-kj_100g", 4_184.0)?.div(4.184),
            fiberGrams = nutrient("fiber_100g", 100.0),
            polyolsGrams = nutrient("polyols_100g", 100.0),
            possibleAlcohol = nutrient("alcohol_100g", 100.0)?.let { it > 0 } == true || alcoholLabel(rawName, categories),
        ))
}

/** Strict single weight; contradictory or composite labels require manual confirmation. */
private fun labelMass(quantity: Any?, unit: Any?, label: Any?): Double? {
    fun inGrams(value: Double?, rawUnit: String?): Double? {
        val factor = when (rawUnit?.trim()?.lowercase(Locale.ROOT)) {
            "g", "г", "гр" -> 1.0
            "kg", "кг" -> 1_000.0
            else -> return null
        }
        return value?.times(factor)?.takeIf { it.isFinite() && it > 0 && it <= 100_000 }
    }
    fun parse(value: Any?): Double? = value?.toString()?.trim()?.replace(',', '.')?.toDoubleOrNull()
    val structured = inGrams(parse(quantity), unit as? String)
    val raw = (label as? String)?.trim()?.trimEnd('℮')?.trim()?.takeIf(String::isNotEmpty)
    val parsed = raw?.let { Regex("""(?iu)^([0-9]+(?:[.,][0-9]+)?)\s*(kg|кг|g|гр\.?|г)\s*$""").matchEntire(it) }
        ?.let { inGrams(parse(it.groupValues[1]), it.groupValues[2].trimEnd('.')) }
    if (raw != null && parsed == null) return null
    if (unit != null && structured == null && quantity != null) return null
    if (structured != null && parsed != null && kotlin.math.abs(structured - parsed) > 0.001) return null
    // A unit reported as volume/count must never be treated as mass even if text looks like mass.
    if (unit != null && (unit as? String)?.trim()?.lowercase(Locale.ROOT) !in setOf("g", "г", "гр", "kg", "кг")) return null
    return structured ?: parsed
}

public fun isRussianFoodQuery(term: String, language: String): Boolean =
    language.lowercase(Locale.ROOT).startsWith("ru") || term.any { it in 'А'..'я' || it == 'Ё' || it == 'ё' }

private fun cleanCatalogText(value: Any?): String? = (value as? String)?.trim()?.filterNot(Char::isISOControl)
    ?.takeIf { it.isNotBlank() && !it.equals("null", true) }

private fun catalogNumber(value: Any?, max: Double): Double? = when (value) {
    is Number -> value.toDouble()
    is String -> value.toDoubleOrNull()
    else -> null
}?.takeIf { it.isFinite() && it in 0.0..max }

/** stebi.me CC BY 4.0 generic averages: explicitly per 100 g, not package or barcode data. */
public fun stebiFoodDraft(row: Map<String, Any?>): CatalogFoodDraft? {
    val name = cleanCatalogText(row["name"])?.let(::decodeCatalogLabel)?.trim()?.takeIf(String::isNotEmpty)?.take(120) ?: return null
    val id = cleanCatalogText(row["slug"])?.takeIf { it.matches(Regex("[a-z0-9-]{1,120}")) } ?: return null
    return CatalogFoodDraft(name = name, barcode = null, brand = null,
        kcal = catalogNumber(row["kcal"], 1_000.0), protein = catalogNumber(row["protein_g"], 100.0),
        fat = catalogNumber(row["fat_g"], 100.0), carbs = catalogNumber(row["carbs_g"], 100.0),
        possibleVolume = false, source = FoodCatalogSource.STEBI, sourceId = id,
        preparation = foodPreparation(name), energyContext = CatalogEnergyContext(fiberGrams = catalogNumber(row["fibre_g"], 100.0), possibleAlcohol = alcoholLabel(name)))
}

/** Supported product-code lengths. Check digits are enforced by the camera decoder, not
 * manual lookup (some public catalogue entries have packaging/internal code variants). */
public fun isFoodLookupBarcode(term: String): Boolean =
    term.length in setOf(8, 12, 13, 14) && term.all { it in '0'..'9' }

/** Incomplete numeric codes filter local data only, including 9–11 digit prefixes. */
public fun isPartialFoodLookupBarcode(term: String): Boolean =
    term.length in 3..13 && term.all { it in '0'..'9' } && !isFoodLookupBarcode(term)

/** Market-restricted text queries are useful for Cyrillic names; Latin names on a Russian
 * phone still use the global catalogue. Do not spend two quota slots for every name. */
public fun prefersRussianFoodMarket(term: String): Boolean =
    term.any { it in 'А'..'я' || it == 'Ё' || it == 'ё' }

/** GTIN variants with leading zeros refer to the same code. No fuzzy barcode matching. */
public fun lookupBarcodeKey(value: String): String = when {
    isFoodLookupBarcode(value) -> value.padStart(14, '0')
    else -> value
}

private fun CatalogFoodDraft.completeness(): Int = listOf(kcal, protein, fat, carbs).count { it != null }

/** Generic reference rows are included only when they really match the typed name. */
public fun searchReferenceFoods(foods: List<CatalogFoodDraft>, term: String): List<CatalogFoodDraft> {
    val ranker = FoodSearchRanker(term)
    return foods.mapNotNull { item ->
        ranker.priority(item.name, item.brand, item.barcode).takeIf { it > 0 }?.let { item to it }
    }.sortedByDescending { it.second }.map { it.first }
}

/**
 * A generic reference for an abstract recipe slot. Automatic estimates are deliberately exact:
 * ignoring punctuation and spacing (including before %) is safe; substituting another fat
 * percentage, food, brand or preparation is not. Ambiguous results require a user choice.
 */
public fun exactRecipeReference(foods: List<CatalogFoodDraft>, term: String): RecipeEstimate? {
    fun key(text: String): String = normalizeFoodText(text).replace(Regex("""\s*%"""), "%")
    val normalized = key(term)
    if (normalized.isBlank()) return null
    val exact = foods.filter { it.barcode == null && it.brand == null && key(it.name) == normalized }
    if (exact.any { catalogQualityIssue(it) != null } || exact.map(::effectivePreparation).distinct().size > 1) return null
    return exact.mapNotNull { it.asRecipeEstimate() }.distinctBy { it.facts }.singleOrNull()
}

public fun CatalogFoodDraft.asRecipeEstimate(): RecipeEstimate? {
    if (possibleVolume || catalogQualityIssue(this) != null || kcal == null || protein == null || fat == null || carbs == null) return null
    return runCatching { RecipeEstimate(name, FoodFacts(Nutrients(requireNotNull(kcal), requireNotNull(protein), requireNotNull(fat), requireNotNull(carbs), fiber, sugars, salt, saturatedFat)), source.name, sourceId) }.getOrNull()
}

/** Merge by verified identity first, or conservatively by matching label, preparation and facts.
 * Every returned result is a whole source record; never fill one record from another. */
public fun mergeFoodCatalogs(term: String, language: String, candidates: List<CatalogFoodDraft>): List<CatalogFoodDraft> {
    val query = normalizeFoodText(term)
    val russian = isRussianFoodQuery(term, language)
    val requestedPreparation = foodPreparation(term)
    val ranker = FoodSearchRanker(term)
    val sorted = candidates.distinct().mapNotNull { candidate ->
        ranker.priority(candidate.name, candidate.brand, candidate.barcode).takeIf { it > 0 }?.let { candidate to it }
    }.sortedWith(compareByDescending<Pair<CatalogFoodDraft, Int>> { it.second }
        .thenByDescending { requestedPreparation != null && effectivePreparation(it.first) == requestedPreparation }
        .thenByDescending {
            // Unqualified ingredient search keeps raw and prepared references distinct.
            // Raw is the most useful first suggestion for the common breast/fillet ingredient.
            requestedPreparation == null && (query.contains("филе") || query.contains("грудк")) &&
                effectivePreparation(it.first) == FoodPreparation.RAW
        }
        .thenByDescending { russian && it.first.marketRussia }
        .thenByDescending { catalogQualityIssue(it.first) == null }
        .thenByDescending { it.first.completeness() }
        .thenByDescending { it.first.barcode != null }
        .thenByDescending { it.first.source == FoodCatalogSource.OPEN_FOOD_FACTS }).map { it.first }
    val result = mutableListOf<CatalogFoodDraft>()
    for (candidate in sorted) {
        val existing = result.indexOfFirst { item ->
            val leftCode = candidate.barcode?.let(::lookupBarcodeKey)
            val rightCode = item.barcode?.let(::lookupBarcodeKey)
            if (leftCode != null && rightCode != null) leftCode == rightCode else {
                val sameRecord = candidate.source == item.source && candidate.sourceId != null && candidate.sourceId == item.sourceId
                val sameNameAndFacts = normalizeFoodText(candidate.name) == normalizeFoodText(item.name) &&
                    normalizeFoodText(candidate.brand.orEmpty()) == normalizeFoodText(item.brand.orEmpty()) &&
                    catalogFactsAgree(candidate, item)
                val differentPreparation = effectivePreparation(candidate) != effectivePreparation(item)
                !differentPreparation && (sameRecord || sameNameAndFacts)
            }
        }
        if (existing < 0) {
            if (result.size < 30) result.add(candidate)
        } else {
            val old = result[existing]
            val conflict = old.conflictingNutrition || candidate.conflictingNutrition || catalogFactsConflict(old, candidate)
            // Prefer a complete, plausible record for the same identity. Preserve disputes to
            // require label confirmation instead of silently choosing a calorie value.
            val preferred = when {
                candidate.completeness() < old.completeness() -> old
                candidate.completeness() > old.completeness() && (old.barcode == null || candidate.barcode != null) -> candidate
                catalogQualityIssue(old.copy(conflictingNutrition = false)) != null &&
                    catalogQualityIssue(candidate.copy(conflictingNutrition = false)) == null &&
                    (old.barcode == null || candidate.barcode != null) -> candidate
                candidate.barcode != null && old.barcode == null -> candidate
                else -> old
            }
            fun consistentMass(first: Double?, second: Double?, chosen: Double?): Double? =
                if (first != null && second != null && kotlin.math.abs(first - second) > 0.001) null else chosen
            result[existing] = preferred.copy(conflictingNutrition = conflict,
                packageGrams = consistentMass(old.packageGrams, candidate.packageGrams, preferred.packageGrams),
                servingGrams = consistentMass(old.servingGrams, candidate.servingGrams, preferred.servingGrams))
        }
    }
    return result.sortedByDescending { ranker.priority(it.name, it.brand, it.barcode) }.take(30)
}

/** A provider quota: atomically reserve a request or report the earliest permissible wait.
 * The clock is monotonic. A rate-limit response can extend the wait without losing history. */
public class FoodLookupRequestWindow(
    private val maximum: Int = 10,
    private val windowMs: Long = 60_000L,
) {
    init { require(maximum > 0 && windowMs > 0) }

    private val timestamps = ArrayDeque<Long>()
    private var allowedAt: Long? = null

    /** Earliest permitted time, without reserving or consuming a request. */
    @Synchronized public fun waitMillis(nowMs: Long): Long {
        while (timestamps.firstOrNull()?.let { nowMs - it >= windowMs } == true) timestamps.removeFirst()
        val cooldown = allowedAt?.let { (it - nowMs).coerceAtLeast(0L) } ?: 0L
        val windowWait = if (timestamps.size < maximum) 0L else (timestamps.first() + windowMs - nowMs).coerceAtLeast(1L)
        return maxOf(cooldown, windowWait)
    }

    /** Zero means the request was reserved. Otherwise no request was consumed. */
    @Synchronized public fun reserve(nowMs: Long): Long {
        val wait = waitMillis(nowMs)
        if (wait == 0L) timestamps.addLast(nowMs)
        return wait
    }

    public fun enter(nowMs: Long): Boolean = reserve(nowMs) == 0L

    @Synchronized public fun coolDown(nowMs: Long, cooldownMs: Long) {
        require(cooldownMs >= 0)
        allowedAt = maxOf(allowedAt ?: nowMs, nowMs + cooldownMs)
    }
}

/** Transient failures back off without consuming the provider's separate request quota.
 * A success resets the escalation. The clock is monotonic. */
public class FoodLookupBackoff(
    private val firstMs: Long = 5_000L,
    private val maxMs: Long = 60_000L,
) {
    init { require(firstMs > 0 && maxMs >= firstMs) }
    private var nextDelay = firstMs
    private var allowedAt: Long? = null

    @Synchronized public fun waitMillis(nowMs: Long): Long =
        allowedAt?.let { (it - nowMs).coerceAtLeast(0L) } ?: 0L

    @Synchronized public fun failed(nowMs: Long, minimumMs: Long = firstMs): Long {
        val delay = maxOf(nextDelay, minimumMs.coerceIn(firstMs, maxMs))
        allowedAt = maxOf(allowedAt ?: nowMs, nowMs + delay)
        nextDelay = (delay * 2).coerceAtMost(maxMs)
        return waitMillis(nowMs)
    }

    @Synchronized public fun succeeded() {
        nextDelay = firstMs
        allowedAt = null
    }
}

/** Cache endpoint results, not an entire catalogue. Empty authoritative results expire faster.
 * Expired positive results may be shown as explicitly partial while offline, never as a
 * successful fresh answer. Negative results are never reused stale. RAM is still LRU-bounded. */
public class FoodLookupCache<K, V : Any>(
    private val maxEntries: Int = 64,
    private val positiveTtlMs: Long = 10 * 60_000L,
    private val negativeTtlMs: Long = 90_000L,
    private val stalePositiveTtlMs: Long = 0L,
) {
    init { require(maxEntries > 0 && positiveTtlMs > 0 && negativeTtlMs > 0 && stalePositiveTtlMs >= 0) }

    private class Entry<V>(val value: V, val expiresAt: Long, val usableUntil: Long, val positive: Boolean)
    private val entries = LinkedHashMap<K, Entry<V>>(maxEntries, 0.75f, true)

    @Synchronized public fun get(key: K, nowMs: Long): V? {
        val entry = entries[key] ?: return null
        if (nowMs >= entry.usableUntil) entries.remove(key)
        return entry.value.takeIf { nowMs < entry.expiresAt }
    }

    /** Positive snapshot for local filtering of previously requested names/codes, even offline. */
    @Synchronized public fun positiveValues(nowMs: Long): List<V> {
        entries.entries.removeAll { nowMs >= it.value.usableUntil }
        return entries.values.filter { it.positive }.map { it.value }
    }

    /** Call only when the provider supplied a valid successful or authoritative not-found reply. */
    @Synchronized public fun put(key: K, value: V, empty: Boolean, nowMs: Long) {
        val expiresAt = nowMs + if (empty) negativeTtlMs else positiveTtlMs
        entries[key] = Entry(value, expiresAt, expiresAt + if (empty) 0L else stalePositiveTtlMs, !empty)
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
    }
}

/** Language/market remain part of the key; whitespace/case and padded GTIN variants are equivalent. */
public data class FoodLookupCacheKey(
    public val term: String,
    public val language: String,
    public val russianMarket: Boolean,
)

public fun foodLookupCacheKey(term: String, language: String, russianMarket: Boolean = false): FoodLookupCacheKey? {
    val query = foodLookupQuery(term, language, russianMarket) ?: return null
    val normalized = if (query.barcode) lookupBarcodeKey(term.trim())
    else term.trim().lowercase(Locale.ROOT).replace('ё', 'е').replace(Regex("""\s+"""), " ")
    return FoodLookupCacheKey(normalized, if (isRussianFoodQuery(term, language)) "ru" else "en",
        russianMarket && !query.barcode)
}

/** Retry-After accepts either a delay in seconds or an RFC 1123 HTTP date. */
public fun foodRetryAfterMillis(value: String?, wallClockMs: Long, defaultMs: Long = 30_000L): Long {
    val text = value?.trim().orEmpty()
    val seconds = text.toLongOrNull()?.takeIf { it >= 0L }
    if (seconds != null) return seconds.coerceAtMost(365L * 24 * 60 * 60) * 1_000L
    val date = runCatching {
        java.time.ZonedDateTime.parse(text, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.getOrNull()
    return date?.let { (it - wallClockMs).coerceAtLeast(0L).coerceAtMost(365L * 24 * 60 * 60 * 1_000) } ?: defaultMs
}
