package club.touchtech.openmemeband.ui.nutrition

fun main() {
    generateSequence(::readLine).forEach { line ->
        val texts = line.split("\t").map { java.io.File(it).readText() }
        val two = mergeLabelPasses(texts.take(2))
        val v = two.reading.values
        val result = if (two.reading.basis !in setOf(LabelBasis.MULTIPLE, LabelBasis.PER_100_MILLILITERS) &&
            (two.reading.basis == LabelBasis.UNSPECIFIED || listOf(v.kcal, v.protein, v.fat, v.carbs).any { it == null })) mergeLabelPasses(texts) else two
        val r = result.reading
        val q = r.values
        println(listOf(r.basis, r.servingGrams, q.kcal, q.protein, q.fat, q.carbs, q.fiber, q.sugars, q.salt, q.saturatedFat).joinToString("\t") { it?.toString() ?: "" })
    }
}
