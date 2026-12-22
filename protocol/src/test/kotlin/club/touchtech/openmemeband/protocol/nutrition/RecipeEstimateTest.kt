package club.touchtech.openmemeband.protocol.nutrition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecipeEstimateTest {
    private val reference = CatalogFoodDraft(
        name = "Творог (5 %)", barcode = null, brand = null, kcal = 121.0,
        protein = 17.0, fat = 5.0, carbs = 2.0, possibleVolume = false,
        source = FoodCatalogSource.STEBI, sourceId = "curd-5",
    )

    @Test
    fun exactGenericIngredientCanEstimateButNeverChangeItsFatPercentage() {
        val estimate = exactRecipeReference(listOf(reference), "творог 5%")
        assertEquals(121.0, estimate?.facts?.per100?.kcal)
        assertNull(exactRecipeReference(listOf(reference), "творог 9%"))
        assertNull(exactRecipeReference(listOf(reference), "творог"))
        assertNull(exactRecipeReference(listOf(reference.copy(protein = null)), "творог 5%"))
        assertNull(exactRecipeReference(listOf(reference, reference.copy(kcal = 130.0)), "творог 5%"))
    }

    @Test
    fun partialPlanDoesNotPretendToHaveCompleteNutritionAndActualBatchUsesLabel() {
        val estimate = requireNotNull(reference.asRecipeEstimate())
        val plan = RecipeTemplate(1, "Творожное блюдо", listOf(RecipeSlot("Творог 5%", 300.0, estimate)))
        assertEquals(363.0, plan.estimatedTotal?.kcal)
        assertNull(plan.copy(slots = plan.slots + RecipeSlot("Мука", 20.0)).estimatedTotal)
        val actual = BatchIngredient("Творог 5%", 100, "Творог купленный", FoodFacts(Nutrients(140.0, 18.0, 5.0, 3.0)), 320.0)
        val dish = PreparedDishDraft(plan.id, plan.name, listOf(actual), 270.0)
        assertEquals(448.0, dish.total.kcal)
        assertEquals(448.0 * 100.0 / 270.0, dish.facts.per100.kcal, 1e-8)
    }
}
