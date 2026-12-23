package club.touchtech.openmemeband.ui.nutrition

import kotlin.math.round

internal enum class LabelBasis { PER_100_GRAMS, PER_SERVING, UNSPECIFIED, MULTIPLE }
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
        return normalized.takeIf { it.hasValue && listOfNotNull(it.protein, it.fat, it.carbs).sum() <= 100.5 }
    }
}
internal data class LabelReading(val basis: LabelBasis, val servingGrams: Double?, val values: LabelValues)

private const val NUMBER_PART = "\\d+(?:[.,]\\d+)?"
private val numberPattern = Regex("(?<![\\d.,])$NUMBER_PART(?![\\d.,])")
private val kcalPattern = Regex("($NUMBER_PART)\\s*(?:ккал|kcal|calories)(?![\\p{L}])")
private val kjPattern = Regex("($NUMBER_PART)\\s*(?:кдж|kj)(?![\\p{L}])")
private val gPattern = Regex("($NUMBER_PART)\\s*(?:г|g)(?![\\p{L}])")
private val per100 = Regex("(?:на|в|per)\\s*100\\s*(?:г(?:рамм(?:ов|а)?)?|g(?:rams?)?)(?![\\p{L}])")
private val serving = Regex("(?:на\\s+(?:одну\\s+)?порци[юяи]|в\\s+порции|per\\s+(?:one\\s+)?serving|serving\\s+size|размер\\s+порции|порция\\s*[:(]|serving\\s*[:(])")
private val servingMass = Regex("(?:порци[яию]|serving(?:\\s+size)?)\\s*[:(]?\\s*($NUMBER_PART)\\s*(?:г|g)(?![\\p{L}])")
private val nutrient = Regex("(?<![\\p{L}])(?:энергетическая\\s+ценность|калорийность|энергия|energy|calories|бел(?:ки|ок|ков)|protein(?:s)?|жир(?:ы|ов)?|(?:total\\s+)?fat|углевод(?:ы|ов)?|(?:total\\s+)?carbohydrates?|carbs?)(?![\\p{L}])")
private fun String.number(): Double? = replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
private enum class LabelKey { ENERGY, PROTEIN, FAT, CARBS }

/** Only unambiguous candidates are suggested. Multiple basis columns/values are never guessed. */
internal fun parseNutritionLabel(text: String): LabelReading {
    val lower = text.lowercase()
    val has100 = per100.containsMatchIn(lower)
    val hasServing = serving.containsMatchIn(lower)
    val basis = when {
        has100 && hasServing -> LabelBasis.MULTIPLE
        has100 -> LabelBasis.PER_100_GRAMS
        hasServing -> LabelBasis.PER_SERVING
        else -> LabelBasis.UNSPECIFIED
    }
    val servingGrams = servingMass.findAll(lower).mapNotNull { it.groupValues[1].number() }.distinct().toList().singleOrNull()
    if (basis == LabelBasis.MULTIPLE) return LabelReading(basis, servingGrams, LabelValues())
    val candidates = mutableMapOf<LabelKey, MutableList<Double>>()
    fun add(key: LabelKey, value: Double?) { value?.let { candidates.getOrPut(key, ::mutableListOf).add(it) } }
    fun energy(after: String, allowUnitless: Boolean): Double? {
        val kcal = kcalPattern.findAll(after).mapNotNull { it.groupValues[1].number() }.toList()
        val kj = kjPattern.findAll(after).mapNotNull { it.groupValues[1].number() }.toList()
        return when {
            kcal.size > 1 || kj.size > 1 -> null
            kcal.size == 1 -> kcal.single()
            kj.size == 1 -> round(kj.single() / 4.184 * 10) / 10
            allowUnitless -> numberPattern.findAll(after).mapNotNull { it.value.number() }.toList().singleOrNull()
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
                val grams = gPattern.findAll(after).mapNotNull { it.groupValues[1].number() }.toList()
                val value = when {
                    grams.size == 1 -> grams.single()
                    grams.size > 1 || after.contains('%') -> null
                    else -> numberPattern.findAll(after).mapNotNull { it.value.number() }.toList().singleOrNull()
                }
                add(key, value)
            }
        }
    }
    fun value(key: LabelKey): Double? = candidates[key]?.distinct()?.singleOrNull()
    fun explicitExtra(labels: String): Double? {
        // Only a named, explicit gram measurement on its own row. Never use sodium or added sugars.
        val pattern = Regex("(?m)^\\s*(?:из них\\s+|of which\\s+)?(?:$labels)\\s*[:–-]?\\s*($NUMBER_PART)\\s*(?:г|g)(?:\\s+\\d+(?:[.,]\\d+)?\\s*%)?\\s*$")
        return pattern.findAll(lower).mapNotNull { it.groupValues[1].number() }.distinct().toList().singleOrNull()
    }
    return LabelReading(basis, servingGrams, LabelValues(value(LabelKey.ENERGY), value(LabelKey.PROTEIN), value(LabelKey.FAT), value(LabelKey.CARBS),
        explicitExtra("клетчатка|пищевые волокна|(?:dietary )?fib(?:er|re)"),
        explicitExtra("сахара|сахар|(?:total )?sugars"),
        explicitExtra("соль|salt"), explicitExtra("насыщенные жиры|насыщенные жирные кислоты|saturated fat")))
}
