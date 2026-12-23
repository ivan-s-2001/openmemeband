package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PlannedMealFood
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.ShoppingKind
import club.touchtech.openmemeband.protocol.nutrition.planningWeek
import club.touchtech.openmemeband.protocol.nutrition.weeklyShopping
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklyShoppingTest {
    private val today = LocalDate.of(2026, 12, 31)
    private val facts = FoodFacts(Nutrients(150.0, 10.0, 5.0, 15.0))
    private val product = FoodProduct(5, "Рис", facts, brand = "Марка")
    private val recipe = RecipeTemplate(2, "Каша", listOf(RecipeSlot("Рис", 400.0), RecipeSlot("Молоко 2,5%", 600.0)))
    private val batch = PreparedDish(4, recipe.id, "Каша готовая", 1000, 500_000, 400_000, 400.0,
        FoodFacts(Nutrients(200.0, 10.0, 5.0, 20.0)))
    private fun productPlan(id: Long, grams: Double, day: LocalDate = today, food: FoodProduct = product) =
        PlannedMealFood.product(day, Meal.BREAKFAST, food, grams).copy(id = id)

    @Test fun rollingSevenDaysAndProductIdentity() {
        assertEquals(7, planningWeek(today).size)
        assertEquals(LocalDate.of(2027, 1, 6), planningWeek(today).last())
        val result = weeklyShopping(today, listOf(
            productPlan(1, 200.0), productPlan(2, 300.0, today.plusDays(6)),
            productPlan(3, 900.0, today.plusDays(7)), productPlan(4, 800.0, today.minusDays(1)),
            productPlan(5, 50.0, food = product.copy(id = 6, brand = "Другая")),
        ), listOf(recipe), listOf(batch))
        assertEquals(2, result.needs.size)
        assertEquals(500.0, result.needs.first { it.brand == "Марка" }.grams, 0.00001)
        assertEquals(50.0, result.needs.first { it.brand == "Другая" }.grams, 0.00001)
    }

    @Test fun recipeFractionsUseRawSlotsNotCookedMassOrNutritionGuess() {
        val plans = listOf(
            PlannedMealFood.recipe(today, Meal.LUNCH, recipe, 25.0).copy(id = 1),
            PlannedMealFood.recipe(today.plusDays(1), Meal.DINNER, recipe, 50.0).copy(id = 2),
            productPlan(3, 100.0),
        )
        val list = weeklyShopping(today, plans, listOf(recipe), listOf(batch))
        assertEquals(3, list.needs.size)
        assertEquals(300.0, list.needs.first { it.kind == ShoppingKind.INGREDIENT && it.name == "Рис" }.grams, 0.00001)
        assertEquals(450.0, list.needs.first { it.name == "Молоко 2,5%" }.grams, 0.00001)
        assertEquals(100.0, list.needs.first { it.kind == ShoppingKind.PRODUCT }.grams, 0.00001)
        assertTrue(list.prepared.isEmpty())
    }

    @Test fun aggregateActualBatchStockOnceNoNegativeOrRecipeSubstitution() {
        val plans = listOf(
            PlannedMealFood.batch(today, Meal.LUNCH, batch, 300.0).copy(id = 1),
            PlannedMealFood.batch(today.plusDays(1), Meal.DINNER, batch, 300.0).copy(id = 2),
        )
        val first = weeklyShopping(today, plans, listOf(recipe), listOf(batch, batch))
        assertTrue(first.needs.isEmpty())
        assertEquals(600.0, first.prepared.single().requestedGrams, 0.00001)
        assertEquals(400.0, first.prepared.single().coveredGrams, 0.00001)
        assertEquals(200.0, first.prepared.single().missingGrams, 0.00001)
        assertEquals(400_000L, batch.remainingUnits)
        val second = weeklyShopping(today, plans, listOf(recipe), listOf(batch, batch.copy(id = 5, remainingUnits = 250_000)))
        assertEquals(0.0, second.prepared.single().missingGrams, 0.00001)
        assertEquals(600.0, second.prepared.single().coveredGrams, 0.00001)
        val removed = weeklyShopping(today, listOf(plans[1]), listOf(recipe), listOf(batch.copy(remainingUnits = 100_000)))
        assertEquals(200.0, removed.prepared.single().missingGrams, 0.00001)
    }

    @Test fun markingOnePurchaseSurvivesRepeatedOrConfirmedPlansButChangedAmountIsNotBought() {
        val a = productPlan(1, 200.0)
        val b = productPlan(2, 300.0)
        fun need(items: List<PlannedMealFood>) = weeklyShopping(today, items, listOf(recipe), listOf(batch)).needs.single()
        val first = need(listOf(a))
        val checked = first.purchases.map { it.token }.toSet()
        assertTrue(first.isPurchased(checked))
        val added = need(listOf(a, b))
        assertFalse(added.isPurchased(checked))
        assertEquals(200.0, added.purchasedGrams(checked), 0.00001)
        assertEquals(300.0, added.remainingGrams(checked), 0.00001)
        val both = added.purchases.map { it.token }.toSet()
        assertTrue(need(listOf(b)).isPurchased(both))
        val edited = need(listOf(a.copy(quantity = 201.0), b))
        assertFalse(edited.isPurchased(both))
        assertEquals(201.0, edited.remainingGrams(both), 0.00001)
    }

    @Test fun missingRecipesAndEmptyStockAreExplicit() {
        val plan = PlannedMealFood.recipe(today, Meal.LUNCH, recipe, 50.0).copy(id = 1)
        val stock = PlannedMealFood.batch(today, Meal.LUNCH, batch, 125.0).copy(id = 2)
        val result = weeklyShopping(today, listOf(plan, stock), emptyList(), emptyList())
        assertTrue(result.needs.isEmpty())
        assertEquals("Каша", result.missingRecipes.single().name)
        assertEquals(125.0, result.prepared.single().missingGrams, 0.00001)
    }
}
