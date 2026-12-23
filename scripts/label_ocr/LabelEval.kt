package club.touchtech.openmemeband.ui.nutrition

fun main() {
    // one input path per line, to avoid starting JVM once per sample
    generateSequence(::readLine).forEach { path ->
        val r = parseNutritionLabel(java.io.File(path).readText())
        val v = r.values
        println(listOf(r.basis, r.servingGrams, v.kcal, v.protein, v.fat, v.carbs, v.fiber, v.sugars, v.salt, v.saturatedFat).joinToString("\t") { it?.toString() ?: "" })
    }
}
