package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate

/** Nutrition amounts are unrounded; only the UI rounds them for display. */
public data class Nutrients(public val kcal: Double, public val protein: Double, public val fat: Double, public val carbs: Double) {
    init { require(listOf(kcal, protein, fat, carbs).all { it.isFinite() && it >= 0.0 }) }

    public operator fun plus(other: Nutrients): Nutrients =
        Nutrients(kcal + other.kcal, protein + other.protein, fat + other.fat, carbs + other.carbs)

    public operator fun times(factor: Double): Nutrients =
        Nutrients(kcal * factor, protein * factor, fat * factor, carbs * factor)

    public companion object {
        public val ZERO: Nutrients = Nutrients(0.0, 0.0, 0.0, 0.0)
    }
}

/** Label values are supplied per 100 g, including the package's own energy value. */
public data class FoodFacts(public val per100: Nutrients) {
    init {
        require(per100.kcal <= 1_000.0)
        require(listOf(per100.protein, per100.fat, per100.carbs).all { it <= 100.0 })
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
