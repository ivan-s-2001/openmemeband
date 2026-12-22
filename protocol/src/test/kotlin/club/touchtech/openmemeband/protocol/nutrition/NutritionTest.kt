package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class NutritionTest {
    private val date = LocalDate.of(2026, 12, 22)
    private val chicken = FoodProduct(1, "Chicken", FoodFacts(Nutrients(165.0, 31.0, 3.6, 0.0)))
    private val rice = FoodProduct(2, "Rice", FoodFacts(Nutrients(130.0, 2.7, .3, 28.0)))

    @Test fun `amount scales by actual grams not nominal servings`() {
        val serving = chicken.entry(date, Meal.LUNCH, 75.0)
        assertEquals(123.75, serving.nutrients.kcal, 1e-8)
        assertEquals(23.25, serving.nutrients.protein, 1e-8)
        assertEquals(2.7, serving.nutrients.fat, 1e-8)
    }

    @Test fun `meal and day totals preserve precision and isolate dates`() {
        val a = chicken.entry(date, Meal.LUNCH, 75.0)
        val b = rice.entry(date, Meal.LUNCH, 150.0)
        val c = rice.entry(date, Meal.DINNER, 32.5)
        val day = NutritionDay(date, listOf(a, b, c))
        assertEquals(318.75, day.mealTotal(Meal.LUNCH).kcal, 1e-8)
        assertEquals(361.0, day.total.kcal, 1e-8)
        assertEquals(Nutrients.ZERO, day.mealTotal(Meal.BREAKFAST))
        assertFailsWith<IllegalArgumentException> { day.copy(entries = listOf(c.copy(day = date.plusDays(1)))) }
    }

    @Test fun `product edits do not mutate logged food snapshots`() {
        val entry = chicken.entry(date, Meal.BREAKFAST, 100.0)
        val changed = chicken.copy(name = "Other chicken", facts = FoodFacts(Nutrients(200.0, 20.0, 5.0, 1.0)))
        assertEquals("Chicken", entry.name)
        assertEquals(165.0, entry.nutrients.kcal)
        assertEquals(200.0, changed.entry(date, Meal.LUNCH, 100.0).nutrients.kcal)
        assertEquals(82.5, entry.copy(grams = 50.0).nutrients.kcal)
    }

    @Test fun `recipe density derives from measured cooked weight`() {
        val recipe = FoodRecipe(listOf(chicken.ingredient(200.0), rice.ingredient(100.0)), 250.0)
        assertEquals(460.0, recipe.total.kcal)
        assertEquals(184.0, recipe.facts.per100.kcal, 1e-8)
        val product = FoodProduct(0, "Rice and chicken", recipe.facts, recipe = recipe)
        assertEquals(230.0, product.entry(date, Meal.DINNER, 125.0).nutrients.kcal, 1e-8)
        val largerYield = recipe.copy(cookedGrams = 460.0)
        assertEquals(100.0, largerYield.facts.per100.kcal, 1e-8)
    }

    @Test fun `invalid labels and quantities are rejected`() {
        assertFailsWith<IllegalArgumentException> { FoodFacts(Nutrients(1001.0, 0.0, 0.0, 0.0)) }
        assertFailsWith<IllegalArgumentException> { Nutrients(Double.NaN, 0.0, 0.0, 0.0) }
        assertFailsWith<IllegalArgumentException> { chicken.entry(date, Meal.LUNCH, 0.0) }
        assertFailsWith<IllegalArgumentException> { FoodRecipe(emptyList(), 100.0) }
        assertFailsWith<IllegalArgumentException> { FoodRecipe(listOf(chicken.ingredient(300.0)), 1.0).facts }
    }

    @Test fun `IOM documented example applies PA to both weight and height`() {
        val config = NutritionSettings(NutritionGoalMode.ESTIMATED)
        val profile = NutritionProfileInput(28, NutritionReferenceSex.FEMALE, 168, 65.0)
        val targets = config.estimate(profile, NutritionActivity.LOW_ACTIVE, NutritionWeightGoal.MAINTAIN)!!
        assertEquals(2255.38264, targets.kcal!!, 1e-5)
        assertEquals(targets.kcal!!, targets.protein!! * 4 + targets.fat!! * 9 + targets.carbs!! * 4, 1e-8)
    }

    @Test fun `explicit pace replaces a default deficit and goal reached uses maintenance`() {
        val config = NutritionSettings(NutritionGoalMode.ESTIMATED)
        val profile = NutritionProfileInput(25, NutritionReferenceSex.MALE, 180, 90.0)
        val maintenance = config.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.MAINTAIN)!!.kcal!!
        assertNull(config.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE))
        assertEquals(maintenance - 440, config.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE, .4)!!.kcal!!, 1e-8)
        assertEquals(maintenance, config.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE, .4, 90.0)!!.kcal!!, 1e-8)
        assertNull(config.estimate(profile, NutritionActivity.ACTIVE, NutritionWeightGoal.LOSE, 5.0))
    }

    @Test fun `missing profile and underage require manual override not invented estimates`() {
        val manual = NutritionTargets(2100.0, 105.0, 70.0, 250.0, 1800)
        val config = NutritionSettings(NutritionGoalMode.ESTIMATED, manual)
        assertEquals(NutritionTargets(waterMl = manual.waterMl), config.effective(null, NutritionActivity.ACTIVE, NutritionWeightGoal.MAINTAIN))
        val child = NutritionProfileInput(17, NutritionReferenceSex.FEMALE, 165, 55.0)
        assertNull(config.estimate(child, NutritionActivity.ACTIVE, NutritionWeightGoal.MAINTAIN))
        assertNull(config.estimate(child.copy(ageYears = 20), null, NutritionWeightGoal.MAINTAIN))
        assertEquals(manual, config.copy(mode = NutritionGoalMode.MANUAL).effective(child, null, null))
    }
}
