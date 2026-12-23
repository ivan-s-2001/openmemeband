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

    @Test fun genericRecipeCanMakeIndependentlyNamedDishesWithoutChangingItsPlan() {
        val generic = RecipeTemplate(42, "Варёная крупа", listOf(RecipeSlot("Крупа", 100.0)))
        val actual = initialPreparationSlots(generic).single().select(rice).confirm(110.0)
        val first = requireNotNull(buildPreparedDraft(generic, listOf(actual), "300", " Варёный рис "))
        assertEquals("Варёный рис", first.name)
        assertEquals("Варёная крупа", first.recipeName)
        assertEquals(generic.id, first.recipeId)
        assertEquals("Крупа", first.plan.single().name)
        assertEquals(100.0, first.plan.single().plannedGrams, 0.000001)
        assertEquals(385.0, first.total.kcal, 0.000001)
        val replacement = actual.select(breast)
        assertNull(buildPreparedDraft(generic, listOf(replacement), "200", "Другое блюдо"))
        val second = requireNotNull(buildPreparedDraft(generic, listOf(replacement.confirm(110.0)), "200", "Другое блюдо"))
        assertEquals("Другое блюдо", second.name)
        assertEquals(first.recipeName, second.recipeName)
        assertEquals(first.plan, second.plan)
        assertEquals("Rice", first.ingredients.single().productName)
        assertEquals("Chicken breast", second.ingredients.single().productName)
        assertNull(buildPreparedDraft(generic, listOf(actual), "300", "   "))
        assertNull(buildPreparedDraft(generic, listOf(actual), "300", "я".repeat(121)))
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

    @Test fun repeatReusesActualProductsExtrasAndSkippedSlotButRequiresNewCookedWeight() {
        val chicken = slot("chicken", 500.0).select(breast).confirm(420.0)
        val skipped = slot("rice", 100.0).copy(omitted = true)
        val extra = ActualSlot("extra", grams = "", extra = true).select(rice).confirm(60.0)
        val original = requireNotNull(buildPreparedDraft(template, listOf(chicken, skipped, extra), "520"))
        val previous = PreviousPreparation(original.ingredients, original.plan)
        val repeated = requireNotNull(repeatPreparation(template, previous, listOf(breast, rice)))
        assertEquals(listOf(420.0, 60.0), repeated.mapNotNull { it.ingredient()?.grams })
        assertEquals(true, repeated[1].omitted)
        assertEquals(true, repeated[2].extra)
        assertNull(buildPreparedDraft(template, repeated, ""))
        val next = requireNotNull(buildPreparedDraft(template, repeated, "500"))
        assertEquals(500.0, next.cookedGrams, 0.000001)
        assertEquals(520.0, original.cookedGrams, 0.000001)
        assertEquals(original.ingredients, previous.ingredients)
        assertEquals(original.plan, previous.plan)
    }

    @Test fun changedAndMissingActualProductCannotBeSilentlyConfirmed() {
        val chicken = slot("chicken", 500.0).select(breast).confirm(420.0)
        val cooked = requireNotNull(buildPreparedDraft(template,
            listOf(chicken, slot("rice", 100.0).select(rice).confirm(70.0)), "500"))
        val previous = PreviousPreparation(cooked.ingredients, cooked.plan)
        val changed = breast.copy(facts = FoodFacts(Nutrients(120.0, 23.0, 2.0, 0.0)))
        val slots = requireNotNull(repeatPreparation(template, previous, listOf(changed)))
        assertEquals(changed, slots[0].product)
        assertEquals("420", slots[0].grams)
        assertNull(slots[0].ingredient())
        assertNull(slots[1].product)
        assertEquals("Rice", slots[1].previousProductName)
        assertEquals("70", slots[1].grams)
        assertNull(buildPreparedDraft(template, slots, "500"))
        assertNull(repeatPreparation(template.copy(slots = template.slots.reversed()), previous, listOf(breast, rice)))
    }

    @Test fun proportionalScalingPreservesOmissionsAndExtrasAndRejectsImpossibleMasses() {
        val included = slot("chicken", 500.0).select(breast).confirm(420.0)
        val skipped = slot("rice", 100.0).copy(omitted = true)
        val extra = ActualSlot("extra", grams = "0.003", extra = true).select(rice).confirm(0.003)
        val slots = listOf(included, skipped, extra)
        val scaled = requireNotNull(scalePreparation(slots, "0,5"))
        assertEquals(listOf("210", "50", "0.002"), scaled.map { it.grams })
        assertEquals(listOf(250.0, 50.0, null), scaled.map { it.plannedGrams })
        assertEquals(true, scaled[1].omitted)
        assertEquals(true, scaled[2].extra)
        assertEquals(210.0, requireNotNull(scaled[0].ingredient()).grams, 0.000001)
        assertEquals("420", slots[0].grams)
        assertNull(scalePreparation(slots, "0.01"))
        assertNull(scalePreparation(slots, "NaN"))
        assertNull(scalePreparation(slots, "0"))
        assertNull(scalePreparation(slots, "1000"))
    }

    @Test fun activityRecreationKeepsActualDraftWithoutRecreatingInventory() {
        val slots = listOf(slot("chicken", 500.0).select(breast).confirm(420.0),
            slot("rice", 100.0).copy(omitted = true),
            ActualSlot("extra", grams = "", extra = true, previousProductName = "Rice"))
        assertEquals(slots, decodePreparation(encodePreparation(slots)))
        assertNull(decodePreparation(listOf("invalid")))
    }

    @Test fun activityRecreationKeepsRecipeTemplateIngredientsAndEstimates() {
        val estimate = club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate("Chicken", breast.facts, "source", "id")
        val drafts = listOf(SlotDraft("chicken", "500", estimate, false), SlotDraft("unfinished", ""))
        assertEquals(drafts, decodeSlotDrafts(encodeSlotDrafts(drafts)))
        assertNull(decodeSlotDrafts(listOf("invalid")))
    }
}
