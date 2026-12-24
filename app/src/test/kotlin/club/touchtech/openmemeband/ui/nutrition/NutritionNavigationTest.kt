package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionNavigationTest {
    private val date = LocalDate.of(2026, 12, 22)
    private val food = FoodProduct(1, "Кефир", FoodFacts(Nutrients(52.0, 3.0, 2.5, 4.0)))

    @Test
    fun initiatedMealAndSearchSurviveBackFromPortion() {
        val flow = NutritionFlowViewModel()
        val search = NutritionPanel.Pick(Meal.BREAKFAST, date)
        flow.open(search)
        search.query.value = "кефир"
        flow.push(NutritionPanel.Portion(food, Meal.BREAKFAST, date))
        assertTrue(flow.back())
        val restored = flow.current as NutritionPanel.Pick
        assertEquals("кефир", restored.query.value)
        assertEquals(Meal.BREAKFAST, restored.meal)
        assertEquals(date, restored.date)
        assertFalse(flow.back())
        flow.clear()
        assertNull(flow.current)
    }

    @Test
    fun savingProductReplacesEditorInsteadOfReturningToIt() {
        val flow = NutritionFlowViewModel()
        val search = NutritionPanel.Pick(Meal.LUNCH, date)
        flow.open(search)
        flow.push(NutritionPanel.Product(Meal.LUNCH, date))
        flow.replace(NutritionPanel.Portion(food, Meal.LUNCH, date))
        assertTrue(flow.back())
        assertEquals(search, flow.current)
    }

    @Test
    fun directRecipeAndStockShortcutsReturnToDiary() {
        val flow = NutritionFlowViewModel()
        flow.open(NutritionPanel.Recipes(null, date))
        assertFalse(flow.back())
        flow.clear()
        flow.open(NutritionPanel.Stock(date))
        flow.push(NutritionPanel.Batch(7, date))
        assertTrue(flow.back())
        assertEquals(NutritionPanel.Stock(date), flow.current)
        assertFalse(flow.back())
    }

    @Test
    fun suggestedMealIsOnlyForAnUnspecifiedMeal() {
        assertEquals(Meal.BREAKFAST, defaultMeal(LocalTime.of(8, 0)))
        assertEquals(Meal.LUNCH, defaultMeal(LocalTime.of(13, 30)))
        assertEquals(Meal.DINNER, defaultMeal(LocalTime.of(19, 0)))
        assertEquals(Meal.SNACK, defaultMeal(LocalTime.of(16, 0)))
    }

    @Test
    fun savingFromDeepPickerReturnsToMealPageAndDate() {
        val flow = NutritionFlowViewModel()
        val date = LocalDate.of(2026, 12, 21)
        flow.open(NutritionPanel.MealDetail(Meal.LUNCH, date))
        flow.push(NutritionPanel.Pick(Meal.LUNCH, date))
        flow.push(NutritionPanel.Recipes(Meal.LUNCH, date))
        flow.continueMeal(NutritionPanel.Batch(7, date))
        flow.push(NutritionPanel.BatchPortion(7, Meal.LUNCH, date))
        assertTrue(flow.finishMeal(Meal.SNACK_2, date))
        assertEquals(NutritionPanel.MealDetail(Meal.SNACK_2, date), flow.current)
        assertFalse(flow.back())
    }

    @Test
    fun addingMoreKeepsFirstPortionStagedAndRemembersMealAndDate() {
        val flow = NutritionFlowViewModel()
        flow.open(NutritionPanel.MealDetail(Meal.BREAKFAST, date))
        flow.push(NutritionPanel.Pick(Meal.BREAKFAST, date))
        flow.push(NutritionPanel.Portion(food, Meal.BREAKFAST, date))
        val first = MealBasketLine.Product(food, 125.0)
        flow.continuePickingWith(first, Meal.LUNCH, date)
        val basket = flow.current as NutritionPanel.Basket
        assertEquals(Meal.LUNCH, basket.meal)
        assertEquals(date, basket.date)
        assertEquals(BasketStage.Browse, basket.session.stage)
        assertEquals(listOf(first), basket.session.lines)
        val second = MealBasketLine.Product(food, 50.0)
        basket.session.put(second)
        assertEquals(listOf(first, second), basket.session.lines)
        assertTrue(flow.finishMeal(basket.meal, basket.date))
        assertEquals(NutritionPanel.MealDetail(Meal.LUNCH, date), flow.current)
        assertFalse(flow.back())
    }

    @Test
    fun discardingAutomaticCollectionReturnsToOriginalMeal() {
        val flow = NutritionFlowViewModel()
        val detail = NutritionPanel.MealDetail(Meal.DINNER, date)
        flow.open(detail)
        flow.push(NutritionPanel.Pick(Meal.DINNER, date))
        flow.push(NutritionPanel.Portion(food, Meal.DINNER, date))
        flow.continuePickingWith(MealBasketLine.Product(food, 125.0), Meal.DINNER, date)
        assertTrue(flow.back())
        assertEquals(detail, flow.current)
        assertFalse(flow.back())
    }
}
