package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.BatchIngredient
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.BatchPlanSlot
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishEditBasis
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.hasPlausibleNutritionMass
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import java.math.BigDecimal
import java.math.RoundingMode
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
    val previousProductName: String? = null,
) {
    fun select(food: FoodProduct): ActualSlot = copy(product = food, omitted = false, confirmed = false, previousProductName = null)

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
internal fun buildPreparedDraft(
    template: RecipeTemplate,
    slots: List<ActualSlot>,
    cooked: String,
    dishName: String = template.name,
    legacyFacts: FoodFacts? = null,
): PreparedDishDraft? = runCatching {
    val included = slots.filterNot { it.omitted }
    val ingredients = included.map { requireNotNull(it.ingredient()) }
    val indexByKey = included.mapIndexed { index, slot -> slot.key to index }.toMap()
    val plan = slots.filterNot { it.extra }.map {
        BatchPlanSlot(it.plannedName, requireNotNull(it.plannedGrams), indexByKey[it.key])
    }
    PreparedDishDraft(template.id, nutritionName(dishName), ingredients, requireNotNull(parseBatchMass(cooked)), plan, recipeName = template.name).also {
        require(it.facts == legacyFacts || it.facts.per100.hasPlausibleNutritionMass())
    }
}.getOrNull()

/** Re-edit from immutable batch snapshots, not the current catalogue or recipe. Removed planned
 * ingredients stay in the original plan with a null mapping; appended extras are never recipe slots. */
internal fun initialBatchEditSlots(basis: PreparedDishEditBasis): List<ActualSlot> {
    fun actual(item: BatchIngredient, planned: Double?, extra: Boolean): ActualSlot {
        val food = FoodProduct(item.productId, item.productName, item.facts, item.barcode, brand = item.brand,
            catalogSource = item.catalogSource, catalogSourceId = item.catalogSourceId)
        return ActualSlot(item.plannedName, food, massText(item.grams), extra = extra, plannedGrams = planned, confirmed = true)
    }
    val mapped = basis.plan.mapNotNull { it.actualIndex }.toSet()
    return basis.plan.map { slot ->
        slot.actualIndex?.let { actual(basis.ingredients[it], slot.plannedGrams, extra = false) }
            ?: ActualSlot(slot.name, grams = massText(slot.plannedGrams), omitted = true, plannedGrams = slot.plannedGrams)
    } + basis.ingredients.filterIndexed { index, _ -> index !in mapped }.map { actual(it, null, extra = true) }
}

internal fun PreparedDishEditBasis.editorTemplate(): RecipeTemplate = RecipeTemplate(batch.recipeId, batch.recipeName,
    plan.map { RecipeSlot(it.name, it.plannedGrams) }.ifEmpty { ingredients.map { RecipeSlot(it.plannedName, it.grams) } })

internal fun buildEditedDraft(basis: PreparedDishEditBasis, slots: List<ActualSlot>, cooked: String, dishName: String,
    liveBatch: PreparedDish = basis.batch): PreparedDishDraft? =
    runCatching {
        val draft = requireNotNull(buildPreparedDraft(basis.editorTemplate(), slots, cooked, dishName, legacyFacts = basis.batch.facts))
        basis.validate(draft)
        require(basis.matches(liveBatch, basis.ingredients, basis.plan))
        BatchMass.editedRemaining(liveBatch.cookedUnits, liveBatch.remainingUnits, BatchMass.units(draft.cookedGrams))
        draft.copy(expiresOn = basis.batch.expiresOn)
    }.getOrNull()

/** A past batch is read-only inspiration, never a new stock reservation or a saved yield. */
internal data class PreviousPreparation(
    val ingredients: List<BatchIngredient>,
    val plan: List<BatchPlanSlot>,
)

internal fun initialPreparationSlots(template: RecipeTemplate): List<ActualSlot> =
    template.slots.map { ActualSlot(it.name, grams = massText(it.plannedGrams), plannedGrams = it.plannedGrams) }

private fun massText(grams: Double): String = BigDecimal.valueOf(grams).stripTrailingZeros().toPlainString()

/** Keep the prior ordinal map, including deliberately skipped slots and extras.
 * A template with changed/incompatible slot names is never matched approximately. */
internal fun repeatPreparation(
    template: RecipeTemplate,
    previous: PreviousPreparation,
    products: List<FoodProduct>,
): List<ActualSlot>? = runCatching {
    val plan = previous.plan
    val current = template.slots
    require(plan.size == current.size && plan.indices.all { plan[it].name == current[it].name })
    val mapped = plan.mapNotNull { it.actualIndex }
    require(mapped.distinct().size == mapped.size)
    require(plan.all { item ->
        item.actualIndex?.let { previous.ingredients.getOrNull(it)?.plannedName == item.name } ?: true
    })
    fun actual(item: BatchIngredient, planned: Double?, extra: Boolean): ActualSlot {
        val food = products.firstOrNull {
            it.recipe == null && (if (item.productId > 0) it.id == item.productId
            else it.catalogSource == item.catalogSource && it.catalogSourceId == item.catalogSourceId)
        }
        // A changed package is visible, but needs reconfirmation. Missing products require a fresh selection.
        val unchanged = food != null && food.name == item.productName && food.brand == item.brand &&
            food.barcode == item.barcode && food.facts == item.facts &&
            food.catalogSource == item.catalogSource && food.catalogSourceId == item.catalogSourceId
        return ActualSlot(item.plannedName, food, massText(item.grams), extra = extra,
            plannedGrams = planned, confirmed = unchanged, previousProductName = item.productName)
    }
    val base = plan.map { slot ->
        val item = slot.actualIndex?.let(previous.ingredients::get)
        if (item == null) ActualSlot(slot.name, grams = massText(slot.plannedGrams),
            omitted = true, plannedGrams = slot.plannedGrams)
        else actual(item, slot.plannedGrams, extra = false)
    }
    base + previous.ingredients.filterIndexed { index, _ -> index !in mapped }.map { actual(it, null, extra = true) }
}.getOrNull()

/** Scale the whole visible draft, in milligrams. Reject the operation rather than dropping a
 * tiny ingredient or overflowing one; never reuse an old cooked weight or touch finished stock. */
internal fun scalePreparation(slots: List<ActualSlot>, factorText: String): List<ActualSlot>? = runCatching {
    val factor = factorText.replace(',', '.').toBigDecimal()
    require(factor > BigDecimal.ZERO && factor <= BigDecimal("1000"))
    fun scaled(grams: Double): Double {
        val result = BigDecimal.valueOf(grams).multiply(factor).setScale(3, RoundingMode.HALF_UP).toDouble()
        BatchMass.units(result)
        return result
    }
    slots.map { slot ->
        slot.copy(
            grams = if (slot.grams.isBlank()) "" else massText(scaled(requireNotNull(parseBatchMass(slot.grams)))),
            plannedGrams = slot.plannedGrams?.let(::scaled),
        )
    }
}.getOrNull()

/** Primitive saveables survive activity recreation without a second nutrition record. */
internal fun encodePreparation(slots: List<ActualSlot>): List<String> = listOf("extras-v2") + slots.flatMap { slot ->
    val food = slot.product
    listOf(slot.plannedName, slot.grams, slot.omitted.toString(), slot.extra.toString(), slot.key.toString(),
        slot.plannedGrams?.toString().orEmpty(), slot.confirmed.toString(), slot.previousProductName.orEmpty(),
        food?.id?.toString().orEmpty(), food?.name.orEmpty(), food?.facts?.per100?.kcal?.toString().orEmpty(),
        food?.facts?.per100?.protein?.toString().orEmpty(), food?.facts?.per100?.fat?.toString().orEmpty(),
        food?.facts?.per100?.carbs?.toString().orEmpty(), food?.barcode.orEmpty(), food?.brand.orEmpty(),
        food?.catalogSource.orEmpty(), food?.catalogSourceId.orEmpty(), food?.facts?.per100?.fiber?.toString().orEmpty(), food?.facts?.per100?.sugars?.toString().orEmpty(), food?.facts?.per100?.salt?.toString().orEmpty(), food?.facts?.per100?.saturatedFat?.toString().orEmpty())
}

internal fun decodePreparation(values: List<String>): List<ActualSlot>? = runCatching {
    val extended = values.firstOrNull() == "extras-v2"
    val fields = if (extended) values.drop(1) else values
    val width = if (extended) 22 else 18
    require(fields.isNotEmpty() && fields.size % width == 0)
    fields.chunked(width).map { v ->
        val food = v[8].takeIf { it.isNotEmpty() }?.let {
            FoodProduct(it.toLong(), v[9], FoodFacts(Nutrients(v[10].toDouble(), v[11].toDouble(),
                v[12].toDouble(), v[13].toDouble(), v.getOrNull(18)?.toDoubleOrNull(), v.getOrNull(19)?.toDoubleOrNull(), v.getOrNull(20)?.toDoubleOrNull(), v.getOrNull(21)?.toDoubleOrNull())), v[14].ifBlank { null }, brand = v[15].ifBlank { null },
                catalogSource = v[16].ifBlank { null }, catalogSourceId = v[17].ifBlank { null })
        }
        ActualSlot(v[0], food, v[1], v[2].toBooleanStrict(), v[3].toBooleanStrict(), UUID.fromString(v[4]),
            v[5].toDoubleOrNull(), v[6].toBooleanStrict(), v[7].ifBlank { null })
    }
}.getOrNull()

internal data class SlotDraft(
    val name: String = "",
    val grams: String = "",
    val estimate: RecipeEstimate? = null,
    val autoEstimate: Boolean = true,
    val key: UUID = UUID.randomUUID(),
)

internal fun encodeSlotDrafts(slots: List<SlotDraft>): List<String> = listOf("extras-v2") + slots.flatMap { slot ->
    val estimate = slot.estimate
    listOf(slot.name, slot.grams, slot.autoEstimate.toString(), slot.key.toString(),
        estimate?.label.orEmpty(), estimate?.facts?.per100?.kcal?.toString().orEmpty(),
        estimate?.facts?.per100?.protein?.toString().orEmpty(), estimate?.facts?.per100?.fat?.toString().orEmpty(),
        estimate?.facts?.per100?.carbs?.toString().orEmpty(), estimate?.source.orEmpty(), estimate?.sourceId.orEmpty(), estimate?.facts?.per100?.fiber?.toString().orEmpty(), estimate?.facts?.per100?.sugars?.toString().orEmpty(), estimate?.facts?.per100?.salt?.toString().orEmpty(), estimate?.facts?.per100?.saturatedFat?.toString().orEmpty())
}

internal fun decodeSlotDrafts(values: List<String>): List<SlotDraft>? = runCatching {
    val extended = values.firstOrNull() == "extras-v2"
    val fields = if (extended) values.drop(1) else values
    val width = if (extended) 15 else 11
    require(fields.isNotEmpty() && fields.size % width == 0)
    fields.chunked(width).map { v ->
        val estimate = v[4].takeIf { it.isNotEmpty() }?.let {
            RecipeEstimate(it, FoodFacts(Nutrients(v[5].toDouble(), v[6].toDouble(), v[7].toDouble(), v[8].toDouble(), v.getOrNull(11)?.toDoubleOrNull(), v.getOrNull(12)?.toDoubleOrNull(), v.getOrNull(13)?.toDoubleOrNull(), v.getOrNull(14)?.toDoubleOrNull())),
                v[9].ifBlank { null }, v[10].ifBlank { null })
        }
        SlotDraft(v[0], v[1], estimate, v[2].toBooleanStrict(), UUID.fromString(v[3]))
    }
}.getOrNull()
