package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.PortionMeasure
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
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.LocalDate
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** No sender IDs, timestamps, account information or remote stock are part of the transfer. */
internal sealed interface NutritionSharePayload {
    data class Product(val food: FoodProduct, val preferences: ProductPreferences = ProductPreferences()) : NutritionSharePayload
    data class Recipe(val template: RecipeTemplate) : NutritionSharePayload
    data class Dish(val draft: PreparedDishDraft) : NutritionSharePayload
    data class MealContents(val meal: Meal, val portions: List<FoodEntry>) : NutritionSharePayload
}

internal fun NutritionSharePayload.hasExtraNutrients(): Boolean = when (this) {
    is NutritionSharePayload.Product -> food.facts.per100.hasExtras
    is NutritionSharePayload.Recipe -> template.slots.any { it.estimate?.facts?.per100?.hasExtras == true }
    is NutritionSharePayload.Dish -> draft.ingredients.any { it.facts.per100.hasExtras }
    is NutritionSharePayload.MealContents -> portions.any { it.facts.per100.hasExtras }
}

/** A cooked batch can have its own display title; matching is by source template and plan. */
internal fun PreparedDishDraft.sharedRecipeSlots(): List<RecipeSlot> =
    if (plan.isNotEmpty()) plan.map { RecipeSlot(it.name, it.plannedGrams) }
    else ingredients.map { RecipeSlot(it.plannedName, it.grams) }

internal fun RecipeTemplate.matchesSharedDish(draft: PreparedDishDraft): Boolean =
    name == draft.recipeName && slots.map { it.copy(estimate = null) } == draft.sharedRecipeSlots()

/** Versioned, self-contained link. Bounded input and inflated size, no network lookup. */
internal object NutritionShareCodec {
    const val PREFIX = "openmemeband://nutrition/v1/"
    const val EXTRA_PREFIX = "openmemeband://nutrition/v2/"
    const val MAX_LINK = 50_000
    private const val MAX_BYTES = 100_000
    private const val MAX_ITEMS = 128

    fun recognizes(value: String): Boolean = value.startsWith("openmemeband://nutrition/")

    fun encode(payload: NutritionSharePayload, includeExtras: Boolean = true): String {
        val extras = includeExtras && payload.hasExtraNutrients()
        val raw = ByteArrayOutputStream()
        DataOutputStream(raw).use { out ->
            when (payload) {
                is NutritionSharePayload.Product -> {
                    require(payload.food.recipe == null)
                    val units = payload.preferences.measures.filter { it != PortionMeasure.GRAMS }
                    out.writeByte(if (units.isEmpty()) 1 else 7)
                    out.food(payload.food, extras)
                    if (units.isNotEmpty()) {
                        out.count(units.size)
                        for (unit in units) {
                            out.writeUTF(unit.name)
                            out.writeDouble(requireNotNull(payload.preferences.gramsPerUnit(unit)))
                            if (unit == PortionMeasure.CUSTOM) out.writeUTF(requireNotNull(payload.preferences.customName))
                        }
                    }
                }
                is NutritionSharePayload.Recipe -> {
                    out.writeByte(if (payload.template.notes.isEmpty()) 2 else 5)
                    out.writeUTF(payload.template.name)
                    out.count(payload.template.slots.size)
                    for (slot in payload.template.slots) {
                        out.writeUTF(slot.name)
                        out.writeDouble(slot.plannedGrams)
                        out.writeBoolean(slot.estimate != null)
                        slot.estimate?.let { out.writeUTF(it.label); out.facts(it.facts, extras) }
                    }
                    if (payload.template.notes.isNotEmpty()) out.writeUTF(payload.template.notes)
                }
                is NutritionSharePayload.Dish -> {
                    val draft = payload.draft
                    val separateName = draft.recipeName != draft.name
                    out.writeByte(if (separateName) 6 else 3)
                    out.writeUTF(draft.name)
                    if (separateName) out.writeUTF(draft.recipeName)
                    out.writeDouble(draft.cookedGrams)
                    out.count(draft.ingredients.size)
                    for (ingredient in draft.ingredients) {
                        out.writeUTF(ingredient.plannedName)
                        out.food(FoodProduct(0, ingredient.productName, ingredient.facts, ingredient.barcode, brand = ingredient.brand), extras)
                        out.writeDouble(ingredient.grams)
                    }
                    out.count(draft.plan.size, allowEmpty = true)
                    for (slot in draft.plan) {
                        out.writeUTF(slot.name)
                        out.writeDouble(slot.plannedGrams)
                        out.writeInt(slot.actualIndex ?: -1)
                    }
                }
                is NutritionSharePayload.MealContents -> {
                    out.writeByte(4)
                    out.writeUTF(payload.meal.name)
                    out.count(payload.portions.size)
                    for (entry in payload.portions) {
                        out.food(FoodProduct(0, entry.name, entry.facts, brand = entry.brand), extras)
                        out.writeDouble(entry.grams)
                    }
                }
            }
        }
        require(raw.size() <= MAX_BYTES)
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { it.write(raw.toByteArray()) }
        return ((if (extras) EXTRA_PREFIX else PREFIX) + Base64.getUrlEncoder().withoutPadding().encodeToString(compressed.toByteArray())).also { require(it.length <= MAX_LINK) }
    }

    fun decode(value: String): NutritionSharePayload {
        val extras = value.startsWith(EXTRA_PREFIX)
        require(value.length <= MAX_LINK && (extras || value.startsWith(PREFIX)))
        val data = Base64.getUrlDecoder().decode(value.removePrefix(if (extras) EXTRA_PREFIX else PREFIX))
        val raw = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(data)).use { gzip ->
            val buffer = ByteArray(4096)
            while (true) {
                val n = gzip.read(buffer)
                if (n < 0) break
                require(raw.size() + n <= MAX_BYTES)
                raw.write(buffer, 0, n)
            }
        }
        return DataInputStream(ByteArrayInputStream(raw.toByteArray())).use { input ->
            val result = when (val type = input.readUnsignedByte()) {
                1, 7 -> {
                    val food = input.food(extras)
                    var preferences = ProductPreferences()
                    if (type == 7) {
                        val count = input.count()
                        require(count < PortionMeasure.entries.size)
                        val seen = mutableSetOf<PortionMeasure>()
                        repeat(count) {
                            val unit = PortionMeasure.valueOf(input.readUTF())
                            require(unit != PortionMeasure.GRAMS && seen.add(unit))
                            val grams = input.readDouble()
                            preferences = if (unit == PortionMeasure.CUSTOM) preferences.withCustom(input.readUTF(), grams)
                            else preferences.withMeasure(unit, grams)
                        }
                    }
                    NutritionSharePayload.Product(food, preferences)
                }
                2, 5 -> {
                    val name = input.readUTF()
                    val slots = List(input.count()) {
                        val label = input.readUTF()
                        val grams = input.readDouble()
                        val estimate = if (input.readBoolean()) RecipeEstimate(input.readUTF(), input.facts(extras)) else null
                        RecipeSlot(label, grams, estimate)
                    }
                    NutritionSharePayload.Recipe(RecipeTemplate(0, name, slots, if (type == 5) input.readUTF() else ""))
                }
                3, 6 -> {
                    val name = input.readUTF()
                    val recipeName = if (type == 6) input.readUTF() else name
                    val cooked = input.readDouble()
                    val ingredients = List(input.count()) {
                        val planned = input.readUTF()
                        val food = input.food(extras)
                        BatchIngredient(planned, 1, food.name, food.facts, input.readDouble(), food.barcode, food.brand)
                    }
                    val plan = List(input.count(allowEmpty = true)) {
                        val label = input.readUTF()
                        val grams = input.readDouble()
                        val index = input.readInt().also { require(it >= -1) }.takeIf { it >= 0 }
                        BatchPlanSlot(label, grams, index)
                    }
                    NutritionSharePayload.Dish(PreparedDishDraft(1, name, ingredients, cooked, plan, recipeName = recipeName))
                }
                4 -> {
                    val meal = Meal.valueOf(input.readUTF())
                    val entries = List(input.count()) {
                        val food = input.food(extras)
                        FoodEntry(0, LocalDate.ofEpochDay(0), meal, null, food.name, food.facts, validGrams(input.readDouble()), brand = food.brand)
                    }
                    NutritionSharePayload.MealContents(meal, entries)
                }
                else -> error("Unknown nutrition share type")
            }
            require(input.read() == -1)
            result
        }
    }

    private fun DataOutputStream.facts(value: FoodFacts, extras: Boolean) {
        with(value.per100) {
            writeDouble(kcal); writeDouble(protein); writeDouble(fat); writeDouble(carbs)
            if (extras) listOf(fiber, sugars, salt, saturatedFat).forEach { writeBoolean(it != null); it?.let(::writeDouble) }
        }
    }
    private fun DataInputStream.facts(extras: Boolean): FoodFacts {
        val base = Nutrients(readDouble(), readDouble(), readDouble(), readDouble())
        fun optionalDouble() = if (readBoolean()) readDouble() else null
        return FoodFacts(if (extras) base.copy(fiber = optionalDouble(), sugars = optionalDouble(), salt = optionalDouble(), saturatedFat = optionalDouble()) else base)
    }
    private fun DataOutputStream.optional(value: String?) { writeBoolean(value != null); value?.let(::writeUTF) }
    private fun DataInputStream.optional(): String? = if (readBoolean()) readUTF() else null
    private fun DataOutputStream.food(value: FoodProduct, extras: Boolean) {
        writeUTF(value.name); facts(value.facts, extras); optional(value.barcode); optional(value.brand)
    }
    private fun DataInputStream.food(extras: Boolean) = FoodProduct(0, readUTF(), facts(extras), optional(), brand = optional())
    private fun DataOutputStream.count(value: Int, allowEmpty: Boolean = false) {
        require(value in (if (allowEmpty) 0 else 1)..MAX_ITEMS)
        writeInt(value)
    }
    private fun DataInputStream.count(allowEmpty: Boolean = false): Int = readInt().also {
        require(it in (if (allowEmpty) 0 else 1)..MAX_ITEMS)
    }
}
