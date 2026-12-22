package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith

class PreparedDishTest {
    private val breast = FoodProduct(1, "Chicken breast", FoodFacts(Nutrients(110.0, 23.0, 1.5, 0.0)), "1234567890123")
    private val rice = FoodProduct(2, "Rice", FoodFacts(Nutrients(350.0, 7.0, .7, 78.0)))

    @Test fun `template contains planned quantities but no invented nutrition`() {
        val template = RecipeTemplate(1, "Dinner", listOf(RecipeSlot("chicken", 500.0), RecipeSlot("rice", 100.0)))
        assertEquals(600.0, template.plannedRawGrams)
        assertFailsWith<IllegalArgumentException> { template.copy(slots = emptyList()) }
        assertFailsWith<IllegalArgumentException> { RecipeSlot("chicken", 0.0) }
    }

    @Test fun `actual products and cooked weight determine nutrition per portion`() {
        val prepared = PreparedDishDraft(1, "Dinner", listOf(
            BatchIngredient("chicken", breast.id, breast.name, breast.facts, 520.0, breast.barcode),
            BatchIngredient("rice", rice.id, rice.name, rice.facts, 120.0),
        ), 800.0)
        assertEquals(640.0, prepared.rawGrams)
        assertEquals(992.0, prepared.total.kcal, 1e-8)
        assertEquals(124.0, prepared.facts.per100.kcal, 1e-8)
        assertEquals(372.0, prepared.facts.portion(300.0).kcal, 1e-8)
        assertEquals(48.0, prepared.facts.portion(300.0).protein, 1e-8)
        val alternateYield = prepared.copy(cookedGrams = 640.0)
        assertEquals(prepared.total, alternateYield.total)
        assertEquals(155.0, alternateYield.facts.per100.kcal, 1e-8)
        assertFailsWith<IllegalArgumentException> { prepared.copy(cookedGrams = 1.0) }
        assertFailsWith<IllegalArgumentException> { prepared.copy(ingredients = emptyList()) }
    }

    @Test fun `original recipe plan keeps skipped and changed ingredients distinct from extras and actual yield`() {
        val ingredients = listOf(
            BatchIngredient("chicken", breast.id, breast.name, breast.facts, 520.0),
            BatchIngredient("extra", rice.id, rice.name, rice.facts, 60.0),
        )
        val original = listOf(BatchPlanSlot("chicken", 500.0, 0), BatchPlanSlot("rice", 100.0, null))
        val dish = PreparedDishDraft(1, "Dinner", ingredients, 510.0, original)
        assertEquals(600.0, dish.plan.sumOf { it.plannedGrams })
        assertEquals(580.0, dish.rawGrams)
        assertEquals(510.0, dish.cookedGrams)
        assertEquals(520.0, dish.ingredients[dish.plan.first().actualIndex!!].grams)
        assertEquals(null, dish.plan.last().actualIndex)
        assertEquals(setOf(0), dish.plan.mapNotNull { it.actualIndex }.toSet())
        assertFailsWith<IllegalArgumentException> { dish.copy(plan = listOf(BatchPlanSlot("wrong", 1.0, 0))) }
        assertFailsWith<IllegalArgumentException> { dish.copy(plan = listOf(BatchPlanSlot("chicken", 1.0, 3))) }
        assertFailsWith<IllegalArgumentException> { dish.copy(plan = listOf(original.first(), original.first())) }
        // The plan is never used to recalculate actual batch nutrition.
        assertEquals(dish.facts, dish.copy(plan = emptyList()).facts)
    }

    @Test fun `batch inventory consumption edits deletes and family removal preserve mass`() {
        val initial = BatchMass.units(2000.0)
        val diary = BatchMass.units(300.0)
        val family = BatchMass.units(400.0)
        var remaining = BatchMass.adjust(initial, initial, 0, diary)
        assertEquals(1700.0, BatchMass.grams(remaining))
        remaining = BatchMass.adjust(initial, remaining, 0, family)
        assertEquals(1300.0, BatchMass.grams(remaining))
        val smaller = BatchMass.units(200.0)
        remaining = BatchMass.adjust(initial, remaining, diary, smaller)
        assertEquals(1400.0, BatchMass.grams(remaining))
        val larger = BatchMass.units(500.0)
        remaining = BatchMass.adjust(initial, remaining, smaller, larger)
        assertEquals(1100.0, BatchMass.grams(remaining))
        remaining = BatchMass.adjust(initial, remaining, larger, 0)
        assertEquals(1600.0, BatchMass.grams(remaining))
        assertEquals(initial - family, remaining)
    }

    @Test fun `finish and then correct diary restores only the owner's portion`() {
        val initial = BatchMass.units(500.0)
        val diary = BatchMass.units(100.0)
        val afterLog = BatchMass.adjust(initial, initial, 0, diary)
        val finished = BatchMass.adjust(initial, afterLog, 0, afterLog)
        assertEquals(0L, finished)
        assertEquals(diary, BatchMass.adjust(initial, finished, diary, 0))
        assertFailsWith<IllegalArgumentException> { BatchMass.adjust(initial, finished, 0, 1) }
        assertFailsWith<IllegalArgumentException> { BatchMass.adjust(initial, 0, initial + 1, 0) }
    }

    @Test fun `fixed point permits fractional grams without stock drift and rejects overdraw`() {
        val initial = BatchMass.units(1.0)
        var remaining = initial
        repeat(10) { remaining = BatchMass.adjust(initial, remaining, 0, BatchMass.units(0.1)) }
        assertEquals(0L, remaining)
        assertEquals(1L, BatchMass.units(0.001))
        assertFails { BatchMass.units(0.0001) }
        assertFails { BatchMass.units(Double.NaN) }
        assertFailsWith<IllegalArgumentException> { BatchMass.adjust(initial, 0, 0, 1) }
        assertFailsWith<IllegalArgumentException> { BatchMass.adjust(initial, 500, 300, 801) }
    }

    @Test fun `batch association is separate from product library and preserves snapshots`() {
        val entry = FoodEntry(1, LocalDate.of(2026, 12, 22), Meal.LUNCH, null, "Cooked", breast.facts, 100.0, 17)
        assertEquals(17L, entry.copy(grams = 50.0).batchId)
        assertEquals(55.0, entry.copy(grams = 50.0).nutrients.kcal)
        assertFailsWith<IllegalArgumentException> { entry.copy(batchId = 0L) }
    }
}
