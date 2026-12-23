package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.plausibleNutritionMass
import kotlin.math.round

internal enum class LabelBasis { PER_100_GRAMS, PER_SERVING, UNSPECIFIED, MULTIPLE, PER_100_MILLILITERS }
internal data class LabelValues(val kcal: Double? = null, val protein: Double? = null, val fat: Double? = null, val carbs: Double? = null,
    val fiber: Double? = null, val sugars: Double? = null, val salt: Double? = null, val saturatedFat: Double? = null) {
    val hasValue: Boolean get() = listOf(kcal, protein, fat, carbs, fiber, sugars, salt, saturatedFat).any { it != null }
    fun per100(basis: LabelBasis, servingGrams: Double?): LabelValues? {
        val scale = when (basis) {
            LabelBasis.PER_100_GRAMS -> 1.0
            LabelBasis.PER_SERVING -> 100.0 / (servingGrams?.takeIf { it.isFinite() && it > 0.0 } ?: return null)
            else -> return null
        }
        fun scaled(value: Double?, limit: Double): Double? = value?.let { round(it * scale * 100.0) / 100.0 }?.takeIf { it in 0.0..limit }
        if (listOf(kcal, protein, fat, carbs, fiber, sugars, salt, saturatedFat).any { it != null && (!it.isFinite() || it < 0.0) }) return null
        val normalized = LabelValues(scaled(kcal, 1000.0), scaled(protein, 100.0), scaled(fat, 100.0), scaled(carbs, 100.0), scaled(fiber, 100.0), scaled(sugars, 100.0), scaled(salt, 100.0), scaled(saturatedFat, 100.0))
        if (listOf(kcal, protein, fat, carbs, fiber, sugars, salt, saturatedFat).zip(listOf(normalized.kcal, normalized.protein, normalized.fat, normalized.carbs, normalized.fiber, normalized.sugars, normalized.salt, normalized.saturatedFat)).any { (old, new) -> old != null && new == null }) return null
        return normalized.takeIf { it.hasValue && plausibleNutritionMass(it.protein, it.fat, it.carbs, it.sugars, it.saturatedFat) }
    }
}
internal data class LabelReading(val basis: LabelBasis, val servingGrams: Double?, val values: LabelValues)
internal data class LabelOcrResult(val raw: String, val reading: LabelReading, val conflicts: Int)

/** Independent passes may contribute complementary values, but conflicting numbers remain blank. */
internal fun mergeLabelPasses(texts: List<String>): LabelOcrResult {
    val readings = texts.map(::parseNutritionLabel)
    var conflicts = 0
    val known = readings.map { it.basis }.filter { it != LabelBasis.UNSPECIFIED }.distinct()
    val basis = when {
        LabelBasis.MULTIPLE in known || known.size > 1 -> LabelBasis.MULTIPLE
        else -> known.singleOrNull() ?: LabelBasis.UNSPECIFIED
    }
    fun agreed(read: (LabelReading) -> Double?): Double? {
        val distinct = readings.mapNotNull(read).distinct()
        if (distinct.size > 1) conflicts++
        return distinct.singleOrNull()
    }
    fun extra(read: (LabelReading) -> Double?): Double? {
        val value = agreed(read) ?: return null
        // Small optional quantities often lose a decimal point in aggressive preprocessing.
        // Accept an unchanged raw reading, or corroboration by both processed passes.
        return value.takeIf { readings.firstOrNull()?.let(read) == value || readings.count { read(it) == value } >= 2 }
    }
    val serving = agreed { it.servingGrams }
    val values = if (basis == LabelBasis.MULTIPLE || basis == LabelBasis.PER_100_MILLILITERS) {
        LabelValues()
    } else LabelValues(
        agreed { it.values.kcal }, agreed { it.values.protein }, agreed { it.values.fat }, agreed { it.values.carbs },
        extra { it.values.fiber }, extra { it.values.sugars }, extra { it.values.salt }, extra { it.values.saturatedFat },
    )
    return LabelOcrResult(texts.filter { it.isNotBlank() }.distinct().joinToString("\n\n────────\n\n").take(24_000),
        LabelReading(basis, serving, values), conflicts)
}

// Capture the complete signed/grouped number, never a positive suffix of a negative or
// thousands-formatted value. Grouping by spaces is standard on Russian labels.
private const val NUMBER_PART = "[-+−]?\\s*(?:\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3})+|\\d+)(?:[.,]\\d+)?"
private val kcalPattern = Regex("(?<![\\d.,])($NUMBER_PART)\\s*(?:ккал|kcal|calories)(?![\\p{L}])")
private val kjPattern = Regex("(?<![\\d.,])($NUMBER_PART)\\s*(?:кдж|kj)(?![\\p{L}])")
private val gPattern = Regex("(?<![\\d.,])($NUMBER_PART)\\s*(мг|mg|г|g)(?![\\p{L}])")
private val unitlessPattern = Regex("^\\s*:?\\s*($NUMBER_PART)\\s*$")

// Headings frequently omit "на": "Пищевая ценность 100 г продукта".
private const val BASIS_HEADING = "(?<![\\p{L}])(?:на|в|per|пищевая\\s+ценность|энергетическая\\s+ценность|nutrition(?:al)?\\s+(?:value|facts))\\s*[:(]?\\s*"
private val per100 = Regex(BASIS_HEADING + "100\\s*(?:г(?:рамм(?:ов|а)?)?|g(?:rams?)?)((?![\\p{L}])|(?=продукт))")
private val per100ml = Regex(BASIS_HEADING + "100\\s*(?:мл|ml|миллилитр(?:ов|а)?)(?![\\p{L}])")
private val serving = Regex("(?:на\\s+(?:одну\\s+)?порци[юяи]|в\\s+порции|per\\s+(?:one\\s+)?serving|serving\\s+size|размер\\s+порции|порция\\s*[:(]|serving\\s*[:(])")
private val servingMass = Regex("(?:порци[яию]|serving(?:\\s+size)?)\\s*[:(]?\\s*($NUMBER_PART)\\s*(?:г|g)(?![\\p{L}])")
private val servingPiecesMass = Regex("(?:serving\\s+size|размер\\s+порции)\\s*[:]?\\s*\\d{1,3}\\s*(?:pcs?\\.?|pieces?|шт\\.?)\\s*\\(\\s*($NUMBER_PART)\\s*(?:г|g)\\s*\\)")
private val nutrient = Regex("(?<![\\p{L}])(?:энергетическая\\s+ценность|калорийность|энергия|energy|calories|бел(?:ки|ок|ка|ков)|protein(?:s)?|жир(?:ы|а|ов)?|(?:total\\s+)?fat|углевод(?:ы|ов)?|(?:total\\s+)?carbohydrates?|carbs?)(?![\\p{L}])")
private fun String.number(): Double? = filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
    .replace(',', '.').replace('−', '-').takeUnless { it.startsWith('-') }
    ?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

private fun MatchResult.completeNumber(source: String): Double? {
    val prefix = source.substring(0, range.first).substringAfterLast('\n')
    if (prefix.lastOrNull()?.isWhitespace() == true && prefix.trimEnd().lastOrNull()?.isDigit() == true) return null
    return groupValues[1].number()
}

private fun MatchResult.grams(source: String): Double? = completeNumber(source)?.let {
    if (groupValues[2] == "мг" || groupValues[2] == "mg") it / 1000.0 else it
}
private enum class LabelKey { ENERGY, PROTEIN, FAT, CARBS }

/** Only unambiguous candidates are suggested. Multiple basis columns/values are never guessed. */
internal fun parseNutritionLabel(text: String): LabelReading {
    val lower = text.lowercase()
    val has100 = per100.containsMatchIn(lower)
    val hasServing = serving.containsMatchIn(lower)
    val hasVolume = per100ml.containsMatchIn(lower)
    val basis = when {
        listOf(has100, hasServing, hasVolume).count { it } > 1 -> LabelBasis.MULTIPLE
        hasVolume -> LabelBasis.PER_100_MILLILITERS
        has100 -> LabelBasis.PER_100_GRAMS
        hasServing -> LabelBasis.PER_SERVING
        else -> LabelBasis.UNSPECIFIED
    }
    val servingGrams = (servingMass.findAll(lower) + servingPiecesMass.findAll(lower)).mapNotNull { it.groupValues[1].number() }.distinct().toList().singleOrNull()
    if (basis == LabelBasis.MULTIPLE || basis == LabelBasis.PER_100_MILLILITERS) return LabelReading(basis, servingGrams, LabelValues())
    val candidates = mutableMapOf<LabelKey, MutableList<Double>>()
    fun add(key: LabelKey, value: Double?) { value?.let { candidates.getOrPut(key, ::mutableListOf).add(it) } }
    fun energy(after: String, allowUnitless: Boolean): Double? {
        val kcal = kcalPattern.findAll(after).map { it.completeNumber(after) }.toList()
        val kj = kjPattern.findAll(after).map { it.completeNumber(after) }.toList()
        return when {
            kcal.size > 1 || kj.size > 1 || kcal.any { it == null } || kj.any { it == null } -> null
            kcal.size == 1 -> kcal.single()
            kj.size == 1 -> round(requireNotNull(kj.single()) / 4.184 * 10) / 10
            allowUnitless -> unitlessPattern.matchEntire(after)?.groupValues?.get(1)?.number()
            else -> null
        }
    }
    for (line in lower.lines()) {
        val matches = nutrient.findAll(line).toList()
        if (matches.isEmpty() && (kcalPattern.containsMatchIn(line) || kjPattern.containsMatchIn(line))) add(LabelKey.ENERGY, energy(line, false))
        matches.forEachIndexed { index, match ->
            val prefix = line.substring(0, match.range.first).trimEnd()
            if (Regex("(?:насыщенн[\\p{L}]*|транс|saturated|trans|fiber|fibre|of which|из них)\\s*$").containsMatchIn(prefix)) return@forEachIndexed
            val after = line.substring(match.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: line.length)
            val word = match.value
            val key = when {
                word.startsWith("бел") || word.startsWith("protein") -> LabelKey.PROTEIN
                word.startsWith("жир") || word.endsWith("fat") -> LabelKey.FAT
                word.startsWith("углевод") || word.contains("carb") -> LabelKey.CARBS
                else -> LabelKey.ENERGY
            }
            if (after.contains('<') || after.contains('>') || after.contains('≤') || after.contains('≥')) return@forEachIndexed
            if (key == LabelKey.FAT && Regex("^\\s*(?:насыщенн|транс|saturated|trans)").containsMatchIn(after)) return@forEachIndexed
            if (key == LabelKey.ENERGY) add(key, energy(after, word == "calories" || word == "калорийность"))
            else {
                val grams = gPattern.findAll(after).map { it.grams(after) }.toList()
                val value = when {
                    grams.size == 1 -> grams.single()
                    grams.size > 1 || after.contains('%') -> null
                    else -> unitlessPattern.matchEntire(after)?.groupValues?.get(1)?.number()
                }
                add(key, value)
            }
        }
    }
    fun value(key: LabelKey): Double? = candidates[key]?.distinct()?.singleOrNull()
    fun explicitExtra(labels: String): Double? {
        // Only a named, explicit gram measurement on its own row. Never use sodium or added sugars.
        val pattern = Regex("(?m)^\\s*(?:из них\\s+|of which\\s+)?(?:$labels)\\s*:?\\s*($NUMBER_PART)\\s*(мг|mg|г|g)(?:\\s+\\d+(?:[.,]\\d+)?\\s*%)?\\s*$")
        val values = pattern.findAll(lower).map { it.grams(lower) }.distinct().toList()
        return values.singleOrNull()
    }
    return LabelReading(basis, servingGrams, LabelValues(value(LabelKey.ENERGY), value(LabelKey.PROTEIN), value(LabelKey.FAT), value(LabelKey.CARBS),
        explicitExtra("клетчатка|пищевые волокна|(?:dietary )?fib(?:er|re)"),
        explicitExtra("сахара|сахар|(?:total )?sugars"),
        explicitExtra("соль|salt"), explicitExtra("насыщенные жиры|насыщенные жирные кислоты|saturated fat")))
}
