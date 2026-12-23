package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.FoodRecipe
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.asRecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.extraNutrientCoverage
import club.touchtech.openmemeband.protocol.nutrition.foodLookupDraft
import club.touchtech.openmemeband.protocol.nutrition.mergeCompatibleExtras
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtraNutrientsTest {
    private val known = Nutrients(120.0, 5.0, 4.0, 16.0, fiber = 3.0, sugars = 0.0, salt = 0.5)
    private val unknown = Nutrients(100.0, 1.0, 2.0, 20.0)
    private val product = FoodProduct(1, "Продукт", FoodFacts(known))
    private val day = LocalDate.of(2026, 12, 23)

    @Test
    fun portionsAndActualYieldConserveKnownAndUnknown() {
        val portion = product.facts.portion(50.0)
        assertEquals(1.5, portion.fiber!!, 0.0001)
        assertEquals(0.0, portion.sugars!!, 0.0001)
        assertNull(portion.saturatedFat)
        val same = FoodRecipe(listOf(product.ingredient(100.0)), 50.0).facts.per100
        assertEquals(6.0, same.fiber!!, 0.0001)
        assertNull(same.saturatedFat)
        val mixed = FoodRecipe(listOf(product.ingredient(100.0), FoodProduct(2, "Без этикетки", FoodFacts(unknown)).ingredient(100.0)), 160.0)
        assertNull(mixed.facts.per100.fiber)
        assertNull(mixed.facts.per100.sugars)
    }

    @Test
    fun diaryCoverageReportsKnownSubtotalAndUnknownSeparately() {
        val first = product.entry(day, Meal.BREAKFAST, 50.0)
        val second = FoodProduct(2, "Без этикетки", FoodFacts(unknown)).entry(day, Meal.BREAKFAST, 50.0)
        val coverage = extraNutrientCoverage(listOf(first, second))
        assertEquals(1.5, coverage.fiber.knownGrams!!, 0.0001)
        assertEquals(1, coverage.fiber.knownEntries)
        assertEquals(2, coverage.fiber.totalEntries)
        assertEquals(0.0, coverage.sugars.knownGrams!!, 0.0001)
        assertNull(coverage.saturatedFat.knownGrams)
        assertNull(extraNutrientCoverage(emptyList()).fiber.knownGrams)
    }

    @Test
    fun catalogUsesOnlyExplicitValuesAndNoLiquidGuess() {
        val fields = mapOf("energy-kcal_100g" to 120, "proteins_100g" to 5, "fat_100g" to 4, "carbohydrates_100g" to 16,
            "fiber_100g" to 3, "sugars_100g" to 0, "salt_100g" to 0.5, "saturated-fat_serving" to 1)
        val draft = foodLookupDraft(mapOf("product_name" to "Bread"), fields, emptyList(), "en")!!
        assertEquals(known, draft.asRecipeEstimate()!!.facts.per100)
        val liquid = foodLookupDraft(mapOf("product_name" to "Drink", "quantity" to "330 ml"), fields, emptyList(), "en")!!
        assertNull(liquid.fiber)
        assertNull(liquid.sugars)
        assertNull(liquid.salt)
    }

    @Test
    fun qrV2RetainsExtrasAndLegacyDoesNotInventValues() {
        val payload = NutritionSharePayload.Product(product.copy(id = 0))
        val encoded = NutritionShareCodec.encode(payload)
        assertTrue(encoded.startsWith(NutritionShareCodec.EXTRA_PREFIX))
        assertEquals(payload, NutritionShareCodec.decode(encoded))
        val legacy = NutritionShareCodec.encode(payload, includeExtras = false)
        assertTrue(legacy.startsWith(NutritionShareCodec.PREFIX))
        val old = (NutritionShareCodec.decode(legacy) as NutritionSharePayload.Product).food.facts.per100
        assertFalse(old.hasExtras)
        assertEquals(known, known.mergeCompatibleExtras(old))
        assertEquals(known, old.mergeCompatibleExtras(known))
        assertNull(known.mergeCompatibleExtras(known.copy(salt = 1.0)))
        val meal = NutritionSharePayload.MealContents(Meal.BREAKFAST, listOf(product.entry(day, Meal.BREAKFAST, 50.0)))
        val exported = NutritionShareCodec.decode(NutritionShareCodec.encode(meal)) as NutritionSharePayload.MealContents
        assertEquals(known, exported.portions.single().facts.per100)
    }

    @Test
    fun legacyReceiptsAndLocalSaveableAndFamilyProductBlobs() {
        assertEquals("Nutrients(kcal=100.0, protein=1.0, fat=2.0, carbs=20.0)", unknown.toString())
        val actual = listOf(ActualSlot("ингредиент", product, "100"))
        assertEquals(actual, decodePreparation(encodePreparation(actual)))
        val family = club.touchtech.openmemeband.family.FamilyProduct(java.util.UUID.randomUUID(), product.copy(id = 0))
        assertEquals(family, club.touchtech.openmemeband.family.FamilyWire.decodeProduct(club.touchtech.openmemeband.family.FamilyWire.encodeProduct(family)))
        val wire = club.touchtech.openmemeband.family.FamilyRequest.PublishProduct(java.util.UUID.randomUUID(), family)
        val legacy = club.touchtech.openmemeband.family.FamilyWire.request(club.touchtech.openmemeband.family.FamilyWire.encode(wire))
            as club.touchtech.openmemeband.family.FamilyRequest.PublishProduct
        assertFalse(legacy.product.food.facts.per100.hasExtras)
        assertEquals(wire.operation, legacy.operation)
    }

    @Test
    fun extraOcrIsExplicitAndScaleableButNeverSodiumOrAddedSugars() {
        val values = parseNutritionLabel("""
            Per serving
            Serving size 50 g
            Fiber 2 g
            Total Sugars 3 g
            Added sugars 1 g
            Sodium 100 mg
            Salt 0,25 g
            Saturated Fat 1 g
            Total Fat 4 g
        """.trimIndent()).values
        assertEquals(2.0, values.fiber!!, 0.001)
        assertEquals(3.0, values.sugars!!, 0.001)
        assertEquals(0.25, values.salt!!, 0.001)
        assertEquals(1.0, values.saturatedFat!!, 0.001)
        assertEquals(4.0, values.fat!!, 0.001)
        assertEquals(0.5, values.per100(LabelBasis.PER_SERVING, 50.0)!!.salt!!, 0.001)
        val uncertain = parseNutritionLabel("на 100 г\nСоль <1 г\nКлетчатка 2 г 4 г\nСахара 5\nSodium 100 mg").values
        assertNull(uncertain.salt); assertNull(uncertain.fiber); assertNull(uncertain.sugars)
    }
}
