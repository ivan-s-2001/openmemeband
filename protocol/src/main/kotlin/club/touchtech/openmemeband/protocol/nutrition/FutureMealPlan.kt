package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate

/** Plans are not diary events. A recipe's quantity is a percentage of the entire recipe;
 * products and prepared dishes use grams. Baseline amounts are per 100 g, or the whole recipe. */
public enum class PlannedFoodKind { PRODUCT, RECIPE, BATCH }

public data class PlannedMealFood(
    public val id: Long,
    public val day: LocalDate,
    public val meal: Meal,
    public val name: String,
    public val kind: PlannedFoodKind,
    public val quantity: Double,
    public val baseline: Nutrients?,
    public val productId: Long? = null,
    public val recipeId: Long? = null,
    public val brand: String? = null,
) {
    init {
        require(id >= 0)
        nutritionName(name)
        validGrams(quantity)
        require(productId == null || productId > 0)
        require(recipeId == null || recipeId > 0)
        if (kind == PlannedFoodKind.RECIPE) {
            require(recipeId != null && productId == null && quantity <= 100.0)
        } else {
            FoodFacts(requireNotNull(baseline))
            require(if (kind == PlannedFoodKind.BATCH) recipeId != null && productId == null else recipeId == null)
        }
    }

    public val estimatedNutrients: Nutrients? get() = baseline?.times(quantity / 100.0)

    /** Explicit confirmation is required and never allowed for future days.
     * Recipe estimates cannot become actual food, and a batch needs a real stock transaction. */
    public fun actualProduct(grams: Double, today: LocalDate): FoodEntry {
        require(kind == PlannedFoodKind.PRODUCT && day <= today)
        return FoodEntry(0, day, meal, productId, name, FoodFacts(requireNotNull(baseline)), grams, brand = brand)
    }

    public fun actualBatch(batch: PreparedDish, grams: Double, today: LocalDate): FoodEntry {
        require(kind != PlannedFoodKind.PRODUCT && day <= today && batch.recipeId == recipeId)
        BatchMass.adjust(batch.cookedUnits, batch.remainingUnits, 0, BatchMass.units(grams))
        return FoodEntry(0, day, meal, null, batch.name, batch.facts, grams, batch.id)
    }

    public companion object {
        public fun product(day: LocalDate, meal: Meal, food: FoodProduct, grams: Double): PlannedMealFood {
            require(food.recipe == null)
            return PlannedMealFood(0, day, meal, food.name, PlannedFoodKind.PRODUCT, grams, food.facts.per100,
                food.id.takeIf { it > 0 }, brand = food.brand)
        }

        public fun recipe(day: LocalDate, meal: Meal, template: RecipeTemplate, percentage: Double): PlannedMealFood =
            PlannedMealFood(0, day, meal, template.name, PlannedFoodKind.RECIPE, percentage, template.estimatedTotal, recipeId = template.id)

        public fun batch(day: LocalDate, meal: Meal, batch: PreparedDish, grams: Double): PlannedMealFood =
            PlannedMealFood(0, day, meal, batch.name, PlannedFoodKind.BATCH, grams, batch.facts.per100, recipeId = batch.recipeId)
    }
}

public data class PlannedNutritionSummary(public val known: Nutrients?, public val unknownCount: Int) {
    public companion object {
        public fun of(items: List<PlannedMealFood>): PlannedNutritionSummary {
            val known = items.mapNotNull { it.estimatedNutrients }
            // No known estimate is different from a genuine zero-calorie item.
            return PlannedNutritionSummary(known.takeIf { it.isNotEmpty() }?.fold(Nutrients.ZERO, Nutrients::plus), items.size - known.size)
        }
    }
}
