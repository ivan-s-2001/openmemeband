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
    fun kitchenKeepsRecipeAndStockNavigationOutOfDiary() {
        val flow = NutritionFlowViewModel()
        val kitchen = NutritionPanel.Kitchen(date)
        flow.open(kitchen)
        flow.push(NutritionPanel.Recipes(null, date))
        assertTrue(flow.back())
        assertEquals(kitchen, flow.current)
        flow.push(NutritionPanel.Stock(date))
        flow.push(NutritionPanel.Batch(7, date))
        assertTrue(flow.back())
        assertEquals(NutritionPanel.Stock(date), flow.current)
        assertTrue(flow.back())
        assertEquals(kitchen, flow.current)
        assertFalse(flow.back())
    }

    @Test
    fun suggestedMealIsOnlyForAnUnspecifiedMeal() {
        assertEquals(Meal.BREAKFAST, defaultMeal(LocalTime.of(8, 0)))
        assertEquals(Meal.LUNCH, defaultMeal(LocalTime.of(13, 30)))
        assertEquals(Meal.DINNER, defaultMeal(LocalTime.of(19, 0)))
        assertEquals(Meal.SNACK, defaultMeal(LocalTime.of(16, 0)))
    }
}
