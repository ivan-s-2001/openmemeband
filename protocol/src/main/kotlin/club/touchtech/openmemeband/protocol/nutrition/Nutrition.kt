package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate

/** Nutrition amounts are unrounded; only the UI rounds them for display. */
public data class Nutrients(
    public val kcal: Double, public val protein: Double, public val fat: Double, public val carbs: Double,
    public val fiber: Double? = null, public val sugars: Double? = null, public val salt: Double? = null, public val saturatedFat: Double? = null,
) {
    init { require(listOf(kcal, protein, fat, carbs).plus(listOfNotNull(fiber, sugars, salt, saturatedFat)).all { it.isFinite() && it >= 0.0 }) }

    public operator fun plus(other: Nutrients): Nutrients =
        Nutrients(kcal + other.kcal, protein + other.protein, fat + other.fat, carbs + other.carbs,
            sumKnown(fiber, other.fiber), sumKnown(sugars, other.sugars), sumKnown(salt, other.salt), sumKnown(saturatedFat, other.saturatedFat))

    public operator fun times(factor: Double): Nutrients =
        Nutrients(kcal * factor, protein * factor, fat * factor, carbs * factor,
            fiber?.times(factor), sugars?.times(factor), salt?.times(factor), saturatedFat?.times(factor))

    public val hasExtras: Boolean get() = listOf(fiber, sugars, salt, saturatedFat).any { it != null }

    // V18 meal-basket receipts hash the line's string representation. Retain the old exact
    // representation for old/unknown-only data so an already accepted operation stays idempotent.
    override fun toString(): String = "Nutrients(kcal=$kcal, protein=$protein, fat=$fat, carbs=$carbs" +
        (if (hasExtras) ", fiber=$fiber, sugars=$sugars, salt=$salt, saturatedFat=$saturatedFat)" else ")")

    public companion object {
        // Identity, not a food with unknown label fields.
        public val ZERO: Nutrients = Nutrients(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    }
}
private fun sumKnown(a: Double?, b: Double?): Double? = if (a == null || b == null) null else a + b

/** Compare only identical core facts; never replace a known extra with null or a conflicting value. */
public fun Nutrients.mergeCompatibleExtras(other: Nutrients): Nutrients? {
    if (copy(fiber = null, sugars = null, salt = null, saturatedFat = null) !=
        other.copy(fiber = null, sugars = null, salt = null, saturatedFat = null)) return null
    if (listOf(fiber, sugars, salt, saturatedFat).zip(listOf(other.fiber, other.sugars, other.salt, other.saturatedFat))
            .any { (a, b) -> a != null && b != null && a != b }) return null
    return copy(fiber = fiber ?: other.fiber, sugars = sugars ?: other.sugars, salt = salt ?: other.salt, saturatedFat = saturatedFat ?: other.saturatedFat)
}

/** Known subtotal with independent entry coverage. Never claim a full total when a label is missing. */
public data class NutrientCoverage(public val knownGrams: Double?, public val knownEntries: Int, public val totalEntries: Int)
public data class ExtraNutrientCoverage(
    public val fiber: NutrientCoverage, public val sugars: NutrientCoverage,
    public val salt: NutrientCoverage, public val saturatedFat: NutrientCoverage,
)
public fun extraNutrientCoverage(entries: List<FoodEntry>): ExtraNutrientCoverage {
    val portions = entries.map(FoodEntry::nutrients)
    fun coverage(get: (Nutrients) -> Double?): NutrientCoverage {
        val known = portions.mapNotNull(get)
        return NutrientCoverage(known.takeIf { it.isNotEmpty() }?.sum(), known.size, entries.size)
    }
    return ExtraNutrientCoverage(coverage(Nutrients::fiber), coverage(Nutrients::sugars), coverage(Nutrients::salt), coverage(Nutrients::saturatedFat))
}

/**
 * New/edited labels must be physically possible. The tolerance only covers label rounding.
 * Keep this separate from FoodFacts so existing user history and old backups remain readable.
 * Fiber may be included in total carbohydrates depending on label convention; never add it again.
 */
public fun plausibleNutritionMass(
    protein: Double?, fat: Double?, carbs: Double?, sugars: Double? = null, saturatedFat: Double? = null,
): Boolean {
    val amounts = listOfNotNull(protein, fat, carbs, sugars, saturatedFat)
    if (amounts.any { !it.isFinite() || it !in 0.0..100.0 }) return false
    return listOfNotNull(protein, fat, carbs).sum() <= 100.5 &&
        (sugars == null || carbs == null || sugars <= carbs + 0.5) &&
        (saturatedFat == null || fat == null || saturatedFat <= fat + 0.5)
}

public fun Nutrients.hasPlausibleNutritionMass(): Boolean = plausibleNutritionMass(protein, fat, carbs, sugars, saturatedFat)

/** Label values are supplied per 100 g, including the package's own energy value. */
public data class FoodFacts(public val per100: Nutrients) {
    init {
        require(per100.kcal <= 1_000.0)
        require(listOf(per100.protein, per100.fat, per100.carbs).plus(listOfNotNull(per100.fiber, per100.sugars, per100.salt, per100.saturatedFat)).all { it <= 100.0 })
    }

    public fun portion(grams: Double): Nutrients = per100 * (validGrams(grams) / 100.0)
}

public fun validGrams(grams: Double): Double = grams.also {
    require(it.isFinite() && it > 0.0 && it <= 100_000.0)
}

public fun nutritionName(name: String): String = name.trim().also {
    require(it.isNotBlank() && it.length <= 120)
}

/** Existing persisted names remain stable. Extra snack slots are additive. */
public enum class Meal { BREAKFAST, LUNCH, DINNER, SNACK, SNACK_2, SNACK_3 }

public data class RecipeIngredient(public val name: String, public val facts: FoodFacts, public val grams: Double) {
    init { nutritionName(name); validGrams(grams) }

    public val nutrients: Nutrients get() = facts.portion(grams)
}

/** The cooked weight is measured, not inferred from the raw ingredients. */
public data class FoodRecipe(public val ingredients: List<RecipeIngredient>, public val cookedGrams: Double) {
    init {
        require(ingredients.isNotEmpty())
        validGrams(cookedGrams)
    }

    public val total: Nutrients get() = ingredients.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients }
    public val facts: FoodFacts get() = FoodFacts(total * (100.0 / cookedGrams))
}

public data class FoodProduct(
    public val id: Long,
    public val name: String,
    public val facts: FoodFacts,
    public val barcode: String? = null,
    public val recipe: FoodRecipe? = null,
    public val brand: String? = null,
    public val catalogSource: String? = null,
    public val catalogSourceId: String? = null,
) {
    init {
        require(id >= 0)
        nutritionName(name)
        require(barcode == null || (barcode.length in 1..32 && barcode.all { it in '0'..'9' }))
        require(recipe == null || recipe.facts == facts)
        require(brand == null || (brand.isNotBlank() && brand.length <= 120))
        require(catalogSource == null || (catalogSource.isNotBlank() && catalogSource.length <= 80))
        require(catalogSourceId == null || (catalogSourceId.isNotBlank() && catalogSourceId.length <= 160))
    }

    public fun ingredient(grams: Double): RecipeIngredient = RecipeIngredient(name, facts, grams)
    public fun entry(day: LocalDate, meal: Meal, grams: Double): FoodEntry =
        FoodEntry(id = 0, day = day, meal = meal, productId = id.takeIf { it > 0 }, name = name, facts = facts, grams = grams,
            brand = brand, catalogSource = catalogSource, catalogSourceId = catalogSourceId)
}

/** Snapshots make historical meals immutable when the library product or recipe changes. */
public data class FoodEntry(
    public val id: Long,
    public val day: LocalDate,
    public val meal: Meal,
    public val productId: Long?,
    public val name: String,
    public val facts: FoodFacts,
    public val grams: Double,
    public val batchId: Long? = null,
    public val brand: String? = null,
    public val catalogSource: String? = null,
    public val catalogSourceId: String? = null,
) {
    init {
        require(id >= 0)
        nutritionName(name)
        validGrams(grams)
        require(batchId == null || batchId > 0)
    }

    public val nutrients: Nutrients get() = facts.portion(grams)
}

public data class NutritionDay(public val date: LocalDate, public val entries: List<FoodEntry>) {
    init { require(entries.all { it.day == date }) }

    public fun meal(kind: Meal): List<FoodEntry> = entries.filter { it.meal == kind }
    public fun mealTotal(kind: Meal): Nutrients = meal(kind).fold(Nutrients.ZERO) { acc, entry -> acc + entry.nutrients }
    public val total: Nutrients get() = entries.fold(Nutrients.ZERO) { acc, entry -> acc + entry.nutrients }
}

/** Optional targets entered by the owner; never confused with the band's activity-calorie goal. */
public data class NutritionTargets(
    public val kcal: Double? = null,
    public val protein: Double? = null,
    public val fat: Double? = null,
    public val carbs: Double? = null,
    public val waterMl: Int? = null,
) {
    init {
        require(waterMl == null || waterMl in 1..10_000)
        require(kcal == null || (kcal.isFinite() && kcal > 0.0 && kcal <= 10_000.0))
        require(listOfNotNull(protein, fat, carbs).all { it.isFinite() && it > 0.0 && it <= 2_000.0 })
    }
}
