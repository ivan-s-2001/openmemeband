package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.BatchIngredient
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.BatchPlanSlot
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import java.math.BigDecimal
import java.util.UUID

/** Choosing a package never implicitly confirms the planned quantity. */
internal data class ActualSlot(
    val plannedName: String,
    val product: FoodProduct? = null,
    val grams: String,
    val omitted: Boolean = false,
    val extra: Boolean = false,
    val key: UUID = UUID.randomUUID(),
    val plannedGrams: Double? = null,
    val confirmed: Boolean = false,
) {
    fun select(food: FoodProduct): ActualSlot = copy(product = food, omitted = false, confirmed = false)

    fun confirm(mass: Double): ActualSlot {
        require(product != null)
        BatchMass.units(mass)
        return copy(grams = BigDecimal.valueOf(mass).stripTrailingZeros().toPlainString(), confirmed = true, omitted = false)
    }

    fun ingredient(): BatchIngredient? = runCatching {
        require(confirmed && !omitted)
        val actual = requireNotNull(product)
        BatchIngredient(plannedName, actual.id, actual.name, actual.facts, requireNotNull(parseBatchMass(grams)),
            actual.barcode, actual.brand, actual.catalogSource, actual.catalogSourceId)
    }.getOrNull()
}

internal fun parseBatchMass(text: String): Double? = text.replace(',', '.').toDoubleOrNull()?.takeIf {
    runCatching { BatchMass.units(it) }.isSuccess
}

/** Use the confirmed real foods only. The original slot mapping remains immutable after cooking. */
internal fun buildPreparedDraft(template: RecipeTemplate, slots: List<ActualSlot>, cooked: String): PreparedDishDraft? = runCatching {
    val included = slots.filterNot { it.omitted }
    val ingredients = included.map { requireNotNull(it.ingredient()) }
    val indexByKey = included.mapIndexed { index, slot -> slot.key to index }.toMap()
    val plan = slots.filterNot { it.extra }.map {
        BatchPlanSlot(it.plannedName, requireNotNull(it.plannedGrams), indexByKey[it.key])
    }
    PreparedDishDraft(template.id, template.name, ingredients, requireNotNull(parseBatchMass(cooked)), plan)
}.getOrNull()
