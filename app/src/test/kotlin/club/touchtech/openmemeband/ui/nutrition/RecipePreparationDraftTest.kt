package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecipePreparationDraftTest {
    private val breast = FoodProduct(1, "Chicken breast", FoodFacts(Nutrients(110.0, 23.0, 1.5, 0.0)))
    private val rice = FoodProduct(2, "Rice", FoodFacts(Nutrients(350.0, 7.0, .7, 78.0)))
    private val template = RecipeTemplate(1, "Dinner", listOf(RecipeSlot("chicken", 500.0), RecipeSlot("rice", 100.0)))
    private fun slot(name: String, grams: Double) = ActualSlot(name, grams = grams.toString(), plannedGrams = grams)

    @Test fun selectedProductStillNeedsActualWeightConfirmation() {
        val selected = slot("chicken", 500.0).select(breast)
        assertNull(selected.ingredient())
        val confirmed = selected.confirm(420.0)
        assertEquals(420.0, requireNotNull(confirmed.ingredient()).grams, 0.000001)
        assertNull(confirmed.select(rice).ingredient())
    }

    @Test fun cookedBatchUsesConfirmedActualNotPlanAndRetainsSkippedAndExtra() {
        val chicken = slot("chicken", 500.0).select(breast).confirm(420.0)
        val skipped = slot("rice", 100.0).copy(omitted = true)
        val extra = ActualSlot("extra", grams = "", extra = true).select(rice).confirm(60.0)
        val draft = requireNotNull(buildPreparedDraft(template, listOf(chicken, skipped, extra), "520"))
        assertEquals(480.0, draft.rawGrams, 0.000001)
        assertEquals(520.0, draft.cookedGrams, 0.000001)
        assertEquals(600.0, draft.plan.sumOf { it.plannedGrams }, 0.000001)
        assertEquals(listOf(0, null), draft.plan.map { it.actualIndex })
        assertEquals(672.0, draft.total.kcal, 1e-8)
        assertEquals(672.0 / 520 * 100, draft.facts.per100.kcal, 1e-8)
        assertNull(buildPreparedDraft(template, listOf(chicken, skipped, extra.copy(confirmed = false)), "520"))
    }

    @Test fun duplicateNamesMapBySlotIdentityNotText() {
        val duplicated = template.copy(slots = listOf(RecipeSlot("chicken", 100.0), RecipeSlot("chicken", 200.0)))
        val first = slot("chicken", 100.0).copy(omitted = true)
        val second = slot("chicken", 200.0).select(breast).confirm(230.0)
        val draft = requireNotNull(buildPreparedDraft(duplicated, listOf(first, second), "230"))
        assertEquals(listOf(null, 0), draft.plan.map { it.actualIndex })
        assertEquals(230.0, draft.ingredients.single().grams, 0.000001)
    }

    @Test fun massParserRejectsInvalidAndPreservesThreeDecimals() {
        for (invalid in listOf("", "0", "-1", "NaN", "Infinity", "0.0001", "100001")) assertNull(parseBatchMass(invalid))
        assertEquals(123.456, requireNotNull(parseBatchMass("123,456")), 0.000001)
    }
}
