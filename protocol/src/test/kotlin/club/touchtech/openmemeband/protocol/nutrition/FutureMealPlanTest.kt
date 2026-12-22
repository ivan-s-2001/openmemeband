package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class FutureMealPlanTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val facts = FoodFacts(Nutrients(150.0, 10.0, 5.0, 15.0))
    private val product = FoodProduct(5, "Porridge", facts, brand = "Example")
    private val recipe = RecipeTemplate(2, "Recipe", listOf(RecipeSlot("Ingredient", 400.0, RecipeEstimate("Estimate", facts))))
    private val batch = PreparedDish(4, recipe.id, "Cooked", 1000, 500_000, 400_000, 400.0,
        FoodFacts(Nutrients(200.0, 11.0, 6.0, 16.0)))

    @Test fun plannedProductDoesNotLogAnythingAndUsesSnapshots() {
        val plan = PlannedMealFood.product(today.plusDays(1), Meal.BREAKFAST, product, 80.0)
        assertEquals(120.0, plan.estimatedNutrients!!.kcal, 1e-8)
        assertEquals(product.name, plan.name)
        assertEquals(product.brand, plan.brand)
        assertEquals(90.0, plan.copy(quantity = 60.0).estimatedNutrients!!.kcal, 1e-8)
        assertFailsWith<IllegalArgumentException> { plan.actualProduct(80.0, today) }
    }

    @Test fun productConfirmationRecordsActualPortionOnly() {
        val plan = PlannedMealFood.product(today, Meal.BREAKFAST, product, 80.0).copy(id = 6)
        val actual = plan.actualProduct(120.0, today)
        assertEquals(0L, actual.id)
        assertEquals(5L, actual.productId)
        assertEquals(today, actual.day)
        assertEquals(Meal.BREAKFAST, actual.meal)
        assertEquals(180.0, actual.nutrients.kcal, 1e-8)
        assertNull(actual.batchId)
        assertEquals(80.0, plan.quantity, 1e-8)
    }

    @Test fun recipePortionUsesPercentageNotUncookedMass() {
        val plan = PlannedMealFood.recipe(today, Meal.LUNCH, recipe, 25.0)
        assertEquals(150.0, plan.estimatedNutrients!!.kcal, 1e-8)
        assertEquals(10.0, plan.estimatedNutrients!!.protein, 1e-8)
        assertFailsWith<IllegalArgumentException> { plan.actualProduct(100.0, today) }
        assertFailsWith<IllegalArgumentException> { plan.copy(quantity = 101.0) }
    }

    @Test fun recipeConfirmationRequiresCurrentBatchAndActualGrams() {
        val plan = PlannedMealFood.recipe(today, Meal.LUNCH, recipe, 25.0)
        val actual = plan.actualBatch(batch, 180.0, today)
        assertEquals(batch.id, actual.batchId)
        assertEquals(batch.facts, actual.facts)
        assertEquals(360.0, actual.nutrients.kcal, 1e-8)
        assertEquals(400_000L, batch.remainingUnits)
        assertFailsWith<IllegalArgumentException> { plan.actualBatch(batch.copy(recipeId = 999), 180.0, today) }
        assertFailsWith<IllegalArgumentException> { plan.actualBatch(batch, 401.0, today) }
    }

    @Test fun stockIsNotReservedByAnyPlanAndFutureCannotConfirm() {
        val a = PlannedMealFood.batch(today.plusDays(1), Meal.LUNCH, batch, 350.0)
        val b = PlannedMealFood.batch(today.plusDays(1), Meal.DINNER, batch, 350.0)
        assertEquals(1400.0, PlannedNutritionSummary.of(listOf(a, b)).known!!.kcal, 1e-8)
        assertEquals(400_000L, batch.remainingUnits)
        assertFailsWith<IllegalArgumentException> { a.actualBatch(batch, 100.0, today) }
        assertFailsWith<IllegalArgumentException> { a.actualProduct(100.0, today.plusDays(1)) }
    }

    @Test fun unknownRecipeIsNotZeroNutrition() {
        val unknownRecipe = RecipeTemplate(7, "Unknown", listOf(RecipeSlot("Ingredient", 100.0)))
        val unknown = PlannedMealFood.recipe(today, Meal.LUNCH, unknownRecipe, 50.0)
        assertNull(unknown.estimatedNutrients)
        val summary = PlannedNutritionSummary.of(listOf(unknown, PlannedMealFood.product(today, Meal.LUNCH, product, 100.0)))
        assertEquals(1, summary.unknownCount)
        assertEquals(150.0, summary.known!!.kcal, 1e-8)
        assertNull(PlannedNutritionSummary.of(listOf(unknown)).known)
        assertNull(PlannedNutritionSummary.of(emptyList()).known)
    }

    @Test fun quantityAndTypesAreValidated() {
        assertFailsWith<IllegalArgumentException> { PlannedMealFood.product(today, Meal.LUNCH, product, Double.NaN) }
        assertFailsWith<IllegalArgumentException> { PlannedMealFood.product(today, Meal.LUNCH, product, 0.0) }
        assertFailsWith<IllegalArgumentException> { PlannedMealFood.recipe(today, Meal.LUNCH, recipe, -1.0) }
        assertFailsWith<IllegalArgumentException> { PlannedMealFood.product(today, Meal.LUNCH, product, 100.0).copy(baseline = null) }
        assertFailsWith<IllegalArgumentException> { PlannedMealFood.batch(today, Meal.LUNCH, batch, 100.0).copy(recipeId = null) }
    }
}
