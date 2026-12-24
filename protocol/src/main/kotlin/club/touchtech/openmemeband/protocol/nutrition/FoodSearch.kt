package club.touchtech.openmemeband.protocol.nutrition

import java.text.Normalizer
import kotlin.math.abs

private fun normalizeSearchText(value: String): String {
    val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
    val folded = buildString {
        var latin = false
        for (char in decomposed) {
            when (Character.getType(char)) {
                Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() ->
                    if (!latin) append(char)
                else -> {
                    latin = Character.UnicodeScript.of(char.code) == Character.UnicodeScript.LATIN
                    append(char)
                }
            }
        }
    }
    return normalizeFoodText(Normalizer.normalize(folded, Normalizer.Form.NFC))
}

private fun tokens(value: String): List<String> = value.split(' ').filter(String::isNotBlank)

// Conservative inflections/ingredient synonyms; numeric values and labels are never stemmed.
private val ingredientForms = listOf(
    Regex("кур(?:ица|ицы|ице|ицу|ицей|иный|иная|иное|иные|иного|иной|иную|иных|иным|иными)") to "курица",
    Regex("грудк(?:а|и|е|у|ой|ам|ами|ах)") to "грудка",
    Regex("говядин(?:а|ы|е|у|ой)") to "говядина",
    Regex("свинин(?:а|ы|е|у|ой)") to "свинина",
    Regex("картофел(?:ь|я|ю|ем|е)") to "картофель",
    Regex("яблок(?:о|а|у|ом|е|и|ам|ами|ах)") to "яблоко",
)

/** FTS may have no shared trigram with a three-letter transposition. Bound the fallback
 * to these two exact words; the common ranker still decides whether a record is relevant. */
public fun shortFoodTypoAlternatives(word: String): List<String> {
    if (word.length != 3 || !word.all(Char::isLetter)) return emptyList()
    return listOf("${word[1]}${word[0]}${word[2]}", "${word[0]}${word[2]}${word[1]}").filter { it != word }.distinct()
}

private fun ingredientToken(word: String): String = ingredientForms.firstOrNull { it.first.matches(word) }?.second ?: word

private fun ingredientMatches(query: List<String>, label: List<String>, maker: List<String>): Boolean {
    val words = label + maker
    val chickenBreast = ("курица" in query || "грудка" in query) && "курица" in label && "грудка" in label
    return query.all { q ->
        q in words || (q == "филе" && chickenBreast) ||
            (q == "грудка" && "курица" in query && "курица" in label && "филе" in label && label.none { it.startsWith("бедр") })
    }
}

private fun trigrams(word: String): Set<String> = "^$word$".windowed(3).toSet()

private fun trigramOverlap(reference: Set<String>, candidate: String): Int {
    val other = trigrams(candidate)
    if (reference.isEmpty() || other.isEmpty()) return 0
    return 100 * 2 * reference.count { it in other } / (reference.size + other.size)
}

/** Restricted Damerau–Levenshtein: insertion, deletion, substitution, adjacent transposition.
 * Three rows, length/diagonal bound; no quadratic matrix for long labels or a batch of products. */
internal fun boundedFoodEditDistance(left: String, right: String, limit: Int): Int {
    if (abs(left.length - right.length) > limit) return limit + 1
    val over = limit + 1
    var prevPrev = IntArray(right.length + 1) { over }
    var prev = IntArray(right.length + 1) { it.coerceAtMost(over) }
    var row = IntArray(right.length + 1) { over }
    for (i in 1..left.length) {
        row.fill(over)
        row[0] = i.coerceAtMost(over)
        var minimum = row[0]
        for (j in maxOf(1, i - limit)..minOf(right.length, i + limit)) {
            var cost = minOf(prev[j] + 1, row[j - 1] + 1, prev[j - 1] + if (left[i - 1] == right[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && left[i - 1] == right[j - 2] && left[i - 2] == right[j - 1])
                cost = minOf(cost, prevPrev[j - 2] + 1)
            row[j] = cost.coerceAtMost(over)
            minimum = minOf(minimum, row[j])
        }
        // A transposition can look worse at its intermediate row; only stop after
        // two consecutive impossible rows. The bounded diagonal already limits work.
        if (minimum > limit && prev.all { it > limit }) return over
        val reusable = prevPrev
        prevPrev = prev
        prev = row
        row = reusable
    }
    return prev[right.length]
}

private fun numericToken(word: String): Boolean = word.any { it.isDigit() || it == '%' || it == '.' }
private val numericLiteral = Regex("""[0-9]+(?:\.[0-9]+)?%?""")
private fun sameNumeric(query: String, word: String): Boolean {
    if (query == word) return true
    if (query.endsWith('%') && !word.endsWith('%')) return false
    if (!numericLiteral.matches(query) || !numericLiteral.matches(word)) return false
    val left = query.removeSuffix("%").toBigDecimalOrNull() ?: return false
    val right = word.removeSuffix("%").toBigDecimalOrNull() ?: return false
    return left.compareTo(right) == 0
}

private class SearchWord(val text: String) {
    val numeric = numericToken(text)
    val letters = text.all(Char::isLetter)
    val budget = if (!letters || text.length !in 4..40) 0 else if (text.length >= 7) 2 else 1
    val grams = if (budget > 0) trigrams(text) else emptySet()

    fun prefix(word: String): Boolean = if (numeric) sameNumeric(text, word) else word.startsWith(text)

    fun score(word: String): Int {
        if (text == word || (numeric && sameNumeric(text, word))) return 100
        if (numeric) return 0
        if (word.startsWith(text)) return 83
        // Three-letter ingredients are intentionally word-boundary-only (рис != ирис).
        // Longer interior fragments are useful for partial brand and product names.
        if (text.length >= 4 && text in word && !numericToken(word)) return 65
        // For three letters only an adjacent transposition is a useful typo correction.
        // Do not match insertions/deletions/substitutions in short ingredient names.
        if (text.length == 3 && letters && word.length == 3 && (
                (text[1] == word[0] && text[0] == word[1] && text[2] == word[2]) ||
                    (text[0] == word[0] && text[2] == word[1] && text[1] == word[2])
                )) return 35
        if (budget == 0 || !word.all(Char::isLetter) || word.length > 44) return 0
        if (abs(text.length - word.length) <= budget) {
            val edits = boundedFoodEditDistance(text, word, budget)
            if (edits <= budget) return 45 - edits * 8 + trigramOverlap(grams, word) / 10
        }
        // A misspelt partially typed word can match a longer word, but only with
        // substantial shared three-letter evidence; rank it below a full-word correction.
        if (text.length < 5 || word.length <= text.length + 1) return 0
        val best = (maxOf(4, text.length - budget)..minOf(word.length - 1, text.length + budget)).maxOfOrNull { length ->
            val start = word.substring(0, length)
            val overlap = trigramOverlap(grams, start)
            if (overlap < 25 || boundedFoodEditDistance(text, start, budget) > budget) 0 else 15 + overlap / 10
        } ?: 0
        return best
    }
}

/** A prepared query, reused across saved records, references, cached records and provider hits.
 * Exact matches precede prefixes, complete words, synonyms, interior fragments and typos.
 * Every typed word must match; never guess amounts, fat percentages or product codes. */
internal class FoodSearchRanker(term: String) {
    private val trimmed = term.trim()
    private val query = normalizeSearchText(trimmed)
    private val words = tokens(query).map(::SearchWord)
    private val ingredientQuery = words.map { ingredientToken(it.text) }
    private val digitsOnly = trimmed.isNotEmpty() && trimmed.all { it in '0'..'9' }
    private val barcodeKey = trimmed.takeIf(::isFoodLookupBarcode)?.let(::lookupBarcodeKey)

    fun priority(name: String, brand: String?, barcode: String?): Int {
        if (barcodeKey != null) return if (barcode?.let(::lookupBarcodeKey) == barcodeKey) 2_000 else 0
        if (digitsOnly && barcode != null) {
            if (barcode == trimmed) return 2_000
            // A partial numeric code can select a local/known code prefix. Never
            // fuzzy-match or send it to the external barcode endpoint.
            if (isPartialFoodLookupBarcode(trimmed) && barcode.startsWith(trimmed)) return 1_500
        }
        if (digitsOnly && trimmed.length >= 8) return 0
        if (words.isEmpty()) return 0
        val label = normalizeSearchText(name)
        val maker = normalizeSearchText(brand.orEmpty())
        val joined = "$label $maker".trim()
        val labelWords = tokens(label)
        val makerWords = tokens(maker)
        val allWords = labelWords + makerWords
        if (label == query) return 1_000
        if (joined == query || "$maker $label".trim() == query) return 980
        if (label.startsWith("$query ")) return 960
        if (maker == query) return 900
        val last = words.lastIndex
        if (labelWords.size >= words.size && words.indices.all { i ->
                if (i == last) words[i].prefix(labelWords[i]) else words[i].text == labelWords[i]
            }) return 850
        if (words.all { q -> allWords.any { q.text == it || (q.numeric && sameNumeric(q.text, it)) } }) return 820

        // Complete and prefix matches take precedence over ingredient synonyms and fuzzy words.
        if (words.all { q -> allWords.any(q::prefix) }) return 740 + labelWords.count { candidate -> words.any { it.prefix(candidate) } }.coerceAtMost(20)
        if (ingredientMatches(ingredientQuery, labelWords.map(::ingredientToken), makerWords)) return 650
        val scores = words.map { q ->
            // A matched product word wins over an otherwise equal brand word.
            val labelScore = labelWords.maxOfOrNull(q::score) ?: 0
            val brandScore = ((makerWords.maxOfOrNull(q::score) ?: 0) - 2).coerceAtLeast(0)
            maxOf(labelScore, brandScore)
        }
        val weakest = scores.minOrNull() ?: return 0
        if (weakest == 0) return 0
        return 100 + weakest * 7 + scores.sum() / (2 * scores.size)
    }
}

public fun catalogMatchPriority(term: String, name: String, brand: String?, barcode: String?): Int =
    FoodSearchRanker(term).priority(name, brand, barcode)

/** Stable ties preserve saved/recency precedence. Calculate each score once, not in sort comparisons. */
public fun rankSavedCatalogMatches(products: List<FoodProduct>, term: String, checkActive: () -> Unit = {}): List<FoodProduct> {
    if (term.isBlank()) return products
    val ranker = FoodSearchRanker(term)
    val desiredPreparation = foodPreparation(term)
    return products.mapNotNull { product ->
        checkActive()
        ranker.priority(product.name, product.brand, product.barcode).takeIf { it > 0 }?.let { product to it }
    }.sortedWith(compareByDescending<Pair<FoodProduct, Int>> { it.second }
        .thenByDescending { desiredPreparation != null && foodPreparation(it.first.name) == desiredPreparation })
        .map { it.first }
}
