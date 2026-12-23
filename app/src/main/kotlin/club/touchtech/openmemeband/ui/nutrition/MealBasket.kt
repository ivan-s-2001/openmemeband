package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.hasPlausibleNutritionMass
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import java.time.LocalDate
import java.util.UUID

internal const val MAX_MEAL_BASKET = 128
internal sealed interface MealBasketLine {
    val key: UUID
    val grams: Double
    fun entry(day: LocalDate, meal: Meal): FoodEntry

    data class Product(val food: FoodProduct, override val grams: Double, val saveToCatalog: Boolean = false,
        override val key: UUID = UUID.randomUUID(), val preferences: ProductPreferences? = null) : MealBasketLine {
        init { require(food.recipe == null); validGrams(grams); require(!saveToCatalog || food.id == 0L) }
        override fun entry(day: LocalDate, meal: Meal): FoodEntry = food.entry(day, meal, grams)
    }

    data class Batch(val expected: PreparedDish, override val grams: Double, override val key: UUID = UUID.randomUUID()) : MealBasketLine {
        init { BatchMass.units(grams) }
        override fun entry(day: LocalDate, meal: Meal): FoodEntry = FoodEntry(0, day, meal, null, expected.name, expected.facts, grams, expected.id)
        fun matches(current: PreparedDish): Boolean = expected.id == current.id && expected.cookedUnits == current.cookedUnits &&
            expected.name == current.name && expected.facts == current.facts && expected.recipeId == current.recipeId
    }

    data class Snapshot(val food: FoodEntry, override val grams: Double = food.grams, override val key: UUID = UUID.randomUUID()) : MealBasketLine {
        init { validGrams(grams); require(food.batchId == null && food.productId == null && food.id == 0L) }
        override fun entry(day: LocalDate, meal: Meal): FoodEntry = food.copy(day = day, meal = meal, grams = grams)
    }
}

internal fun MealBasketLine.withGrams(value: Double): MealBasketLine = when (this) {
    is MealBasketLine.Product -> copy(grams = value)
    is MealBasketLine.Batch -> copy(grams = value)
    is MealBasketLine.Snapshot -> copy(grams = value)
}

/** Actual portion totals; never invent weight or unknown macros. */
internal fun quickMacroLine(name: String, grams: Double, totals: Nutrients, key: UUID = UUID.randomUUID()): MealBasketLine.Snapshot {
    validGrams(grams)
    val facts = FoodFacts(totals * (100.0 / grams))
    require(facts.per100.hasPlausibleNutritionMass()) { "Invalid macronutrient mass" }
    return MealBasketLine.Snapshot(FoodEntry(0, LocalDate.ofEpochDay(0), Meal.BREAKFAST, null, nutritionName(name), facts, grams), key = key)
}

internal data class MealTemplate(val id: Long, val name: String, val portions: List<FoodEntry>) {
    init {
        require(id > 0)
        nutritionName(name)
        require(portions.size in 1..MAX_MEAL_BASKET && portions.all { it.id == 0L && it.batchId == null && it.productId == null })
    }
    fun basket(): List<MealBasketLine> = portions.map { MealBasketLine.Snapshot(it) }
}

internal fun templatePortions(entries: List<FoodEntry>): List<FoodEntry> {
    require(entries.size in 1..MAX_MEAL_BASKET)
    return entries.map {
        it.copy(id = 0, day = LocalDate.ofEpochDay(0), productId = null, batchId = null,
            catalogSource = null, catalogSourceId = null)
    }
}

internal fun validateBasket(lines: List<MealBasketLine>, day: LocalDate, today: LocalDate = LocalDate.now()) {
    require(!day.isAfter(today))
    require(lines.size in 1..MAX_MEAL_BASKET && lines.map { it.key }.distinct().size == lines.size)
}

internal fun remainingBatchForBasket(batch: PreparedDish, lines: List<MealBasketLine>, excluding: UUID? = null): Long {
    val reserved = lines.filterIsInstance<MealBasketLine.Batch>().filter { it.expected.id == batch.id && it.key != excluding }
        .sumOf { BatchMass.units(it.grams) }
    return (batch.remainingUnits - reserved).coerceAtLeast(0)
}

/** Advisory live validation; the writer still checks and deducts inside its transaction. */
internal fun basketStockValid(lines: List<MealBasketLine>, current: List<PreparedDish>): Boolean =
    lines.filterIsInstance<MealBasketLine.Batch>().groupBy { it.expected.id }.all { (id, selected) ->
        val batch = current.firstOrNull { it.id == id }
        batch != null && selected.all { it.matches(batch) } && selected.sumOf { BatchMass.units(it.grams) } <= batch.remainingUnits
    }
