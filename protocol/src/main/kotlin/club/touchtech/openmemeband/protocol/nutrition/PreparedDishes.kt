package club.touchtech.openmemeband.protocol.nutrition

import java.math.BigDecimal
import java.time.LocalDate

/** Approximate facts, detached from whatever actual package is used for a later batch. */
public data class RecipeEstimate(
    public val label: String,
    public val facts: FoodFacts,
    public val source: String? = null,
    public val sourceId: String? = null,
) {
    init { nutritionName(label) }
}

/** A reusable plan, not an item to log in the diary. Product choices belong to the actual batch. */
public data class RecipeSlot(public val name: String, public val plannedGrams: Double, public val estimate: RecipeEstimate? = null) {
    init { nutritionName(name); validGrams(plannedGrams) }

    public val estimatedNutrients: Nutrients? get() = estimate?.facts?.portion(plannedGrams)
}

public const val MAX_RECIPE_NOTES: Int = 1200

public data class RecipeTemplate(
    public val id: Long,
    public val name: String,
    public val slots: List<RecipeSlot>,
    public val notes: String = "",
) {
    init {
        require(id >= 0)
        nutritionName(name)
        require(slots.isNotEmpty())
        require(notes.length <= MAX_RECIPE_NOTES && notes.all { !it.isISOControl() || it in "\n\r\t" })
    }

    public val plannedRawGrams: Double get() = slots.sumOf { it.plannedGrams }
    public val estimatedSlots: Int get() = slots.count { it.estimate != null }
    public val estimatedTotal: Nutrients? get() = if (estimatedSlots == slots.size)
        slots.fold(Nutrients.ZERO) { acc, slot -> acc + requireNotNull(slot.estimatedNutrients) } else null
}

/** A snapshot of the actual package used for a planned ingredient. */
public data class BatchIngredient(
    public val plannedName: String,
    public val productId: Long,
    public val productName: String,
    public val facts: FoodFacts,
    public val grams: Double,
    public val barcode: String? = null,
    public val brand: String? = null,
    public val catalogSource: String? = null,
    public val catalogSourceId: String? = null,
) {
    init {
        nutritionName(plannedName)
        nutritionName(productName)
        require(productId > 0 || (productId == 0L && catalogSource == "family_product" &&
            runCatching { java.util.UUID.fromString(catalogSourceId) }.isSuccess))
        BatchMass.units(grams)
        require(barcode == null || (barcode.length in 1..32 && barcode.all { it in '0'..'9' }))
    }

    public val nutrients: Nutrients get() = facts.portion(grams)
}

/** Immutable original recipe slot. A null actual index means the cook deliberately skipped it. */
public data class BatchPlanSlot(public val name: String, public val plannedGrams: Double, public val actualIndex: Int?) {
    init {
        nutritionName(name)
        validGrams(plannedGrams)
        require(actualIndex == null || actualIndex >= 0)
    }
}

public data class PreparedDishDraft(
    public val recipeId: Long,
    public val name: String,
    public val ingredients: List<BatchIngredient>,
    public val cookedGrams: Double,
    public val plan: List<BatchPlanSlot> = emptyList(),
    public val recipeName: String = name,
    /** Personal local date set by the owner; never a food-safety guarantee or a wire field. */
    public val expiresOn: LocalDate? = null,
) {
    init {
        require(recipeId > 0)
        nutritionName(name)
        nutritionName(recipeName)
        require(ingredients.isNotEmpty())
        BatchMass.units(cookedGrams)
        val mapped = plan.mapNotNull { it.actualIndex }
        require(mapped.distinct().size == mapped.size)
        require(plan.all { slot -> slot.actualIndex?.let { ingredients.getOrNull(it)?.plannedName == slot.name } ?: true })
        // Reject inconsistent inputs (e.g. a finished mass too small to hold its nutrients).
        facts
    }

    public val rawGrams: Double get() = ingredients.sumOf { it.grams }
    public val total: Nutrients get() = ingredients.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients }
    public val facts: FoodFacts get() = FoodFacts(total * (100.0 / cookedGrams))
}

public data class PreparedDish(
    public val id: Long,
    public val recipeId: Long,
    public val name: String,
    public val createdAt: Long,
    public val cookedUnits: Long,
    public val remainingUnits: Long,
    public val rawGrams: Double,
    public val facts: FoodFacts,
    public val recipeName: String = name,
    /** Personal local date set by the owner; never a food-safety guarantee or a wire field. */
    public val expiresOn: LocalDate? = null,
) {
    init {
        require(id > 0 && recipeId > 0)
        nutritionName(name)
        nutritionName(recipeName)
        BatchMass.adjust(cookedUnits, remainingUnits, 0, 0)
        require(rawGrams.isFinite() && rawGrams > 0)
    }

    public val cookedGrams: Double get() = BatchMass.grams(cookedUnits)
    public val remainingGrams: Double get() = BatchMass.grams(remainingUnits)
}

/** Editor baseline excludes remaining stock from conflict detection: actual deductions/returns
 * can happen while a user edits the composition. Names, facts, yield and original plan cannot. */
public data class PreparedDishEditBasis(
    public val batch: PreparedDish,
    public val ingredients: List<BatchIngredient>,
    public val plan: List<BatchPlanSlot>,
) {
    init {
        require(ingredients.isNotEmpty())
        val mapped = plan.mapNotNull { it.actualIndex }
        require(mapped.distinct().size == mapped.size)
        require(plan.all { slot -> slot.actualIndex?.let { ingredients.getOrNull(it)?.plannedName == slot.name } ?: true })
    }

    public fun matches(current: PreparedDish, actual: List<BatchIngredient>, originalPlan: List<BatchPlanSlot>): Boolean =
        batch.cookedUnits == current.cookedUnits &&
            batch.copy(remainingUnits = current.remainingUnits, recipeName = current.recipeName) == current &&
            ingredients == actual && plan == originalPlan

    /** Keep the original template slot labels/quantities; only the mapping to corrected actuals may change. */
    public fun validate(draft: PreparedDishDraft) {
        require(draft.recipeId == batch.recipeId)
        require(draft.recipeName == batch.recipeName)
        require(draft.plan.map { it.name to it.plannedGrams } == plan.map { it.name to it.plannedGrams })
    }
}

/** Fixed-point inventory (one unit = one milligram). No rounding drift or negative remaining mass. */
public object BatchMass {
    public const val MAX_UNITS: Long = 100_000_000L

    public fun units(grams: Double): Long {
        validGrams(grams)
        return BigDecimal.valueOf(grams).movePointRight(3).longValueExact().also {
            require(it in 1..MAX_UNITS)
        }
    }

    public fun grams(units: Long): Double {
        require(units in 0..MAX_UNITS)
        return units / 1000.0
    }

    /** A yield correction changes only unconsumed stock. Already consumed mass stays spent. */
    public fun editedRemaining(initial: Long, remaining: Long, newInitial: Long): Long {
        adjust(initial, remaining, 0, 0)
        require(newInitial in 1..MAX_UNITS)
        val spent = initial - remaining
        require(newInitial >= spent)
        return newInitial - spent
    }

    /** Replace an existing deduction with a new one. Zero releases/restores without a new deduction. */
    public fun adjust(initial: Long, remaining: Long, oldConsumed: Long, newConsumed: Long): Long {
        require(initial in 1..MAX_UNITS)
        require(remaining in 0..initial)
        require(oldConsumed in 0..initial - remaining)
        require(newConsumed >= 0 && newConsumed <= remaining + oldConsumed)
        return remaining + oldConsumed - newConsumed
    }
}
