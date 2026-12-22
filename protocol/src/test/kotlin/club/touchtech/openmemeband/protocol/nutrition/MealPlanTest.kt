package club.touchtech.openmemeband.protocol.nutrition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class MealPlanTest {
    @Test
    fun originalFourMealPlanMatchesPracticalReference() {
        assertEquals(listOf(Meal.BREAKFAST, Meal.LUNCH, Meal.DINNER, Meal.SNACK), MealPlan.DEFAULT.enabled)
        assertEquals(mapOf(Meal.BREAKFAST to 500, Meal.LUNCH to 700, Meal.DINNER to 500, Meal.SNACK to 300),
            MealPlan.DEFAULT.calories(2000.0))
        assertEquals(mapOf(Meal.BREAKFAST to 25, Meal.LUNCH to 35, Meal.DINNER to 25, Meal.SNACK to 15), MealPlan.DEFAULT.percentages())
    }

    @Test
    fun extraSnacksSplitSnackPoolWithoutChangingMainMeals() {
        val plan = MealPlan.automatic(Meal.entries.toSet())
        assertEquals(6, plan.enabled.size)
        assertEquals(500, plan.calories(2000.0)[Meal.BREAKFAST])
        assertEquals(700, plan.calories(2000.0)[Meal.LUNCH])
        assertEquals(300, plan.calories(2000.0).filterKeys { it in setOf(Meal.SNACK, Meal.SNACK_2, Meal.SNACK_3) }.values.sum())
    }

    @Test
    fun allEnabledSubsetsAndCustomSharesDistributeExactIntegerDailyTotal() {
        for (mask in 1 until (1 shl Meal.entries.size)) {
            val enabled = Meal.entries.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.toSet()
            for (plan in listOf(MealPlan.automatic(enabled), MealPlan(enabled.associateWith { it.ordinal * 13 + 1 }))) {
                for (daily in listOf(1.0, 7.0, 1498.5, 2001.4, 2130.57, 9999.99)) {
                    val goal = plan.calories(daily)
                    assertEquals(Math.rint(daily).toInt(), goal.values.sum())
                    assertEquals(enabled, goal.keys)
                    assertTrue(goal.values.all { it >= 0 })
                }
                assertEquals(100, plan.percentages().values.sum())
            }
        }
    }

    @Test
    fun absentGoalDoesNotInventTargetsAndDisabledRecordedMealsRemainVisible() {
        val plan = MealPlan.automatic(setOf(Meal.LUNCH))
        assertTrue(plan.calories(null).isEmpty())
        assertTrue(plan.calories(0.0).isEmpty())
        assertEquals(mapOf(Meal.LUNCH to 1763), plan.calories(1763.0))
        assertEquals(listOf(Meal.BREAKFAST, Meal.LUNCH, Meal.SNACK_3), plan.visible(listOf(Meal.BREAKFAST, Meal.SNACK_3)))
        assertFails { MealPlan(emptyMap()) }
        assertFails { MealPlan(mapOf(Meal.LUNCH to 0)) }
    }
}
