package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MealBasketTest {
    private val date = LocalDate.of(2026, 12, 23)
    private val facts = FoodFacts(Nutrients(100.0, 10.0, 4.0, 8.0))

    @Test fun quickMacroTotalsUseActualPortionAndNeverCreateCatalogOrBatchLink() {
        val total = Nutrients(300.0, 30.0, 12.0, 24.0)
        val line = quickMacroLine(" Обед ", 250.0, total)
        val entry = line.entry(date, Meal.LUNCH)
        assertEquals("Обед", entry.name)
        assertEquals(250.0, entry.grams, 0.00001)
        assertEquals(null, entry.productId)
        assertEquals(null, entry.batchId)
        assertEquals(300.0, entry.nutrients.kcal, 0.00001)
        assertEquals(30.0, entry.nutrients.protein, 0.00001)
        assertEquals(150.0, line.withGrams(125.0).entry(date, Meal.DINNER).nutrients.kcal, 0.00001)
        assertTrue(runCatching { quickMacroLine("Неверно", 0.0, total) }.isFailure)
        assertTrue(runCatching { quickMacroLine("Неверно", 1.0, total) }.isFailure)
    }

    @Test fun templateRoundTripIsDetachedAndCanBeAppliedAgainWithoutStock() {
        val old = FoodEntry(5, date, Meal.BREAKFAST, null, "Рис", facts, 150.0, 18L)
        val copied = templatePortions(listOf(old))
        val decoded = NutritionShareCodec.decode(NutritionShareCodec.encode(NutritionSharePayload.MealContents(Meal.BREAKFAST, copied))) as NutritionSharePayload.MealContents
        val template = MealTemplate(2, "Завтрак", decoded.portions)
        val first = template.basket().single()
        val second = template.basket().single()
        assertNotEquals(first.key, second.key)
        assertEquals(null, first.entry(date, Meal.LUNCH).batchId)
        assertEquals(null, first.entry(date, Meal.LUNCH).productId)
        assertEquals(150.0, first.entry(date, Meal.LUNCH).nutrients.kcal, 0.00001)
        assertEquals(18L, old.batchId)
    }

    @Test fun basketReservesEveryPortionAndRechecksBatchMetadataWithoutBlockingConsumption() {
        val batch = PreparedDish(9, 2, "Рис", 1L, 400_000, 250_000, 100.0, facts)
        val first = MealBasketLine.Batch(batch, 100.0)
        val second = MealBasketLine.Batch(batch, 120.0)
        assertEquals(30_000L, remainingBatchForBasket(batch, listOf(first, second)))
        assertEquals(150_000L, remainingBatchForBasket(batch, listOf(first, second), second.key))
        assertEquals(true, first.matches(batch.copy(remainingUnits = 200_000)))
        assertEquals(false, first.matches(batch.copy(name = "Гречка")))
        assertEquals(9L, first.entry(date, Meal.BREAKFAST).batchId)
        assertEquals(0L, remainingBatchForBasket(batch.copy(remainingUnits = 200_000), listOf(first, second)))
        assertEquals(true, basketStockValid(listOf(first, second), listOf(batch)))
        assertEquals(false, basketStockValid(listOf(first, second), listOf(batch.copy(remainingUnits = 200_000))))
        assertEquals(false, basketStockValid(listOf(first), emptyList()))
    }

    @Test fun futureDatesAndDuplicateOperationLinesAreRejected() {
        val line = MealBasketLine.Product(FoodProduct(3, "Кефир", facts), 100.0)
        validateBasket(listOf(line), date, date)
        assertTrue(runCatching { validateBasket(listOf(line, line), date, date) }.isFailure)
        assertTrue(runCatching { validateBasket(listOf(line), date.plusDays(1), date) }.isFailure)
        assertTrue(runCatching { validateBasket(emptyList(), date, date) }.isFailure)
    }

    @Test fun quickMacroRejectsTotalsExceedingActualPortionMass() {
        assertTrue(runCatching { quickMacroLine("Неверно", 100.0, Nutrients(300.0, 90.0, 90.0, 90.0)) }.isFailure)
        assertTrue(runCatching { quickMacroLine("Неверно", 200.0, Nutrients(300.0, 90.0, 90.0, 90.0)) }.isFailure)
        assertEquals(90.0, quickMacroLine("Обед", 300.0, Nutrients(300.0, 90.0, 90.0, 90.0)).food.nutrients.protein, 0.00001)
    }
}
