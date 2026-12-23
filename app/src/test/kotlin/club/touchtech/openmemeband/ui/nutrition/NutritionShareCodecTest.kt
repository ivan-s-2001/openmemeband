package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.protocol.nutrition.BatchIngredient
import club.touchtech.openmemeband.protocol.nutrition.BatchPlanSlot
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class NutritionShareCodecTest {
    private val facts = FoodFacts(Nutrients(100.0, 10.0, 5.0, 4.0))
    private fun roundtrip(payload: NutritionSharePayload) = NutritionShareCodec.decode(NutritionShareCodec.encode(payload))

    @Test fun productRetainsLabelAndFactsNotLocalIdentity() {
        val product = FoodProduct(55, "Творог 5%", facts, "4601234567890", brand = "Бренд", catalogSource = "private", catalogSourceId = "id")
        val result = roundtrip(NutritionSharePayload.Product(product)) as NutritionSharePayload.Product
        assertEquals(product.copy(id = 0, catalogSource = null, catalogSourceId = null), result.food)
    }

    @Test fun productMeasuresRoundTripButFavoriteRemainsPrivateAndOldProductPayloadStillWorks() {
        val food = FoodProduct(1, "Мука", facts)
        val measures = ProductPreferences(favorite = true, cupGrams = 130.0, glassGrams = 160.0, tablespoonGrams = 15.0)
            .withCustom("Мерка", 25.0)
        val updated = roundtrip(NutritionSharePayload.Product(food, measures)) as NutritionSharePayload.Product
        assertEquals(food.copy(id = 0), updated.food)
        assertEquals(measures.copy(favorite = false), updated.preferences)
        val old = roundtrip(NutritionSharePayload.Product(food)) as NutritionSharePayload.Product
        assertEquals(ProductPreferences(), old.preferences)
        assertEquals(food.copy(id = 0), old.food)
    }

    @Test fun recipeOptionalEstimateStaysOptional() {
        val recipe = RecipeTemplate(9, "Запеканка", listOf(RecipeSlot("Творог", 500.0, RecipeEstimate("Творог 5%", facts)), RecipeSlot("Яйца", 70.0)))
        val result = roundtrip(NutritionSharePayload.Recipe(recipe)) as NutritionSharePayload.Recipe
        assertEquals(recipe.copy(id = 0), result.template)
        assertNull(result.template.estimatedTotal)
    }

    @Test fun dishActualCompositionAndOriginalPlanAreIndependentOfLocalIds() {
        val ingredient = BatchIngredient("Творог", 67, "Творог 5%", facts, 500.0, "4601234567890", "Бренд")
        val draft = PreparedDishDraft(78, "Запеканка", listOf(ingredient), 480.0, listOf(BatchPlanSlot("Творог", 450.0, 0), BatchPlanSlot("Яйца", 70.0, null)))
        val result = (roundtrip(NutritionSharePayload.Dish(draft)) as NutritionSharePayload.Dish).draft
        assertEquals(draft.cookedGrams, result.cookedGrams, 0.000001)
        assertEquals(draft.facts, result.facts)
        assertEquals(draft.plan, result.plan)
        assertEquals(1L, result.recipeId)
        assertEquals(1L, result.ingredients.single().productId)
    }

    @Test fun namedDishSharesBothTitlesAndUsesLegacyWireWhenTitlesMatch() {
        val ingredient = BatchIngredient("Крупа", 67, "Рис", facts, 100.0)
        val draft = PreparedDishDraft(78, "Варёный рис", listOf(ingredient), 300.0,
            listOf(BatchPlanSlot("Крупа", 100.0, 0)), recipeName = "Варёная крупа")
        val result = (roundtrip(NutritionSharePayload.Dish(draft)) as NutritionSharePayload.Dish).draft
        assertEquals(draft.name, result.name)
        assertEquals(draft.recipeName, result.recipeName)
        assertEquals(draft.facts, result.facts)
        assertEquals(draft.plan, result.plan)
        val template = RecipeTemplate(17, "Варёная крупа", listOf(RecipeSlot("Крупа", 100.0, RecipeEstimate("Крупа", facts))))
        assertEquals(true, template.matchesSharedDish(result))
        assertEquals(false, template.copy(name = result.name).matchesSharedDish(result))
        assertEquals(false, template.copy(slots = listOf(RecipeSlot("Крупа", 120.0))).matchesSharedDish(result))
        assertEquals(listOf(RecipeSlot("Крупа", 100.0)), result.sharedRecipeSlots())
        val same = draft.copy(recipeName = draft.name)
        val legacy = (roundtrip(NutritionSharePayload.Dish(same)) as NutritionSharePayload.Dish).draft
        assertEquals(same.name, legacy.name)
        assertEquals(same.name, legacy.recipeName)
    }

    @Test fun mealPreservesPortionsButNotSenderDateOrInventory() {
        val entry = FoodEntry(55, LocalDate.of(2026, 12, 21), Meal.LUNCH, 9L, "Блюдо", facts, 125.0, 78L, "Бренд")
        val result = roundtrip(NutritionSharePayload.MealContents(Meal.LUNCH, listOf(entry))) as NutritionSharePayload.MealContents
        assertEquals(entry.nutrients, result.portions.single().nutrients)
        assertEquals(0L, result.portions.single().id)
        assertNull(result.portions.single().productId)
        assertNull(result.portions.single().batchId)
        assertEquals(LocalDate.ofEpochDay(0), result.portions.single().day)
    }

    @Test fun invalidForeignOversizeAndCorruptLinksRejected() {
        assertThrows(Exception::class.java) { NutritionShareCodec.decode("https://example.com") }
        assertThrows(Exception::class.java) { NutritionShareCodec.decode("openmemeband://nutrition/v2/anything") }
        assertThrows(Exception::class.java) { NutritionShareCodec.decode(NutritionShareCodec.PREFIX + "a".repeat(50_001)) }
        val link = NutritionShareCodec.encode(NutritionSharePayload.Product(FoodProduct(0, "Творог", facts)))
        assertThrows(Exception::class.java) { NutritionShareCodec.decode(link.dropLast(5)) }
    }

    @Test fun extraSnackSlotRetainsStableNameInShare() {
        val entry = FoodEntry(0, LocalDate.of(2026, 12, 22), Meal.SNACK_3, null, "Перекус", facts, 20.0)
        val received = roundtrip(NutritionSharePayload.MealContents(Meal.SNACK_3, listOf(entry))) as NutritionSharePayload.MealContents
        assertEquals(Meal.SNACK_3, received.meal)
        assertEquals(Meal.SNACK_3, received.portions.single().meal)
    }

    @Test fun notesRecipeRoundTripAndLegacyRecipeRemainIndependent() {
        val original = RecipeTemplate(9, "Запеканка", listOf(RecipeSlot("Творог", 500.0)), "Смешать.\nЗапекать.")
        val result = roundtrip(NutritionSharePayload.Recipe(original)) as NutritionSharePayload.Recipe
        assertEquals(original.copy(id = 0), result.template)
        // This fixture uses the exact v1 layout (type 2, no notes field), independently encoded.
        val oldLink = "openmemeband://nutrition/v1/H4sIAAAAAAACA2NiYHPJzMtLLWJgYGBkYAnKTE51qHdgAAMAmPe2hRwAAAA"
        val fixture = NutritionShareCodec.decode(oldLink) as NutritionSharePayload.Recipe
        assertEquals(RecipeTemplate(0, "Dinner", listOf(RecipeSlot("Rice", 500.0))), fixture.template)
        // Blank-note payloads are still encoded/decoded without an extra notes field.
        val old = original.copy(notes = "")
        assertEquals(old.copy(id = 0), (roundtrip(NutritionSharePayload.Recipe(old)) as NutritionSharePayload.Recipe).template)
        assertThrows(IllegalArgumentException::class.java) { original.copy(notes = "x".repeat(1201)) }
    }

    @Test fun personalStorageDateDoesNotChangeV1WireOrTravelToOtherPhone() {
        val ingredient = BatchIngredient("Крупа", 67, "Рис", facts, 100.0)
        val local = PreparedDishDraft(78, "Каша", listOf(ingredient), 300.0, expiresOn = LocalDate.of(2026, 12, 24))
        val encoded = NutritionShareCodec.encode(NutritionSharePayload.Dish(local))
        assertEquals(NutritionShareCodec.encode(NutritionSharePayload.Dish(local.copy(expiresOn = null))), encoded)
        val received = (NutritionShareCodec.decode(encoded) as NutritionSharePayload.Dish).draft
        assertNull(received.expiresOn)
        assertEquals(local.facts, received.facts)
    }
}
